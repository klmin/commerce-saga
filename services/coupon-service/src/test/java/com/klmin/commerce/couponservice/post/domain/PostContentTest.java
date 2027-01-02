package com.klmin.commerce.couponservice.post.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PostContentTest {

    private static final Instant START = Instant.parse("2026-12-27T00:00:00Z");
    private static final Instant END = START.plusSeconds(60);

    private static PostContent event(String title, String description, int order, Instant start, Instant end) {
        return new PostContent(Placement.EVENT, title, description, null, null, null, order, start, end);
    }

    private static PostContent banner(String linkPath) {
        return new PostContent(Placement.HOME_BANNER, "배너", "", null, linkPath, BannerTone.BLUE, 0, START, END);
    }

    @Test
    void 앞뒤_공백을_빼고_설명은_없어도_된다() {
        PostContent content = event("  이벤트 ", null, 0, START, END);

        assertThat(content.title()).isEqualTo("이벤트");
        assertThat(content.description()).isEmpty();
    }

    @Test
    void 제목_설명_순서_기간의_범위를_지킨다() {
        invalid(() -> event(" ", "", 0, START, END));
        invalid(() -> event("가".repeat(61), "", 0, START, END));
        invalid(() -> event("이벤트", "가".repeat(301), 0, START, END));
        invalid(() -> event("이벤트", "", -1, START, END));
        invalid(() -> event("이벤트", "", 1_000, START, END));
        invalid(() -> event("이벤트", "", 0, START, START));
        invalid(() -> event("이벤트", "", 0, START, null));
    }

    @Test
    void 자리에_맞는_것만_둔다() {
        invalid(() -> new PostContent(null, "제목", "", null, null, null, 0, START, END));
        invalid(() -> new PostContent(Placement.EVENT, "제목", "", null, "/events", null, 0, START, END));
        invalid(() -> new PostContent(Placement.EVENT, "제목", "", null, null, BannerTone.BLUE, 0, START, END));
        invalid(() -> new PostContent(Placement.HOME_BANNER, "제목", "", null, "/", null, 0, START, END));
        invalid(() -> new PostContent(
                Placement.HOME_BANNER, "제목", "", UUID.randomUUID(), "/", BannerTone.BLUE, 0, START, END));
    }

    @Test
    void 공지는_본문이_길어도_되고_주소와_배경색이_없다() {
        PostContent notice =
                new PostContent(Placement.NOTICE, "공지", "가".repeat(1_000), null, null, null, 0, START, END);
        assertThat(notice.description()).hasSize(1_000);

        invalid(() -> new PostContent(Placement.NOTICE, "공지", "가".repeat(1_001), null, null, null, 0, START, END));
        invalid(() -> new PostContent(Placement.NOTICE, "공지", "", null, "/", null, 0, START, END));
        invalid(() -> new PostContent(Placement.NOTICE, "공지", "", UUID.randomUUID(), null, null, 0, START, END));
    }

    @Test
    void 팝업은_주소가_없어도_되고_있으면_배너와_같은_규칙이다() {
        assertThat(popup(null).linkPath()).isNull();
        assertThat(popup("/events").linkPath()).isEqualTo("/events");
        assertThat(popup("https://example.com").linkPath()).isEqualTo("https://example.com");

        invalid(() -> popup("//example.com"));
        invalid(() -> new PostContent(Placement.POPUP, "팝업", "", null, null, BannerTone.BLUE, 0, START, END));
        invalid(() -> new PostContent(Placement.POPUP, "팝업", "가".repeat(301), null, null, null, 0, START, END));
    }

    private static PostContent popup(String linkPath) {
        return new PostContent(Placement.POPUP, "팝업", "", null, linkPath, null, 0, START, END);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/",
                "/events",
                "/?category=digital",
                "/products/1",
                "https://example.com",
                "https://chart.klmin.dev/a?b=c#d"
            })
    void 배너는_이_사이트의_경로나_https_주소로_보낸다(String path) {
        assertThat(banner(path).linkPath()).isEqualTo(path);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
            strings = {
                "",
                "events",
                "//example.com",
                "/\\example.com",
                "/a b",
                "http://example.com",
                "javascript:alert(1)",
                "https://",
                "https://localhost",
                "https://example.com@evil.com",
                "https://example.com:8443",
                "https://example.com\\@evil.com"
            })
    void 이상한_주소는_거절한다(String path) {
        invalid(() -> banner(path));
    }

    @Test
    void 주소는_200자까지다() {
        String site = "https://example.com/";
        assertThat(banner(site + "a".repeat(200 - site.length())).linkPath()).hasSize(200);

        invalid(() -> banner(site + "a".repeat(201 - site.length())));
        invalid(() -> banner("/" + "a".repeat(200)));
    }

    private static void invalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable content) {
        assertThatThrownBy(content).isInstanceOf(DomainValidationException.class);
    }
}
