package com.klmin.commerce.authservice.auth.adapter.out.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.auth.application.MailNotSentException;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort.Mail;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** application.yml 의 SMTP 설정(로그인·STARTTLS). TLS 를 모르는 가짜 SMTP 서버가 받은 명령을 본다 */
class SmtpMailSenderTest {

    private static final Mail MAIL = new Mail("guest@example.com", "인증 코드 123456", "코드는 123456 입니다");

    private final List<String> commands = new CopyOnWriteArrayList<>();
    private ServerSocket server;
    private ApplicationContextRunner app;

    @BeforeEach
    void start() throws Exception {
        server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread.ofVirtual().start(this::serve);
        app = new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
                .withUserConfiguration(MailAdapter.class)
                .withPropertyValues("MAIL_SMTP_HOST=127.0.0.1", "MAIL_SMTP_PORT=" + server.getLocalPort());
    }

    @AfterEach
    void stop() throws Exception {
        server.close();
    }

    @Test
    void 기본값은_로그인_없이_보낸다() {
        app.run(context -> context.getBean(MailSenderPort.class).send(MAIL));

        assertThat(commands).contains("DATA").noneMatch(command -> command.startsWith("AUTH"));
    }

    @Test
    void 아이디와_비밀번호가_있으면_로그인하고_보낸다() {
        app.withPropertyValues("MAIL_SMTP_USERNAME=resend", "MAIL_SMTP_PASSWORD=api-key")
                .run(context -> context.getBean(MailSenderPort.class).send(MAIL));

        // AUTH PLAIN <base64(권한 아이디 \0 아이디 \0 비밀번호)>
        String credentials = commands.stream()
                .filter(command -> command.startsWith("AUTH PLAIN "))
                .map(command -> new String(
                        Base64.getDecoder().decode(command.substring("AUTH PLAIN ".length())), StandardCharsets.UTF_8))
                .findFirst()
                .orElseThrow();
        assertThat(credentials).endsWith("\0resend\0api-key");
        assertThat(commands).contains("DATA");
    }

    @Test
    void STARTTLS_를_켰는데_서버가_받지_않으면_비밀번호를_보내지_않고_실패한다() {
        app.withPropertyValues("MAIL_SMTP_USERNAME=resend", "MAIL_SMTP_PASSWORD=api-key", "MAIL_SMTP_STARTTLS=true")
                .run(context -> assertThatThrownBy(
                                () -> context.getBean(MailSenderPort.class).send(MAIL))
                        .isInstanceOf(MailNotSentException.class));

        assertThat(commands).isNotEmpty().noneMatch(command -> command.startsWith("AUTH") || command.equals("DATA"));
    }

    private void serve() {
        try (Socket socket = server.accept();
                BufferedReader in =
                        new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                PrintWriter out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
            out.print("220 test\r\n");
            out.flush();
            boolean data = false;
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                if (data && !line.equals(".")) {
                    continue;
                }
                if (!data) {
                    commands.add(line);
                }
                data = line.equals("DATA");
                out.print(answer(line));
                out.flush();
            }
        } catch (IOException e) {
            // 테스트가 끝나 서버를 닫았다
        }
    }

    private static String answer(String line) {
        return switch (line.split(" ")[0]) {
            case "EHLO" -> "250-test\r\n250 AUTH PLAIN\r\n";
            case "AUTH" -> "235 ok\r\n";
            case "DATA" -> "354 go\r\n";
            case "QUIT" -> "221 bye\r\n";
            default -> "250 ok\r\n";
        };
    }

    @Configuration
    @EnableConfigurationProperties(MailProperties.class)
    @Import(SmtpMailSender.class)
    static class MailAdapter {}
}
