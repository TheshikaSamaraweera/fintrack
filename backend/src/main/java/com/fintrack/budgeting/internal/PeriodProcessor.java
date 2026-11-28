package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.PeriodCloseStep;
import com.fintrack.budgeting.PeriodView;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/**
 * Brings one user's periods up to date. Caller must hold the user's write lock.
 * <ol>
 *   <li>No period yet → open the current month (first activity, SPEC §4.4).</li>
 *   <li>Close each ended day (DAY_CLOSE units), oldest first, up to yesterday.</li>
 *   <li>If the open period's month has ended → month close, open the next month, repeat.</li>
 * </ol>
 */
@Component
public class PeriodProcessor {

    static final String DAY_CLOSE = "DAY_CLOSE";

    private final PeriodStore periods;
    private final JobRunLog jobRunLog;
    private final MonthCloser monthCloser;
    private final ObjectProvider<PeriodCloseStep> steps;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    PeriodProcessor(PeriodStore periods, JobRunLog jobRunLog, MonthCloser monthCloser,
                    ObjectProvider<PeriodCloseStep> steps, JdbcTemplate jdbc, Clock clock) {
        this.periods = periods;
        this.jobRunLog = jobRunLog;
        this.monthCloser = monthCloser;
        this.steps = steps;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** @return the number of units of work executed (0 when already up to date). */
    @Transactional(propagation = Propagation.MANDATORY)
    public int catchUp(UUID userId, ZoneId zone, LocalDate today) {
        YearMonth thisMonth = YearMonth.from(today);
        Optional<PeriodView> open = periods.findOpen(userId);
        if (open.isEmpty()) {
            Optional<PeriodView> latest = periods.latest(userId);
            if (latest.isEmpty()) {
                periods.open(userId, thisMonth, clock.instant());
                return 0;
            }
            YearMonth next = latest.get().yearMonth().plusMonths(1);
            if (next.isAfter(thisMonth)) {
                return 0; // the current month was closed early (non-prod manual close)
            }
            open = Optional.of(periods.open(userId, next, clock.instant()));
        }
        int units = 0;
        PeriodView period = open.get();
        while (true) {
            LocalDate through = min(today.minusDays(1), period.end());
            units += closeDays(userId, zone, through);
            if (!period.end().isBefore(today)) {
                return units;
            }
            monthCloser.close(userId, period);
            units++;
            period = periods.open(userId, period.yearMonth().plusMonths(1), clock.instant());
        }
    }

    /** Non-prod: close an OPEN period now, even if its month hasn't ended (SPEC §4.9 manual trigger). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void closeEarly(UUID userId, ZoneId zone, LocalDate today, PeriodView period) {
        closeDays(userId, zone, min(today.minusDays(1), period.end()));
        monthCloser.close(userId, period);
    }

    private int closeDays(UUID userId, ZoneId zone, LocalDate through) {
        LocalDate next = lastClosedDay(userId, zone).plusDays(1);
        int units = 0;
        for (LocalDate day = next; !day.isAfter(through); day = day.plusDays(1)) {
            if (jobRunLog.tryClaim(DAY_CLOSE, userId, day.toString())) {
                closeDay(userId, day);
                units++;
            }
        }
        return units;
    }

    void closeDay(UUID userId, LocalDate day) {
        for (PeriodCloseStep step : steps) {
            step.closeDay(userId, day);
        }
    }

    private LocalDate lastClosedDay(UUID userId, ZoneId zone) {
        String max = jdbc.queryForObject("select max(run_key) from job_run where job = ? and user_id = ?",
                String.class, DAY_CLOSE, userId);
        if (max != null) {
            return LocalDate.parse(max);
        }
        return periods.firstOpenedAt(userId)
                .map(at -> LocalDate.ofInstant(at, zone).minusDays(1))
                .orElseGet(() -> LocalDate.ofInstant(clock.instant(), zone).minusDays(1));
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
