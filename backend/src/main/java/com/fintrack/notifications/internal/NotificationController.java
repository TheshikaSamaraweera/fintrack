package com.fintrack.notifications.internal;

import com.fintrack.identity.CurrentUser;
import com.fintrack.notifications.NotificationType;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ValidationFailedException;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
class NotificationController {

    static final int DEFAULT_LIMIT = 30;
    static final int MAX_LIMIT = 100;

    private final NotificationStore store;
    private final Clock clock;

    NotificationController(NotificationStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    record NotificationView(UUID id, NotificationType type, String title, String body, String link, boolean read,
                            Instant createdAt) {
    }

    record NotificationPage(List<NotificationView> items, int unreadCount, String nextCursor) {
    }

    @GetMapping
    @Transactional(readOnly = true)
    NotificationPage list(@RequestParam(required = false) Integer limit,
                          @RequestParam(required = false) String cursor) {
        UUID userId = CurrentUser.require();
        int size = limit == null ? DEFAULT_LIMIT : limit;
        if (size < 1 || size > MAX_LIMIT) {
            throw new ValidationFailedException(Map.of("limit", "Must be 1–" + MAX_LIMIT));
        }
        List<NotificationStore.Notification> rows = store.page(userId, decode(cursor), size + 1);
        boolean more = rows.size() > size;
        List<NotificationStore.Notification> page = more ? rows.subList(0, size) : rows;
        String next = more ? encode(page.get(page.size() - 1)) : null;
        return new NotificationPage(page.stream().map(n -> new NotificationView(n.id(), n.type(), n.title(), n.body(),
                n.link(), n.readAt() != null, n.createdAt())).toList(), store.unreadCount(userId), next);
    }

    @PostMapping("/{id}/read")
    @Transactional
    ResponseEntity<Void> read(@PathVariable UUID id) {
        if (!store.markRead(CurrentUser.require(), id, clock.instant())) {
            throw ApiException.notFound("Notification not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/read-all")
    @Transactional
    ResponseEntity<Void> readAll() {
        store.markAllRead(CurrentUser.require(), clock.instant());
        return ResponseEntity.noContent().build();
    }

    private static String encode(NotificationStore.Notification n) {
        String raw = n.createdAt().toString() + "|" + n.id();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static NotificationStore.Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|");
            return new NotificationStore.Cursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
        } catch (RuntimeException e) {
            throw new ValidationFailedException(Map.of("cursor", "Invalid cursor"));
        }
    }
}
