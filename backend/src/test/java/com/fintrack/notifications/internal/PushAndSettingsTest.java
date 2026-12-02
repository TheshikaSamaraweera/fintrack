package com.fintrack.notifications.internal;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.security.KeyPair;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.15 Web Push and §4.17 notification preferences (push services replaced by a recorder). */
class PushAndSettingsTest extends IntegrationTest {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    @Autowired
    RecordingPushTransport push;

    @BeforeEach
    void reset() {
        push.sent.clear();
        push.status = 201;
    }

    @Test
    void subscribesAndPushesNewNotificationsWithVapid() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        var config = user.ok("/api/v1/push/config");
        assertThat((Boolean) config.read("$.enabled")).isTrue();
        assertThat((String) config.read("$.publicKey")).startsWith("BKH6Jn");

        String endpoint = "https://fcm.googleapis.com/fcm/send/abc123";
        expect(user.post("/api/v1/push-subscriptions", subscription("http://evil.example/push")), 400);
        expect(user.post("/api/v1/push-subscriptions", subscription("https://169.254.169.254/latest")), 400);
        expect(user.post("/api/v1/push-subscriptions", "{\"endpoint\":\"" + endpoint
                + "\",\"keys\":{\"p256dh\":\"short\",\"auth\":\"x\"}}"), 400);
        expect(user.post("/api/v1/push-subscriptions", subscription(endpoint)), 201);
        expect(user.post("/api/v1/push-subscriptions", subscription(endpoint)), 201); // re-subscribe: same row
        assertThat((Integer) user.ok("/api/v1/notification-settings").read("$.devices")).isEqualTo(1);

        String acc = user.account("Daily", "SPENDING");
        user.limit(acc, "100.00");
        user.expense(acc, "150.00", null);
        assertThat(push.sent).hasSize(1);
        var sent = push.sent.get(0);
        assertThat(sent.endpoint().toString()).isEqualTo(endpoint);
        assertThat(sent.headers()).containsEntry("Content-Encoding", "aes128gcm").containsEntry("TTL", "86400");
        assertThat(sent.headers().get("Authorization")).startsWith("vapid t=").endsWith(", k=" +
                config.read("$.publicKey"));
        assertThat(sent.body().length).isGreaterThan(86 + 16);

        assertThat((Integer) expect(user.post("/api/v1/push/test", null), 200).read("$.sent")).isEqualTo(1);

        // The push service says the subscription is gone: it is removed.
        push.status = 410;
        user.expense(acc, "10.00", "2026-11-23T10:00:00+05:30");
        clock.set(Instant.parse("2026-11-25T06:00:00Z"));
        user.expense(acc, "150.00", null);
        assertThat((Integer) user.ok("/api/v1/notification-settings").read("$.devices")).isZero();
    }

    @Test
    void pushTypesAndUnsubscribe() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String endpoint = "https://web.push.apple.com/QGuQyavXutnMH";
        expect(user.post("/api/v1/push-subscriptions", subscription(endpoint)), 201);
        var defaults = user.ok("/api/v1/notification-settings");
        assertThat((Integer) defaults.read("$.eveningHour")).isEqualTo(20);
        assertThat((List<?>) defaults.read("$.pushTypes")).hasSize(10);

        var saved = expect(user.put("/api/v1/notification-settings",
                "{\"eveningHour\":null,\"pushTypes\":[\"GOAL_MILESTONE\"]}"), 200);
        assertThat((Object) saved.read("$.eveningHour")).isNull();
        expect(user.put("/api/v1/notification-settings", "{\"eveningHour\":24,\"pushTypes\":[]}"), 400);
        expect(user.put("/api/v1/notification-settings", "{\"eveningHour\":20,\"pushTypes\":[\"NOPE\"]}"), 400);

        String acc = user.account("Daily", "SPENDING");
        user.limit(acc, "100.00");
        user.expense(acc, "150.00", null);
        assertThat(user.notificationTypes()).as("still in-app").containsExactly("LIMIT_EXCEEDED");
        assertThat(push.sent).as("but not pushed").isEmpty();

        expect(user.deleteJson("/api/v1/push-subscriptions", json("endpoint", endpoint)), 204);
        assertThat((Integer) user.ok("/api/v1/notification-settings").read("$.devices")).isZero();
    }

    @Test
    void eveningReminderOnceAfterTheHourUnlessSomethingWasLogged() throws Exception {
        TestUser idle = TestUser.onboarded(mvc, "Asia/Colombo");
        idle.account("Daily", "SPENDING");
        TestUser busy = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = busy.account("Daily", "SPENDING");
        busy.expense(acc, "10.00", null);
        TestUser off = TestUser.onboarded(mvc, "Asia/Colombo");
        off.account("Daily", "SPENDING");
        expect(off.put("/api/v1/notification-settings", "{\"eveningHour\":null,\"pushTypes\":[]}"), 200);

        clock.set(Instant.parse("2026-11-24T14:29:00Z")); // 19:59 in Colombo
        idle.tick();
        assertThat(idle.notificationTypes()).isEmpty();

        clock.set(Instant.parse("2026-11-24T14:30:00Z")); // 20:00
        idle.tick();
        idle.tick();
        assertThat(idle.notificationTypes()).containsExactly("EVENING_REMINDER");
        assertThat((String) idle.ok("/api/v1/notifications").read("$.items[0].link")).isEqualTo("/?add=1");
        assertThat(busy.notificationTypes()).isEmpty();
        assertThat(off.notificationTypes()).isEmpty();
    }

    private static String subscription(String endpoint) throws Exception {
        KeyPair ua = WebPushCrypto.generateKeyPair();
        return "{\"endpoint\":\"" + endpoint + "\",\"keys\":{\"p256dh\":\""
                + B64.encodeToString(WebPushCrypto.publicKeyBytes(ua)) + "\",\"auth\":\""
                + B64.encodeToString(new byte[16]) + "\"}}";
    }
}
