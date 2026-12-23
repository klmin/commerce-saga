package com.klmin.commerce.orderservice.order.application.service;

import com.github.f4b6a3.uuid.UuidCreator;
import com.klmin.commerce.orderservice.common.error.InvariantViolationException;
import com.klmin.commerce.orderservice.order.application.IdempotencyKeyReusedException;
import com.klmin.commerce.orderservice.order.application.OrderNotFoundException;
import com.klmin.commerce.orderservice.order.application.SagaNotFoundException;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderResult;
import com.klmin.commerce.orderservice.order.application.port.in.CancelOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderQuery;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderSagaUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.GetOrderUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.HandleSagaReplyUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderCommand;
import com.klmin.commerce.orderservice.order.application.port.in.PlaceOrderResult;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelCommand;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelResult;
import com.klmin.commerce.orderservice.order.application.port.in.RequestPartialCancelUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentCommand;
import com.klmin.commerce.orderservice.order.application.port.in.SubmitPaymentUseCase;
import com.klmin.commerce.orderservice.order.application.port.in.SagaReplyCommand;
import com.klmin.commerce.orderservice.order.domain.CancellationConflictException;
import com.klmin.commerce.orderservice.order.domain.OrderCancellation;
import com.klmin.commerce.orderservice.order.domain.ProductId;
import com.klmin.commerce.orderservice.order.application.port.out.CartPort;
import com.klmin.commerce.orderservice.order.application.port.out.LoadOrderPort;
import com.klmin.commerce.orderservice.order.application.port.out.OrderEventPort;
import com.klmin.commerce.orderservice.order.application.port.out.OrderIdempotencyPort;
import com.klmin.commerce.orderservice.order.application.port.out.OrderSagaPort;
import com.klmin.commerce.orderservice.order.application.port.out.ProcessedMessagePort;
import com.klmin.commerce.orderservice.order.application.port.out.SagaCommandPort;
import com.klmin.commerce.orderservice.order.application.port.out.SagaOutcomePort;
import com.klmin.commerce.orderservice.order.application.port.out.SaveOrderPort;
import com.klmin.commerce.orderservice.order.domain.Money;
import com.klmin.commerce.orderservice.order.domain.Order;
import com.klmin.commerce.orderservice.order.domain.OrderStatus;
import com.klmin.commerce.orderservice.order.domain.OrderLine;
import com.klmin.commerce.orderservice.order.domain.OrderSaga;
import com.klmin.commerce.orderservice.order.domain.Points;
import com.klmin.commerce.orderservice.order.domain.SagaAction;
import com.klmin.commerce.orderservice.order.domain.UserId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 주문 + Saga 오케스트레이터.
 * <p>
 * 한 트랜잭션에서 Saga 상태 변경 + 다음 커맨드(또는 결과 이벤트) outbox 저장 + 끝났으면 주문 상태 반영을 한다.
 * Order 와 OrderSaga 두 애그리거트를 함께 바꾸는 것은 의도한 타협이다 (같은 서비스·같은 DB, ADR 0003).
 */
@Service
class OrderService implements GetOrderUseCase, HandleSagaReplyUseCase, GetOrderSagaUseCase, CancelOrderUseCase,
        RequestPartialCancelUseCase, SubmitPaymentUseCase {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final LoadOrderPort loadOrderPort;
    private final SaveOrderPort saveOrderPort;
    private final OrderSagaPort sagaPort;
    private final SagaCommandPort commandPort;
    private final SagaActionExecutor executor;
    private final ProcessedMessagePort processedMessagePort;
    private final OrderIdempotencyPort idempotencyPort;
    private final CartPort cartPort;
    private final OrderCancelProperties cancelProperties;
    private final SagaTimeoutProperties timeoutProperties;
    private final Clock clock;

    OrderService(LoadOrderPort loadOrderPort, SaveOrderPort saveOrderPort, OrderSagaPort sagaPort,
                 SagaCommandPort commandPort, OrderEventPort eventPort, ProcessedMessagePort processedMessagePort,
                 OrderIdempotencyPort idempotencyPort, CartPort cartPort, SagaOutcomePort outcomePort,
                 OrderCancelProperties cancelProperties, SagaTimeoutProperties timeoutProperties, Clock clock) {
        this.cancelProperties = cancelProperties;
        this.timeoutProperties = timeoutProperties;
        this.loadOrderPort = loadOrderPort;
        this.saveOrderPort = saveOrderPort;
        this.sagaPort = sagaPort;
        this.commandPort = commandPort;
        this.executor = new SagaActionExecutor(loadOrderPort, saveOrderPort, commandPort, eventPort, outcomePort);
        this.processedMessagePort = processedMessagePort;
        this.idempotencyPort = idempotencyPort;
        this.cartPort = cartPort;
        this.clock = clock;
    }

    /**
     * 같은 Idempotency-Key 로 이미 만든 주문이 있으면 그 결과 (가격 확인 전에 본다, PlaceOrderService).
     * 내용이 다르면 422. 동시에 처음 요청이 진행 중이면 여기서는 비어 있고, 아래 placeOrder 의 선점이 다시 거른다
     */
    @Transactional(readOnly = true)
    public Optional<PlaceOrderResult> findReplay(PlaceOrderCommand command) {
        return idempotencyPort.find(command.userId(), command.idempotencyKey())
                .map(existing -> replay(command, existing, OrderRequestHash.of(command)));
    }

    /**
     * (키 선점) + 주문 + Saga 저장 + 재고 예약 커맨드(outbox) = 한 트랜잭션.
     * 가격 확인은 이 트랜잭션 밖에서 끝낸 뒤 부른다 (PlaceOrderService, ADR 0016)
     */
    @Transactional
    public PlaceOrderResult placeOrder(PlaceOrderCommand command) {
        Instant now = clock.instant();
        List<OrderLine> lines = command.lines().stream()
                .map(l -> OrderLine.of(l.productId(), l.quantity(), l.unitPrice()))
                .toList();
        // 도메인 검증을 먼저 해서 잘못된 요청은 키를 선점하지 않는다 (어차피 롤백되지만 기다림을 줄인다)
        Order order = Order.place(UuidCreator.getTimeOrderedEpoch(), UserId.of(command.userId()), lines,
                Points.of(command.pointAmount()), command.userCouponId(), Money.of(command.couponDiscount()), now);
        if (command.idempotencyKey() != null) {
            String hash = OrderRequestHash.of(command);
            Optional<OrderIdempotencyPort.KeyRecord> existing =
                    idempotencyPort.claim(command.userId(), command.idempotencyKey(), hash, order.id(), now);
            if (existing.isPresent()) {
                return replay(command, existing.get(), hash);
            }
        }
        saveOrderPort.insert(order);
        sagaPort.insert(OrderSaga.start(order, now));
        commandPort.reserveStock(order);
        if (command.fromCart()) {
            // 주문이 롤백되면 장바구니도 그대로 남는다 (같은 트랜잭션)
            cartPort.deleteAll(order.userId(), order.lines().stream().map(OrderLine::productId).toList());
        }
        return new PlaceOrderResult(order, true);
    }

    // 같은 키의 재요청: 처음 주문을 그대로 돌려준다. 커맨드는 다시 보내지 않는다 (Saga 는 처음 주문 것 하나)
    private PlaceOrderResult replay(PlaceOrderCommand command, OrderIdempotencyPort.KeyRecord existing, String hash) {
        if (!existing.requestHash().equals(hash)) {
            throw new IdempotencyKeyReusedException();
        }
        Order first = loadOrderPort.findById(existing.orderId())
                .filter(o -> o.isOwnedBy(UserId.of(command.userId())))
                .orElseThrow(() -> new IllegalStateException("idempotency key without order: " + existing.orderId()));
        log.info("같은 Idempotency-Key 재요청, 처음 주문 반환 (userId={}, orderId={})", command.userId(), first.id());
        return new PlaceOrderResult(first, false);
    }

    @Override
    @Transactional(readOnly = true)
    public Order getOrder(GetOrderQuery query) {
        return loadOrderPort.findById(query.orderId())
                .filter(order -> order.isOwnedBy(UserId.of(query.userId())))
                .orElseThrow(() -> new OrderNotFoundException(query.orderId()));
    }

    // Saga 전이 + 다음 커맨드/이벤트(outbox) + 주문 상태 = 한 트랜잭션
    @Override
    @Transactional
    public void handle(UUID messageId, SagaReplyCommand reply) {
        // 같은 메시지의 재전달은 건너뛴다. 내용이 같은 다른 메시지(중복·늦은 응답)는 아래 상태 머신이 무시한다
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("이미 처리한 응답 건너뜀: {} (messageId={}, orderId={})", reply.type(), messageId, reply.orderId());
            return;
        }
        Optional<OrderSaga> found = sagaPort.findByOrderIdForUpdate(reply.orderId());
        if (found.isEmpty()) {
            log.warn("Saga 없는 주문의 응답 무시: {} (orderId={})", reply.type(), reply.orderId());
            return;
        }
        OrderSaga saga = found.get();
        Instant now = clock.instant();
        SagaAction action = saga.handle(reply.type(), reply.reason(), reply.cancellationId(), now);
        if (action instanceof SagaAction.Ignore) {
            log.info("Saga 단계와 맞지 않는 응답 무시: {} (orderId={}, state={})",
                    reply.type(), reply.orderId(), saga.state());
            return;
        }
        sagaPort.update(saga);
        executor.execute(action, saga, now);
        // Saga 진행을 로그로도 남긴다. trace_id 가 붙어 Loki 에서 주문 한 건의 흐름을 trace 와 함께 본다 (ADR 0013)
        log.info("Saga 진행: {} -> {} (orderId={})", reply.type(), saga.state(), reply.orderId());
    }

    /**
     * 취소 요청 기록 + 첫 보상 커맨드 outbox = 한 트랜잭션. Saga 행을 잠가 응답 처리와 순서대로 반영된다.
     * <p>
     * 완료된 주문은 "남은 줄 전부"의 취소 건으로 부분 취소 경로를 탄다 (ADR 0024, 기한 적용). 같은 전체 취소가 진행 중이면
     * 그대로 202, 다른 부분 취소가 진행 중이면 409. 진행 중 주문은 ADR 0020 그대로 다음 응답에서 보상으로 돌린다
     */
    @Override
    @Transactional
    public CancelOrderResult cancelOrder(CancelOrderCommand command) {
        OrderSaga saga = lockOwnSaga(command.orderId(), command.userId());
        Order order = loadOrder(command.orderId());
        if (order.status() == OrderStatus.CANCELLED) {
            return new CancelOrderResult(order, false);
        }
        Instant now = clock.instant();
        // saga.cancelRequested 면 ADR 0020 의 완료 후 취소가 이미 진행 중이다 (배포 전 요청). 아래가 멱등으로 처리한다
        if (order.status() == OrderStatus.COMPLETED && !saga.cancelRequested()) {
            if (order.cancellationInProgress().isPresent()) {
                if (order.remainingLines().isEmpty()) {
                    return new CancelOrderResult(order, true);
                }
                throw new CancellationConflictException(CancellationConflictException.Code.CANCELLATION_IN_PROGRESS);
            }
            List<ProductId> rest = order.remainingLines().stream().map(OrderLine::productId).toList();
            startPartialCancel(saga, order, rest, null, now);
            return new CancelOrderResult(order, true);
        }
        SagaAction action = saga.requestCancel(now);
        if (order.requestCancel(now)) {
            saveOrderPort.update(order);
            sagaPort.update(saga);
            log.info("주문 취소 요청 (orderId={}, state={})", command.orderId(), saga.state());
        }
        executor.execute(action, saga, now);
        return new CancelOrderResult(order, true);
    }

    /**
     * 결제 인증 기록 + 결제 단계 + Pay outbox = 한 트랜잭션 (ADR 0043). Saga 행을 잠가 결제 대기 타임아웃·사용자 취소와
     * 줄을 세운다: 먼저 잠근 쪽이 이기고, 진 쪽은 바뀐 상태를 보고 409(늦은 결제 인증) 또는 무시(이미 결제 단계)가 된다
     */
    @Override
    @Transactional
    public boolean submitPayment(SubmitPaymentCommand command) {
        OrderSaga saga = lockOwnSaga(command.orderId(), command.userId());
        Instant now = clock.instant();
        SagaAction action = saga.submitPayment(command.paymentKey(), Money.of(command.amount()), now);
        if (action instanceof SagaAction.Ignore) {
            return false;
        }
        sagaPort.update(saga);
        executor.execute(action, saga, now);
        log.info("결제 인증 받음, 결제 승인 요청 (orderId={})", command.orderId());
        return true;
    }

    /**
     * 취소 건 + 줄 표시 + Saga 부분 취소 단계 + 첫 커맨드 outbox = 한 트랜잭션 (ADR 0024).
     * Saga 행을 잠가 같은 주문의 응답 처리·다른 취소 요청과 줄을 세운다
     */
    @Override
    @Transactional
    public RequestPartialCancelResult requestPartialCancel(RequestPartialCancelCommand command) {
        OrderSaga saga = lockOwnSaga(command.orderId(), command.userId());
        Order order = loadOrder(command.orderId());
        List<ProductId> productIds = command.productIds().stream().map(ProductId::of).toList();
        return startPartialCancel(saga, order, productIds, command.reason(), clock.instant());
    }

    @Override
    public Duration returnWindow() {
        return cancelProperties.returnWindow();
    }

    // 같은 요청의 재전송(진행 중인 취소 건과 상품이 같음)이면 커맨드를 다시 보내지 않고 그 취소 건을 돌려준다
    private RequestPartialCancelResult startPartialCancel(OrderSaga saga, Order order, List<ProductId> productIds,
                                                          String reason, Instant now) {
        Order.CancellationRequest request = order.requestPartialCancel(UuidCreator.getTimeOrderedEpoch(), productIds,
                reason, now, cancelProperties.returnWindow());
        OrderCancellation cancellation = request.cancellation();
        if (!request.created()) {
            log.info("진행 중인 취소 건과 같은 요청, 그 취소 건 반환 (orderId={}, cancellationId={})",
                    order.id(), cancellation.id());
            return new RequestPartialCancelResult(order, cancellation.id());
        }
        SagaAction action = saga.startPartialCancel(cancellation.id(), cancellation.refundAmount(),
                cancellation.refundPoint(), request.cancelsRest(), now);
        saveOrderPort.update(order);
        sagaPort.update(saga);
        executor.execute(action, saga, now);
        log.info("부분 취소 요청 (orderId={}, cancellationId={}, 현금={}, 포인트={}, 나머지 전부={})", order.id(),
                cancellation.id(), cancellation.refundAmount().value(), cancellation.refundPoint().value(),
                request.cancelsRest());
        return new RequestPartialCancelResult(order, cancellation.id());
    }

    // 소유권은 서비스 안에서 비교한다. 남의 주문은 없는 주문과 같게 404 (IDOR, ADR 0008)
    private OrderSaga lockOwnSaga(UUID orderId, UUID userId) {
        return sagaPort.findByOrderIdForUpdate(orderId)
                .filter(s -> s.isOwnedBy(UserId.of(userId)))
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    private Order loadOrder(UUID orderId) {
        return loadOrderPort.findById(orderId)
                .orElseThrow(() -> new InvariantViolationException("saga exists but order is missing: " + orderId));
    }

    @Override
    @Transactional(readOnly = true)
    public OrderSaga getSaga(GetOrderQuery query) {
        return sagaPort.findByOrderId(query.orderId())
                .filter(saga -> saga.isOwnedBy(UserId.of(query.userId())))
                .orElseThrow(() -> new SagaNotFoundException(query.orderId()));
    }

    @Override
    public Duration awaitingPayment() {
        return timeoutProperties.awaitingPayment();
    }
}
