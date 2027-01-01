package io.github.tknknk.yucale.service;

import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * MailServiceのユニットテスト
 */
class MailServiceTest {

    private JavaMailSender mailSender;

    @BeforeEach
    void setUp() {
        mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
    }

    private MimeMessage sentMessage() {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("宛先・差出人・件名・本文を日本語のまま設定して送信する")
    void send_buildsMessage() throws Exception {
        MailService service = new MailService(mailSender, "smtp.example.com", "user@example.com", "from@example.com");

        assertThat(service.send("to@example.com", "件名テスト", "本文テスト")).isTrue();

        MimeMessage message = sentMessage();
        InternetAddress from = (InternetAddress) message.getFrom()[0];
        assertThat(from.getAddress()).isEqualTo("from@example.com");
        assertThat(from.getPersonal()).isEqualTo("ゆカレ");
        assertThat(message.getRecipients(Message.RecipientType.TO)).containsExactly(new InternetAddress("to@example.com"));
        assertThat(message.getSubject()).isEqualTo("件名テスト");
        assertThat(message.getContent()).isEqualTo("本文テスト");
    }

    @Test
    @DisplayName("差出人が未設定ならSMTPユーザー名を使う")
    void send_fallsBackToUsername() throws Exception {
        MailService service = new MailService(mailSender, "smtp.example.com", "user@example.com", "");

        assertThat(service.send("to@example.com", "s", "t")).isTrue();

        assertThat(((InternetAddress) sentMessage().getFrom()[0]).getAddress()).isEqualTo("user@example.com");
    }

    @Test
    @DisplayName("ホストまたは差出人が未設定なら送信しない")
    void send_notConfigured_skips() {
        assertThat(new MailService(mailSender, "", "user@example.com", "").send("to@example.com", "s", "t")).isFalse();
        assertThat(new MailService(mailSender, "smtp.example.com", "", "").send("to@example.com", "s", "t")).isFalse();

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("SMTPエラーは例外にせずfalseを返す")
    void send_smtpError_returnsFalse() {
        doThrow(new MailSendException("connection refused")).when(mailSender).send(any(MimeMessage.class));
        MailService service = new MailService(mailSender, "smtp.example.com", "user@example.com", "");

        assertThat(service.send("to@example.com", "s", "t")).isFalse();
    }
}
