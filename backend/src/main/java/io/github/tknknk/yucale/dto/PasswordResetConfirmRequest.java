package io.github.tknknk.yucale.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** パスワードの長さ制限は {@link RegisterRequest} と揃える */
public record PasswordResetConfirmRequest(
        @NotBlank(message = "トークンは必須です")
        String token,

        @NotBlank(message = "パスワードは必須です")
        @Size(min = 4, max = 100, message = "パスワードは4文字以上100文字以内で入力してください")
        String password) {

    // record の既定の toString は全フィールドを含むため、ログに秘密情報が出ないよう上書きする
    @Override
    public String toString() {
        return "PasswordResetConfirmRequest[***]";
    }
}
