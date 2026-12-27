package com.klmin.commerce.couponservice.coupon.adapter.in.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klmin.commerce.couponservice.common.config.SecurityConfig;
import com.klmin.commerce.couponservice.coupon.application.CouponNotClaimableException;
import com.klmin.commerce.couponservice.coupon.application.CouponNotFoundException;
import com.klmin.commerce.couponservice.coupon.application.port.in.AdminCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.CheckCouponUsabilityUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimCouponResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.ClaimCouponUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.CouponQueryUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.CouponUsabilityResult;
import com.klmin.commerce.couponservice.coupon.application.port.in.CreateCouponCommand;
import com.klmin.commerce.couponservice.coupon.application.port.in.ManageCouponsUseCase;
import com.klmin.commerce.couponservice.coupon.application.port.in.MyCouponResult;
import com.klmin.commerce.couponservice.coupon.domain.IssueMethod;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@Import(SecurityConfig.class)
@WebMvcTest({CouponController.class, AdminCouponController.class})
class CouponControllerTest {

    static final UUID USER_1 = UUID.fromString("01900000-0000-7000-8001-000000000001");
    static final Instant AT = Instant.parse("2026-12-03T00:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ClaimCouponUseCase claimUseCase;

    @MockitoBean
    CouponQueryUseCase queryUseCase;

    @MockitoBean
    ManageCouponsUseCase manageUseCase;

    @MockitoBean
    CheckCouponUsabilityUseCase usabilityUseCase;

    private static MyCouponResult mine(UUID couponId) {
        return new MyCouponResult(
                UUID.randomUUID(), couponId, "3천원", 3_000, 10_000, AT.plusSeconds(86_400), "ISSUED", null, AT, null);
    }

    @Test
    void claim_firstTime201_again200_usesTokenUser() throws Exception {
        UUID coupon = UUID.randomUUID();
        given(claimUseCase.claim(USER_1, coupon))
                .willReturn(new ClaimCouponResult(true, mine(coupon)), new ClaimCouponResult(false, mine(coupon)));

        mvc.perform(post("/coupons/{id}/claim", coupon).with(jwt().jwt(j -> j.subject(USER_1.toString()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.couponId").value(coupon.toString()))
                .andExpect(jsonPath("$.status").value("ISSUED"));
        mvc.perform(post("/coupons/{id}/claim", coupon).with(jwt().jwt(j -> j.subject(USER_1.toString()))))
                .andExpect(status().isOk());
    }

    @Test
    void claim_soldOut409_notFound404_noToken401() throws Exception {
        UUID soldOut = UUID.randomUUID(), missing = UUID.randomUUID();
        given(claimUseCase.claim(USER_1, soldOut))
                .willThrow(new CouponNotClaimableException(CouponNotClaimableException.Reason.SOLD_OUT));
        given(claimUseCase.claim(USER_1, missing)).willThrow(new CouponNotFoundException(missing));

        mvc.perform(post("/coupons/{id}/claim", soldOut).with(jwt().jwt(j -> j.subject(USER_1.toString()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("soldOut"));
        mvc.perform(post("/coupons/{id}/claim", missing).with(jwt().jwt(j -> j.subject(USER_1.toString()))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/coupons/{id}/claim", soldOut)).andExpect(status().isUnauthorized());
    }

    @Test
    void mine_usesTokenUser() throws Exception {
        given(queryUseCase.mine(USER_1)).willReturn(List.of(mine(UUID.randomUUID())));

        mvc.perform(get("/coupons/mine").with(jwt().jwt(j -> j.subject(USER_1.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].discountAmount").value(3000));
    }

    @Test
    void usability_usesTokenUser_missingParam400_noToken401() throws Exception {
        UUID userCoupon = UUID.randomUUID();
        given(usabilityUseCase.check(USER_1, userCoupon, 2_500, 12_000))
                .willReturn(CouponUsabilityResult.rejected("DISCOUNT_MISMATCH"));

        mvc.perform(get("/coupons/mine/{id}/usability", userCoupon)
                        .param("discountAmount", "2500")
                        .param("orderAmount", "12000")
                        .with(jwt().jwt(j -> j.subject(USER_1.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usable").value(false))
                .andExpect(jsonPath("$.reason").value("DISCOUNT_MISMATCH"));
        mvc.perform(get("/coupons/mine/{id}/usability", userCoupon)
                        .param("discountAmount", "2500")
                        .with(jwt().jwt(j -> j.subject(USER_1.toString()))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/coupons/mine/{id}/usability", userCoupon)
                        .param("discountAmount", "2500")
                        .param("orderAmount", "12000"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void admin_create_needsAdminRole() throws Exception {
        String body = """
                {"name":"3천원","discountAmount":3000,"minOrderAmount":10000,"totalQuantity":100,
                 "issueEndsAt":"2026-12-10T00:00:00Z","expiresAt":"2027-01-01T00:00:00Z"}
                """;
        given(manageUseCase.create(any()))
                .willReturn(new AdminCouponResult(
                        UUID.randomUUID(),
                        "3천원",
                        3_000,
                        10_000,
                        100,
                        0,
                        0,
                        AT,
                        Instant.parse("2026-12-10T00:00:00Z"),
                        Instant.parse("2027-01-01T00:00:00Z"),
                        AT,
                        IssueMethod.CLAIM));

        mvc.perform(post("/admin/coupons")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(jwt().jwt(j -> j.subject(USER_1.toString()).claim("roles", "USER"))
                                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                        "ROLE_USER"))))
                .andExpect(status().isForbidden());
        then(manageUseCase).should(never()).create(any());

        mvc.perform(post("/admin/coupons")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(jwt().jwt(j -> j.subject(USER_1.toString()))
                                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                        "ROLE_ADMIN"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalQuantity").value(100));
        then(manageUseCase)
                .should()
                .create(new CreateCouponCommand(
                        "3천원",
                        3_000,
                        10_000,
                        100,
                        null,
                        Instant.parse("2026-12-10T00:00:00Z"),
                        Instant.parse("2027-01-01T00:00:00Z")));
    }

    @Test
    void admin_create_missingFields400() throws Exception {
        mvc.perform(post("/admin/coupons")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\"}")
                        .with(jwt().jwt(j -> j.subject(USER_1.toString()))
                                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                        "ROLE_ADMIN"))))
                .andExpect(status().isBadRequest());
    }
}
