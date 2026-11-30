package com.fintrack.budgeting;

import com.fintrack.budgeting.internal.PeriodProcessor;
import com.fintrack.budgeting.internal.UserWriteLock;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.BusinessDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/**
 * The single entry point for period processing (SPEC §7.3). Closes every day and month that has ended
 * in the user's time zone and hasn't been closed yet, oldest first.
 *
 * <p>Called from the lazy catch-up interceptor, the hourly {@code /internal/jobs/tick}, and before every
 * ledger write. Safe to call concurrently and repeatedly: a per-user Postgres advisory lock serializes runs,
 * and every unit of work is claimed in {@code job_run} in the same transaction.
 */
@Service
public class JobRunner {

    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);

    private final ProfileApi profiles;
    private final UserWriteLock locks;
    private final PeriodProcessor processor;

    JobRunner(ProfileApi profiles, UserWriteLock locks, PeriodProcessor processor) {
        this.profiles = profiles;
        this.locks = locks;
        this.processor = processor;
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
        if (!locks.tryLock(userId)) {
            log.debug("Job run already in progress for a user; skipping");
            return new Result(userId, Outcome.LOCKED, null, 0);
        }
        BusinessDate today = BusinessDate.of(now, zone.get());
        int executed = processor.catchUp(userId, zone.get(), today.value());
        executed += processor.sendReminders(userId, zone.get(), today.value());
        return new Result(userId, Outcome.RAN, today, executed);
    }
}
