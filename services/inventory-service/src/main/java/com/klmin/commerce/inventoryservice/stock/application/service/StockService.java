package com.klmin.commerce.inventoryservice.stock.application.service;

import com.klmin.commerce.inventoryservice.common.error.DomainValidationException;
import com.klmin.commerce.inventoryservice.common.error.InvariantViolationException;
import com.klmin.commerce.inventoryservice.stock.application.StockLinesReturnRejectedException;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockLinesCommand;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockLinesUseCase;
import com.klmin.commerce.inventoryservice.stock.application.StockReservationRaceException;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ConfirmStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReleaseStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.GetStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReserveStockCommand;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReserveStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.in.ReturnStockUseCase;
import com.klmin.commerce.inventoryservice.stock.application.port.out.ProcessedMessagePort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.PublishStockEventPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.SendStockReplyPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.StockPort;
import com.klmin.commerce.inventoryservice.stock.application.port.out.StockReservationPort;
import com.klmin.commerce.inventoryservice.stock.domain.ProductId;
import com.klmin.commerce.inventoryservice.stock.domain.Quantity;
import com.klmin.commerce.inventoryservice.stock.domain.ReservationLine;
import com.klmin.commerce.inventoryservice.stock.domain.ReservationStatus;
import com.klmin.commerce.inventoryservice.stock.domain.Stock;
import com.klmin.commerce.inventoryservice.stock.domain.StockReservation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 재고 예약. 한 트랜잭션에서 여러 상품의 Stock 애그리거트와 StockReservation 을 함께 바꾼다
 * ("트랜잭션 하나 = 애그리거트 하나"의 예외, 주문 단위 전부-아니면-전무 예약이 필요해서. ADR 0002).
 */
@Service
class StockService implements ReserveStockUseCase, ReleaseStockUseCase, ReturnStockUseCase, ReturnStockLinesUseCase,
        ConfirmStockUseCase, GetStockUseCase {

    private static final Logger log = LoggerFactory.getLogger(StockService.class);

    private final StockPort stockPort;
    private final StockReservationPort reservationPort;
    private final SendStockReplyPort replyPort;
    private final ProcessedMessagePort processedMessagePort;
    private final PublishStockEventPort eventPort;
    private final Clock clock;

    StockService(StockPort stockPort, StockReservationPort reservationPort, SendStockReplyPort replyPort,
                 ProcessedMessagePort processedMessagePort, PublishStockEventPort eventPort, Clock clock) {
        this.stockPort = stockPort;
        this.reservationPort = reservationPort;
        this.replyPort = replyPort;
        this.processedMessagePort = processedMessagePort;
        this.eventPort = eventPort;
        this.clock = clock;
    }

    // 재고 변경 + 예약 기록 + 응답(outbox) = 한 트랜잭션.
    // 확인은 잠그지 않고, 차감(조건부 UPDATE)은 맨 끝에 둬서 인기 상품 행의 락 보유 시간을 줄인다 (ADR 0023)
    @Override
    @Transactional
    public void reserve(UUID messageId, ReserveStockCommand command) {
        if (alreadyProcessed(messageId, "ReserveStock", command.orderId())) {
            return;
        }
        Optional<StockReservation> existing = reservationPort.findByOrderId(command.orderId());
        if (existing.isPresent()) {
            // 중복 커맨드: 재고는 다시 잡지 않고 처음 결과를 다시 응답한다 (오케스트레이터는 중복 응답을 무시)
            log.info("중복 재고 예약 커맨드, 이전 결과 재응답 (orderId={}, status={})",
                    command.orderId(), existing.get().status());
            reply(existing.get());
            return;
        }

        Instant now = clock.instant();
        // 값 객체로 바꾸기 전에 원시 값으로 검사한다. 잘못된 커맨드는 재시도해도 같으므로 예외 대신 실패로 응답한다
        String invalid = validate(command.lines());
        if (invalid != null) {
            reject(command, List.of(), invalid, now);
            return;
        }
        List<ReservationLine> lines = command.lines().stream()
                .map(l -> ReservationLine.of(l.productId(), l.quantity()))
                .toList();

        // 잠그지 않고 확인한다 (ADR 0023). 없는 상품·재고 부족이면 락 없이 거절하고 끝난다
        Map<ProductId, Stock> stocks = stockPort.findAll(lines.stream().map(ReservationLine::productId).toList())
                .stream()
                .collect(Collectors.toMap(Stock::productId, Function.identity()));
        for (ReservationLine line : lines) {
            Stock stock = stocks.get(line.productId());
            if (stock == null) {
                reject(command, lines, "unknown product: productId=" + line.productId().value(), now);
                return;
            }
            if (!stock.canReserve(line.quantity())) {
                reject(command, lines, "insufficient stock: productId=" + line.productId().value(), now);
                return;
            }
        }

        // 예약 기록·응답을 먼저 쓰고 재고 차감(행 락)은 맨 끝에 둔다. 락은 차감부터 커밋까지만 잡힌다
        StockReservation reservation = StockReservation.reserved(command.orderId(), lines, now);
        reservationPort.insert(reservation);
        reply(reservation);
        StockPort.ReserveResult result = stockPort.reserve(lines, now);
        if (!result.reserved()) {
            // 확인과 차감 사이에 다른 예약이 재고를 가져갔다. 전부 롤백하고 다시 받아 확인 단계에서 거절한다
            log.info("확인 뒤 재고가 바닥나 예약을 다시 처리한다 (orderId={})", command.orderId());
            throw new StockReservationRaceException(command.orderId());
        }
        // 이 예약으로 품절이 된 상품을 알린다 (재고 변경과 같은 트랜잭션, ADR 0025)
        result.soldOut().forEach(change -> eventPort.availabilityChanged(change, now));
    }

    // 재고 되돌림 + 예약 기록 변경 + 응답(outbox) = 한 트랜잭션
    @Override
    @Transactional
    public void release(UUID messageId, UUID orderId) {
        if (alreadyProcessed(messageId, "ReleaseStock", orderId)) {
            return;
        }
        Instant now = clock.instant();
        lockStocksOf(orderId);
        Optional<StockReservation> found = reservationPort.findByOrderIdForUpdate(orderId);
        if (found.isEmpty()) {
            // 예약 전에 해제가 온 경우: 되돌릴 것은 없지만 기록을 남겨 늦게 온 ReserveStock 이 재고를 잡지 않게 한다
            log.warn("예약 기록 없는 재고 해제 요청 (orderId={})", orderId);
            reservationPort.insert(StockReservation.releasedWithoutReservation(orderId, now));
        } else {
            StockReservation reservation = found.get();
            if (reservation.release(now)) {
                applyToStocks(reservation.orderId(), reservation.activeLines(), (stock, quantity) -> stock.release(quantity, now));
                reservationPort.update(reservation);
            } else {
                log.info("재고 해제할 것 없음: 예약 상태 {} (orderId={})", reservation.status(), orderId);
            }
        }
        // 보상은 결과가 하나뿐이다. 되돌렸든 되돌릴 게 없었든 오케스트레이터가 다음 단계로 가도록 항상 응답한다
        replyPort.stockReleased(orderId);
    }

    // 완료 후 취소 (ADR 0020). 재고 변경 + 예약 기록 + 응답(outbox) = 한 트랜잭션
    @Override
    @Transactional
    public void returnStock(UUID messageId, UUID orderId) {
        if (alreadyProcessed(messageId, "ReturnStock", orderId)) {
            return;
        }
        Instant now = clock.instant();
        lockStocksOf(orderId);
        Optional<StockReservation> found = reservationPort.findByOrderIdForUpdate(orderId);
        if (found.isEmpty()) {
            // 완료된 주문이면 예약 기록이 있어야 한다. 되돌릴 근거가 없으므로 재고는 건드리지 않고 응답만 한다
            log.warn("예약 기록 없는 재고 반환 요청 (orderId={})", orderId);
        } else {
            StockReservation reservation = found.get();
            switch (reservation.returnStock(now)) {
                case RESTOCK -> {
                    applyToStocks(reservation.orderId(), reservation.activeLines(), (stock, quantity) -> stock.restock(quantity, now));
                    reservationPort.update(reservation);
                }
                // OrderCompleted 가 아직 처리되지 않았다: 예약을 푼다. 뒤늦은 OrderCompleted 는 RETURNED 라 확정하지 않는다
                case RELEASE -> {
                    applyToStocks(reservation.orderId(), reservation.activeLines(), (stock, quantity) -> stock.release(quantity, now));
                    reservationPort.update(reservation);
                }
                case NOTHING -> log.info("반환할 재고 없음: 예약 상태 {} (orderId={})", reservation.status(), orderId);
            }
        }
        // 보상은 결과가 하나뿐이다. 되돌렸든 되돌릴 게 없었든 오케스트레이터가 다음 단계로 가도록 항상 응답한다
        replyPort.stockReturned(orderId);
    }

    @Override
    @Transactional
    public void confirm(UUID messageId, UUID orderId) {
        if (alreadyProcessed(messageId, "OrderCompleted", orderId)) {
            return;
        }
        Instant now = clock.instant();
        lockStocksOf(orderId);
        Optional<StockReservation> found = reservationPort.findByOrderIdForUpdate(orderId);
        if (found.isEmpty()) {
            log.warn("예약 기록 없는 주문 완료 이벤트 (orderId={})", orderId);
            return;
        }
        StockReservation reservation = found.get();
        if (reservation.confirm(now)) {
            applyToStocks(reservation.orderId(), reservation.activeLines(), (stock, quantity) -> stock.confirm(quantity, now));
            reservationPort.update(reservation);
        } else {
            log.info("판매 확정할 것 없음: 예약 상태 {} (orderId={})", reservation.status(), orderId);
        }
    }

    /**
     * 완료된 주문의 부분 취소 (ADR 0024). 재고 변경 + 예약 줄 표시 + 응답(outbox) = 한 트랜잭션. 재고 반환은 관리자 입고와
     * 같은 행 락 안에서 더한다(ADR 0020). 같은 취소 건이 다시 오거나 이미 돌려받은 줄이면 재고는 그대로 두고 같은 응답을 보낸다.
     * 예약 기록이 없거나 예약에 없는 상품이면 order 의 취소 건과 기록이 어긋난 것이라 예외(트랜잭션 전체 롤백) → DLT.
     */
    @Override
    @Transactional
    public void returnLines(UUID messageId, ReturnStockLinesCommand command) {
        if (alreadyProcessed(messageId, "ReturnStockLines", command.orderId())) {
            return;
        }
        Instant now = clock.instant();
        stockPort.lockInOrder(command.productIds().stream().map(ProductId::of).toList());
        StockReservation reservation = reservationPort.findByOrderIdForUpdate(command.orderId())
                .orElseThrow(() -> new StockLinesReturnRejectedException("reservation not found: orderId="
                        + command.orderId() + ", cancellationId=" + command.cancellationId()));
        Set<ProductId> productIds = command.productIds().stream().map(ProductId::of).collect(Collectors.toSet());
        StockReservation.LinesReturn result;
        try {
            result = reservation.returnLines(command.cancellationId(), productIds, now);
        } catch (DomainValidationException e) {
            throw new StockLinesReturnRejectedException(e.getMessage() + ", cancellationId=" + command.cancellationId());
        }
        switch (result.effect()) {
            case RESTOCK -> {
                applyToStocks(command.orderId(), result.lines(), (stock, quantity) -> stock.restock(quantity, now));
                reservationPort.update(reservation);
            }
            // OrderCompleted 가 아직 처리되지 않았다: 그 줄의 예약을 푼다. 뒤늦은 OrderCompleted 는 남은 줄만 확정한다
            case RELEASE -> {
                applyToStocks(command.orderId(), result.lines(), (stock, quantity) -> stock.release(quantity, now));
                reservationPort.update(reservation);
            }
            case NOTHING -> log.info("돌려받을 줄 없음: 예약 상태 {}, 이미 돌려받았거나 잡지 않음 (orderId={}, cancellationId={})",
                    reservation.status(), command.orderId(), command.cancellationId());
        }
        // 보상은 결과가 하나뿐이다. 항상 응답한다
        replyPort.stockLinesReturned(command.orderId(), command.cancellationId());
    }

    // 같은 메시지의 재전달(relay 재전송, 오프셋 되감기)은 아무것도 바꾸지 않고 응답도 다시 보내지 않는다.
    // 내용이 같은 다른 메시지(예: 오케스트레이터의 재요청)는 ID 가 달라 여기를 지나고 주문별 기록으로 걸러진다
    private boolean alreadyProcessed(UUID messageId, String type, UUID orderId) {
        if (processedMessagePort.markProcessed(messageId)) {
            return false;
        }
        log.info("이미 처리한 메시지 건너뜀: {} (messageId={}, orderId={})", type, messageId, orderId);
        return true;
    }

    // 예약 행보다 재고 행을 먼저(상품 id 순으로) 잠근다. 커맨드 묶음(ADR 0027)·주문 완료·한 건 처리가 모두 재고 → 예약 순이라
    // 서로 교착하지 않는다. 묶음 안에서는 이미 잡은 락이라 다시 잠가도 기다리지 않는다
    private void lockStocksOf(UUID orderId) {
        stockPort.lockInOrder(reservationPort.productIdsOf(List.of(orderId)));
    }

    // 부분 취소로 돌려받은 줄은 부르는 쪽이 빼고 넘긴다 (StockReservation.activeLines, ADR 0024)
    private void applyToStocks(UUID orderId, List<ReservationLine> lines, BiConsumer<Stock, Quantity> change) {
        if (lines.isEmpty()) {
            return;
        }
        Map<ProductId, Stock> stocks = stockPort.findAllForUpdate(
                        lines.stream().map(ReservationLine::productId).toList())
                .stream()
                .collect(Collectors.toMap(Stock::productId, Function.identity()));
        for (ReservationLine line : lines) {
            Stock stock = stocks.get(line.productId());
            if (stock == null) {
                throw new InvariantViolationException(
                        "reserved product disappeared: productId=" + line.productId().value() + ", orderId="
                                + orderId);
            }
            change.accept(stock, line.quantity());
        }
        stockPort.update(stocks.values());
        // 해제·반환으로 0 에서 올라간 상품을 알린다 (재고 변경과 같은 트랜잭션, ADR 0025). 확정은 가용을 바꾸지 않는다
        Instant now = clock.instant();
        stocks.values().forEach(stock -> stock.availabilityChange()
                .ifPresent(transition -> eventPort.availabilityChanged(transition, now)));
    }

    // 재고 행이 없으면 팔 수 있는 재고 0 (ADR 0025). inventory 는 상품이 있는지 확인하지 않는다(ADR 0019)
    @Override
    @Transactional(readOnly = true)
    public Stock getStock(UUID productId) {
        ProductId id = ProductId.of(productId);
        return stockPort.findById(id).orElseGet(() -> Stock.none(id, clock.instant()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Stock> getStocks(Collection<UUID> productIds) {
        List<ProductId> ids = productIds.stream().distinct().map(ProductId::of).toList();
        if (ids.isEmpty() || ids.size() > MAX_IDS) {
            throw new DomainValidationException("상품은 1~" + MAX_IDS + "개까지 물을 수 있습니다.");
        }
        Map<ProductId, Stock> found = stockPort.findAll(ids).stream()
                .collect(Collectors.toMap(Stock::productId, Function.identity()));
        Instant now = clock.instant();
        return ids.stream().map(id -> found.getOrDefault(id, Stock.none(id, now))).toList();
    }

    private void reject(ReserveStockCommand command, List<ReservationLine> lines, String reason, Instant now) {
        StockReservation reservation = StockReservation.rejected(command.orderId(), reason, lines, now);
        reservationPort.insert(reservation);
        reply(reservation);
    }

    // ReserveStock 에 대한 응답. RELEASED 는 이미 보상이 끝난 주문이라 실패로 응답한다 (오케스트레이터는 늦은 응답을 무시)
    private void reply(StockReservation reservation) {
        if (reservation.isReserved()) {
            replyPort.stockReserved(reservation.orderId());
        } else if (reservation.status() == ReservationStatus.RELEASED
                || reservation.status() == ReservationStatus.RETURNED) {
            replyPort.stockReservationFailed(reservation.orderId(), "reservation already released");
        } else {
            replyPort.stockReservationFailed(reservation.orderId(), reservation.reason());
        }
    }

    // 잘못된 커맨드는 재시도해도 바뀌지 않으므로 예외 대신 실패로 응답한다
    private static String validate(List<ReserveStockCommand.Line> lines) {
        if (lines.isEmpty()) {
            return "invalid command: no lines";
        }
        Set<UUID> productIds = new HashSet<>();
        for (ReserveStockCommand.Line line : lines) {
            if (line.productId() == null) {
                return "invalid command: productId missing";
            }
            if (line.quantity() <= 0) {
                return "invalid command: quantity must be positive (productId=" + line.productId() + ")";
            }
            if (!productIds.add(line.productId())) {
                return "invalid command: duplicate productId=" + line.productId();
            }
        }
        return null;
    }
}
