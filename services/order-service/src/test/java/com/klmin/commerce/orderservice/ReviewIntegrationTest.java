package com.klmin.commerce.orderservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;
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
import com.klmin.commerce.orderservice.review.domain.ReviewReply;
import com.klmin.commerce.orderservice.review.domain.ReviewSort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Testcontainers;

/** 산 회원만 쓰는 평점·리뷰 (ADR 0051) */
@SpringBootTest(properties = "management.logging.export.enabled=false")
@Import({TestcontainersConfiguration.class, StubProductCatalogConfiguration.class})
@Testcontainers(disabledWithoutDocker = true)
class ReviewIntegrationTest {

    private static final ReviewPageQuery FIRST = new ReviewPageQuery(0, 10);

    @Autowired
    ReadReviewsUseCase reviews;

    @Autowired
    MyReviewUseCase mine;

    @Autowired
    ModerateReviewsUseCase moderation;

    @Autowired
    HelpfulUseCase helpfuls;

    @Autowired
    JdbcClient jdbc;

    private final UUID product = UUID.randomUUID();
    private final UUID me = UUID.randomUUID();
    private final UUID admin = UUID.randomUUID();

    @Test
    void 완료된_주문으로_산_회원만_새로_쓴다() {
        assertThat(mine.mine(me, product)).isEqualTo(new ReviewResult.Mine(false, null));
        order(me, "PENDING", false);
        order(me, "CANCELLED", false);
        order(me, "COMPLETED", true);
        order(UUID.randomUUID(), "COMPLETED", false);
        assertThat(mine.mine(me, product).canWrite()).isFalse();
        assertThatThrownBy(() -> mine.write(me, product, new ReviewContent(5, "")))
                .isInstanceOf(NotPurchasedException.class);

        order(me, "COMPLETED", false);
        assertThat(mine.mine(me, product).canWrite()).isTrue();
        assertThat(mine.write(me, product, new ReviewContent(5, "좋아요")).rating())
                .isEqualTo(5);
    }

    @Test
    void 한_사람이_하나만_남기고_고치면_평점도_바뀌며_지우면_빠진다() {
        order(me, "COMPLETED", false);
        ReviewResult first = mine.write(me, product, new ReviewContent(1, "별로"));
        // 나중에 반품해도 쓴 리뷰는 고칠 수 있다
        jdbc.sql("update orders set status = 'CANCELLED' where user_id = ?")
                .param(me)
                .update();
        ReviewResult edited = mine.write(me, product, new ReviewContent(4, "다시 보니 좋음"));

        assertThat(first.id().version()).isEqualTo(7);
        assertThat(edited.id()).isEqualTo(first.id());
        assertThat(edited.createdAt()).isEqualTo(first.createdAt());
        assertThat(reviews.rating(product)).isEqualTo(new RatingResult(product, List.of(0L, 0L, 0L, 1L, 0L), 1));

        mine.delete(me, product);
        mine.delete(me, product);
        assertThat(reviews.rating(product)).isEqualTo(RatingResult.none(product));
        assertThat(mine.mine(me, product)).isEqualTo(new ReviewResult.Mine(false, null));
    }

    @Test
    void 별점만_남긴_평가는_평점에만_들어가고_목록은_최신순이다() {
        UUID a = write(5, "첫 글");
        write(2, "");
        UUID c = write(4, "나중 글");

        RatingResult rating = reviews.rating(product);
        assertThat(rating.ratings()).isEqualTo(3);
        assertThat(rating.reviews()).isEqualTo(2);
        assertThat(rating.average()).isEqualTo(11.0 / 3);
        assertThat(reviews.reviews(product, ReviewSort.LATEST, FIRST).items())
                .extracting(ReviewResult::userId)
                .containsExactly(c, a);
        ReviewResult.Page page = reviews.reviews(product, ReviewSort.LATEST, new ReviewPageQuery(0, 1));
        assertThat(page.items()).hasSize(1);
        assertThat(page.hasNext()).isTrue();
        assertThat(reviews.ratings(Set.of(product, UUID.randomUUID()))).containsExactly(rating);
    }

    @Test
    void 이어_읽는_사이_앞의_리뷰와_마지막으로_본_리뷰가_지워져도_건너뛰지_않고_같은_시각도_한_번씩_나온다() {
        List<UUID> authors =
                IntStream.range(0, 7).mapToObj(i -> write(5, "글 " + i)).toList();
        // 가운데 셋은 쓴 시각이 같다
        jdbc.sql("""
                        update reviews set created_at = (select created_at from reviews where product_id = :p and user_id = :u)
                        where product_id = :p and user_id = any(:same)
                        """)
                .param("p", product)
                .param("u", authors.get(3))
                .param("same", new UUID[] {authors.get(2), authors.get(4)})
                .update();
        List<UUID> all = reviews.reviews(product, ReviewSort.LATEST, FIRST).items().stream()
                .map(ReviewResult::userId)
                .toList();
        assertThat(all).hasSize(7);

        ReviewResult.Page page = reviews.reviews(product, ReviewSort.LATEST, new ReviewPageQuery(0, 2));
        mine.delete(all.get(0), product);
        mine.delete(all.get(1), product);
        // page 로 읽으면 당겨진 만큼 건너뛴다
        assertThat(reviews.reviews(product, ReviewSort.LATEST, new ReviewPageQuery(1, 2))
                        .items())
                .extracting(ReviewResult::userId)
                .doesNotContain(all.get(2));

        List<UUID> rest = new ArrayList<>();
        while (page.hasNext()) {
            page = reviews.reviews(product, ReviewSort.LATEST, new ReviewPageQuery(0, 2, page.nextCursor()));
            page.items().forEach(r -> rest.add(r.userId()));
        }
        assertThat(rest).containsExactlyElementsOf(all.subList(2, 7));

        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void 깨진_cursor_와_도움순의_cursor_는_거절한다() {
        String at = Instant.EPOCH.toString();
        ReviewPageQuery valid = new ReviewPageQuery(0, 2, at + "_" + me);
        assertThat(reviews.reviews(product, ReviewSort.LATEST, valid).items()).isEmpty();
        assertThatThrownBy(() -> reviews.reviews(product, ReviewSort.HELPFUL, valid))
                .isInstanceOf(DomainValidationException.class);
        for (String broken : List.of("x", "x_" + me, at + "_x", at + "_" + me + "_1", Instant.MAX + "_" + me)) {
            assertThatThrownBy(() -> reviews.reviews(product, ReviewSort.LATEST, new ReviewPageQuery(0, 2, broken)))
                    .isInstanceOf(DomainValidationException.class);
        }
    }

    @Test
    void 숨긴_리뷰는_목록과_평점에서_빠지고_쓴_사람이_고치거나_지워서_되살릴_수_없다() {
        order(me, "COMPLETED", false);
        UUID id = mine.write(me, product, new ReviewContent(1, "나쁜 말")).id();
        moderation.setHidden(id, true, admin);
        moderation.setHidden(id, true, UUID.randomUUID());

        assertThat(jdbc.sql("select hidden_by from reviews where id = ?")
                        .param(id)
                        .query(UUID.class)
                        .single())
                .isEqualTo(admin);
        assertThat(reviews.rating(product).ratings()).isZero();
        assertThat(reviews.reviews(product, ReviewSort.LATEST, FIRST).items()).isEmpty();
        assertThat(mine.mine(me, product).canWrite()).isFalse();
        assertThat(mine.mine(me, product).review().hidden()).isTrue();
        assertThatThrownBy(() -> mine.write(me, product, new ReviewContent(5, "")))
                .isInstanceOf(ReviewHiddenException.class);
        assertThatThrownBy(() -> mine.delete(me, product)).isInstanceOf(ReviewHiddenException.class);
        assertThat(moderation.all(FIRST).items())
                .filteredOn(r -> r.id().equals(id))
                .singleElement()
                .matches(ReviewResult::hidden);

        moderation.setHidden(id, false, admin);
        assertThat(reviews.rating(product).ratings()).isEqualTo(1);
        assertThatThrownBy(() -> moderation.setHidden(UUID.randomUUID(), true, admin))
                .isInstanceOf(ReviewNotFoundException.class);
    }

    @Test
    void 동시에_보내도_하나만_남는다() {
        order(me, "COMPLETED", false);
        CompletableFuture.allOf(IntStream.range(0, 8)
                        .mapToObj(i -> CompletableFuture.runAsync(
                                () -> mine.write(me, product, new ReviewContent(1 + i % 5, "글 " + i))))
                        .toArray(CompletableFuture[]::new))
                .join();
        assertThat(reviews.rating(product).ratings()).isEqualTo(1);
    }

    @Test
    void 도움돼요는_회원마다_한_번만_세고_다시_누르면_빠지며_도움순으로_볼_수_있다() {
        write(5, "먼저 쓴 글");
        write(4, "나중에 쓴 글");
        List<ReviewResult> latest =
                reviews.reviews(product, ReviewSort.LATEST, FIRST).items();
        UUID older = latest.get(1).id();
        UUID newer = latest.get(0).id();

        CompletableFuture.allOf(IntStream.range(0, 8)
                        .mapToObj(i -> CompletableFuture.runAsync(() -> helpfuls.mark(me, older)))
                        .toArray(CompletableFuture[]::new))
                .join();
        helpfuls.mark(admin, older);
        assertThat(reviews.reviews(product, ReviewSort.HELPFUL, FIRST).items())
                .extracting(ReviewResult::id, ReviewResult::helpful)
                .containsExactly(tuple(older, 2L), tuple(newer, 0L));
        assertThat(helpfuls.marked(me, product)).containsExactly(older);
        assertThat(helpfuls.marked(me, UUID.randomUUID())).isEmpty();

        helpfuls.unmark(me, older);
        helpfuls.unmark(me, older);
        assertThat(helpfuls.marked(me, product)).isEmpty();
        assertThat(reviews.reviews(product, ReviewSort.LATEST, FIRST).items())
                .extracting(ReviewResult::helpful)
                .containsExactly(0L, 1L);
    }

    @Test
    void 내_리뷰와_화면에_없는_리뷰에는_도움돼요를_누를_수_없고_리뷰를_지우면_함께_지워진다() {
        UUID author = write(5, "글");
        UUID id = mine.mine(author, product).review().id();
        assertThatThrownBy(() -> helpfuls.mark(author, id)).isInstanceOf(OwnReviewException.class);
        assertThatThrownBy(() -> helpfuls.mark(me, UUID.randomUUID())).isInstanceOf(ReviewNotFoundException.class);
        UUID starsOnly = mine.mine(write(3, ""), product).review().id();
        assertThatThrownBy(() -> helpfuls.mark(me, starsOnly)).isInstanceOf(ReviewNotFoundException.class);

        helpfuls.mark(me, id);
        moderation.setHidden(id, true, admin);
        assertThatThrownBy(() -> helpfuls.mark(admin, id)).isInstanceOf(ReviewNotFoundException.class);
        moderation.setHidden(id, false, admin);
        assertThat(mine.mine(author, product).review().helpful()).isEqualTo(1);

        mine.delete(author, product);
        assertThat(jdbc.sql("select count(*) from review_helpfuls where review_id = ?")
                        .param(id)
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void 답글은_리뷰마다_하나이고_회원이_고쳐도_남으며_리뷰를_지우면_함께_지워진다() {
        UUID author = write(4, "글");
        UUID id = mine.mine(author, product).review().id();
        moderation.reply(id, new ReviewReply("고맙습니다"), admin);
        moderation.reply(id, new ReviewReply("다시 고맙습니다"), admin);
        mine.write(author, product, new ReviewContent(3, "고친 글"));

        ReviewResult shown =
                reviews.reviews(product, ReviewSort.LATEST, FIRST).items().getFirst();
        assertThat(shown.body()).isEqualTo("고친 글");
        assertThat(shown.reply().body()).isEqualTo("다시 고맙습니다");

        moderation.setHidden(id, true, admin);
        assertThat(reviews.reviews(product, ReviewSort.LATEST, FIRST).items()).isEmpty();
        moderation.setHidden(id, false, admin);
        assertThat(mine.mine(author, product).review().reply()).isNotNull();

        moderation.deleteReply(id);
        moderation.deleteReply(id);
        assertThat(mine.mine(author, product).review().reply()).isNull();

        moderation.reply(id, new ReviewReply("또 답글"), admin);
        mine.delete(author, product);
        mine.write(author, product, new ReviewContent(5, "새 글"));
        assertThat(mine.mine(author, product).review().reply()).isNull();
    }

    @Test
    void 글이_없는_평가와_없는_리뷰에는_답글을_달_수_없다() {
        ReviewReply reply = new ReviewReply("고맙습니다");
        UUID starsOnly = mine.mine(write(3, ""), product).review().id();
        assertThatThrownBy(() -> moderation.reply(starsOnly, reply, admin))
                .isInstanceOf(ReplyNotAllowedException.class);
        assertThatThrownBy(() -> moderation.reply(UUID.randomUUID(), reply, admin))
                .isInstanceOf(ReviewNotFoundException.class);
        assertThatThrownBy(() -> moderation.deleteReply(UUID.randomUUID())).isInstanceOf(ReviewNotFoundException.class);
    }

    private UUID write(int rating, String body) {
        UUID user = UUID.randomUUID();
        order(user, "COMPLETED", false);
        mine.write(user, product, new ReviewContent(rating, body));
        return user;
    }

    /** 다른 상품과 함께 산 주문. returned 면 이 상품 줄만 취소·반품을 신청한 상태 */
    private void order(UUID userId, String status, boolean returned) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into orders (id, user_id, status, total_amount, point_amount, coupon_discount,
                                            created_at, updated_at, version)
                        values (?, ?, ?, 2000, 0, 0, now(), now(), 0)""").params(id, userId, status).update();
        jdbc.sql("""
                        insert into order_lines (order_id, line_no, product_id, quantity, unit_price, discount_share)
                        values (?, 0, ?, 1, 1000, 0), (?, 1, ?, 1, 1000, 0)""").params(id, product, id, UUID.randomUUID()).update();
        if (returned) {
            UUID cancellation = UUID.randomUUID();
            jdbc.sql("""
                            insert into order_cancellations (id, order_id, status, refund_amount, refund_point, created_at)
                            values (?, ?, 'REQUESTED', 1000, 0, now())""").params(cancellation, id).update();
            jdbc.sql("update order_lines set cancellation_id = ? where order_id = ? and line_no = 0")
                    .params(cancellation, id)
                    .update();
        }
    }
}
