package com.fintrack.notifications.internal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
class PushSubscriptionStore {

    record Subscription(UUID id, UUID userId, String endpoint, String p256dh, String auth) {
    }

    private final JdbcTemplate jdbc;

    PushSubscriptionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One row per endpoint: a browser re-subscribing (or switching user) replaces its old row. */
    void upsert(UUID userId, String endpoint, String p256dh, String auth, Instant now) {
        jdbc.update("""
                insert into push_subscription (id, user_id, endpoint, p256dh, auth, created_at)
                values (?, ?, ?, ?, ?, ?)
                on conflict (endpoint) do update set user_id = excluded.user_id, p256dh = excluded.p256dh,
                    auth = excluded.auth, created_at = excluded.created_at, last_success_at = null
                """, UUID.randomUUID(), userId, endpoint, p256dh, auth, Timestamp.from(now));
    }

    boolean delete(UUID userId, String endpoint) {
        return jdbc.update("delete from push_subscription where user_id = ? and endpoint = ?", userId, endpoint) == 1;
    }

    void deleteById(UUID id) {
        jdbc.update("delete from push_subscription where id = ?", id);
    }

    void markSuccess(UUID id, Instant now) {
        jdbc.update("update push_subscription set last_success_at = ? where id = ?", Timestamp.from(now), id);
    }

    List<Subscription> forUser(UUID userId) {
        return jdbc.query("select id, user_id, endpoint, p256dh, auth from push_subscription where user_id = ?",
                (rs, i) -> new Subscription(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getString(4), rs.getString(5)), userId);
    }

    int count(UUID userId) {
        Integer n = jdbc.queryForObject("select count(*) from push_subscription where user_id = ?", Integer.class,
                userId);
        return n == null ? 0 : n;
    }
}
