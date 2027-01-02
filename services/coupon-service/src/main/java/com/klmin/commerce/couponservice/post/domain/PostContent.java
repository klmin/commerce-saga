package com.klmin.commerce.couponservice.post.domain;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 게시물 내용 (ADR 0059). 만들 때와 고칠 때 같은 규칙으로 검사한다. 보이는 기간은 [startsAt, endsAt)
 *
 * @param couponId 이벤트에서 줄 쿠폰. 이벤트만, 없어도 된다
 * @param linkPath 누르면 갈 이 사이트의 경로나 다른 사이트의 https 주소. 배너는 꼭 있어야 하고 팝업은 없어도 된다
 * @param tone     배너 배경색. 배너만, 꼭 있어야 한다
 */
public record PostContent(
        Placement placement,
        String title,
        String description,
        UUID couponId,
        String linkPath,
        BannerTone tone,
        int sortOrder,
        Instant startsAt,
        Instant endsAt) {

    public static final int TITLE_MAX_LENGTH = 60;
    public static final int DESCRIPTION_MAX_LENGTH = 300;
    /** 공지는 설명이 본문이라 길게 */
    public static final int NOTICE_MAX_LENGTH = 1_000;

    public static final int MAX_SORT_ORDER = 999;

    public static final int LINK_MAX_LENGTH = 200;

    // 이 사이트의 경로나 다른 사이트의 https 주소. "//다른주소"와 "/\\다른주소"는 경로처럼 보여도 브라우저가 다른 사이트로
    // 읽고, "https://믿는곳@다른곳"은 도메인을 속일 수 있어 받지 않는다
    private static final Pattern LINK = Pattern.compile(
            "/(?!/)[^\\s\\\\]*" + "|https://(?:[A-Za-z0-9-]+\\.)+[A-Za-z][A-Za-z0-9-]+(?:[/?#][^\\s\\\\]*)?");

    /** @throws DomainValidationException 규칙 위반 (400) */
    public PostContent {
        if (placement == null) {
            throw new DomainValidationException("보일 자리가 필요합니다.");
        }
        title = title == null ? "" : title.strip();
        if (title.isEmpty() || title.length() > TITLE_MAX_LENGTH) {
            throw new DomainValidationException("제목은 1~" + TITLE_MAX_LENGTH + "자여야 합니다.");
        }
        description = description == null ? "" : description.strip();
        if (description.length() > descriptionMaxLength(placement)) {
            throw new DomainValidationException("설명은 " + descriptionMaxLength(placement) + "자까지입니다.");
        }
        if (sortOrder < 0 || sortOrder > MAX_SORT_ORDER) {
            throw new DomainValidationException("순서는 0~" + MAX_SORT_ORDER + "이어야 합니다.");
        }
        if (startsAt == null || endsAt == null || !startsAt.isBefore(endsAt)) {
            throw new DomainValidationException("시작은 끝보다 앞이어야 합니다.");
        }
        if (couponId != null && placement != Placement.EVENT) {
            throw new DomainValidationException("쿠폰은 이벤트에만 연결할 수 있습니다.");
        }
        if ((tone != null) != (placement == Placement.HOME_BANNER)) {
            throw new DomainValidationException("배경색은 배너에만, 꼭 있어야 합니다.");
        }
        if (linkPath == null) {
            if (placement == Placement.HOME_BANNER) {
                throw new DomainValidationException("배너를 누르면 갈 주소가 필요합니다.");
            }
        } else {
            if (placement != Placement.HOME_BANNER && placement != Placement.POPUP) {
                throw new DomainValidationException("주소는 배너와 팝업에만 둡니다.");
            }
            if (linkPath.length() > LINK_MAX_LENGTH || !LINK.matcher(linkPath).matches()) {
                throw new DomainValidationException("주소는 /로 시작하는 이 사이트의 경로나 https://로 시작하는 주소여야 합니다.");
            }
        }
    }

    private static int descriptionMaxLength(Placement placement) {
        return placement == Placement.NOTICE ? NOTICE_MAX_LENGTH : DESCRIPTION_MAX_LENGTH;
    }
}
