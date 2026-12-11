package com.klmin.commerce.authservice.auth.application.service;

import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutPort;
import com.klmin.commerce.authservice.auth.application.port.out.BackChannelLogoutRetryPort;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class BackChannelLogoutServiceTest {

    static final Instant NOW = Instant.parse("2026-12-11T01:00:00Z");
    static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000007");

    final MutableClock clock = new MutableClock(NOW);
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    /** 보낸 알림: "client userId sid" */
    final List<String> sent = new ArrayList<>();
    /** 지금 받지 않는(멈춘) 클라이언트 */
    final Set<String> down = new HashSet<>();
    final InMemoryRetries retries = new InMemoryRetries();
    BackChannelLogoutService service;

    @BeforeEach
    void setUp() {
        BackChannelLogoutPort sender = new BackChannelLogoutPort() {
            @Override
            public List<String> clients() {
                return List.of("gateway-web", "gateway-admin");
            }

            @Override
            public boolean send(String clientId, UUID userId, String sid) {
                sent.add(clientId + " " + userId + " " + sid);
                return !down.contains(clientId);
            }
        };
        service = new BackChannelLogoutService(sender, retries, clock, meters, Duration.ofMinutes(15),
                Duration.ofSeconds(60), Duration.ofSeconds(30), 50);
    }

    @Test
    void 모두_받으면_다시_보낼_것이_없다() {
        service.loggedOut(USER, "sid-1");

        assertThat(sent).containsExactly("gateway-web " + USER + " sid-1", "gateway-admin " + USER + " sid-1");
        assertThat(retries.rows).isEmpty();
    }

    @Test
    void 실패한_클라이언트만_남겨_2초_뒤에_다시_보내고_받으면_지운다() {
        down.add("gateway-web");
        service.loggedOut(USER, "sid-1");

        assertThat(retries.rows).hasSize(1);
        BackChannelLogoutRetryPort.PendingLogout row = retries.rows.values().iterator().next();
        assertThat(row.clientId()).isEqualTo("gateway-web");
        assertThat(row.deadline()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(retries.nextAt.get(row.id())).isEqualTo(NOW.plusSeconds(2));

        sent.clear();
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.retryDue()).isZero(); // 아직 때가 아니다

        down.clear(); // Gateway 가 돌아왔다
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.retryDue()).isEqualTo(1);

        assertThat(sent).containsExactly("gateway-web " + USER + " sid-1");
        assertThat(retries.rows).isEmpty();
        assertThat(meters.get("auth.backchannel.logout.retry").tag("result", "delivered").counter().count()).isEqualTo(1);
    }

    @Test
    void 계속_실패하면_간격을_두_배씩_늘리되_최대_간격을_넘지_않는다() {
        down.add("gateway-web");
        service.loggedOut(USER, "sid-1");
        long id = retries.rows.keySet().iterator().next();

        List<Duration> gaps = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            clock.set(retries.nextAt.get(id));
            Instant before = clock.instant();
            service.retryDue();
            gaps.add(Duration.between(before, retries.nextAt.get(id)));
        }

        assertThat(gaps).containsExactly(Duration.ofSeconds(4), Duration.ofSeconds(8), Duration.ofSeconds(16),
                Duration.ofSeconds(32), Duration.ofSeconds(60), Duration.ofSeconds(60));
    }

    @Test
    void access_token_수명이_지나면_보내지_않고_그만둔다() {
        down.add("gateway-web");
        service.loggedOut(USER, "sid-1");
        sent.clear();

        clock.set(NOW.plus(Duration.ofMinutes(15)));
        service.retryDue();

        assertThat(sent).isEmpty();
        assertThat(retries.rows).isEmpty();
        assertThat(meters.get("auth.backchannel.logout.retry").tag("result", "expired").counter().count()).isEqualTo(1);
    }

    @Test
    void sid_없는_알림은_늦게_닿으면_새_로그인까지_끝내므로_다시_보내지_않는다() {
        down.add("gateway-web");
        service.loggedOut(USER, null);

        assertThat(retries.rows).isEmpty();
        assertThat(meters.get("auth.backchannel.logout.retry").tag("result", "not_retried").counter().count())
                .isEqualTo(1);
    }

    @Test
    void 집어_든_행은_lease_동안_다시_집히지_않는다() {
        down.add("gateway-web");
        service.loggedOut(USER, "sid-1");
        clock.advance(Duration.ofSeconds(2));

        // 다른 인스턴스가 집어 들고 보내는 중에 죽었다
        assertThat(retries.claimNext(clock.instant(), clock.instant().plusSeconds(30))).isPresent();

        clock.advance(Duration.ofSeconds(29));
        assertThat(service.retryDue()).isZero();
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.retryDue()).isEqualTo(1);
    }

    @Test
    void 목록에_남기기가_실패해도_예외를_던지지_않고_다른_클라이언트에도_보낸다() {
        down.add("gateway-web");
        down.add("gateway-admin");
        retries.failSave = true;

        service.loggedOut(USER, "sid-1");

        assertThat(sent).hasSize(2);
        assertThat(meters.get("auth.backchannel.logout.retry").tag("result", "queue_failed").counters()).hasSize(2);
    }

    @Test
    void lease_가_지나_다른_인스턴스가_다시_집은_행은_늦게_끝난_쪽이_미루거나_지우지_못한다() {
        down.add("gateway-web");
        service.loggedOut(USER, "sid-1");
        clock.advance(Duration.ofSeconds(2));
        BackChannelLogoutRetryPort.PendingLogout slow =
                retries.claimNext(clock.instant(), clock.instant().plusSeconds(30)).orElseThrow();
        clock.advance(Duration.ofSeconds(30));
        BackChannelLogoutRetryPort.PendingLogout other =
                retries.claimNext(clock.instant(), clock.instant().plusSeconds(30)).orElseThrow();

        retries.delete(slow.id(), slow.attempts());
        retries.reschedule(slow.id(), slow.attempts(), clock.instant());

        assertThat(retries.rows).containsKey(other.id());
        assertThat(retries.nextAt.get(other.id())).isEqualTo(clock.instant().plusSeconds(30));
    }

    @Test
    void 한_번에_batch_size_까지만_보낸다() {
        down.add("gateway-web");
        for (int i = 0; i < 60; i++) {
            service.loggedOut(USER, "sid-" + i);
        }
        clock.advance(Duration.ofSeconds(2));

        assertThat(service.retryDue()).isEqualTo(50);
        assertThat(service.retryDue()).isEqualTo(10);
    }

    static final class InMemoryRetries implements BackChannelLogoutRetryPort {
        boolean failSave;
        final AtomicLong ids = new AtomicLong();
        final Map<Long, PendingLogout> rows = new LinkedHashMap<>();
        final Map<Long, Instant> nextAt = new LinkedHashMap<>();

        @Override
        public void save(String clientId, UUID userId, String sid, Instant nextAttemptAt, Instant deadline, Instant now) {
            if (failSave) {
                throw new IllegalStateException("DB 장애");
            }
            long id = ids.incrementAndGet();
            rows.put(id, new PendingLogout(id, clientId, userId, sid, 0, deadline));
            nextAt.put(id, nextAttemptAt);
        }

        @Override
        public Optional<PendingLogout> claimNext(Instant now, Instant leaseUntil) {
            return rows.values().stream()
                    .filter(row -> !nextAt.get(row.id()).isAfter(now))
                    .min(Comparator.comparing(row -> nextAt.get(row.id())))
                    .map(row -> {
                        PendingLogout claimed = new PendingLogout(row.id(), row.clientId(), row.userId(), row.sid(),
                                row.attempts() + 1, row.deadline());
                        rows.put(row.id(), claimed);
                        nextAt.put(row.id(), leaseUntil);
                        return claimed;
                    });
        }

        @Override
        public void reschedule(long id, int attempts, Instant nextAttemptAt) {
            if (owned(id, attempts)) {
                nextAt.put(id, nextAttemptAt);
            }
        }

        @Override
        public void delete(long id, int attempts) {
            if (owned(id, attempts)) {
                rows.remove(id);
                nextAt.remove(id);
            }
        }

        private boolean owned(long id, int attempts) {
            PendingLogout row = rows.get(id);
            return row != null && row.attempts() == attempts;
        }
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
