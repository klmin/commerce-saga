package com.klmin.commerce.orderservice.review.adapter.in.web;

import static com.klmin.commerce.orderservice.TestProductIds.pid;
import static com.klmin.commerce.orderservice.TestUserIds.uid;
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

import com.klmin.commerce.orderservice.common.config.SecurityConfig;
import com.klmin.commerce.orderservice.review.application.NotPurchasedException;
import com.klmin.commerce.orderservice.review.application.OwnReviewException;
import com.klmin.commerce.orderservice.review.application.ReplyNotAllowedException;
import com.klmin.commerce.orderservice.review.application.ReviewHiddenException;
import com.klmin.commerce.orderservice.review.application.ReviewNotFoundException;
import com.klmin.commerce.orderservice.review.application.port.in.HelpfulUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.ModerateReviewsUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.MyReviewUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.RatingResult;
import com.klmin.commerce.orderservice.review.application.port.in.ReadReviewsUseCase;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewPageQuery;
import com.klmin.commerce.orderservice.review.application.port.in.ReviewResult;
import com.klmin.commerce.orderservice.review.domain.ReviewContent;
import com.klmin.commerce.orderservice.review.domain.ReviewCursor;
import com.klmin.commerce.orderservice.review.domain.ReviewReply;
import com.klmin.commerce.orderservice.review.domain.ReviewSort;
import java.time.Instant;
import java.util.List;
import java.util.Set;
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
@WebMvcTest({ReviewController.class, AdminReviewController.class})
class ReviewControllerTest {

    private static final UUID REVIEW = UUID.randomUUID();
    private static final Instant AT = Instant.parse("2026-12-25T00:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ReadReviewsUseCase reviews;

    @MockitoBean
    MyReviewUseCase mine;

    @MockitoBean
    ModerateReviewsUseCase moderation;

    @MockitoBean
    HelpfulUseCase helpfuls;

    private static ReviewResult review(boolean hidden) {
        return new ReviewResult(
                REVIEW,
                pid(1),
                uid(1),
                4,
                "좋아요",
                AT,
                AT.plusSeconds(1),
                hidden,
                7,
                new ReviewResult.Reply("고맙습니다", AT));
    }

    @Test
    void 평점과_리뷰는_로그인_없이_읽는다() throws Exception {
        RatingResult rating = new RatingResult(pid(1), List.of(1L, 0L, 0L, 1L, 1L), 1);
        given(reviews.ratings(Set.of(pid(1), pid(2)))).willReturn(List.of(rating));
        given(reviews.rating(pid(1))).willReturn(rating);
        given(reviews.reviews(pid(1), ReviewSort.LATEST, new ReviewPageQuery(0, 10)))
                .willReturn(new ReviewResult.Page(List.of(review(false)), true));

        mvc.perform(get("/reviews/ratings").param("productIds", pid(1) + "," + pid(2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].ratings").value(3))
                .andExpect(jsonPath("$[0].reviews").value(1));
        mvc.perform(get("/reviews").param("productId", pid(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating.average").value(10.0 / 3))
                .andExpect(jsonPath("$.items[0].userId").value(uid(1).toString()))
                .andExpect(jsonPath("$.items[0].edited").value(true))
                .andExpect(jsonPath("$.items[0].helpful").value(7))
                .andExpect(jsonPath("$.items[0].reply.body").value("고맙습니다"))
                .andExpect(jsonPath("$.items[0].reply.length()").value(2))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.nextCursor").value(AT + "_" + REVIEW));
    }

    @Test
    void 최신순은_cursor_로_이어_읽고_잘못된_cursor_는_400() throws Exception {
        String cursor = AT + "_" + REVIEW;
        given(reviews.rating(pid(1))).willReturn(RatingResult.none(pid(1)));
        given(reviews.reviews(pid(1), ReviewSort.LATEST, new ReviewPageQuery(0, 10, new ReviewCursor(AT, REVIEW))))
                .willReturn(new ReviewResult.Page(List.of(review(false)), false));

        mvc.perform(get("/reviews").param("productId", pid(1).toString()).param("cursor", cursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.nextCursor").isEmpty());
        for (String broken :
                List.of("x", "x_" + REVIEW, AT + "_x", AT + "_" + REVIEW + "_1", Instant.MAX + "_" + REVIEW)) {
            mvc.perform(get("/reviews").param("productId", pid(1).toString()).param("cursor", broken))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get("/reviews")
                        .param("productId", pid(1).toString())
                        .param("cursor", cursor)
                        .param("page", "1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 내_리뷰는_로그인해야_쓰고_토큰의_회원으로_바꾼다() throws Exception {
        String path = "/reviews/me/" + pid(1);
        String body = """
                {"rating": 4, "body": " 좋아요 ", "userId": "%s"}""".formatted(uid(2));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(path)).andExpect(status().isUnauthorized());
        verifyNoInteractions(mine);

        given(mine.mine(uid(1), pid(1))).willReturn(new ReviewResult.Mine(true, null));
        given(mine.write(uid(1), pid(1), new ReviewContent(4, "좋아요"))).willReturn(review(false));
        mvc.perform(get(path).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canWrite").value(true));
        mvc.perform(put(path)
                        .with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value(4));
        mvc.perform(delete(path).with(user())).andExpect(status().isNoContent());
        verify(mine).delete(uid(1), pid(1));
    }

    @Test
    void 별점이_없거나_벗어나면_400_안_샀으면_422_숨긴_리뷰면_409() throws Exception {
        String path = "/reviews/me/" + pid(1);
        for (String body : List.of("{}", "{\"rating\": 0}", "{\"rating\": 6}")) {
            mvc.perform(put(path)
                            .with(user())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }
        willThrow(new NotPurchasedException()).given(mine).write(uid(1), pid(1), new ReviewContent(5, ""));
        willThrow(new ReviewHiddenException()).given(mine).write(uid(1), pid(1), new ReviewContent(1, ""));
        mvc.perform(put(path)
                        .with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\": 5}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("이 상품을 산 회원만 평가할 수 있습니다."));
        mvc.perform(put(path)
                        .with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\": 1}"))
                .andExpect(status().isConflict());
    }

    @Test
    void 도움순으로_읽고_모르는_정렬은_400() throws Exception {
        given(reviews.rating(pid(1))).willReturn(RatingResult.none(pid(1)));
        given(reviews.reviews(pid(1), ReviewSort.HELPFUL, new ReviewPageQuery(0, 10)))
                .willReturn(new ReviewResult.Page(List.of(review(false)), false));
        mvc.perform(get("/reviews").param("productId", pid(1).toString()).param("sort", "helpful"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/reviews").param("productId", pid(1).toString()).param("sort", "x"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 도움돼요는_로그인해야_누르고_토큰의_회원으로_남는다() throws Exception {
        String path = "/reviews/" + REVIEW + "/helpful";
        String marked = "/reviews/me/" + pid(1) + "/helpful";
        mvc.perform(put(path)).andExpect(status().isUnauthorized());
        mvc.perform(delete(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(marked)).andExpect(status().isUnauthorized());
        verifyNoInteractions(helpfuls);

        given(helpfuls.marked(uid(1), pid(1))).willReturn(List.of(REVIEW));
        mvc.perform(get(marked).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewIds[0]").value(REVIEW.toString()));
        mvc.perform(put(path).with(user())).andExpect(status().isNoContent());
        mvc.perform(delete(path).with(user())).andExpect(status().isNoContent());
        verify(helpfuls).mark(uid(1), REVIEW);
        verify(helpfuls).unmark(uid(1), REVIEW);

        willThrow(new OwnReviewException()).given(helpfuls).mark(uid(1), REVIEW);
        mvc.perform(put(path).with(user())).andExpect(status().isUnprocessableContent());
        willThrow(new ReviewNotFoundException(REVIEW)).given(helpfuls).mark(uid(1), REVIEW);
        mvc.perform(put(path).with(user())).andExpect(status().isNotFound());
    }

    @Test
    void 숨기기는_관리자만_한다() throws Exception {
        String hidden = "/admin/reviews/" + REVIEW + "/hidden";
        mvc.perform(get("/admin/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/reviews").with(user())).andExpect(status().isForbidden());
        mvc.perform(put(hidden).with(user())).andExpect(status().isForbidden());
        mvc.perform(delete(hidden).with(user())).andExpect(status().isForbidden());
        verifyNoInteractions(moderation);

        given(moderation.all(new ReviewPageQuery(0, 20)))
                .willReturn(new ReviewResult.Page(List.of(review(true)), false));
        mvc.perform(get("/admin/reviews").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].hidden").value(true));
        mvc.perform(put(hidden).with(admin())).andExpect(status().isNoContent());
        mvc.perform(delete(hidden).with(admin())).andExpect(status().isNoContent());
        verify(moderation).setHidden(REVIEW, true, uid(9));
        verify(moderation).setHidden(REVIEW, false, uid(9));
    }

    @Test
    void 답글은_관리자만_쓰고_지운다() throws Exception {
        String path = "/admin/reviews/" + REVIEW + "/reply";
        String body = "{\"body\": \" 고맙습니다 \"}";
        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(path)
                        .with(user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
        mvc.perform(delete(path).with(user())).andExpect(status().isForbidden());
        for (String bad : List.of("{}", "{\"body\": \"  \"}", "{\"body\": \"" + "가".repeat(1001) + "\"}")) {
            mvc.perform(put(path)
                            .with(admin())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bad))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(moderation);

        ReviewReply reply = new ReviewReply("고맙습니다");
        mvc.perform(put(path)
                        .with(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNoContent());
        mvc.perform(delete(path).with(admin())).andExpect(status().isNoContent());
        verify(moderation).reply(REVIEW, reply, uid(9));
        verify(moderation).deleteReply(REVIEW);

        willThrow(new ReplyNotAllowedException()).given(moderation).reply(REVIEW, reply, uid(9));
        mvc.perform(put(path)
                        .with(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableContent());
    }

    private static RequestPostProcessor user() {
        return jwt().jwt(j -> j.subject(uid(1).toString())).authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject(uid(9).toString())).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }
}
