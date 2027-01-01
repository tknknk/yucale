package io.github.tknknk.yucale.controller;

import io.github.tknknk.yucale.config.SecurityConfig;
import io.github.tknknk.yucale.config.TestSecurityConfig;
import io.github.tknknk.yucale.security.CustomUserDetailsService;
import io.github.tknknk.yucale.service.PasswordResetService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * PasswordResetControllerのテスト。未ログイン・CSRFトークンなしで使えることも兼ねて確認する
 */
@WebMvcTest(PasswordResetController.class)
@Import({SecurityConfig.class, TestSecurityConfig.class})
class PasswordResetControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PasswordResetService passwordResetService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    private ResultActions postJson(String path, String json) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset/" + path)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    @DisplayName("request: 未ログインで受け付ける")
    void request_success() throws Exception {
        postJson("request", "{\"email\":\"user@example.com\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(passwordResetService).requestReset("user@example.com");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"email\":\"\"}", "{\"email\":\"not-an-email\"}"})
    @DisplayName("request: 不正なメールアドレスは400")
    void request_invalidEmail(String json) throws Exception {
        postJson("request", json).andExpect(status().isBadRequest());

        verifyNoInteractions(passwordResetService);
    }

    @Test
    @DisplayName("confirm: 未ログインでパスワードを変更できる")
    void confirm_success() throws Exception {
        postJson("confirm", "{\"token\":\"abc\",\"password\":\"newpass\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(passwordResetService).resetPassword("abc", "newpass");
    }

    @Test
    @DisplayName("confirm: 無効なトークンは400で理由を返す")
    void confirm_invalidToken() throws Exception {
        doThrow(new IllegalArgumentException("リンクが無効です"))
                .when(passwordResetService).resetPassword("bad", "newpass");

        postJson("confirm", "{\"token\":\"bad\",\"password\":\"newpass\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("リンクが無効です"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"password\":\"newpass\"}", "{\"token\":\"abc\"}", "{\"token\":\"abc\",\"password\":\"123\"}"})
    @DisplayName("confirm: トークンなし・パスワードなし・短すぎるパスワードは400")
    void confirm_invalidInput(String json) throws Exception {
        postJson("confirm", json).andExpect(status().isBadRequest());

        verifyNoInteractions(passwordResetService);
    }
}
