package io.github.tknknk.yucale.repository;

import io.github.tknknk.yucale.entity.PasswordResetToken;
import io.github.tknknk.yucale.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * トークンの有効判定と後始末を、実際のSQLで確認するテスト
 */
@DataJpaTest
class PasswordResetTokenRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2027, 1, 1, 12, 0);

    @Autowired
    private PasswordResetTokenRepository tokenRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    private User user;
    private User otherUser;

    @BeforeEach
    void setUp() {
        user = persistUser("user1");
        otherUser = persistUser("user2");
    }

    private User persistUser(String name) {
        User u = User.builder().username(name).email(name + "@example.com").passwordHash("hash").build();
        entityManager.persist(u);
        return u;
    }

    private void persistToken(User owner, String hash, LocalDateTime createdAt) {
        entityManager.persist(PasswordResetToken.builder()
                .user(owner).tokenHash(hash).createdAt(createdAt).expiresAt(createdAt.plusMinutes(30)).build());
        entityManager.flush();
    }

    @Test
    @DisplayName("有効なトークンは1回だけ使える")
    void consume_onlyOnce() {
        persistToken(user, "a", NOW.minusMinutes(29));

        assertThat(tokenRepository.consume("a", NOW)).isEqualTo(1);
        assertThat(tokenRepository.consume("a", NOW)).isZero();
    }

    @Test
    @DisplayName("期限ちょうど以降のトークンと、存在しないトークンは使えない")
    void consume_expiredOrUnknown() {
        persistToken(user, "a", NOW.minusMinutes(30));

        assertThat(tokenRepository.consume("a", NOW)).isZero();
        assertThat(tokenRepository.consume("unknown", NOW)).isZero();
    }

    @Test
    @DisplayName("無効化は本人のトークンだけに効く")
    void invalidateAll_onlyAffectsOwner() {
        persistToken(user, "a", NOW);
        persistToken(otherUser, "b", NOW);

        tokenRepository.invalidateAllByUserId(user.getId(), NOW);

        assertThat(tokenRepository.consume("a", NOW)).isZero();
        assertThat(tokenRepository.consume("b", NOW)).isEqualTo(1);
    }

    @Test
    @DisplayName("指定日時以降に発行した本人の分だけを数える")
    void count_sinceThreshold() {
        persistToken(user, "old", NOW.minusHours(2));
        persistToken(user, "new", NOW.minusMinutes(10));
        persistToken(otherUser, "other", NOW.minusMinutes(10));

        assertThat(tokenRepository.countByUserIdAndCreatedAtAfter(user.getId(), NOW.minusHours(1))).isEqualTo(1);
    }

    @Test
    @DisplayName("古いトークンだけを削除する")
    void deleteCreatedBefore_removesOldOnly() {
        persistToken(user, "old", NOW.minusDays(2));
        persistToken(user, "new", NOW);

        assertThat(tokenRepository.deleteCreatedBefore(NOW.minusDays(1))).isEqualTo(1);
        assertThat(tokenRepository.findByTokenHash("new")).isPresent();
    }

    @Test
    @DisplayName("トークンが残っていてもユーザーを削除でき、トークンも消える")
    void deleteUser_cascadesToTokens() {
        persistToken(user, "a", NOW);
        entityManager.clear();

        userRepository.deleteById(user.getId());
        entityManager.flush();
        entityManager.clear();

        assertThat(tokenRepository.findByTokenHash("a")).isEmpty();
    }
}
