package com.fintrack.notifications.internal;

import com.fintrack.notifications.NotificationType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Repository
class NotificationSettingsStore {

    static final int DEFAULT_EVENING_HOUR = 20;

    /** @param eveningHour local hour 0–23, or null for no evening reminder */
    record Settings(Integer eveningHour, Set<NotificationType> pushTypes) {

        static Settings defaults() {
            return new Settings(DEFAULT_EVENING_HOUR, EnumSet.allOf(NotificationType.class));
        }
    }

    private final JdbcTemplate jdbc;

    NotificationSettingsStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Settings get(UUID userId) {
        return jdbc.query("select evening_hour, push_types from notification_settings where user_id = ?", (rs, i) -> {
            Integer hour = (Integer) rs.getObject(1);
            Array array = rs.getArray(2);
            Set<NotificationType> types = EnumSet.noneOf(NotificationType.class);
            for (Object name : (Object[]) array.getArray()) {
                try {
                    types.add(NotificationType.valueOf(name.toString()));
                } catch (IllegalArgumentException ignored) {
                    // a type that no longer exists
                }
            }
            return new Settings(hour, types);
        }, userId).stream().findFirst().orElseGet(Settings::defaults);
    }

    void save(UUID userId, Settings s) {
        String[] types = s.pushTypes().stream().map(Enum::name).sorted().toArray(String[]::new);
        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    insert into notification_settings (user_id, evening_hour, push_types) values (?, ?, ?)
                    on conflict (user_id) do update set evening_hour = excluded.evening_hour,
                        push_types = excluded.push_types
                    """);
            ps.setObject(1, userId);
            ps.setObject(2, s.eveningHour());
            ps.setArray(3, con.createArrayOf("varchar", types));
            return ps;
        });
    }
}
