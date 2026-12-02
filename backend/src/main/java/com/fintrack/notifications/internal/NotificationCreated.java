package com.fintrack.notifications.internal;

import com.fintrack.notifications.NotificationType;

import java.util.UUID;

/** A new in-app notification was stored; sent as push after the transaction commits. */
record NotificationCreated(UUID id, UUID userId, NotificationType type, String title, String body, String link) {
}
