package com.klmin.commerce.orderservice.order.application.service;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
import com.klmin.commerce.orderservice.order.application.port.in.SalesPageQuery;
import com.klmin.commerce.orderservice.order.application.port.in.SalesPageQuery.Period;
import com.klmin.commerce.orderservice.order.application.port.in.SalesResult;
import com.klmin.commerce.orderservice.order.application.port.out.LoadSalesPort;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class SalesServiceTest {

    // 한국 시간으로는 이미 12월 26일
    private static final Instant NOW = Instant.parse("2026-12-25T15:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);
    private static final Instant SINCE = Instant.parse("2026-11-26T15:00:00Z");
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final LoadSalesPort port = mock(LoadSalesPort.class);
    private final SalesService service = new SalesService(port, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void 최근_30일은_한국_시간의_오늘까지이고_판매가_없는_날은_0_이다() {
        SalesResult today = new SalesResult(1, 1_000, 0);
        given(port.total()).willReturn(new SalesResult(9, 9_000, 100));
        given(port.days(SINCE, SEOUL)).willReturn(List.of(new SalesResult.Day(TODAY, today)));

        SalesResult.Overview overview = service.overview();

        assertThat(overview.total().orders()).isEqualTo(9);
        assertThat(overview.days()).hasSize(30);
        assertThat(overview.days().getFirst()).isEqualTo(new SalesResult.Day(TODAY.minusDays(29), SalesResult.NONE));
        assertThat(overview.days().getLast()).isEqualTo(new SalesResult.Day(TODAY, today));
    }

    @Test
    void 상품의_날짜별_판매도_빈_날을_채운다() {
        given(port.productDays(pid(1), SINCE, SEOUL)).willReturn(List.of());

        assertThat(service.productDays(pid(1))).hasSize(30).allMatch(day -> day.sold() == 0);
    }

    @Test
    void 하나_더_읽어_다음_쪽이_있는지_알고_기간에_따라_시작이_다르다() {
        SalesResult.Product a = new SalesResult.Product(pid(1), 1, 0, 1, 0);
        given(port.products(SINCE, 4, 3)).willReturn(List.of(a, a, a));
        given(port.products(Instant.EPOCH, 0, 3)).willReturn(List.of(a));

        assertThat(service.products(new SalesPageQuery(Period.LAST_30_DAYS, 2, 2)))
                .isEqualTo(new SalesResult.Page<>(List.of(a, a), true));
        assertThat(service.products(new SalesPageQuery(Period.ALL, 0, 2)))
                .isEqualTo(new SalesResult.Page<>(List.of(a), false));
    }

    @Test
    void 쪽_범위를_벗어나면_거절한다() {
        assertThatThrownBy(() -> new SalesPageQuery(Period.ALL, -1, 20)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new SalesPageQuery(Period.ALL, 0, 101)).isInstanceOf(DomainValidationException.class);
    }
}
