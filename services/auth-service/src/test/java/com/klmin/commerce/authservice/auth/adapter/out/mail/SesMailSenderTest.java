package com.klmin.commerce.authservice.auth.adapter.out.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.auth.application.MailNotSentException;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort;
import com.klmin.commerce.authservice.auth.application.port.out.MailSenderPort.Mail;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** SES 요청 모양과 실패 처리. 실제 SES 대신 같은 PC 의 HTTP 서버가 받는다 */
class SesMailSenderTest {

    private static final Mail MAIL = new Mail("guest@klmin.dev", "인증 코드 123456", "코드는 123456 입니다");

    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String answer = "{\"MessageId\":\"m-1\"}";
    private HttpServer server;
    private SesV2Client client;
    private SesMailSender sender;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        client = SesV2Client.builder()
                .endpointOverride(
                        URI.create("http://localhost:" + server.getAddress().getPort()))
                .region(Region.AP_NORTHEAST_1)
                .credentialsProvider(AnonymousCredentialsProvider.create())
                .build();
        sender =
                new SesMailSender(client, new MailProperties("no-reply@klmin.dev", "help@klmin.dev", "ap-northeast-1"));
    }

    @AfterEach
    void stop() {
        client.close();
        server.stop(0);
    }

    @Test
    void 보내는_주소_답장_주소_받는_주소와_한글_본문을_보낸다() {
        sender.send(MAIL);

        assertThat(path.get()).isEqualTo("/v2/email/outbound-emails");
        JsonNode request = new JsonMapper().readTree(body.get());
        assertThat(request.at("/FromEmailAddress").asString()).isEqualTo("no-reply@klmin.dev");
        assertThat(request.at("/ReplyToAddresses/0").asString()).isEqualTo("help@klmin.dev");
        assertThat(request.at("/Destination/ToAddresses/0").asString()).isEqualTo("guest@klmin.dev");
        assertThat(request.at("/Content/Simple/Subject/Data").asString()).isEqualTo(MAIL.subject());
        assertThat(request.at("/Content/Simple/Subject/Charset").asString()).isEqualTo("UTF-8");
        assertThat(request.at("/Content/Simple/Body/Text/Data").asString()).isEqualTo(MAIL.text());
    }

    @Test
    void SES_가_거절하면_보내지_못한_것으로_알린다() {
        status = 400;
        answer = "{\"__type\":\"MessageRejected\",\"message\":\"Email address is not verified.\"}";

        assertThatThrownBy(() -> sender.send(MAIL)).isInstanceOf(MailNotSentException.class);
    }

    @Test
    void 설정한_발송_방법_하나만_뜬다() {
        ApplicationContextRunner app = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
                .withUserConfiguration(MailAdapters.class)
                .withPropertyValues("spring.mail.host=localhost", "auth.mail.ses-region=ap-northeast-1");

        app.withPropertyValues("auth.mail.sender=ses")
                .run(context ->
                        assertThat(context).getBean(MailSenderPort.class).isInstanceOf(SesMailSender.class));
        app.withPropertyValues("auth.mail.sender=smtp")
                .run(context ->
                        assertThat(context).getBean(MailSenderPort.class).isInstanceOf(SmtpMailSender.class));
    }

    @Configuration
    @EnableConfigurationProperties(MailProperties.class)
    @Import({SmtpMailSender.class, SesMailSender.class, SesClientConfig.class})
    static class MailAdapters {}
}
