package com.klmin.commerce.couponservice.post.adapter.in.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klmin.commerce.couponservice.common.config.SecurityConfig;
import com.klmin.commerce.couponservice.post.application.port.in.ManagePostsUseCase;
import com.klmin.commerce.couponservice.post.application.port.in.PostResult;
import com.klmin.commerce.couponservice.post.application.port.in.ShowPostsUseCase;
import com.klmin.commerce.couponservice.post.domain.BannerTone;
import com.klmin.commerce.couponservice.post.domain.Placement;
import com.klmin.commerce.couponservice.post.domain.PostContent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@Import(SecurityConfig.class)
@WebMvcTest({PostController.class, AdminPostController.class})
class PostControllerTest {

    private static final String ID = "01900000-0000-7000-8005-000000000001";
    private static final String BANNER = """
            {"placement":"HOME_BANNER","title":"배너","description":"","linkPath":"%s","tone":"GREEN","sortOrder":1,
             "startsAt":"2026-12-27T00:00:00Z","endsAt":"2026-12-28T00:00:00Z"}
            """;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ShowPostsUseCase show;

    @MockitoBean
    ManagePostsUseCase manage;

    private static RequestPostProcessor as(String role) {
        return jwt().jwt(j -> j.subject("01900000-0000-7000-8001-000000000001"))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test
    void 보일_게시물은_로그인하지_않아도_읽는다() throws Exception {
        given(show.showing())
                .willReturn(List.of(new PostResult(
                        UUID.fromString(ID),
                        Placement.EVENT,
                        "이벤트",
                        "",
                        null,
                        null,
                        Instant.parse("2026-12-27T00:00:00Z"),
                        Instant.parse("2026-12-28T00:00:00Z"),
                        new PostResult.Coupon(UUID.randomUUID(), 5_000, 50_000, 42, false))));

        mvc.perform(get("/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].placement").value("EVENT"))
                .andExpect(jsonPath("$[0].coupon.remainingQuantity").value(42));
    }

    @Test
    void 관리는_관리자만_한다() throws Exception {
        String body = BANNER.formatted("/events");
        mvc.perform(post("/admin/posts").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/admin/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(as("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(put("/admin/posts/{id}/enabled", ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}")
                        .with(as("USER")))
                .andExpect(status().isForbidden());
        then(manage).should(never()).create(any());
        then(manage).should(never()).setEnabled(any(), anyBoolean());

        mvc.perform(post("/admin/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(as("ADMIN")))
                .andExpect(status().isCreated());
        then(manage)
                .should()
                .create(new PostContent(
                        Placement.HOME_BANNER,
                        "배너",
                        "",
                        null,
                        "/events",
                        BannerTone.GREEN,
                        1,
                        Instant.parse("2026-12-27T00:00:00Z"),
                        Instant.parse("2026-12-28T00:00:00Z")));

        mvc.perform(put("/admin/posts/{id}/enabled", ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}")
                        .with(as("ADMIN")))
                .andExpect(status().isNoContent());
        then(manage).should().setEnabled(UUID.fromString(ID), false);
    }

    @Test
    void 규칙에_맞지_않는_배너_주소는_400() throws Exception {
        mvc.perform(put("/admin/posts/{id}", ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BANNER.formatted("//example.com"))
                        .with(as("ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("주소는 /로 시작하는 이 사이트의 경로나 https://로 시작하는 주소여야 합니다."));
    }
}
