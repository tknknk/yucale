package io.github.tknknk.yucale.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.tknknk.yucale.entity.PasswordResetToken;
import io.github.tknknk.yucale.entity.User;
import io.github.tknknk.yucale.repository.PasswordResetTokenRepository;
import io.github.tknknk.yucale.repository.UserRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

@Service
@Slf4j
public class PasswordResetService {

    static final Duration TOKEN_VALIDITY = Duration.ofMinutes(30);

    /** 1ユーザーあたり1時間に送るメールの上限。他人の受信箱を埋める嫌がらせを防ぐ。 */
    static final int MAX_MAILS_PER_HOUR = 3;

    private static final Duration TOKEN_RETENTION = Duration.ofDays(1);
    private static final int TOKEN_BYTES = 32;
    private static final String INVALID_TOKEN_MESSAGE =
            "リンクが無効か、有効期限が切れています。もう一度再設定メールを送信してください";

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessionService;
    private final MailService mailService;
    private final DiscordNotificationService discordNotificationService;
    private final TransactionTemplate transactionTemplate;
    private final String frontendUrl;
    private final SecureRandom secureRandom = new SecureRandom();

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetTokenRepository tokenRepository,
                                PasswordEncoder passwordEncoder,
                                SessionService sessionService,
                                MailService mailService,
                                DiscordNotificationService discordNotificationService,
                                TransactionTemplate transactionTemplate,
                                @Value("${app.frontend.url:http://localhost:3000}") String frontendUrl) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessionService = sessionService;
        this.mailService = mailService;
        this.discordNotificationService = discordNotificationService;
        this.transactionTemplate = transactionTemplate;
        this.frontendUrl = frontendUrl;
    }

    private record IssuedToken(User user, String rawToken) {}

    /**
     * 再設定用のリンクをメールで送る。
     *
     * <p>送信だけでなくユーザー検索から非同期にしている。同期だと、登録済みの
     * アドレスだけ応答が遅くなり、時間差から登録の有無を推測できてしまう。
     *
     * <p>メソッド全体を @Transactional にしないのは、SMTPの応答を待つ間
     * DB接続（プールは5本）を握り続けないため。
     */
    @Async
    public void requestReset(String email) {
        Optional<IssuedToken> issued = transactionTemplate.execute(status -> issueToken(email));
        if (issued == null || issued.isEmpty()) {
            return;
        }
        User user = issued.get().user();
        boolean mailSent = mailService.send(user.getEmail(), "【ゆカレ】パスワードの再設定",
                buildMailText(user.getUsername(), issued.get().rawToken()));
        if (mailSent) {
            log.info("Password reset mail sent | userId={}", user.getId());
        }
        discordNotificationService.sendPasswordResetNotification(user.getUsername(), mailSent);
    }

    private Optional<IssuedToken> issueToken(String email) {
        LocalDateTime now = LocalDateTime.now();
        tokenRepository.deleteCreatedBefore(now.minus(TOKEN_RETENTION));

        User user = userRepository.findByEmailForUpdate(email).orElse(null);
        if (user == null) {
            log.info("Password reset requested for an unregistered address");
            return Optional.empty();
        }
        if (tokenRepository.countByUserIdAndCreatedAtAfter(user.getId(), now.minusHours(1))
                >= MAX_MAILS_PER_HOUR) {
            log.warn("Password reset mail suppressed | userId={} | reason=hourly limit", user.getId());
            return Optional.empty();
        }

        // 有効なリンクは常に最新の1通だけにする
        tokenRepository.invalidateAllByUserId(user.getId(), now);

        String rawToken = generateToken();
        tokenRepository.save(PasswordResetToken.builder()
                .user(user)
                .tokenHash(hash(rawToken))
                .createdAt(now)
                .expiresAt(now.plus(TOKEN_VALIDITY))
                .build());
        return Optional.of(new IssuedToken(user, rawToken));
    }

    /**
     * トークンを検証してパスワードを変更する。
     *
     * @throws IllegalArgumentException トークンが無効・期限切れ・使用済みの場合
     */
    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        LocalDateTime now = LocalDateTime.now();
        String tokenHash = hash(rawToken);

        if (tokenRepository.consume(tokenHash, now) == 0) {
            throw new IllegalArgumentException(INVALID_TOKEN_MESSAGE);
        }
        User user = tokenRepository.findByTokenHash(tokenHash)
                .map(PasswordResetToken::getUser)
                .orElseThrow(() -> new IllegalArgumentException(INVALID_TOKEN_MESSAGE));

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        // ログイン失敗でロックされた人がリセットに来るため、ロックも解除する
        user.resetLoginAttempts();
        userRepository.save(user);

        // パスワードが漏れていた場合に備え、既存のログインをすべて無効にする。
        // セッションの検索キーはメールアドレスではなくユーザー名（CustomUserDetails#getUsername）。
        sessionService.invalidateUserSessions(user.getUsername());

        log.info("Password reset completed | userId={}", user.getId());
    }

    private String buildMailText(String username, String rawToken) {
        // トークンは # 以降に置く。フラグメントはサーバーへ送られないので、
        // CloudFront や nginx のアクセスログにもリファラーにも残らない。
        String url = frontendUrl + "/reset-password#token=" + rawToken;
        return """
                %s さん

                ゆカレのパスワード再設定を受け付けました。
                下のリンクを開いて、新しいパスワードを設定してください。

                %s

                このリンクの有効期限は%d分です。使えるのは1回だけです。

                お心当たりがない場合は、このメールを無視してください。
                パスワードは変更されません。
                """.formatted(username, url, TOKEN_VALIDITY.toMinutes());
    }

    private String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // トークンは256bitの乱数で総当たりできないため、BCryptのような低速ハッシュは不要
    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
