package com.klmin.commerce.productservice.wish.adapter.in.web;

import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klmin.commerce.productservice.common.config.SecurityConfig;
import com.klmin.commerce.productservice.wish.application.WishLimitExceededException;
import com.klmin.commerce.productservice.wish.application.port.in.WishUseCase;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@Import(SecurityConfig.class)
@WebMvcTest(WishController.class)
class WishControllerTest {

    private static final UUID USER = UUID.fromString("01900000-0000-7000-8001-000000000001");
    private static final UUID PRODUCT = UUID.fromString("01900000-0000-7000-8000-000000000001");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    WishUseCase wishes;

    @Test
    void 로그인해야_쓴다() throws Exception {
        mvc.perform(get("/wishes")).andExpect(status().isUnauthorized());
        mvc.perform(put("/wishes/{id}", PRODUCT)).andExpect(status().isUnauthorized());
        mvc.perform(delete("/wishes/{id}", PRODUCT)).andExpect(status().isUnauthorized());
        verifyNoInteractions(wishes);
    }

    @Test
    void 토큰의_회원으로_읽고_바꾼다() throws Exception {
        given(wishes.wishes(USER)).willReturn(List.of(PRODUCT));

        mvc.perform(get("/wishes").with(me()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productIds[0]").value(PRODUCT.toString()));
        mvc.perform(put("/wishes/{id}", PRODUCT).with(me())).andExpect(status().isNoContent());
        mvc.perform(delete("/wishes/{id}", PRODUCT).with(me())).andExpect(status().isNoContent());

        verify(wishes).add(USER, PRODUCT);
        verify(wishes).remove(USER, PRODUCT);
    }

    @Test
    void 최대_수를_넘으면_409_로_이유를_알린다() throws Exception {
        willThrow(new WishLimitExceededException(200)).given(wishes).add(USER, PRODUCT);

        mvc.perform(put("/wishes/{id}", PRODUCT).with(me()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("200개까지")));
    }

    private static RequestPostProcessor me() {
        return jwt().jwt(j -> j.subject(USER.toString()));
    }
}
