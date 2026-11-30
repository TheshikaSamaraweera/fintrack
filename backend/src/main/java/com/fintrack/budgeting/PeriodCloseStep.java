package com.fintrack.budgeting;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Work that runs when a day or week ends in the user's time zone. Implemented by other modules (insights
 * writes day results and summaries) so budgeting's {@link JobRunner} can drive it without depending on them.
 * Implementations must be idempotent: each unit is closed once, but may be recomputed later.
 */
public interface PeriodCloseStep {

    void closeDay(UUID userId, LocalDate date);

    /** The 7 days from {@code weekStart} have all closed (the user's week start, SPEC §4.10). */
    default void closeWeek(UUID userId, LocalDate weekStart) {
    }
}
