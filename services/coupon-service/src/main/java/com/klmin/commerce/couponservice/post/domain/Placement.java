package com.klmin.commerce.couponservice.post.domain;

/** 게시물이 보일 자리 (ADR 0059) */
public enum Placement {
    /** 이벤트 화면. 쿠폰을 연결하면 받기 버튼이 나온다 */
    EVENT,
    /** 홈 위쪽. 누르면 linkPath 로 간다 */
    HOME_BANNER
}
