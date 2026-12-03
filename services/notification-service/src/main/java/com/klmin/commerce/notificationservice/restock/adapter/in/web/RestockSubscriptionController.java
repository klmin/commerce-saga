package com.klmin.commerce.notificationservice.restock.adapter.in.web;

import com.klmin.commerce.notificationservice.CurrentUserId;
import com.klmin.commerce.notificationservice.restock.application.RestockSubscriptionRejectedException;
import com.klmin.commerce.notificationservice.restock.application.port.in.RestockSubscriptionUseCase;
import com.klmin.commerce.notificationservice.restock.application.port.in.RestockSubscriptionUseCase.SubscribeResult;
import com.klmin.commerce.notificationservice.restock.application.port.in.RestockSubscriptionUseCase.Subscription;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 재입고 알림 신청 (ADR 0026, Gateway {@code /api/notifications/**}, 로그인 필요). 사용자는 JWT sub 이고 경로·본문으로
 * 사용자 id 를 받지 않는다. 신청·취소는 늘 내 것만이라 남의 신청을 볼 방법이 없다
 */
@RestController
@RequestMapping("/notifications/restock-subscriptions")
class RestockSubscriptionController {

    private final RestockSubscriptionUseCase useCase;

    RestockSubscriptionController(RestockSubscriptionUseCase useCase) {
        this.useCase = useCase;
    }

    /** 새로 신청하면 201, 이미 신청돼 있으면 그 신청을 200 (멱등) */
    @PostMapping
    ResponseEntity<Subscription> subscribe(@CurrentUserId UUID userId,
                                           @RequestBody @Validated SubscribeRequest request) {
        SubscribeResult result = useCase.subscribe(userId, request.productId());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.subscription());
    }

    /** 내 신청 취소. 신청이 없어도 204 (멱등) */
    @DeleteMapping("/{productId}")
    ResponseEntity<Void> cancel(@CurrentUserId UUID userId, @PathVariable UUID productId) {
        useCase.cancel(userId, productId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    List<Subscription> mySubscriptions(@CurrentUserId UUID userId) {
        return useCase.mySubscriptions(userId);
    }

    @ExceptionHandler(RestockSubscriptionRejectedException.class)
    ProblemDetail rejected(RestockSubscriptionRejectedException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        body.setProperty("reason", e.reason().name());
        return body;
    }

    record SubscribeRequest(@NotNull UUID productId) {
    }
}
