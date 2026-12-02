package com.fintrack.notifications.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.Signature;
import java.time.Clock;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sends each new notification as Web Push to the user's subscriptions (SPEC §4.15), after the transaction that
 * created it commits. A failed push never fails the business action: the notification is in-app either way.
 * Subscriptions the push service reports gone (404/410) are deleted.
 */
@Component
class PushSender {

    private static final Logger log = LoggerFactory.getLogger(PushSender.class);
    private static final Base64.Decoder B64 = Base64.getUrlDecoder();
    private static final long JWT_LIFETIME_SECONDS = 12 * 60 * 60;
    static final String TTL_SECONDS = "86400";

    /** Push services browsers use. Anything else is refused, so an endpoint can't make the API call arbitrary hosts. */
    private static final List<String> ALLOWED_HOST_SUFFIXES = List.of("fcm.googleapis.com", ".push.services.mozilla.com",
            ".push.apple.com", ".notify.windows.com");

    private final PushProperties properties;
    private final PushSubscriptionStore subscriptions;
    private final NotificationSettingsStore settings;
    private final PushTransport transport;
    private final ObjectMapper json;
    private final Clock clock;
    private final KeyPair vapid;
    private final String vapidPublicKey;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    PushSender(PushProperties properties, PushSubscriptionStore subscriptions, NotificationSettingsStore settings,
               PushTransport transport, ObjectMapper json, Clock clock) throws GeneralSecurityException {
        this.properties = properties;
        this.subscriptions = subscriptions;
        this.settings = settings;
        this.transport = transport;
        this.json = json;
        this.clock = clock;
        if (properties.enabled()) {
            this.vapidPublicKey = properties.vapidPublicKey().strip();
            this.vapid = WebPushCrypto.keyPair(B64.decode(vapidPublicKey), B64.decode(properties.vapidPrivateKey().strip()));
            selfCheck(vapid);
            log.info("Web Push enabled");
        } else {
            this.vapidPublicKey = null;
            this.vapid = null;
            log.info("Web Push disabled: no VAPID keys configured");
        }
    }

    boolean enabled() {
        return vapid != null;
    }

    String publicKey() {
        return vapidPublicKey;
    }

    static boolean allowedEndpoint(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            return "https".equals(uri.getScheme()) && uri.getPort() == -1 && uri.getUserInfo() == null
                    && ALLOWED_HOST_SUFFIXES.stream().anyMatch(s -> s.startsWith(".") ? host.endsWith(s) : host.equals(s));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void on(NotificationCreated n) {
        if (!enabled()) {
            return;
        }
        if (properties.async()) {
            executor.execute(() -> deliver(n));
        } else {
            deliver(n);
        }
    }

    /** "Notifications are on": lets the user check push end to end. @return subscriptions it was sent to */
    int sendTest(UUID userId) {
        return deliver(new NotificationCreated(UUID.randomUUID(), userId, null, "Notifications are on",
                "FinTrack can now reach this device.", "/settings"));
    }

    private int deliver(NotificationCreated n) {
        if (!enabled()) {
            return 0;
        }
        try {
            if (n.type() != null && !settings.get(n.userId()).pushTypes().contains(n.type())) {
                return 0;
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", n.id().toString());
            payload.put("type", n.type() == null ? "TEST" : n.type().name());
            payload.put("title", n.title());
            payload.put("body", n.body());
            payload.put("link", n.link() == null ? "/" : n.link());
            byte[] plaintext = json.writeValueAsBytes(payload);
            int sent = 0;
            for (PushSubscriptionStore.Subscription s : subscriptions.forUser(n.userId())) {
                if (send(s, plaintext)) {
                    sent++;
                }
            }
            return sent;
        } catch (Exception e) {
            log.warn("Push delivery failed: {}", e.toString());
            return 0;
        }
    }

    private boolean send(PushSubscriptionStore.Subscription s, byte[] plaintext) {
        try {
            if (!allowedEndpoint(s.endpoint())) {
                subscriptions.deleteById(s.id());
                return false;
            }
            URI endpoint = URI.create(s.endpoint());
            String audience = endpoint.getScheme() + "://" + endpoint.getHost();
            String jwt = WebPushCrypto.vapidJwt(vapid, audience, properties.subject(),
                    clock.instant().getEpochSecond() + JWT_LIFETIME_SECONDS);
            byte[] body = WebPushCrypto.encrypt(plaintext, B64.decode(s.p256dh()), B64.decode(s.auth()));
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("TTL", TTL_SECONDS);
            headers.put("Urgency", "normal");
            headers.put("Content-Encoding", "aes128gcm");
            headers.put("Content-Type", "application/octet-stream");
            headers.put("Authorization", "vapid t=" + jwt + ", k=" + vapidPublicKey);
            int status = transport.send(endpoint, headers, body);
            if (status == 404 || status == 410) {
                subscriptions.deleteById(s.id());
                return false;
            }
            if (status >= 200 && status < 300) {
                subscriptions.markSuccess(s.id(), clock.instant());
                return true;
            }
            log.warn("Push service answered {} for host {}", status, endpoint.getHost());
            return false;
        } catch (Exception e) {
            log.warn("Push to one subscription failed: {}", e.toString());
            return false;
        }
    }

    /** Fails startup on a broken key pair, and proves EC/AES work in the native image (run by the CI smoke test). */
    private static void selfCheck(KeyPair vapid) throws GeneralSecurityException {
        String jwt = WebPushCrypto.vapidJwt(vapid, "https://fcm.googleapis.com", "mailto:check@fintrack.invalid", 0);
        int dot = jwt.lastIndexOf('.');
        Signature verify = Signature.getInstance("SHA256withECDSAinP1363Format");
        verify.initVerify(vapid.getPublic());
        verify.update(jwt.substring(0, dot).getBytes(StandardCharsets.US_ASCII));
        if (!verify.verify(B64.decode(jwt.substring(dot + 1)))) {
            throw new IllegalStateException("VAPID_PUBLIC_KEY doesn't match VAPID_PRIVATE_KEY");
        }
        KeyPair ua = WebPushCrypto.generateKeyPair();
        WebPushCrypto.encrypt(new byte[]{1}, WebPushCrypto.publicKeyBytes(ua), new byte[16]);
    }
}
