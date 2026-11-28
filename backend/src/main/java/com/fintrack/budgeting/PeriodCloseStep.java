package com.fintrack.budgeting;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Work that runs when a day ends in the user's time zone. Implemented by other modules (insights
 * writes day results) so budgeting's {@link JobRunner} can drive it without depending on them.
 * Implementations must be idempotent: the date is closed once, but may be recomputed later.
 */
public interface PeriodCloseStep {

    void closeDay(UUID userId, LocalDate date);
}
