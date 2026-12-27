package com.klmin.commerce.couponservice.coupon.domain;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 쿠폰 정의 애그리거트 (ADR 0028). 관리자가 만든 수량 한정 정액 할인 쿠폰. 만든 뒤 고치지 않는다.
 * <p>
 * 발급 수는 선착순 받기의 조건부 UPDATE 가 DB 에서 늘린다(행 락 안에서 수량·기간을 다시 본다). 그래서 이 객체는 발급 수를
 * 바꾸지 않고, 받을 수 없을 때 이유(소진·기간 아님)를 가리는 데만 쓴다. 발급 기간은 [issueStartsAt, issueEndsAt),
 * 사용은 expiresAt 전까지
 */
public final class Coupon {

    public static final int NAME_MAX_LENGTH = 100;
    public static final int MAX_QUANTITY = 1_000_000;

    private final UUID id;
    private final String name;
    private final Money discountAmount;
    private final Money minOrderAmount;
    private final int totalQuantity;
    private final Instant issueStartsAt;
    private final Instant issueEndsAt;
    private final Instant expiresAt;
    private final Instant createdAt;
    private final IssueMethod issueMethod;

    private Coupon(
            UUID id,
            String name,
            Money discountAmount,
            Money minOrderAmount,
            int totalQuantity,
            Instant issueStartsAt,
            Instant issueEndsAt,
            Instant expiresAt,
            Instant createdAt,
            IssueMethod issueMethod) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.discountAmount = Objects.requireNonNull(discountAmount, "discountAmount");
        this.minOrderAmount = Objects.requireNonNull(minOrderAmount, "minOrderAmount");
        this.totalQuantity = totalQuantity;
        this.issueStartsAt = Objects.requireNonNull(issueStartsAt, "issueStartsAt");
        this.issueEndsAt = Objects.requireNonNull(issueEndsAt, "issueEndsAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.issueMethod = Objects.requireNonNull(issueMethod, "issueMethod");
    }

    /**
     * 관리자가 만드는 새 쿠폰(쿠폰함에서 받는다). 이름 1~100자, 할인액 > 0, 최소 주문금액 >= 0, 수량 1~1,000,000, 발급 시작 < 발급 끝 <= 사용 만료,
     * 발급 끝은 지금 뒤
     *
     * @param issueStartsAt null 이면 지금부터
     * @throws DomainValidationException 규칙 위반 (400)
     */
    public static Coupon create(
            UUID id,
            String name,
            long discountAmount,
            long minOrderAmount,
            int totalQuantity,
            Instant issueStartsAt,
            Instant issueEndsAt,
            Instant expiresAt,
            Instant now) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty() || trimmed.length() > NAME_MAX_LENGTH) {
            throw new DomainValidationException("쿠폰 이름은 1~" + NAME_MAX_LENGTH + "자여야 합니다.");
        }
        if (discountAmount <= 0) {
            throw new DomainValidationException("할인액은 0보다 커야 합니다.");
        }
        if (minOrderAmount < 0) {
            throw new DomainValidationException("최소 주문금액은 0 이상이어야 합니다.");
        }
        if (totalQuantity <= 0 || totalQuantity > MAX_QUANTITY) {
            throw new DomainValidationException("수량은 1~" + MAX_QUANTITY + "장이어야 합니다.");
        }
        if (issueEndsAt == null || expiresAt == null) {
            throw new DomainValidationException("발급 끝과 사용 만료 시각이 필요합니다.");
        }
        Instant starts = issueStartsAt == null ? now : issueStartsAt;
        if (!starts.isBefore(issueEndsAt) || issueEndsAt.isAfter(expiresAt)) {
            throw new DomainValidationException("발급 시작 < 발급 끝 <= 사용 만료여야 합니다.");
        }
        if (!issueEndsAt.isAfter(now)) {
            throw new DomainValidationException("발급 끝은 지금보다 뒤여야 합니다.");
        }
        return new Coupon(
                id,
                trimmed,
                Money.of(discountAmount),
                Money.of(minOrderAmount),
                totalQuantity,
                starts,
                issueEndsAt,
                expiresAt,
                now,
                IssueMethod.CLAIM);
    }

    public static Coupon restore(
            UUID id,
            String name,
            Money discountAmount,
            Money minOrderAmount,
            int totalQuantity,
            Instant issueStartsAt,
            Instant issueEndsAt,
            Instant expiresAt,
            Instant createdAt,
            IssueMethod issueMethod) {
        return new Coupon(
                id,
                name,
                discountAmount,
                minOrderAmount,
                totalQuantity,
                issueStartsAt,
                issueEndsAt,
                expiresAt,
                createdAt,
                issueMethod);
    }

    /** 회원이 쿠폰함에서 직접 받는 쿠폰인지 */
    public boolean isClaimable() {
        return issueMethod == IssueMethod.CLAIM;
    }

    /** 발급 기간 안인지 [issueStartsAt, issueEndsAt) */
    public boolean isInIssuePeriod(Instant now) {
        return !now.isBefore(issueStartsAt) && now.isBefore(issueEndsAt);
    }

    /** 사용 만료가 지났는지 (expiresAt 부터 쓸 수 없다) */
    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public Money discountAmount() {
        return discountAmount;
    }

    public Money minOrderAmount() {
        return minOrderAmount;
    }

    public int totalQuantity() {
        return totalQuantity;
    }

    public Instant issueStartsAt() {
        return issueStartsAt;
    }

    public Instant issueEndsAt() {
        return issueEndsAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public IssueMethod issueMethod() {
        return issueMethod;
    }
}
