package com.klmin.commerce.orderservice.order.domain;

import com.klmin.commerce.orderservice.common.error.DomainValidationException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 주문 Saga 애그리거트 (주문당 하나). order-service 가 오케스트레이터로서 이 상태 머신을 DB 에 저장하고
 * 참여 서비스 응답마다 다음 할 일({@link SagaAction})을 정한다. 단계 정의는 {@link SagaState}.
 * <p>
 * 현재 단계에서 기다리는 응답이 아니면(중복, 늦게 도착, 끝난 Saga) 아무것도 바꾸지 않고 {@link SagaAction.Ignore}.
 * 그래서 at-least-once 전달에서도 단계가 되돌아가거나 커맨드가 두 번 나가지 않는다.
 * <p>
 * 응답이 오지 않는 단계(참여 서비스 장애, 커맨드·응답이 DLT 로 감)는 {@link #onTimeout} 이 정리한다:
 * 같은 커맨드를 다시 보내고(참여 서비스는 주문별 기록으로 처음 결과를 다시 응답), 그래도 안 되면 역순 보상 (ADR 0007).
 */
public final class OrderSaga {

    public static final int REASON_MAX_LENGTH = 200;
    public static final String STARTED = "STARTED";
    /** 응답이 없어 현재 단계의 커맨드를 다시 보냄 (단계는 그대로) */
    public static final String TIMEOUT_RESEND = "TIMEOUT_RESEND";
    /** 재전송해도 응답이 없어 정방향을 포기하고 보상으로 넘어감 */
    public static final String TIMEOUT_GIVE_UP = "TIMEOUT_GIVE_UP";
    /** 사용자가 주문 취소를 요청함 (ADR 0020) */
    public static final String CANCEL_REQUESTED = "CANCEL_REQUESTED";
    /** 사용자 취소로 끝난 주문의 취소 사유 */
    public static final String USER_CANCEL_REASON = "사용자 취소";
    /** 완료된 주문의 부분 취소(취소 건)를 시작함 (ADR 0024) */
    public static final String PARTIAL_CANCEL_REQUESTED = "PARTIAL_CANCEL_REQUESTED";
    /** 사용자가 결제창에서 인증한 결제를 받아 승인을 요청함 (ADR 0043) */
    public static final String PAYMENT_SUBMITTED = "PAYMENT_SUBMITTED";
    /** 결제 인증을 기다리다 시간이 지나 역순 보상으로 넘어감 (ADR 0043). 서비스 장애가 아니라 TIMEOUT_GIVE_UP 과 나눈다 */
    public static final String PAYMENT_WAIT_EXPIRED = "PAYMENT_WAIT_EXPIRED";
    public static final int PAYMENT_KEY_MAX_LENGTH = 200;

    private final UUID orderId;
    private final UserId userId;
    private final Points pointAmount;
    private final Money paidAmount;
    private final Money couponDiscount;
    private final Instant createdAt;
    private final List<SagaHistoryEntry> history;
    private SagaState state;
    private boolean pointUsed;
    private boolean couponUsed;
    private String failureReason;
    private int stepResends;
    private boolean cancelRequested;
    private boolean afterCompletion;
    private PartialCancel currentCancel;
    private String paymentKey;
    private Instant updatedAt;

    private OrderSaga(UUID orderId, UserId userId, Points pointAmount, Money paidAmount, Money couponDiscount,
                      SagaState state, boolean pointUsed, boolean couponUsed, String failureReason, int stepResends,
                      boolean cancelRequested,
                      boolean afterCompletion, PartialCancel currentCancel, String paymentKey,
                      List<SagaHistoryEntry> history, Instant createdAt, Instant updatedAt) {
        if (afterCompletion && !cancelRequested) {
            throw new IllegalArgumentException("afterCompletion requires cancelRequested");
        }
        if (state.isPartialCancel() && currentCancel == null) {
            throw new IllegalArgumentException("partial cancel state requires current cancellation: " + state);
        }
        this.currentCancel = currentCancel;
        this.paymentKey = paymentKey;
        this.cancelRequested = cancelRequested;
        this.afterCompletion = afterCompletion;
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        if (stepResends < 0) {
            throw new IllegalArgumentException("stepResends must not be negative");
        }
        this.userId = Objects.requireNonNull(userId, "userId");
        this.pointAmount = Objects.requireNonNull(pointAmount, "pointAmount");
        this.paidAmount = Objects.requireNonNull(paidAmount, "paidAmount");
        this.couponDiscount = Objects.requireNonNull(couponDiscount, "couponDiscount");
        this.couponUsed = couponUsed;
        this.state = Objects.requireNonNull(state, "state");
        this.pointUsed = pointUsed;
        this.failureReason = failureReason;
        this.stepResends = stepResends;
        this.history = new ArrayList<>(history);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    /** Saga 시작. 첫 단계는 재고 예약이다 ({@link SagaAction.ReserveStock}) */
    public static OrderSaga start(Order order, Instant now) {
        return new OrderSaga(order.id(), order.userId(), order.pointAmount(), order.paidAmount(),
                order.couponDiscount(), SagaState.RESERVING_STOCK, false, false, null, 0, false, false, null, null,
                List.of(new SagaHistoryEntry(STARTED, SagaState.RESERVING_STOCK, null, now)), now, now);
    }

    /**
     * 저장소 복원 (ADR 0028 이후 전체 값).
     *
     * @param couponDiscount 쿠폰 할인액 (쿠폰이 없으면 0. 양수면 쿠폰 사용 단계를 지난다)
     * @param couponUsed     쿠폰 사용 응답을 받았다 (보상·완료 후 전체 취소 때 돌려준다)
     * @param currentCancel  지금 처리 중인 취소 건 (부분 취소 단계가 아니면 null)
     * @param paymentKey     받은 결제 인증의 키 (ADR 0043, 받기 전이거나 결제가 없는 주문이면 null)
     */
    public static OrderSaga restore(UUID orderId, UserId userId, Points pointAmount, Money paidAmount,
                                    Money couponDiscount, SagaState state, boolean pointUsed, boolean couponUsed,
                                    String failureReason, int stepResends, boolean cancelRequested,
                                    boolean afterCompletion, PartialCancel currentCancel, String paymentKey,
                                    List<SagaHistoryEntry> history, Instant createdAt, Instant updatedAt) {
        return new OrderSaga(orderId, userId, pointAmount, paidAmount, couponDiscount, state, pointUsed, couponUsed,
                failureReason, stepResends, cancelRequested, afterCompletion, currentCancel, paymentKey, history,
                createdAt, updatedAt);
    }

    /** 결제 인증 키가 없는 Saga (ADR 0043 이전 테스트·데이터) */
    public static OrderSaga restore(UUID orderId, UserId userId, Points pointAmount, Money paidAmount,
                                    Money couponDiscount, SagaState state, boolean pointUsed, boolean couponUsed,
                                    String failureReason, int stepResends, boolean cancelRequested,
                                    boolean afterCompletion, PartialCancel currentCancel,
                                    List<SagaHistoryEntry> history, Instant createdAt, Instant updatedAt) {
        return restore(orderId, userId, pointAmount, paidAmount, couponDiscount, state, pointUsed, couponUsed,
                failureReason, stepResends, cancelRequested, afterCompletion, currentCancel, null, history, createdAt,
                updatedAt);
    }

    /** 쿠폰 없는 Saga (ADR 0024 이후, 쿠폰 도입 전 테스트) */
    public static OrderSaga restore(UUID orderId, UserId userId, Points pointAmount, Money paidAmount, SagaState state,
                                    boolean pointUsed, String failureReason, int stepResends, boolean cancelRequested,
                                    boolean afterCompletion, PartialCancel currentCancel,
                                    List<SagaHistoryEntry> history, Instant createdAt, Instant updatedAt) {
        return restore(orderId, userId, pointAmount, paidAmount, Money.ZERO, state, pointUsed, false, failureReason,
                stepResends, cancelRequested, afterCompletion, currentCancel, history, createdAt, updatedAt);
    }

    /** 부분 취소 중이 아닌 Saga (부분 취소 도입 전 테스트·데이터) */
    public static OrderSaga restore(UUID orderId, UserId userId, Points pointAmount, Money paidAmount, SagaState state,
                                    boolean pointUsed, String failureReason, int stepResends, boolean cancelRequested,
                                    boolean afterCompletion, List<SagaHistoryEntry> history, Instant createdAt,
                                    Instant updatedAt) {
        return restore(orderId, userId, pointAmount, paidAmount, state, pointUsed, failureReason, stepResends,
                cancelRequested, afterCompletion, null, history, createdAt, updatedAt);
    }

    /** 취소 요청이 없는 Saga (취소 도입 전 테스트·데이터) */
    public static OrderSaga restore(UUID orderId, UserId userId, Points pointAmount, Money paidAmount, SagaState state,
                                    boolean pointUsed, String failureReason, int stepResends,
                                    List<SagaHistoryEntry> history, Instant createdAt, Instant updatedAt) {
        return restore(orderId, userId, pointAmount, paidAmount, state, pointUsed, failureReason, stepResends, false,
                false, history, createdAt, updatedAt);
    }

    /**
     * 사용자 취소 요청 (ADR 0020). 돌려준 커맨드를 보내야 하면 그 커맨드, 아니면 {@link SagaAction.Ignore}.
     * <ul>
     *   <li>진행 중(재고 예약·포인트 차감·결제): 요청만 기록한다. 진행 중인 단계의 응답이 오면 {@link #handle} 이 보상으로 돌린다</li>
     *   <li>결제 인증 대기: 기다리는 응답이 없으므로 바로 역순 보상한다. 결제를 승인하지 않았으니 결제 취소는 없다 (ADR 0043)</li>
     *   <li>보상 중: 이미 취소로 가는 중이라 요청만 기록한다</li>
     *   <li>완료: 결제 취소(환불) → 포인트 환불 → 재고 반환을 시작한다 (결제 금액이 0 이거나 포인트를 쓰지 않았으면 그 단계는 건너뜀).
     *       ADR 0024 이후 애플리케이션은 완료된 주문에 이것을 쓰지 않고 남은 줄 전부로 {@link #startPartialCancel} 을 부른다</li>
     *   <li>취소됨, 이미 요청함: 아무것도 바꾸지 않는다 (멱등)</li>
     * </ul>
     */
    public SagaAction requestCancel(Instant now) {
        if (cancelRequested || state == SagaState.CANCELLED) {
            return ignore();
        }
        cancelRequested = true;
        SagaAction action = ignore();
        if (state == SagaState.AWAITING_PAYMENT) {
            action = compensate(USER_CANCEL_REASON);
        } else if (state == SagaState.COMPLETED) {
            afterCompletion = true;
            failureReason = USER_CANCEL_REASON;
            action = paidAmount.isPositive()
                    ? moveTo(SagaState.CANCELLING_PAYMENT, new SagaAction.CancelPayment(paidAmount))
                    : compensateAfterPayment();
        }
        history.add(new SagaHistoryEntry(CANCEL_REQUESTED, state, null, now));
        updatedAt = now;
        return action;
    }

    /**
     * 사용자가 결제창에서 인증한 결제를 받는다 (ADR 0043). 결제 인증 대기 중이고 금액이 이 주문의 현금과 같으면 결제 단계로 가서
     * {@link SagaAction.Pay} 를 돌려준다. 같은 키를 다시 보내면(새로고침) 아무것도 바꾸지 않고 {@link SagaAction.Ignore}.
     * 그 밖(대기 중이 아님, 다른 키, 금액이 다름)은 {@link PaymentConflictException}(409).
     * 금액을 보지 않으면 화면에서 금액을 바꾼 결제 인증이 승인될 수 있다
     */
    public SagaAction submitPayment(String paymentKey, Money amount, Instant now) {
        Objects.requireNonNull(amount, "amount");
        if (paymentKey == null || paymentKey.isBlank() || paymentKey.length() > PAYMENT_KEY_MAX_LENGTH) {
            throw new DomainValidationException("paymentKey 는 1~" + PAYMENT_KEY_MAX_LENGTH + "자여야 합니다.");
        }
        if (state != SagaState.AWAITING_PAYMENT) {
            if (paymentKey.equals(this.paymentKey)) {
                return ignore();
            }
            throw new PaymentConflictException(this.paymentKey == null
                    ? PaymentConflictException.Code.NOT_AWAITING_PAYMENT
                    : PaymentConflictException.Code.PAYMENT_KEY_MISMATCH);
        }
        if (!amount.equals(paidAmount)) {
            throw new PaymentConflictException(PaymentConflictException.Code.AMOUNT_MISMATCH);
        }
        this.paymentKey = paymentKey;
        SagaAction action = moveTo(SagaState.PAYING, new SagaAction.Pay(paidAmount, paymentKey));
        history.add(new SagaHistoryEntry(PAYMENT_SUBMITTED, state, null, now));
        updatedAt = now;
        return action;
    }

    /**
     * 참여 서비스 응답을 반영하고 다음 할 일을 돌려준다.
     * 취소 요청이 있으면 정방향 성공 응답에서 다음 단계로 가지 않고 보상으로 돌린다 (ADR 0020). 실패 응답은 원래대로 보상한다
     */
    public SagaAction handle(SagaEventType event, String reason, Instant now) {
        return handle(event, reason, null, now);
    }

    /**
     * 완료된 주문의 부분 취소(취소 건)를 시작한다 (ADR 0024). 순서는 정방향의 역순: 결제 부분 환불 -> 포인트 부분 환불 -> 줄 단위 재고 반환.
     * 현금 환불이 0 이면 결제 단계, 포인트 환불이 0 이면 포인트 단계를 건너뛴다.
     * <p>
     * 완료 상태가 아니거나(진행 중·보상 중·ADR 0020 의 완료 후 취소 중) 다른 취소 건을 처리 중이면 409.
     *
     * @param cancelsRest 이 취소 건으로 남은 줄이 모두 취소된다. 끝나면 Saga 도 CANCELLED
     */
    public SagaAction startPartialCancel(UUID cancellationId, Money refundAmount, Points refundPoint,
                                         boolean cancelsRest, Instant now) {
        if (state != SagaState.COMPLETED || currentCancel != null || cancelRequested) {
            throw new CancellationConflictException(CancellationConflictException.Code.CANCELLATION_IN_PROGRESS);
        }
        currentCancel = new PartialCancel(cancellationId, refundAmount, refundPoint, cancelsRest);
        SagaAction action = refundAmount.isPositive()
                ? moveTo(SagaState.PARTIAL_REFUNDING_PAYMENT,
                new SagaAction.RefundPaymentPartially(cancellationId, refundAmount))
                : afterPartialPaymentRefund();
        history.add(new SagaHistoryEntry(PARTIAL_CANCEL_REQUESTED, state, cancellationReason(), now));
        updatedAt = now;
        return action;
    }

    /**
     * {@link #handle(SagaEventType, String, Instant)} 에 응답의 취소 건 id 를 더한 것 (부분 취소 응답, ADR 0024).
     * 부분 취소 단계에서는 지금 처리 중인 취소 건의 응답만 받는다. 다르거나 없으면 늦게 온 앞 취소의 응답이라 무시한다
     */
    public SagaAction handle(SagaEventType event, String reason, UUID cancellationId, Instant now) {
        if (state.expectsCancellationId() && !currentCancel.cancellationId().equals(cancellationId)) {
            return ignore();
        }
        String historyReason = state.isPartialCancel() ? cancellationReason() : truncate(reason);
        SagaAction action = switch (state) {
            case RESERVING_STOCK -> switch (event) {
                case STOCK_RESERVED -> cancelRequested ? compensate(USER_CANCEL_REASON) : afterStockReserved();
                // 아무것도 잡지 않았으므로 보상 없이 끝난다
                case STOCK_RESERVATION_FAILED -> {
                    failureReason = truncate(reason);
                    yield cancel();
                }
                default -> ignore();
            };
            case USING_COUPON -> switch (event) {
                case COUPON_USED -> {
                    couponUsed = true;
                    yield cancelRequested ? compensate(USER_CANCEL_REASON) : afterCouponUsed();
                }
                // 쓰지 않았으므로 돌려줄 쿠폰이 없다 (포인트도 아직 쓰지 않음): 재고만 푼다
                case COUPON_USE_FAILED -> compensate(reason);
                default -> ignore();
            };
            case USING_POINT -> switch (event) {
                case POINT_USED -> {
                    pointUsed = true;
                    yield cancelRequested ? compensate(USER_CANCEL_REASON) : afterPointUsed();
                }
                case POINT_USE_FAILED -> compensate(reason);
                default -> ignore();
            };
            // 사용자를 기다리는 단계라 받을 응답이 없다
            case AWAITING_PAYMENT -> ignore();
            case PAYING -> switch (event) {
                // 승인된 결제는 결제 취소(환불)부터 되돌린다
                case PAYMENT_APPROVED -> {
                    if (!cancelRequested) {
                        yield complete();
                    }
                    failureReason = USER_CANCEL_REASON;
                    yield moveTo(SagaState.CANCELLING_PAYMENT, new SagaAction.CancelPayment(paidAmount));
                }
                case PAYMENT_FAILED -> compensate(reason);
                default -> ignore();
            };
            // 처음 실패 사유(결제 타임아웃)는 그대로 두고 나머지를 역순으로 되돌린다
            case CANCELLING_PAYMENT -> event == SagaEventType.PAYMENT_CANCELLED ? compensateAfterPayment() : ignore();
            case REFUNDING_POINT -> event == SagaEventType.POINT_REFUNDED ? restoreCouponThenStock() : ignore();
            case RESTORING_COUPON -> event == SagaEventType.COUPON_RESTORED ? restoreStock() : ignore();
            case RELEASING_STOCK -> event == SagaEventType.STOCK_RELEASED ? cancel() : ignore();
            case RETURNING_STOCK -> event == SagaEventType.STOCK_RETURNED ? cancel() : ignore();
            case PARTIAL_REFUNDING_PAYMENT ->
                    event == SagaEventType.PAYMENT_PARTIALLY_REFUNDED ? afterPartialPaymentRefund() : ignore();
            case PARTIAL_REFUNDING_POINT ->
                    event == SagaEventType.POINT_PARTIALLY_REFUNDED ? afterPartialPointRefund() : ignore();
            case PARTIAL_RESTORING_COUPON ->
                    event == SagaEventType.COUPON_RESTORED ? returnStockLines() : ignore();
            case PARTIAL_RETURNING_STOCK ->
                    event == SagaEventType.STOCK_LINES_RETURNED ? finishPartialCancel() : ignore();
            case COMPLETED, CANCELLED -> ignore();
        };
        if (!(action instanceof SagaAction.Ignore)) {
            history.add(new SagaHistoryEntry(event.name(), state, historyReason, now));
            updatedAt = now;
        }
        return action;
    }

    /**
     * 현재 단계에서 {@code stepTimeout} 넘게 아무 응답이 없을 때 할 일. 아직 시간이 안 됐거나 끝난 Saga 면 {@link SagaAction.Ignore}.
     * <ul>
     *   <li>재고 예약·쿠폰 사용·포인트 차감: {@code maxResends} 번까지 같은 커맨드를 다시 보낸다. 그래도 응답이 없으면
     *       앞 단계가 반영됐는지 알 수 없으므로 <b>반영됐다고 보고</b> 역순 보상한다 (보상 커맨드는 앞 단계가 없었어도 안전)</li>
     *   <li>결제: 결과가 애매하므로(승인됐을 수 있음) 바로 보상하지 않고 {@code maxPaymentResends} 번까지 다시 묻는다.
     *       결제 서비스는 같은 주문의 Pay 에 기록된 결과를 다시 응답하고, PG 타임아웃이면 PG 조회로 확정한 뒤 응답한다.
     *       그래도 응답이 없으면 결제 취소({@link SagaAction.CancelPayment})부터 보상한다. 늦게 승인되면 결제 서비스가 환불한다</li>
     *   <li>보상: 포기할 수 없으므로 끝까지 다시 보낸다</li>
     *   <li>결제 인증 대기: 보낸 커맨드가 없어 다시 보낼 것도 없다. {@code awaitingPayment} 가 지나면 바로 역순 보상한다.
     *       결제를 승인하지 않았으니 결제 취소는 없고, 늦게 온 결제 인증은 {@link #submitPayment} 가 409 로 막는다 (ADR 0043)</li>
     * </ul>
     * 재전송할 때마다 {@code updatedAt} 이 바뀌어 다음 재전송은 다시 {@code stepTimeout} 뒤다.
     */
    public SagaAction onTimeout(Instant now, SagaTimeoutPolicy policy) {
        if (state == SagaState.AWAITING_PAYMENT) {
            return expirePaymentWait(now, policy.awaitingPayment());
        }
        Duration stepTimeout = policy.stepTimeout();
        if (state.isFinished() || now.isBefore(updatedAt.plus(stepTimeout))) {
            return ignore();
        }
        SagaState timedOut = state;
        int limit = timedOut == SagaState.PAYING ? policy.maxPaymentResends() : policy.maxResends();
        String event;
        String reason;
        SagaAction action;
        if (stepResends < limit || timedOut.isCompensating()) {
            stepResends++;
            event = TIMEOUT_RESEND;
            reason = "no reply in " + timedOut + " for " + stepTimeout.toSeconds() + "s, resend #" + stepResends;
            action = currentCommand();
        } else {
            event = TIMEOUT_GIVE_UP;
            reason = "timeout: no reply in " + timedOut + " after " + limit + " resends";
            failureReason = truncate(reason);
            action = switch (timedOut) {
                case RESERVING_STOCK -> moveTo(SagaState.RELEASING_STOCK, new SagaAction.ReleaseStock());
                // 쿠폰 사용 여부를 모른다. 복원은 사용 기록이 없어도 안전하고, 뒤늦은 UseCoupon 도 막는다 (ADR 0028)
                case USING_COUPON -> moveTo(SagaState.RESTORING_COUPON, new SagaAction.RestoreCoupon());
                // 포인트 차감 여부를 모른다. 환불은 차감 기록이 없어도 안전하다
                case USING_POINT -> moveTo(SagaState.REFUNDING_POINT, new SagaAction.RefundPoint());
                // 승인 여부를 모른다. 결제 서비스가 취소를 기록하고, 승인됐거나 늦게 승인되면 환불한다
                case PAYING -> moveTo(SagaState.CANCELLING_PAYMENT, new SagaAction.CancelPayment(paidAmount));
                default -> throw new IllegalStateException("cannot give up in " + timedOut);
            };
        }
        history.add(new SagaHistoryEntry(event, state, truncate(reason), now));
        updatedAt = now;
        return action;
    }

    private SagaAction expirePaymentWait(Instant now, Duration awaitingPayment) {
        if (now.isBefore(paymentDueAt(awaitingPayment).orElseThrow())) {
            return ignore();
        }
        String reason = "timeout: no payment in " + SagaState.AWAITING_PAYMENT + " for " + awaitingPayment.toSeconds() + "s";
        SagaAction action = compensate(reason);
        history.add(new SagaHistoryEntry(PAYMENT_WAIT_EXPIRED, state, reason, now));
        updatedAt = now;
        return action;
    }

    /** 현재 단계에서 응답을 기다리는 커맨드 */
    private SagaAction currentCommand() {
        return switch (state) {
            case RESERVING_STOCK -> new SagaAction.ReserveStock();
            case USING_COUPON -> new SagaAction.UseCoupon();
            case USING_POINT -> new SagaAction.UsePoint(pointAmount);
            case PAYING -> new SagaAction.Pay(paidAmount, paymentKey);
            case CANCELLING_PAYMENT -> new SagaAction.CancelPayment(paidAmount);
            case REFUNDING_POINT -> new SagaAction.RefundPoint();
            case RESTORING_COUPON, PARTIAL_RESTORING_COUPON -> new SagaAction.RestoreCoupon();
            case RELEASING_STOCK -> new SagaAction.ReleaseStock();
            case RETURNING_STOCK -> new SagaAction.ReturnStock();
            case PARTIAL_REFUNDING_PAYMENT ->
                    new SagaAction.RefundPaymentPartially(currentCancel.cancellationId(), currentCancel.refundAmount());
            case PARTIAL_REFUNDING_POINT ->
                    new SagaAction.RefundPointPartially(currentCancel.cancellationId(), currentCancel.refundPoint());
            case PARTIAL_RETURNING_STOCK -> new SagaAction.ReturnStockLines(currentCancel.cancellationId());
            case AWAITING_PAYMENT, COMPLETED, CANCELLED ->
                    throw new IllegalStateException("no command to resend in " + state);
        };
    }

    // 부분 취소: 결제 부분 환불 뒤 (또는 현금 환불이 0) -> 포인트 부분 환불(0 이면 건너뜀) -> 쿠폰 -> 재고
    private SagaAction afterPartialPaymentRefund() {
        if (currentCancel.refundPoint().isPositive()) {
            return moveTo(SagaState.PARTIAL_REFUNDING_POINT,
                    new SagaAction.RefundPointPartially(currentCancel.cancellationId(), currentCancel.refundPoint()));
        }
        return afterPartialPointRefund();
    }

    // 마지막 줄까지 취소하는 취소 건이고 쿠폰을 썼으면 쿠폰을 돌려준다 (ADR 0028). 부분 취소는 쿠폰을 그대로 둔다
    private SagaAction afterPartialPointRefund() {
        if (currentCancel.cancelsRest() && couponUsed) {
            return moveTo(SagaState.PARTIAL_RESTORING_COUPON, new SagaAction.RestoreCoupon());
        }
        return returnStockLines();
    }

    private SagaAction returnStockLines() {
        return moveTo(SagaState.PARTIAL_RETURNING_STOCK, new SagaAction.ReturnStockLines(currentCancel.cancellationId()));
    }

    // 취소 건이 끝남: 남은 줄이 있으면 다시 완료 상태로, 모든 줄이 취소됐으면 완료 후 취소와 같은 끝 상태로
    private SagaAction finishPartialCancel() {
        PartialCancel finished = currentCancel;
        currentCancel = null;
        if (finished.cancelsRest()) {
            cancelRequested = true;
            afterCompletion = true;
            failureReason = USER_CANCEL_REASON;
            return moveTo(SagaState.CANCELLED, new SagaAction.FinishPartialCancel(finished.cancellationId(), true));
        }
        return moveTo(SagaState.COMPLETED, new SagaAction.FinishPartialCancel(finished.cancellationId(), false));
    }

    // 타임라인에 취소 건 id 를 함께 남긴다 (ADR 0024)
    private String cancellationReason() {
        return "cancellationId=" + currentCancel.cancellationId();
    }

    private SagaAction afterStockReserved() {
        if (couponDiscount.isPositive()) {
            return moveTo(SagaState.USING_COUPON, new SagaAction.UseCoupon());
        }
        return afterCouponUsed();
    }

    private SagaAction afterCouponUsed() {
        if (pointAmount.isPositive()) {
            return moveTo(SagaState.USING_POINT, new SagaAction.UsePoint(pointAmount));
        }
        return afterPointUsed();
    }

    private SagaAction afterPointUsed() {
        if (paidAmount.isPositive()) {
            return moveTo(SagaState.AWAITING_PAYMENT, new SagaAction.AwaitPayment());
        }
        return complete();
    }

    private SagaAction complete() {
        return moveTo(SagaState.COMPLETED, new SagaAction.Complete());
    }

    // 정방향의 역순으로 되돌린다: 포인트 환불(차감했을 때만) -> 쿠폰 복원(썼을 때만) -> 재고 해제
    private SagaAction compensate(String reason) {
        failureReason = truncate(reason);
        return compensateAfterPayment();
    }

    // 결제 취소가 접수된 뒤: 포인트 환불(차감했을 때만) -> 쿠폰 -> 재고. 실패 사유는 결제 타임아웃·사용자 취소 그대로
    private SagaAction compensateAfterPayment() {
        if (pointUsed) {
            return moveTo(SagaState.REFUNDING_POINT, new SagaAction.RefundPoint());
        }
        return restoreCouponThenStock();
    }

    // 포인트 다음: 쿠폰 복원(썼을 때만) -> 재고 (ADR 0028)
    private SagaAction restoreCouponThenStock() {
        if (couponUsed) {
            return moveTo(SagaState.RESTORING_COUPON, new SagaAction.RestoreCoupon());
        }
        return restoreStock();
    }

    // 마지막 재고 단계: 완료 후 취소면 팔린 재고를 다시 들이고(ReturnStock), 아니면 잡은 예약을 푼다(ReleaseStock)
    private SagaAction restoreStock() {
        return afterCompletion
                ? moveTo(SagaState.RETURNING_STOCK, new SagaAction.ReturnStock())
                : moveTo(SagaState.RELEASING_STOCK, new SagaAction.ReleaseStock());
    }

    private SagaAction cancel() {
        return moveTo(SagaState.CANCELLED, new SagaAction.Cancel(failureReason, afterCompletion));
    }

    private SagaAction moveTo(SagaState next, SagaAction action) {
        state = next;
        stepResends = 0;
        return action;
    }

    private static SagaAction ignore() {
        return new SagaAction.Ignore();
    }

    private static String truncate(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String trimmed = reason.strip();
        return trimmed.length() > REASON_MAX_LENGTH ? trimmed.substring(0, REASON_MAX_LENGTH) : trimmed;
    }

    public UUID orderId() {
        return orderId;
    }

    /** 받은 결제 인증의 키 (ADR 0043). 받기 전이면 null */
    public String paymentKey() {
        return paymentKey;
    }

    /**
     * 결제 인증 대기를 벗어난 시각 (ADR 0043): 결제 인증을 받았거나, 기다리다 시간이 지났거나, 사용자가 취소한 때.
     * 진행 기록에서 결제 대기로 들어간 다음 기록의 시각이다. 대기 중이거나 대기를 지나지 않았으면 empty
     */
    public Optional<Instant> awaitingPaymentEndedAt() {
        for (int i = 0; i < history.size() - 1; i++) {
            if (history.get(i).state() == SagaState.AWAITING_PAYMENT) {
                return Optional.of(history.get(i + 1).occurredAt());
            }
        }
        return Optional.empty();
    }

    /** 결제 인증을 기다리는 마지막 시각. 지나면 자동으로 취소한다 (ADR 0043). 결제 대기가 아니면 empty */
    public Optional<Instant> paymentDueAt(Duration awaitingPayment) {
        return state == SagaState.AWAITING_PAYMENT ? Optional.of(updatedAt.plus(awaitingPayment)) : Optional.empty();
    }

    public boolean isOwnedBy(UserId userId) {
        return this.userId.equals(userId);
    }

    public UserId userId() {
        return userId;
    }

    public Points pointAmount() {
        return pointAmount;
    }

    public Money paidAmount() {
        return paidAmount;
    }

    public SagaState state() {
        return state;
    }

    public boolean pointUsed() {
        return pointUsed;
    }

    /** 쿠폰 할인액 (쿠폰이 없으면 0, ADR 0028) */
    public Money couponDiscount() {
        return couponDiscount;
    }

    /** 쿠폰 사용 응답을 받았다 (ADR 0028) */
    public boolean couponUsed() {
        return couponUsed;
    }

    public String failureReason() {
        return failureReason;
    }

    /** 사용자가 취소를 요청했다 (ADR 0020) */
    public boolean cancelRequested() {
        return cancelRequested;
    }

    /** 완료된 주문을 취소하는 중이거나 그렇게 취소됐다 (재고는 ReturnStock 으로 되돌린다) */
    public boolean afterCompletion() {
        return afterCompletion;
    }

    /** 현재 단계에서 타임아웃으로 커맨드를 다시 보낸 횟수. 단계가 바뀌면 0 */
    public int stepResends() {
        return stepResends;
    }

    public List<SagaHistoryEntry> history() {
        return Collections.unmodifiableList(history);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /** 지금 처리 중인 취소 건 (ADR 0024). 부분 취소 단계가 아니면 null */
    public PartialCancel currentCancel() {
        return currentCancel;
    }

    /**
     * Saga 가 처리 중인 취소 건 (ADR 0024). 금액은 주문이 요청 때 정한 값 그대로 커맨드에 싣는다.
     *
     * @param cancelsRest 이 취소 건으로 남은 줄이 모두 취소된다 (끝나면 Saga·주문이 CANCELLED)
     */
    public record PartialCancel(UUID cancellationId, Money refundAmount, Points refundPoint, boolean cancelsRest) {

        public PartialCancel {
            Objects.requireNonNull(cancellationId, "cancellationId");
            Objects.requireNonNull(refundAmount, "refundAmount");
            Objects.requireNonNull(refundPoint, "refundPoint");
        }
    }
}
