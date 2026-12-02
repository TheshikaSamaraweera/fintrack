package com.fintrack.notifications.internal;

import com.fintrack.identity.CurrentUser;
import com.fintrack.notifications.NotificationType;
import com.fintrack.shared.Validation;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Web Push subscriptions and notification preferences (SPEC §4.15, §4.17). */
@RestController
class PushController {

    static final int MAX_SUBSCRIPTIONS = 10;

    private final PushSender sender;
    private final PushSubscriptionStore subscriptions;
    private final NotificationSettingsStore settings;
    private final Clock clock;

    PushController(PushSender sender, PushSubscriptionStore subscriptions, NotificationSettingsStore settings,
                   Clock clock) {
        this.sender = sender;
        this.subscriptions = subscriptions;
        this.settings = settings;
        this.clock = clock;
    }

    record PushConfig(boolean enabled, String publicKey) {
    }

    record Keys(String p256dh, String auth) {
    }

    /** The browser's {@code PushSubscription.toJSON()}. */
    record SubscriptionRequest(String endpoint, Keys keys) {
    }

    record UnsubscribeRequest(String endpoint) {
    }

    record SettingsView(Integer eveningHour, List<NotificationType> pushTypes, int devices) {
    }

    record SettingsRequest(Integer eveningHour, List<String> pushTypes) {
    }

    record TestResult(int sent) {
    }

    @GetMapping("/api/v1/push/config")
    PushConfig config() {
        CurrentUser.require();
        return new PushConfig(sender.enabled(), sender.publicKey());
    }

    @PostMapping("/api/v1/push-subscriptions")
    @Transactional
    ResponseEntity<Void> subscribe(@RequestBody SubscriptionRequest request) {
        UUID userId = CurrentUser.require();
        Validation v = new Validation();
        String endpoint = v.requiredText("endpoint", request.endpoint(), 1000);
        if (endpoint != null && !PushSender.allowedEndpoint(endpoint)) {
            v.reject("endpoint", "Not a supported push service");
        }
        Keys keys = request.keys() == null ? new Keys(null, null) : request.keys();
        String p256dh = key(v, "keys.p256dh", keys.p256dh(), 65);
        String auth = key(v, "keys.auth", keys.auth(), 16);
        if (endpoint != null && subscriptions.count(userId) >= MAX_SUBSCRIPTIONS
                && subscriptions.forUser(userId).stream().noneMatch(s -> s.endpoint().equals(endpoint))) {
            v.reject("endpoint", "Too many devices; turn notifications off on one first");
        }
        v.throwIfInvalid();
        subscriptions.upsert(userId, endpoint, p256dh, auth, clock.instant());
        return ResponseEntity.status(201).build();
    }

    @DeleteMapping("/api/v1/push-subscriptions")
    @Transactional
    ResponseEntity<Void> unsubscribe(@RequestBody UnsubscribeRequest request) {
        if (request.endpoint() != null) {
            subscriptions.delete(CurrentUser.require(), request.endpoint().strip());
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/push/test")
    TestResult test() {
        return new TestResult(sender.sendTest(CurrentUser.require()));
    }

    @GetMapping("/api/v1/notification-settings")
    @Transactional(readOnly = true)
    SettingsView settings() {
        UUID userId = CurrentUser.require();
        return view(userId, settings.get(userId));
    }

    /** {@code eveningHour} null turns the evening reminder off. */
    @PutMapping("/api/v1/notification-settings")
    @Transactional
    SettingsView update(@RequestBody SettingsRequest request) {
        UUID userId = CurrentUser.require();
        Validation v = new Validation();
        if (request.eveningHour() != null && (request.eveningHour() < 0 || request.eveningHour() > 23)) {
            v.reject("eveningHour", "Must be 0–23, or empty for no reminder");
        }
        Set<NotificationType> types = EnumSet.noneOf(NotificationType.class);
        if (request.pushTypes() == null) {
            v.reject("pushTypes", "Required");
        } else {
            for (String raw : request.pushTypes()) {
                NotificationType type = v.enumValue("pushTypes", NotificationType.class, raw, null);
                if (type != null) {
                    types.add(type);
                }
            }
        }
        v.throwIfInvalid();
        NotificationSettingsStore.Settings saved = new NotificationSettingsStore.Settings(request.eveningHour(), types);
        settings.save(userId, saved);
        return view(userId, saved);
    }

    private SettingsView view(UUID userId, NotificationSettingsStore.Settings s) {
        return new SettingsView(s.eveningHour(), s.pushTypes().stream().sorted().toList(), subscriptions.count(userId));
    }

    private static String key(Validation v, String field, String raw, int bytes) {
        String value = v.requiredText(field, raw, 200);
        if (value == null) {
            return null;
        }
        try {
            if (Base64.getUrlDecoder().decode(value.replace('+', '-').replace('/', '_').replace("=", "")).length
                    != bytes) {
                v.reject(field, "Unexpected key length");
                return null;
            }
        } catch (IllegalArgumentException e) {
            v.reject(field, "Not base64url");
            return null;
        }
        return value.replace('+', '-').replace('/', '_').replace("=", "");
    }
}
