package com.klmin.commerce.couponservice.post.domain;

import com.klmin.commerce.couponservice.common.error.DomainValidationException;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 게시물 내용 (ADR 0059). 만들 때와 고칠 때 같은 규칙으로 검사한다. 보이는 기간은 [startsAt, endsAt)
 *
 * @param couponId 이벤트에서 줄 쿠폰. 이벤트만, 없어도 된다
 * @param linkPath 배너를 누르면 갈 이 사이트의 경로. 배너만, 꼭 있어야 한다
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
    public static final int MAX_SORT_ORDER = 999;

    // 이 사이트 안의 경로만. "//다른주소"와 "/\\다른주소"는 브라우저가 다른 사이트로 읽는다
    private static final Pattern LINK_PATH = Pattern.compile("/(?!/)[^\\s\\\\]{0,199}");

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
        if (description.length() > DESCRIPTION_MAX_LENGTH) {
            throw new DomainValidationException("설명은 " + DESCRIPTION_MAX_LENGTH + "자까지입니다.");
        }
        if (sortOrder < 0 || sortOrder > MAX_SORT_ORDER) {
            throw new DomainValidationException("순서는 0~" + MAX_SORT_ORDER + "이어야 합니다.");
        }
        if (startsAt == null || endsAt == null || !startsAt.isBefore(endsAt)) {
            throw new DomainValidationException("시작은 끝보다 앞이어야 합니다.");
        }
        if (placement == Placement.EVENT && (linkPath != null || tone != null)) {
            throw new DomainValidationException("이벤트에는 주소와 배경색을 두지 않습니다.");
        }
        if (placement == Placement.HOME_BANNER) {
            if (couponId != null) {
                throw new DomainValidationException("배너에는 쿠폰을 연결할 수 없습니다.");
            }
            if (tone == null) {
                throw new DomainValidationException("배너 배경색이 필요합니다.");
            }
            if (linkPath == null || !LINK_PATH.matcher(linkPath).matches()) {
                throw new DomainValidationException("배너 주소는 /로 시작하는 이 사이트의 경로여야 합니다.");
            }
        }
    }
}
