package com.klmin.commerce.inventoryservice.stock.domain;

import com.klmin.commerce.inventoryservice.common.error.DomainValidationException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 주문 하나의 재고 예약 기록 애그리거트 (orderId 당 하나).
 * <ul>
 *   <li>같은 주문의 ReserveStock 이 다시 오면 이 기록으로 응답하고 재고는 다시 잡지 않는다</li>
 *   <li>ReleaseStock(보상)은 이 기록의 항목만큼 되돌린다. RESERVED 에서만 실제로 되돌린다</li>
 *   <li>OrderCompleted 이벤트를 받으면 CONFIRMED 로 바꾸고 예약 수량을 판매로 확정한다</li>
 *   <li>ReturnStock(완료 후 취소)은 확정분을 다시 들이거나, 확정 전이면 예약을 푼다 (ADR 0020)</li>
 *   <li>ReturnStockLines(완료된 주문의 부분 취소)는 그 줄만 같은 방법으로 되돌리고 줄에 취소 건을 남긴다 (ADR 0024).
 *       돌려받은 줄은 이후 해제·확정·통째 반환에서 빠지고({@link #activeLines}), 모든 줄을 돌려받으면 RETURNED</li>
 * </ul>
 * 전이: RESERVED -> RELEASED | CONFIRMED | RETURNED, CONFIRMED -> RETURNED. REJECTED, RELEASED, RETURNED 는 끝 상태.
 */
public final class StockReservation {

    public static final int REASON_MAX_LENGTH = 200;

    private final UUID orderId;
    private final String reason;
    private List<ReservationLine> lines;
    private final Instant createdAt;
    private ReservationStatus status;
    private Instant updatedAt;

    private StockReservation(UUID orderId, ReservationStatus status, String reason, List<ReservationLine> lines,
                             Instant createdAt, Instant updatedAt) {
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        this.status = Objects.requireNonNull(status, "status");
        this.reason = truncate(reason);
        this.lines = List.copyOf(lines);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static StockReservation reserved(UUID orderId, List<ReservationLine> lines, Instant now) {
        return new StockReservation(orderId, ReservationStatus.RESERVED, null, lines, now, now);
    }

    public static StockReservation rejected(UUID orderId, String reason, List<ReservationLine> lines, Instant now) {
        return new StockReservation(orderId, ReservationStatus.REJECTED, reason, lines, now, now);
    }

    /**
     * 예약 기록 없이 ReleaseStock 이 먼저 온 경우의 기록 (되돌릴 재고 없음).
     * 이후 같은 주문의 ReserveStock 이 늦게 와도 재고를 잡지 않게 막는다.
     */
    public static StockReservation releasedWithoutReservation(UUID orderId, Instant now) {
        return new StockReservation(orderId, ReservationStatus.RELEASED, "released before reservation", List.of(),
                now, now);
    }

    public static StockReservation restore(UUID orderId, ReservationStatus status, String reason,
                                           List<ReservationLine> lines, Instant createdAt, Instant updatedAt) {
        return new StockReservation(orderId, status, reason, lines, createdAt, updatedAt);
    }

    /** 재고를 잡고 있는 상태인가 (ReserveStock 재전송 시 StockReserved 로 응답) */
    public boolean isReserved() {
        return status == ReservationStatus.RESERVED || status == ReservationStatus.CONFIRMED;
    }

    /** 보상. @return 실제로 재고를 되돌려야 하면 true (RESERVED 에서만) */
    public boolean release(Instant now) {
        if (status != ReservationStatus.RESERVED) {
            return false;
        }
        status = ReservationStatus.RELEASED;
        updatedAt = now;
        return true;
    }

    /** 주문 완료. @return 실제로 예약 수량을 확정해야 하면 true (RESERVED 에서만) */
    public boolean confirm(Instant now) {
        if (status != ReservationStatus.RESERVED) {
            return false;
        }
        status = ReservationStatus.CONFIRMED;
        updatedAt = now;
        return true;
    }

    /** {@link #returnStock} 결과: 재고를 어떻게 되돌려야 하는가 */
    public enum ReturnEffect {
        /** 판매 확정된 수량을 가용으로 다시 들인다 (available += 수량) */
        RESTOCK,
        /** 아직 확정 전(OrderCompleted 처리 전)이라 예약을 푼다 (reserved -> available, release 와 같음) */
        RELEASE,
        /** 되돌릴 것이 없다 (이미 반환·해제됐거나 잡지 않았다) */
        NOTHING
    }

    /**
     * 완료 후 취소 (ADR 0020). CONFIRMED·RESERVED 에서만 RETURNED 로 바꾸고 되돌릴 방법을 돌려준다.
     * RETURNED 가 되면 뒤늦게 온 OrderCompleted 는 {@link #confirm} 에서 아무것도 하지 않는다.
     */
    public ReturnEffect returnStock(Instant now) {
        ReturnEffect effect = switch (status) {
            case CONFIRMED -> ReturnEffect.RESTOCK;
            case RESERVED -> ReturnEffect.RELEASE;
            case REJECTED, RELEASED, RETURNED -> ReturnEffect.NOTHING;
        };
        if (effect != ReturnEffect.NOTHING) {
            status = ReservationStatus.RETURNED;
            updatedAt = now;
        }
        return effect;
    }

    /** {@link #returnLines} 결과: 재고를 어떻게 되돌릴지와 이번에 되돌릴 줄 (이미 돌려받은 줄은 빠짐) */
    public record LinesReturn(ReturnEffect effect, List<ReservationLine> lines) {

        public LinesReturn {
            lines = List.copyOf(lines);
        }
    }

    /**
     * 완료된 주문의 부분 취소 (ADR 0024). 요청한 상품의 줄 중 아직 돌려받지 않은 줄에 취소 건을 남기고, 되돌릴 방법을 돌려준다.
     * CONFIRMED 면 다시 들이고(RESTOCK), 아직 RESERVED(OrderCompleted 처리 전)면 예약을 푼다(RELEASE). 다른 상태면 되돌릴
     * 재고가 없다(NOTHING, 줄도 바꾸지 않음). 모든 줄을 돌려받으면 RETURNED 가 되어 뒤늦은 OrderCompleted 는 아무것도 하지 않는다.
     *
     * @throws DomainValidationException 예약에 없는 상품 (order 의 취소 건과 예약 기록이 어긋남)
     */
    public LinesReturn returnLines(UUID cancellationId, Set<ProductId> productIds, Instant now) {
        Objects.requireNonNull(cancellationId, "cancellationId");
        Set<ProductId> reserved = lines.stream().map(ReservationLine::productId).collect(Collectors.toSet());
        for (ProductId productId : productIds) {
            if (!reserved.contains(productId)) {
                throw new DomainValidationException("product not in reservation: productId=" + productId.value()
                        + ", orderId=" + orderId);
            }
        }
        ReturnEffect effect = switch (status) {
            case CONFIRMED -> ReturnEffect.RESTOCK;
            case RESERVED -> ReturnEffect.RELEASE;
            case REJECTED, RELEASED, RETURNED -> ReturnEffect.NOTHING;
        };
        if (effect == ReturnEffect.NOTHING) {
            return new LinesReturn(effect, List.of());
        }
        List<ReservationLine> returning = new ArrayList<>();
        List<ReservationLine> changed = new ArrayList<>(lines.size());
        for (ReservationLine line : lines) {
            if (!line.isReturned() && productIds.contains(line.productId())) {
                returning.add(line);
                changed.add(line.returnedBy(cancellationId));
            } else {
                changed.add(line);
            }
        }
        if (returning.isEmpty()) {
            return new LinesReturn(ReturnEffect.NOTHING, List.of());
        }
        lines = List.copyOf(changed);
        if (lines.stream().allMatch(ReservationLine::isReturned)) {
            status = ReservationStatus.RETURNED;
        }
        updatedAt = now;
        return new LinesReturn(effect, returning);
    }

    /** 부분 취소로 돌려받지 않은 줄. 해제·확정·통째 반환은 이 줄에만 적용한다 (ADR 0024) */
    public List<ReservationLine> activeLines() {
        return lines.stream().filter(line -> !line.isReturned()).toList();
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

    public ReservationStatus status() {
        return status;
    }

    public String reason() {
        return reason;
    }

    public List<ReservationLine> lines() {
        return lines;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
