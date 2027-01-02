package com.klmin.commerce.notificationservice;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 본인 알림 목록 (최신순, 커서 페이징)과 읽음 표시 (ADR 0026 7절). 경로에 사용자 ID 를 받지 않아 남의 알림을 보거나 바꿀 방법이 없다 */
@RestController
@RequestMapping("/notifications")
class NotificationController {

    private final NotificationRepository repository;
    private final Clock clock;

    NotificationController(NotificationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** before = 앞 페이지 마지막 알림 id (UUIDv7 이라 id 순 = 시간 순). UUID 가 아니면 400 */
    @GetMapping("/me")
    List<NotificationRepository.Notification> myNotifications(
            @CurrentUserId UUID userId,
            @RequestParam(required = false) UUID before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(NotificationRepository.MAX_PAGE_SIZE) int size) {
        return repository.findByUser(userId, before, size);
    }

    @GetMapping("/me/unread-count")
    UnreadCount unreadCount(@CurrentUserId UUID userId) {
        return new UnreadCount(repository.countUnread(userId));
    }

    /** 이미 읽은 알림도 204 (멱등). 없거나 남의 알림이면 둘을 구분하지 않고 404 */
    @PutMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@CurrentUserId UUID userId, @PathVariable UUID id) {
        if (!repository.markRead(userId, id, clock.instant())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "알림을 찾을 수 없습니다.");
        }
    }

    /** 모두 읽음. 화면에 보인 가장 최근 알림(lastId)까지만 바꿔, 그사이 새로 온 알림은 안 읽음으로 남는다 */
    @PutMapping("/me/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markAllRead(@CurrentUserId UUID userId, @RequestParam UUID lastId) {
        repository.markReadUpTo(userId, lastId, clock.instant());
    }

    record UnreadCount(long count) {}
}
