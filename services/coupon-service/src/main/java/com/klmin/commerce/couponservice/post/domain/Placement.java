package com.klmin.commerce.couponservice.post.domain;

/** 게시물이 보일 자리 (ADR 0059) */
public enum Placement {
    /** 이벤트 화면. 쿠폰을 연결하면 받기 버튼이 나온다 */
    EVENT,
    /** 홈 위쪽. 누르면 linkPath 로 간다 */
    HOME_BANNER,
    /** 공지사항 화면. 가장 앞의 것은 홈 위쪽에도 한 줄로 보인다 */
    NOTICE,
    /** 홈을 열면 뜨는 창. linkPath 가 있으면 자세히 보기 버튼이 나온다 */
    POPUP
}
