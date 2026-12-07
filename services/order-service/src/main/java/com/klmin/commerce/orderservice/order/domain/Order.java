package com.klmin.commerce.orderservice.order.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 주문 애그리거트 루트. Order + OrderLine + 취소 건(OrderCancellation) 이 한 일관성 경계다.
 * <p>
 * 결제 금액 = 합계 - 쿠폰 할인 - 사용 포인트 (ADR 0028). 상태 전이는 PENDING 에서 결과(COMPLETED, CANCELLED)로 가고,
 * 완료된 주문은 사용자 취소로만 CANCELLED 가 된다 (ADR 0020, 0024). CANCELLED 는 되돌아가지 않는다.
 * <p>
 * 완료된 주문은 줄 단위로 나눠 취소할 수 있다 (ADR 0024). 취소 요청마다 취소 건을 만들고, 한 번에 진행 중인 취소 건은 하나다.
 */
public final class Order {

    public static final int MAX_LINES = 50;
    public static final int CANCEL_REASON_MAX_LENGTH = 200;

    private final UUID id;
    private final UserId userId;
    private List<OrderLine> lines;
    private final Money totalAmount;
    private final Points pointAmount;
    private final UUID userCouponId;
    private final Money couponDiscount;
    private final Instant createdAt;
    private final List<OrderCancellation> cancellations;
    private OrderStatus status;
    private String cancelReason;
    private Instant cancelRequestedAt;
    private Instant completedAt;
    private Instant updatedAt;

    private Order(UUID id, UserId userId, List<OrderLine> lines, Points pointAmount, UUID userCouponId,
                  Money couponDiscount, OrderStatus status, String cancelReason, Instant cancelRequestedAt,
                  Instant completedAt, List<OrderCancellation> cancellations, Instant createdAt, Instant updatedAt) {
        this.cancelRequestedAt = cancelRequestedAt;
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.lines = validateLines(lines);
        this.totalAmount = this.lines.stream().map(OrderLine::amount).reduce(Money.ZERO, Money::plus);
        Objects.requireNonNull(pointAmount, "pointAmount");
        Objects.requireNonNull(couponDiscount, "couponDiscount");
        if ((userCouponId == null) == couponDiscount.isPositive()) {
            throw new DomainValidationException("userCouponId and couponDiscount(> 0) must be given together");
        }
        if (pointAmount.toMoney().plus(couponDiscount).isGreaterThan(totalAmount)) {
            throw new DomainValidationException("pointAmount + couponDiscount must be between 0 and totalAmount("
                    + totalAmount.value() + ")");
        }
        Money shares = this.lines.stream().map(OrderLine::discountShare).reduce(Money.ZERO, Money::plus);
        if (!shares.equals(couponDiscount)) {
            throw new IllegalArgumentException("sum of discount shares(" + shares.value()
                    + ") must equal couponDiscount(" + couponDiscount.value() + "): " + id);
        }
        this.pointAmount = pointAmount;
        this.userCouponId = userCouponId;
        this.couponDiscount = couponDiscount;
        this.status = Objects.requireNonNull(status, "status");
        this.cancelReason = cancelReason;
        this.completedAt = completedAt;
        this.cancellations = new ArrayList<>(Objects.requireNonNull(cancellations, "cancellations"));
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static Order place(UUID id, UserId userId, List<OrderLine> lines, Points pointAmount, Instant now) {
        return place(id, userId, lines, pointAmount, null, Money.ZERO, now);
    }

    /**
     * 쿠폰을 쓰는 주문 (ADR 0028). 할인을 줄 금액 비율로 나눠 줄마다 몫을 정한다({@link #allocateDiscount}).
     * 쿠폰이 맞는지(주인·할인액·최소 주문금액·만료)는 Saga 의 쿠폰 사용 단계에서 coupon-service 가 확인한다.
     *
     * @param userCouponId   쓸 쿠폰 (없으면 null, 그때 couponDiscount 는 0)
     * @param couponDiscount 화면이 계산한 할인액
     */
    public static Order place(UUID id, UserId userId, List<OrderLine> lines, Points pointAmount, UUID userCouponId,
                              Money couponDiscount, Instant now) {
        return new Order(id, userId, allocateDiscount(validateLines(lines), couponDiscount), pointAmount,
                userCouponId, couponDiscount, OrderStatus.PENDING, null, null, null, List.of(), now, now);
    }

    /**
     * 저장소 복원 (ADR 0028 이후 전체 값). 줄의 할인 몫 합은 couponDiscount 와 같아야 한다.
     *
     * @param completedAt   완료 시각 (완료되지 않았으면 null)
     * @param cancellations 취소 건 (요청 순)
     */
    public static Order restore(UUID id, UserId userId, List<OrderLine> lines, Points pointAmount, UUID userCouponId,
                                Money couponDiscount, OrderStatus status, String cancelReason,
                                Instant cancelRequestedAt, Instant completedAt, List<OrderCancellation> cancellations,
                                Instant createdAt, Instant updatedAt) {
        return new Order(id, userId, lines, pointAmount, userCouponId, couponDiscount, status, cancelReason,
                cancelRequestedAt, completedAt, cancellations, createdAt, updatedAt);
    }

    /** 쿠폰 없는 주문 (ADR 0024 이후, 쿠폰 도입 전 테스트) */
    public static Order restore(UUID id, UserId userId, List<OrderLine> lines, Points pointAmount, OrderStatus status,
                                String cancelReason, Instant cancelRequestedAt, Instant completedAt,
                                List<OrderCancellation> cancellations, Instant createdAt, Instant updatedAt) {
        return restore(id, userId, lines, pointAmount, null, Money.ZERO, status, cancelReason, cancelRequestedAt,
                completedAt, cancellations, createdAt, updatedAt);
    }

    /**
     * 할인을 줄 금액 비율로 나눈다 (ADR 0028, 최대 나머지 방식). 줄마다 floor(할인 x 줄 금액 / 총액) 으로 내림하고,
     * 남는 원(줄 수보다 적다)은 버린 나머지가 큰 줄부터(같으면 앞 줄) 한 줄에 1원씩 더한다.
     * 합은 정확히 할인액이고 줄마다 0 이상 줄 금액 이하다 (할인이 총액보다 크면 400).
     */
    static List<OrderLine> allocateDiscount(List<OrderLine> lines, Money discount) {
        Objects.requireNonNull(discount, "discount");
        if (!discount.isPositive()) {
            return lines;
        }
        Money total = lines.stream().map(OrderLine::amount).reduce(Money.ZERO, Money::plus);
        if (discount.isGreaterThan(total)) {
            throw new DomainValidationException(
                    "couponDiscount must be between 0 and totalAmount(" + total.value() + ")");
        }
        BigInteger d = BigInteger.valueOf(discount.value());
        BigInteger t = BigInteger.valueOf(total.value());
        long[] shares = new long[lines.size()];
        BigInteger[] remainders = new BigInteger[lines.size()];
        long allocated = 0;
        for (int i = 0; i < lines.size(); i++) {
            BigInteger[] qr = d.multiply(BigInteger.valueOf(lines.get(i).amount().value())).divideAndRemainder(t);
            shares[i] = qr[0].longValueExact();
            remainders[i] = qr[1];
            allocated += shares[i];
        }
        // 버린 나머지의 합이라 줄 수보다 작다
        int left = Math.toIntExact(discount.value() - allocated);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            order.add(i);
        }
        // 나머지가 큰 줄부터, 같으면 앞 줄부터 (정렬은 안정적이다)
        order.sort((a, b) -> remainders[b].compareTo(remainders[a]));
        for (int k = 0; k < left; k++) {
            shares[order.get(k)]++;
        }
        List<OrderLine> result = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            result.add(lines.get(i).withDiscountShare(Money.of(shares[i])));
        }
        return List.copyOf(result);
    }

    /** 부분 취소가 없는 주문 (부분 취소 도입 전 테스트) */
    public static Order restore(UUID id, UserId userId, List<OrderLine> lines, Points pointAmount, OrderStatus status,
                                String cancelReason, Instant cancelRequestedAt, Instant createdAt, Instant updatedAt) {
        return restore(id, userId, lines, pointAmount, status, cancelReason, cancelRequestedAt, null, List.of(),
                createdAt, updatedAt);
    }

    /** 취소 요청이 없는 주문 (취소 도입 전 테스트) */
    public static Order restore(UUID id, UserId userId, List<OrderLine> lines, Points pointAmount, OrderStatus status,
                                String cancelReason, Instant createdAt, Instant updatedAt) {
        return restore(id, userId, lines, pointAmount, status, cancelReason, null, createdAt, updatedAt);
    }

    /**
     * 사용자 취소 요청을 기록한다 (ADR 0020). 실제 취소는 Saga 보상이 끝나면 {@link #cancel} 이 한다.
     *
     * @return 새로 기록했으면 true, 이미 요청했거나 취소된 주문이면 false
     */
    public boolean requestCancel(Instant now) {
        if (status == OrderStatus.CANCELLED || cancelRequestedAt != null) {
            return false;
        }
        cancelRequestedAt = now;
        updatedAt = now;
        return true;
    }

    /** @return 상태가 바뀌었으면 true, 이미 결론이 난 주문이면 false */
    public boolean complete(Instant now) {
        if (status != OrderStatus.PENDING) {
            return false;
        }
        status = OrderStatus.COMPLETED;
        completedAt = now;
        updatedAt = now;
        return true;
    }

    /**
     * 완료된 주문의 사용자 취소가 끝났을 때 (ADR 0020). 취소를 요청한 완료 주문만 바뀐다: 늦게 온 보상 결과 등으로
     * 완료된 주문이 취소되지 않게 {@link #cancel} 과 나눈다.
     *
     * @return 상태가 바뀌었으면 true
     */
    public boolean cancelAfterCompletion(String reason, Instant now) {
        if (status != OrderStatus.COMPLETED || cancelRequestedAt == null) {
            return false;
        }
        status = OrderStatus.CANCELLED;
        cancelReason = truncate(reason);
        updatedAt = now;
        return true;
    }

    /** @return 상태가 바뀌었으면 true, 이미 결론이 난 주문이면 false */
    public boolean cancel(String reason, Instant now) {
        if (status != OrderStatus.PENDING) {
            return false;
        }
        status = OrderStatus.CANCELLED;
        cancelReason = truncate(reason);
        updatedAt = now;
        return true;
    }

    /**
     * 완료된 주문의 줄 단위 취소(= 반품) 요청 (ADR 0024). 줄에 취소 건 id 를 남기고 환불 금액을 정해 취소 건을 만든다.
     * <ul>
     *   <li>400 ({@link DomainValidationException}): 빈 목록, 중복, 주문에 없는 상품</li>
     *   <li>409 ({@link CancellationConflictException}): 완료되지 않은 주문, 진행 중인 다른 취소 건, 기한 지남, 이미 취소된 줄</li>
     *   <li>진행 중인 취소 건과 상품이 같으면 그 취소 건을 그대로 돌려준다 (같은 요청의 재전송, 멱등)</li>
     * </ul>
     * 환불은 현금 먼저다: 현금 = min(취소 금액, 결제 금액 - 앞서 돌려준 현금), 포인트 = 나머지.
     * 모든 줄을 취소하면 현금·포인트 환불 합이 결제 금액·사용 포인트와 정확히 같다.
     *
     * @param returnWindow 완료 후 취소·반품을 받는 기간
     */
    public CancellationRequest requestPartialCancel(UUID cancellationId, List<ProductId> productIds, String reason,
                                                    Instant now, Duration returnWindow) {
        Objects.requireNonNull(cancellationId, "cancellationId");
        Set<ProductId> requested = validateCancelTargets(productIds);
        if (status != OrderStatus.COMPLETED) {
            throw new CancellationConflictException(CancellationConflictException.Code.NOT_COMPLETED);
        }
        Optional<OrderCancellation> inProgress = cancellationInProgress();
        if (inProgress.isPresent()) {
            if (Set.copyOf(productIdsOf(inProgress.get().id())).equals(requested)) {
                return new CancellationRequest(inProgress.get(), false, remainingLines().isEmpty());
            }
            throw new CancellationConflictException(CancellationConflictException.Code.CANCELLATION_IN_PROGRESS);
        }
        if (now.isAfter(returnableUntil(returnWindow))) {
            throw new CancellationConflictException(CancellationConflictException.Code.RETURN_WINDOW_EXPIRED);
        }
        List<OrderLine> targets = lines.stream().filter(l -> requested.contains(l.productId())).toList();
        if (targets.stream().anyMatch(OrderLine::isCancelled)) {
            throw new CancellationConflictException(CancellationConflictException.Code.ALREADY_CANCELLED);
        }
        // 쿠폰 할인은 줄마다 나눈 몫만큼 덜 돌려준다 (ADR 0028). 모든 줄을 취소하면 합 = 결제 금액 + 사용 포인트
        Money amount = targets.stream().map(OrderLine::refundableAmount).reduce(Money.ZERO, Money::plus);
        Money cashRefunded = cancellations.stream().map(OrderCancellation::refundAmount).reduce(Money.ZERO, Money::plus);
        Money cashLeft = paidAmount().minus(cashRefunded);
        Money cash = amount.isGreaterThan(cashLeft) ? cashLeft : amount;
        Points point = Points.of(amount.minus(cash).value());

        lines = lines.stream().map(l -> requested.contains(l.productId()) ? l.cancelledBy(cancellationId) : l).toList();
        OrderCancellation cancellation = OrderCancellation.request(cancellationId, cash, point, truncate(reason), now);
        cancellations.add(cancellation);
        boolean cancelsRest = remainingLines().isEmpty();
        if (cancelsRest && cancelRequestedAt == null) {
            // 마지막 줄까지 취소하면 주문 전체 취소와 같다. 화면은 "취소 요청됨"을 보인다 (ADR 0020)
            cancelRequestedAt = now;
        }
        updatedAt = now;
        return new CancellationRequest(cancellation, true, cancelsRest);
    }

    /**
     * 취소 건의 환불·재고 반환이 끝났을 때 (ADR 0024). 모든 줄이 취소됐으면 주문도 CANCELLED 가 된다(사유는 이 취소 건의 사유).
     *
     * @return 취소 건이 바뀌었으면 true. 없거나 이미 끝난 취소 건이면 false
     */
    public boolean completeCancellation(UUID cancellationId, Instant now) {
        for (int i = 0; i < cancellations.size(); i++) {
            OrderCancellation c = cancellations.get(i);
            if (c.id().equals(cancellationId) && c.isInProgress()) {
                cancellations.set(i, c.complete(now));
                if (remainingLines().isEmpty() && status == OrderStatus.COMPLETED) {
                    status = OrderStatus.CANCELLED;
                    cancelReason = c.reason() == null ? OrderSaga.USER_CANCEL_REASON : c.reason();
                }
                updatedAt = now;
                return true;
            }
        }
        return false;
    }

    /** 완료 후 취소·반품을 받는 마지막 시각. 완료 상태가 아니면 null (완료 시각이 없는 옛 데이터는 마지막 변경 시각 기준) */
    public Instant returnableUntil(Duration returnWindow) {
        if (status != OrderStatus.COMPLETED || returnWindow == null) {
            return null;
        }
        return (completedAt != null ? completedAt : updatedAt).plus(returnWindow);
    }

    /** 취소되지 않은 줄 */
    public List<OrderLine> remainingLines() {
        return lines.stream().filter(l -> !l.isCancelled()).toList();
    }

    /** 이 취소 건으로 취소된 줄의 상품 id (주문 줄 순서) */
    public List<ProductId> productIdsOf(UUID cancellationId) {
        return lines.stream()
                .filter(l -> cancellationId.equals(l.cancellationId()))
                .map(OrderLine::productId)
                .toList();
    }

    public Optional<OrderCancellation> cancellation(UUID cancellationId) {
        return cancellations.stream().filter(c -> c.id().equals(cancellationId)).findFirst();
    }

    /** 진행 중인 취소 건 (있으면 하나) */
    public Optional<OrderCancellation> cancellationInProgress() {
        return cancellations.stream().filter(OrderCancellation::isInProgress).findFirst();
    }

    public boolean isOwnedBy(UserId userId) {
        return this.userId.equals(userId);
    }

    /** 결제할 금액 (합계 - 쿠폰 할인 - 사용 포인트) */
    public Money paidAmount() {
        return totalAmount.minus(couponDiscount).minus(pointAmount.toMoney());
    }

    /** 이 주문에 쓴 쿠폰 (없으면 null, ADR 0028) */
    public UUID userCouponId() {
        return userCouponId;
    }

    /** 쿠폰 할인액 (쿠폰이 없으면 0) */
    public Money couponDiscount() {
        return couponDiscount;
    }

    private Set<ProductId> validateCancelTargets(List<ProductId> productIds) {
        if (productIds == null || productIds.isEmpty()) {
            throw new DomainValidationException("productIds must not be empty");
        }
        Set<ProductId> requested = new HashSet<>();
        Set<ProductId> ordered = new HashSet<>();
        lines.forEach(l -> ordered.add(l.productId()));
        for (ProductId productId : productIds) {
            if (productId == null) {
                throw new DomainValidationException("productId must not be null");
            }
            if (!requested.add(productId)) {
                throw new DomainValidationException("duplicate productId: " + productId.value());
            }
            if (!ordered.contains(productId)) {
                throw new DomainValidationException("product not in order: " + productId.value());
            }
        }
        return requested;
    }

    private static List<OrderLine> validateLines(List<OrderLine> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new DomainValidationException("order must have at least one line");
        }
        if (lines.size() > MAX_LINES) {
            throw new DomainValidationException("order must have at most " + MAX_LINES + " lines");
        }
        Set<ProductId> productIds = new HashSet<>();
        for (OrderLine line : lines) {
            if (!productIds.add(line.productId())) {
                throw new DomainValidationException("duplicate productId: " + line.productId().value());
            }
        }
        return List.copyOf(lines);
    }

    private static String truncate(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String trimmed = reason.strip();
        return trimmed.length() > CANCEL_REASON_MAX_LENGTH ? trimmed.substring(0, CANCEL_REASON_MAX_LENGTH) : trimmed;
    }

    public UUID id() {
        return id;
    }

    public UserId userId() {
        return userId;
    }

    public List<OrderLine> lines() {
        return lines;
    }

    public Money totalAmount() {
        return totalAmount;
    }

    public Points pointAmount() {
        return pointAmount;
    }

    public OrderStatus status() {
        return status;
    }

    public String cancelReason() {
        return cancelReason;
    }

    /** 사용자가 취소를 요청한 시각 (없으면 null). 취소가 끝나도 남는다 */
    public Instant cancelRequestedAt() {
        return cancelRequestedAt;
    }

    /** 완료 시각 (완료되지 않았거나 완료 시각 도입 전 데이터면 null) */
    public Instant completedAt() {
        return completedAt;
    }

    /** 취소 건 (요청 순) */
    public List<OrderCancellation> cancellations() {
        return List.copyOf(cancellations);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /**
     * 부분 취소 요청 결과.
     *
     * @param created     새로 만들었으면 true, 진행 중인 같은 요청이면 false (커맨드를 다시 보내지 않는다)
     * @param cancelsRest 이 취소 건으로 남은 줄이 모두 취소된다 (끝나면 주문이 CANCELLED)
     */
    public record CancellationRequest(OrderCancellation cancellation, boolean created, boolean cancelsRest) {
    }
}
