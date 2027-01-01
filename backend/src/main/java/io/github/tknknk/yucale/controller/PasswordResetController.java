package io.github.tknknk.yucale.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.tknknk.yucale.dto.ApiResponse;
import io.github.tknknk.yucale.dto.PasswordResetConfirmRequest;
import io.github.tknknk.yucale.dto.PasswordResetRequest;
import io.github.tknknk.yucale.service.PasswordResetService;

@RestController
@RequestMapping("/api/auth/password-reset")
@RequiredArgsConstructor
public class PasswordResetController {

    private final PasswordResetService passwordResetService;

    /** 登録の有無を推測されないよう、常に同じ応答を返す */
    @PostMapping("/request")
    public ResponseEntity<ApiResponse<Void>> request(@Valid @RequestBody PasswordResetRequest request) {
        passwordResetService.requestReset(request.email());
        return ResponseEntity.ok(ApiResponse.success(
                "ご登録のメールアドレスであれば、パスワード再設定用のメールをお送りします", null));
    }

    @PostMapping("/confirm")
    public ResponseEntity<ApiResponse<Void>> confirm(@Valid @RequestBody PasswordResetConfirmRequest request) {
        passwordResetService.resetPassword(request.token(), request.password());
        return ResponseEntity.ok(ApiResponse.success("パスワードを変更しました", null));
    }
}
