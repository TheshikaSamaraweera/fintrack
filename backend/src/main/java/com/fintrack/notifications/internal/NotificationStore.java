package com.fintrack.notifications.internal;

import com.fintrack.notifications.NotificationType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
class NotificationStore {

    /** @param link where tapping it goes in the app (relative path), or null */
    record Notification(UUID id, UUID userId, NotificationType type, String title, String body, String link,
                        Instant readAt, Instant createdAt) {
    }

    record Cursor(Instant createdAt, UUID id) {
    }

    private static final RowMapper<Notification> MAPPER = (rs, i) -> new Notification(rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class), NotificationType.valueOf(rs.getString("type")), rs.getString("title"),
            rs.getString("body"), rs.getString("link"),
            rs.getTimestamp("read_at") == null ? null : rs.getTimestamp("read_at").toInstant(),
            rs.getTimestamp("created_at").toInstant());

    private final JdbcTemplate jdbc;

    NotificationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false if a notification with this dedupe key already exists for the user */
    boolean insertIfAbsent(Notification n, String dedupeKey) {
        return jdbc.update("""
                        insert into notification (id, user_id, type, title, body, payload, dedupe_key, created_at)
                        values (?, ?, ?, ?, ?, jsonb_build_object('link', ?::text), ?, ?)
                        on conflict (user_id, dedupe_key) do nothing
                        """, n.id(), n.userId(), n.type().name(), n.title(), n.body(), n.link(), dedupeKey,
                Timestamp.from(n.createdAt())) == 1;
    }

    List<Notification> page(UUID userId, Cursor after, int limit) {
        StringBuilder sql = new StringBuilder("""
                select id, user_id, type, title, body, payload ->> 'link' as link, read_at, created_at
                from notification where user_id = ?""");
        List<Object> args = new ArrayList<>(List.of(userId));
        if (after != null) {
            sql.append(" and (created_at, id) < (?, ?)");
            args.add(Timestamp.from(after.createdAt()));
            args.add(after.id());
        }
        sql.append(" order by created_at desc, id desc limit ?");
        args.add(limit);
        return jdbc.query(sql.toString(), MAPPER, args.toArray());
    }

    int unreadCount(UUID userId) {
        Integer n = jdbc.queryForObject("select count(*) from notification where user_id = ? and read_at is null",
                Integer.class, userId);
        return n == null ? 0 : n;
    }

    /** @return false if no such notification for this user */
    boolean markRead(UUID userId, UUID id, Instant now) {
        return jdbc.update("update notification set read_at = coalesce(read_at, ?) where id = ? and user_id = ?",
                Timestamp.from(now), id, userId) == 1;
    }

    void markAllRead(UUID userId, Instant now) {
        jdbc.update("update notification set read_at = ? where user_id = ? and read_at is null", Timestamp.from(now),
                userId);
    }
}
