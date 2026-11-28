package com.fintrack.budgeting;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;
import java.util.UUID;

/** What other modules may ask about periods. */
public interface PeriodApi {

    /**
     * Must be called (inside the caller's transaction) before posting any journal for the user. It
     * <ol>
     *   <li>takes the per-user write lock (held until commit), serializing writes and period closes,</li>
     *   <li>runs any due day/month closes, so the period state is current,</li>
     *   <li>returns the OPEN period that {@code businessDate} falls in.</li>
     * </ol>
     *
     * @throws com.fintrack.shared.ApiException 409 PERIOD_CLOSED if that month is closed or before the first period
     */
    WriteContext beginWrite(UUID userId, LocalDate businessDate);

    /** The period for the user's current month (a not-yet-opened view if no request has opened it). */
    PeriodView currentMonth(UUID userId);

    Optional<PeriodView> find(UUID userId, YearMonth yearMonth);
}
