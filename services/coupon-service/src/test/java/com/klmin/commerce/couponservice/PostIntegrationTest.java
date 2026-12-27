package com.klmin.commerce.couponservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import com.klmin.commerce.couponservice.post.application.PostNotFoundException;
import com.klmin.commerce.couponservice.post.application.port.in.AdminPostResult;
import com.klmin.commerce.couponservice.post.application.port.in.ManagePostsUseCase;
import com.klmin.commerce.couponservice.post.application.port.in.PostResult;
import com.klmin.commerce.couponservice.post.application.port.in.ShowPostsUseCase;
import com.klmin.commerce.couponservice.post.domain.BannerTone;
import com.klmin.commerce.couponservice.post.domain.Placement;
import com.klmin.commerce.couponservice.post.domain.PostContent;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Testcontainers;

/** 게시물 (ADR 0059): 켜졌고 기간 안인 것만 순서대로 보이고, 이벤트에는 쿠폰 조건이 함께 온다 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class PostIntegrationTest {

    private static final UUID FIRST_COME = UUID.fromString("01900000-0000-7000-8004-000000000003");
    private static final Instant NOW = Instant.now();

    @Autowired
    ManagePostsUseCase manage;

    @Autowired
    ShowPostsUseCase show;

    private static PostContent event(String title, UUID couponId, int order, Duration start, Duration end) {
        return new PostContent(Placement.EVENT, title, "", couponId, null, null, order, NOW.plus(start), NOW.plus(end));
    }

    @Test
    void 예시_이벤트_셋과_배너가_순서대로_보인다() {
        assertThat(show.showing().stream().filter(p -> p.placement() == Placement.EVENT))
                .extracting(
                        PostResult::title,
                        p -> p.coupon().discountAmount(),
                        p -> p.coupon().signup())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("신규가입 혜택", 3_000L, true),
                        org.assertj.core.groups.Tuple.tuple("전 회원 감사 쿠폰", 2_000L, false),
                        org.assertj.core.groups.Tuple.tuple("선착순 100명 쿠폰", 5_000L, false));
        assertThat(show.showing().stream().filter(p -> p.placement() == Placement.HOME_BANNER))
                .singleElement()
                .satisfies(p -> {
                    assertThat(p.linkPath()).isEqualTo("/events");
                    assertThat(p.coupon()).isNull();
                });
    }

    @Test
    void 기간_안이고_켜진_것만_보인다() {
        AdminPostResult now = manage.create(event("지금", FIRST_COME, 0, Duration.ofHours(-1), Duration.ofHours(1)));
        manage.create(event("아직", null, 0, Duration.ofHours(1), Duration.ofHours(2)));
        manage.create(event("지남", null, 0, Duration.ofHours(-2), Duration.ofHours(-1)));

        assertThat(show.showing())
                .extracting(PostResult::title)
                .startsWith("지금")
                .doesNotContain("아직", "지남");
        assertThat(manage.list()).extracting(AdminPostResult::title).contains("지금", "아직", "지남");

        manage.setEnabled(now.id(), false);
        assertThat(show.showing()).extracting(PostResult::id).doesNotContain(now.id());

        manage.setEnabled(now.id(), true);
        assertThat(show.showing()).extracting(PostResult::id).contains(now.id());
    }

    @Test
    void 고치면_통째로_바뀌고_꺼진_것은_그대로_꺼져_있다() {
        UUID id = manage.create(event("처음", FIRST_COME, 0, Duration.ZERO, Duration.ofHours(1)))
                .id();
        manage.setEnabled(id, false);

        AdminPostResult edited = manage.edit(
                id,
                new PostContent(
                        Placement.HOME_BANNER, "배너로", "설명", null, "/", BannerTone.DARK, 5, NOW, NOW.plusSeconds(60)));

        assertThat(edited.placement()).isEqualTo(Placement.HOME_BANNER);
        assertThat(edited.title()).isEqualTo("배너로");
        assertThat(edited.couponId()).isNull();
        assertThat(edited.tone()).isEqualTo(BannerTone.DARK);
        assertThat(edited.enabled()).isFalse();
    }

    @Test
    void 없는_쿠폰과_없는_게시물은_거절한다() {
        PostContent unknownCoupon = event("이벤트", UUID.randomUUID(), 0, Duration.ZERO, Duration.ofHours(1));
        PostContent valid = event("이벤트", null, 0, Duration.ZERO, Duration.ofHours(1));

        assertThatThrownBy(() -> manage.create(unknownCoupon)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> manage.edit(UUID.randomUUID(), valid)).isInstanceOf(PostNotFoundException.class);
        assertThatThrownBy(() -> manage.setEnabled(UUID.randomUUID(), false)).isInstanceOf(PostNotFoundException.class);
    }
}
