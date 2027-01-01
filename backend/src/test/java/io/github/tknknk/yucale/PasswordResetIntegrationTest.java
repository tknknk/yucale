package io.github.tknknk.yucale;

import io.github.tknknk.yucale.entity.PasswordResetToken;
import io.github.tknknk.yucale.entity.User;
import io.github.tknknk.yucale.repository.PasswordResetTokenRepository;
import io.github.tknknk.yucale.repository.UserRepository;
import io.github.tknknk.yucale.service.DiscordNotificationService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 申請 → メール → 再設定 → ログインを、SMTP送信だけモックにして通すテスト。
 * トランザクション境界・セッション破棄・レート制限は、実際の配線でしか確認できない。
 */
@SpringBootTest(properties = {
        "spring.mail.host=smtp.example.com",
        "app.mail.from=noreply@example.com",
        "app.frontend.url=https://yucale.example.com"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("パスワードリセットの一連の流れ")
class PasswordResetIntegrationTest {

    private static final String EMAIL = "reset@example.com";
    private static final String OLD_PASSWORD = "old-password";
    private static final String NEW_PASSWORD = "new-password";
    private static final Pattern LINK =
            Pattern.compile("https://yucale\\.example\\.com/reset-password#token=([A-Za-z0-9_-]{43})\\s");

    // レート制限はIP単位なので、テストごとに別のIPを使う
    private static final AtomicInteger IP_SUFFIX = new AtomicInteger(1);

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordResetTokenRepository tokenRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private JavaMailSender mailSender;
    @MockitoBean
    private DiscordNotificationService discordNotificationService;

    private String clientIp;

    @BeforeEach
    void setUp() {
        clientIp = "198.51.100." + IP_SUFFIX.getAndIncrement();
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
        userRepository.save(User.builder()
                .username("resetuser").email(EMAIL).passwordHash(passwordEncoder.encode(OLD_PASSWORD)).build());
    }

    @AfterEach
    void tearDown() {
        userRepository.deleteAll();
    }

    private ResultActions perform(MockHttpServletRequestBuilder builder) throws Exception {
        return mockMvc.perform(builder.with(request -> {
            request.setRemoteAddr(clientIp);
            return request;
        }));
    }

    private ResultActions requestReset(String email) throws Exception {
        return perform(post("/api/auth/password-reset/request")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\"}".formatted(email)));
    }

    private ResultActions confirm(String token, String password) throws Exception {
        return perform(post("/api/auth/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"%s\",\"password\":\"%s\"}".formatted(token, password)));
    }

    private ResultActions login(String password) throws Exception {
        return perform(post("/api/auth/login").param("username", EMAIL).param("password", password));
    }

    /** 送信は非同期なので、累計 count 通になるまで待って最後の1通のトークンを返す */
    private String awaitToken(int count) throws Exception {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, timeout(5000).times(count)).send(captor.capture());
        List<MimeMessage> messages = captor.getAllValues();
        MimeMessage message = messages.get(messages.size() - 1);
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo(EMAIL);
        Matcher matcher = LINK.matcher((String) message.getContent());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    @Test
    @DisplayName("メールのリンクで変更でき、旧パスワードと既存セッションは無効になる")
    void fullFlow() throws Exception {
        Cookie session = login(OLD_PASSWORD).andExpect(status().isOk()).andReturn().getResponse().getCookie("SESSION");
        assertThat(session).isNotNull();
        perform(get("/api/auth/me").cookie(session)).andExpect(status().isOk());

        requestReset(EMAIL).andExpect(status().isOk());
        String token = awaitToken(1);
        // DBに生のトークンを残さない
        assertThat(tokenRepository.findAll()).extracting(PasswordResetToken::getTokenHash)
                .hasSize(1).doesNotContain(token);

        confirm(token, NEW_PASSWORD).andExpect(status().isOk());

        perform(get("/api/auth/me").cookie(session)).andExpect(status().isUnauthorized());
        login(OLD_PASSWORD).andExpect(status().isUnauthorized());
        login(NEW_PASSWORD).andExpect(status().isOk());
        // 同じリンクは2回使えない
        confirm(token, "another-password").andExpect(status().isBadRequest());
        login(NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("ロック中のアカウントは再設定でロックが解除される")
    void reset_unlocksAccount() throws Exception {
        User user = userRepository.findByEmail(EMAIL).orElseThrow();
        user.setFailedLoginAttempts(5);
        user.lockAccount(15);
        userRepository.save(user);
        login(OLD_PASSWORD).andExpect(status().isUnauthorized());

        requestReset(EMAIL);
        confirm(awaitToken(1), NEW_PASSWORD).andExpect(status().isOk());

        login(NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("再申請すると前のリンクは無効になる")
    void secondRequest_invalidatesFirstLink() throws Exception {
        requestReset(EMAIL);
        String first = awaitToken(1);
        requestReset(EMAIL);
        String second = awaitToken(2);

        confirm(first, NEW_PASSWORD).andExpect(status().isBadRequest());
        confirm(second, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("期限切れのリンクではパスワードは変わらない")
    void expiredLink_isRejected() throws Exception {
        requestReset(EMAIL);
        String token = awaitToken(1);
        PasswordResetToken issued = tokenRepository.findAll().get(0);
        tokenRepository.save(PasswordResetToken.builder()
                .id(issued.getId()).user(issued.getUser()).tokenHash(issued.getTokenHash())
                .createdAt(issued.getCreatedAt()).expiresAt(LocalDateTime.now().minusSeconds(1)).build());

        confirm(token, NEW_PASSWORD).andExpect(status().isBadRequest());

        login(OLD_PASSWORD).andExpect(status().isOk());
    }

    @Test
    @DisplayName("未登録のアドレスでも応答は同じで、メールは送らない")
    void unknownAddress_sameResponseWithoutMail() throws Exception {
        String unknown = requestReset("nobody@example.com").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String known = requestReset(EMAIL).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(unknown).isEqualTo(known);
        awaitToken(1);
        verify(mailSender, after(300).times(1)).send(any(MimeMessage.class));
        // Discordへの通知も登録済みの1件だけ
        verify(discordNotificationService).sendPasswordResetNotification("resetuser", true);
        verifyNoMoreInteractions(discordNotificationService);
    }

    @Test
    @DisplayName("メール送信に失敗しても応答は変わらず、Discordに失敗を通知する")
    void mailFailure_isReportedToDiscord() throws Exception {
        doThrow(new MailSendException("down")).when(mailSender).send(any(MimeMessage.class));

        requestReset(EMAIL).andExpect(status().isOk());

        verify(discordNotificationService, timeout(5000)).sendPasswordResetNotification("resetuser", false);
    }

    @Test
    @DisplayName("同じ宛先へのメールは1時間に3通まで。超えても応答は変わらない")
    void perUserMailLimit() throws Exception {
        for (int i = 1; i <= 3; i++) {
            requestReset(EMAIL).andExpect(status().isOk());
            awaitToken(i);
        }

        requestReset(EMAIL).andExpect(status().isOk());

        verify(mailSender, after(500).times(3)).send(any(MimeMessage.class));
        verify(discordNotificationService, times(3)).sendPasswordResetNotification("resetuser", true);
    }
}
