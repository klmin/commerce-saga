package com.klmin.commerce.authservice.auth.adapter.out.mail;

import com.klmin.commerce.authservice.auth.application.MailNotSentException;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Content;

/** AWS SES 발송 (ADR 0044 7절). 샌드박스에서는 검증된 도메인 밖의 받는 주소를 SES 가 거절한다 */
@Component
@ConditionalOnProperty(name = "auth.mail.sender", havingValue = "ses")
class SesMailSender implements MailSenderPort {

    private final SesV2Client ses;
    private final MailProperties properties;

    SesMailSender(SesV2Client ses, MailProperties properties) {
        this.ses = ses;
        this.properties = properties;
    }

    @Override
    public void send(Mail mail) {
        try {
            ses.sendEmail(request -> request.fromEmailAddress(properties.from())
                    .replyToAddresses(properties.replyTo())
                    .destination(to -> to.toAddresses(mail.to()))
                    .content(content -> content.simple(message ->
                            message.subject(utf8(mail.subject())).body(body -> body.text(utf8(mail.text()))))));
        } catch (SdkException e) {
            throw new MailNotSentException(e);
        }
    }

    private static Content utf8(String text) {
        return Content.builder().charset("UTF-8").data(text).build();
    }
}
