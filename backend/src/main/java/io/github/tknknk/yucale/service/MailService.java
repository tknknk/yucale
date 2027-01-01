package io.github.tknknk.yucale.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.UnsupportedEncodingException;

@Service
@Slf4j
public class MailService {

    private static final String FROM_NAME = "ゆカレ";

    private final JavaMailSender mailSender;
    private final String host;
    private final String from;

    public MailService(JavaMailSender mailSender,
                       @Value("${spring.mail.host:}") String host,
                       @Value("${spring.mail.username:}") String username,
                       @Value("${app.mail.from:}") String from) {
        this.mailSender = mailSender;
        this.host = host;
        this.from = from.isBlank() ? username : from;
    }

    /**
     * テキストメールを送る。失敗しても例外は投げず、ログに残して false を返す。
     * 本文や宛先はログに出さない（本文にはリセットリンクが含まれるため）。
     */
    public boolean send(String to, String subject, String text) {
        if (host.isBlank() || from.isBlank()) {
            log.warn("Mail is not configured (MAIL_HOST / MAIL_USERNAME), skipping | subject={}", subject);
            return false;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from, FROM_NAME);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text);
            mailSender.send(message);
            return true;
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            log.error("Failed to send mail | subject={}", subject, e);
            return false;
        }
    }
}
