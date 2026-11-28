package com.fintrack.budgeting.internal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

/**
 * Idempotency log for scheduled work. A unit of work is identified by (job, user, runKey),
 * e.g. ("DAY_CLOSE", user, "2026-11-24"). Claim it in the same transaction as the work;
 * if the work rolls back, the claim rolls back too.
 */
@Component
public class JobRunLog {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    JobRunLog(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** @return true if this call claimed the unit; false if it was already done. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean tryClaim(String job, UUID userId, String runKey) {
        int inserted = jdbc.update("""
                insert into job_run (job, user_id, run_key, completed_at)
                values (?, ?, ?, ?)
                on conflict (job, user_id, run_key) do nothing
                """, job, userId, runKey, Timestamp.from(clock.instant()));
        return inserted == 1;
    }
}
