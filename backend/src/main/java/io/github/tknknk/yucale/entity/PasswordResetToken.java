package io.github.tknknk.yucale.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

/**
 * パスワードリセット用トークン。
 * 生のトークンはメールにだけ載せ、DBにはSHA-256ハッシュのみを保存する
 * （DBやバックアップが漏れても、リセットリンクを復元できない）。
 */
@Entity
@Table(name = "password_reset_tokens")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PasswordResetToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 本番のテーブルは ddl-auto=update が作るため、ON DELETE CASCADE をここで指定する。
    // 無いと、リセットを申請したことのあるユーザーを管理画面から削除できなくなる。
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    /** 使用済み、または新しいトークンの発行で無効化された日時 */
    @Column(name = "used_at")
    private LocalDateTime usedAt;
}
