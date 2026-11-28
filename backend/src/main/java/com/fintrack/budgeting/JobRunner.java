package com.fintrack.budgeting;

import com.fintrack.budgeting.internal.JobRunLog;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.BusinessDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/**
 * The single entry point for period processing (SPEC §7.3). Closes every day/week/month
 * that has ended in the user's time zone and hasn't been closed yet, oldest first.
 *
 * <p>Called from the lazy catch-up interceptor and the hourly {@code /internal/jobs/tick}.
 * Safe to call concurrently and repeatedly: a per-user Postgres advisory lock serializes
 * runs, and every unit of work is claimed in {@code job_run} in the same transaction.
 *
 * <p>Phase 0: the runner, locking and idempotency log exist; day/week/month close units
 * are added in Phase 1 and 2.
 */
@Service
public class JobRunner {

    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);

    private final ProfileApi profiles;
    private final JdbcTemplate jdbc;
    private final JobRunLog jobRunLog;

    JobRunner(ProfileApi profiles, JdbcTemplate jdbc, JobRunLog jobRunLog) {
        this.profiles = profiles;
        this.jdbc = jdbc;
        this.jobRunLog = jobRunLog;
    }

    public enum Outcome { RAN, LOCKED, NOT_ONBOARDED }

    public record Result(UUID userId, Outcome outcome, BusinessDate today, int unitsExecuted) {
    }

    @Transactional
    public Result runDueFor(UUID userId, Instant now) {
        Optional<ZoneId> zone = profiles.timeZoneOf(userId);
        if (zone.isEmpty()) {
            return new Result(userId, Outcome.NOT_ONBOARDED, null, 0);
        }
        if (!tryLockUser(userId)) {
            log.debug("Job run already in progress for a user; skipping");
            return new Result(userId, Outcome.LOCKED, null, 0);
        }
        BusinessDate today = BusinessDate.of(now, zone.get());
        int executed = 0;
        // Phase 1+: for each ended-but-unclosed day/week/month (oldest first):
        //   if (jobRunLog.tryClaim("DAY_CLOSE", userId, date.toString())) { close...; executed++; }
        return new Result(userId, Outcome.RAN, today, executed);
    }

    /** Transaction-scoped, so it works through a transaction-mode connection pooler and auto-releases. */
    private boolean tryLockUser(UUID userId) {
        long key = userId.getMostSignificantBits() ^ userId.getLeastSignificantBits();
        Boolean locked = jdbc.queryForObject("select pg_try_advisory_xact_lock(?)", Boolean.class, key);
        return Boolean.TRUE.equals(locked);
    }
}
