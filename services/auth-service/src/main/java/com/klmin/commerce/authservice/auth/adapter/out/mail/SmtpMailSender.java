package com.klmin.commerce.authservice.auth.adapter.out.mail;

import com.klmin.commerce.authservice.auth.application.MailNotSentException;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** SMTP 발송. 로컬·CI 는 Mailpit(밖으로 나가지 않고 화면·API 로 본다), EC2 는 Resend (ADR 0044 7절) */
@Component
@ConditionalOnProperty(name = "auth.mail.sender", havingValue = "smtp")
class SmtpMailSender implements MailSenderPort {

    private final JavaMailSender sender;
    private final MailProperties properties;

    SmtpMailSender(JavaMailSender sender, MailProperties properties) {
        this.sender = sender;
        this.properties = properties;
    }

    @Override
    public void send(Mail mail) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.from());
        message.setReplyTo(properties.replyTo());
        message.setTo(mail.to());
        message.setSubject(mail.subject());
        message.setText(mail.text());
        try {
            sender.send(message);
        } catch (MailException e) {
            throw new MailNotSentException(e);
        }
    }
}
