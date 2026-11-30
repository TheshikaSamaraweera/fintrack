package com.fintrack.insights.internal;

import com.fintrack.insights.SummaryScope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Derived, rebuildable JSON snapshots of week/month summaries. */
@Repository
class SummaryStore {

    record Key(SummaryScope scope, UUID accountId, LocalDate start) {
    }

    private final JdbcTemplate jdbc;

    SummaryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void upsert(UUID userId, SummaryScope scope, UUID accountId, LocalDate start, LocalDate end, String json,
                Instant now) {
        jdbc.update("""
                        insert into period_summary (id, user_id, scope, account_id, start_date, end_date, payload, created_at)
                        values (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                        on conflict (user_id, scope, coalesce(account_id, '00000000-0000-0000-0000-000000000000'::uuid),
                                     start_date)
                        do update set end_date = excluded.end_date, payload = excluded.payload,
                                      created_at = excluded.created_at
                        """, UUID.randomUUID(), userId, scope.name(), accountId, Date.valueOf(start), Date.valueOf(end),
                json, Timestamp.from(now));
    }

    Optional<String> find(UUID userId, SummaryScope scope, UUID accountId, LocalDate start) {
        return jdbc.query("""
                        select payload::text from period_summary
                        where user_id = ? and scope = ? and start_date = ?
                          and account_id is not distinct from ?::uuid
                        """, (rs, i) -> rs.getString(1), userId, scope.name(), Date.valueOf(start), accountId)
                .stream().findFirst();
    }

    /** Snapshots whose range contains {@code date} (to rebuild after a past edit). */
    List<Key> covering(UUID userId, LocalDate date) {
        return jdbc.query("""
                        select scope, account_id, start_date from period_summary
                        where user_id = ? and ? between start_date and end_date
                        """, (rs, i) -> new Key(SummaryScope.valueOf(rs.getString(1)), rs.getObject(2, UUID.class),
                        rs.getDate(3).toLocalDate()), userId, Date.valueOf(date));
    }
}
