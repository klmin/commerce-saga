package com.klmin.commerce.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.authservice.auth.application.DuplicateLoginIdException;
import com.klmin.commerce.authservice.auth.application.port.in.BootstrapAdminUseCase;
import com.klmin.commerce.authservice.auth.application.port.in.SignUpCommand;
import com.klmin.commerce.authservice.auth.application.port.in.SignUpUseCase;
import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutRetryPort;
import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutRetryPort.PendingLogout;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Postgres + Redis 를 띄워 가입(outbox)·개발용 시드를 실제 저장소로 확인한다.
 * 로그인·토큰·SSO 는 {@link OAuthFlowIntegrationTest} (기존 자체 JWT API 는 후속 5-3c 에서 지웠다)
 */
// outbox relay 는 켜 두되 돌지 않게 (Kafka 없이 outbox 행을 확인한다)
// 로컬 개발용 키 파일(사용자 홈)을 만들지 않게 임시 키로
// Back-Channel Logout 다시 보내기 스케줄러는 끈다 (목록 행을 직접 확인한다)
@SpringBootTest(
        properties = {
            "auth.cookie.secure=false",
            "outbox.relay.fixed-delay=1h",
            "auth.jwt.dev-key-file=",
            // 기본은 시드 없음. 여기서는 시드를 확인하므로 켠다
            "spring.flyway.locations=classpath:db/migration,classpath:db/dev-seed",
            // 이메일 인증은 EmailVerificationIntegrationTest 에서 본다
            "auth.email-verification.enabled=false",
            "auth.oauth.backchannel-logout.retry.enabled=false"
        })
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class AuthIntegrationTest {

    @Autowired
    SignUpUseCase signUp;

    @Autowired
    BootstrapAdminUseCase bootstrapAdmin;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    javax.sql.DataSource dataSource;

    private String loginId;

    @BeforeEach
    void setUp() {
        loginId = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    /** 개발용 시드의 관리자 (R__dev_seed_users.sql, 다른 서비스 시드와 같은 값) */
    private static final UUID ADMIN = UUID.fromString("01900000-0000-7000-8001-000000000100");

    @Test
    void 개발용_시드_관리자는_최고_관리자이고_같은_id_의_다른_사용자에게는_역할을_주지_않는다() {
        assertThat(roles(ADMIN)).containsExactlyInAnyOrder("USER", "ADMIN", "SUPER_ADMIN");
        try {
            // 관리자 id 를 다른 아이디의 일반 사용자가 가진 DB 를 만든다
            jdbc.sql("delete from user_roles where user_id = ?").param(ADMIN).update();
            jdbc.sql("update users set login_id = 'mallory' where id = ?")
                    .param(ADMIN)
                    .update();
            jdbc.sql("insert into user_roles (user_id, role) values (?, 'USER')")
                    .param(ADMIN)
                    .update();

            runSeed();

            assertThat(roles(ADMIN)).containsExactly("USER");
        } finally {
            jdbc.sql("update users set login_id = 'admin' where id = ?")
                    .param(ADMIN)
                    .update();
            jdbc.sql("insert into user_roles (user_id, role) values (?, 'ADMIN') on conflict do nothing")
                    .param(ADMIN)
                    .update();
        }
    }

    @Test
    void 시드보다_먼저_admin_아이디로_가입한_다른_사용자에게는_ADMIN_을_주지_않는다() {
        UUID mallory = UUID.randomUUID();
        try {
            // 시드 관리자가 없고 다른 id 의 사용자가 아이디 admin 을 먼저 차지한 DB 를 만든다
            jdbc.sql("delete from user_roles where user_id = ?").param(ADMIN).update();
            jdbc.sql("delete from users where id = ?").param(ADMIN).update();
            jdbc.sql("""
                            insert into users (id, login_id, password_hash, status, created_at, updated_at)
                            values (?, 'admin', 'x', 'ACTIVE', now(), now())""").param(mallory).update();
            jdbc.sql("insert into user_roles (user_id, role) values (?, 'USER')")
                    .param(mallory)
                    .update();

            runSeed();

            assertThat(roles(mallory)).containsExactly("USER");
            assertThat(roles(ADMIN)).isEmpty();
        } finally {
            jdbc.sql("delete from user_roles where user_id = ?").param(mallory).update();
            jdbc.sql("delete from users where id = ?").param(mallory).update();
            runSeed();
        }
        assertThat(roles(ADMIN)).containsExactlyInAnyOrder("USER", "ADMIN", "SUPER_ADMIN");
    }

    @Test
    void 닉네임_없이_넣은_회원은_DB_기본값이_행마다_무작위로_채운다() {
        // 이미 가입한 회원과 배포 중의 옛 버전. 시드도 닉네임을 넣지 않는다
        List<String> names = jdbc.sql(
                        "select nickname from users where login_id in ('user1', 'user2', 'user3', 'user4', 'admin')")
                .query(String.class)
                .list();
        assertThat(names).hasSize(5).allMatch(name -> name.matches("[가-힣]+[0-9]{4}"));
        assertThat(names).doesNotHaveDuplicates();
    }

    @Test
    void 예시_회원은_닉네임으로_예시임을_밝히고_로그인_수단과_역할이_없다() {
        String samples = " from users u where u.id::text like '01900000-0000-7000-8002-%'";
        assertThat(jdbc.sql("select nickname" + samples).query(String.class).list())
                .hasSize(12)
                .allMatch(name -> name.matches("예시[가-힣]+"));
        assertThat(jdbc.sql("select count(*)" + samples + """
                 and (login_id is not null or email is not null
                      or exists (select 1 from user_identities i where i.user_id = u.id)
                      or exists (select 1 from user_roles r where r.user_id = u.id))""").query(Long.class).single())
                .isZero();
    }

    private void runSeed() {
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                        new org.springframework.core.io.ClassPathResource("db/dev-seed/R__dev_seed_users.sql"))
                .execute(dataSource);
    }

    private List<String> roles(UUID userId) {
        return jdbc.sql("select role from user_roles where user_id = ?")
                .param(userId)
                .query(String.class)
                .list();
    }

    @Test
    void 여러_인스턴스가_동시에_첫_관리자를_만들어도_하나만_남는다() throws Exception {
        jdbc.sql("delete from user_roles where role = 'SUPER_ADMIN'").update();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            var attempts = java.util.stream.IntStream.range(0, 4)
                    .mapToObj(i -> pool.submit(() -> {
                        start.await();
                        try {
                            return bootstrapAdmin.createIfAbsent(loginId, "password1");
                        } catch (DuplicateLoginIdException e) {
                            return false;
                        }
                    }))
                    .toList();
            start.countDown();
            int created = 0;
            for (var attempt : attempts) {
                created += attempt.get() ? 1 : 0;
            }
            assertThat(created).isEqualTo(1);
        }
        List<UUID> admins = jdbc.sql("select user_id from user_roles where role = 'SUPER_ADMIN'")
                .query(UUID.class)
                .list();
        try {
            assertThat(admins).hasSize(1);
            assertThat(roles(admins.getFirst())).containsExactlyInAnyOrder("USER", "ADMIN", "SUPER_ADMIN");
            assertThat(jdbc.sql("select count(*) from outbox where aggregateid = ?")
                            .param(admins.getFirst().toString())
                            .query(Long.class)
                            .single())
                    .isEqualTo(1);
        } finally {
            jdbc.sql("delete from user_roles where role = 'SUPER_ADMIN'").update();
            runSeed();
        }
    }

    @Test
    void 가입하면_같은_트랜잭션에서_UserRegistered_가_outbox_에_남고_중복_가입은_남기지_않는다() {
        UUID userId = signUp.signUp(new SignUpCommand(loginId, "password1", null, null));
        assertThat(userId.version()).isEqualTo(7);
        assertThatThrownBy(() -> signUp.signUp(new SignUpCommand(loginId, "password2", null, null)))
                .isInstanceOf(DuplicateLoginIdException.class);

        var rows = jdbc.sql("""
                        select aggregatetype, type, payload::text as payload from outbox
                        where aggregateid = ?""")
                .param(userId.toString())
                .query((rs, n) ->
                        rs.getString("aggregatetype") + "|" + rs.getString("type") + "|" + rs.getString("payload"))
                .list();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst())
                .startsWith("auth.events|UserRegistered|")
                .contains("\"userId\": \"" + userId + "\"")
                .contains("\"registeredAt\": \"20");
    }

    @Autowired
    BackChannelLogoutRetryPort logoutRetries;

    /** 다시 보낼 Back-Channel Logout 목록 (ADR 0035): 때가 된 행만 하나씩, lease 동안 다시 안 집고, 다시 집힌 행은 앞 작업자가 못 건드린다 */
    @Test
    void 다시_보낼_로그아웃은_때가_된_것만_집고_lease_동안_다시_집지_않는다() {
        jdbc.sql("delete from backchannel_logout_retry").update();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID user = UUID.fromString("01900000-0000-7000-8001-000000000007");
        logoutRetries.save("gateway-web", user, "sid-due", now.minusSeconds(1), now.plusSeconds(900), now);
        logoutRetries.save("gateway-admin", user, "sid-later", now.plusSeconds(60), now.plusSeconds(900), now);

        PendingLogout claimed =
                logoutRetries.claimNext(now, now.plusSeconds(30)).orElseThrow();

        assertThat(claimed.clientId()).isEqualTo("gateway-web");
        assertThat(claimed.userId()).isEqualTo(user);
        assertThat(claimed.sid()).isEqualTo("sid-due");
        assertThat(claimed.attempts()).isEqualTo(1);
        assertThat(claimed.deadline()).isEqualTo(now.plusSeconds(900));
        assertThat(logoutRetries.claimNext(now.plusSeconds(29), now.plusSeconds(60)))
                .isEmpty();

        // lease 가 지나 다른 인스턴스가 다시 집었다: 앞 작업자의 미루기·지우기는 아무것도 바꾸지 않는다
        PendingLogout again = logoutRetries
                .claimNext(now.plusSeconds(30), now.plusSeconds(60))
                .orElseThrow();
        assertThat(again.attempts()).isEqualTo(2);
        logoutRetries.reschedule(claimed.id(), claimed.attempts(), now);
        logoutRetries.delete(claimed.id(), claimed.attempts());
        assertThat(logoutRetries.claimNext(now.plusSeconds(59), now.plusSeconds(90)))
                .isEmpty();

        logoutRetries.reschedule(again.id(), again.attempts(), now.plusSeconds(34));
        assertThat(logoutRetries.claimNext(now.plusSeconds(34), now.plusSeconds(64)))
                .map(PendingLogout::attempts)
                .contains(3);

        logoutRetries.delete(again.id(), 3);
        assertThat(logoutRetries.claimNext(now.plusSeconds(3600), now.plusSeconds(3630)))
                .map(PendingLogout::sid)
                .contains("sid-later");
    }
}
