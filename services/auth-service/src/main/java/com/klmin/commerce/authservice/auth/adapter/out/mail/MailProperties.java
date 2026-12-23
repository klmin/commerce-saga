package com.klmin.commerce.authservice.auth.adapter.out.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 보내는 주소 (ADR 0044 7절). application.yml 의 {@code auth.mail} */
@ConfigurationProperties("auth.mail")
record MailProperties(String from, String replyTo) {
}
