package com.fintrack.budgeting;

import java.time.ZonedDateTime;
import java.util.UUID;

/**
 * Time-based work that runs on every {@link JobRunner} pass (hourly tick and lazy catch-up), after day and
 * month closes: due bills, the evening reminder, FD maturity reminders. Implemented by higher modules so
 * budgeting can drive them without depending on them. Implementations must be idempotent (each keeps its own
 * unique key) and must only act on things that are due at {@code now} in the user's time zone.
 */
public interface DailyStep {

    /** @return the number of units of work done (0 when nothing was due) */
    int run(UUID userId, ZonedDateTime now);
}
