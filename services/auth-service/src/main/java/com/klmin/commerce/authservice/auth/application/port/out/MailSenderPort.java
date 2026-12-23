package com.klmin.commerce.authservice.auth.application.port.out;

/** 메일 발송 (ADR 0044 7절). 트랜잭션 밖에서 부른다 */
public interface MailSenderPort {

    /** 보내지 못하면 {@link com.klmin.commerce.authservice.auth.application.MailNotSentException} */
    void send(Mail mail);

    record Mail(String to, String subject, String text) {

        /** 본문·제목에 인증 코드가 있어 남기지 않는다 */
        @Override
        public String toString() {
            return "Mail[***]";
        }
    }
}
