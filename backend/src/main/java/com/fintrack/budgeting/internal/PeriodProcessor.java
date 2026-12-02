package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.DailyStep;
import com.fintrack.budgeting.PeriodCloseStep;
import com.fintrack.budgeting.PeriodView;
import com.fintrack.profile.ProfileApi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;
import java.util.UUID;

/**
 * Brings one user's periods up to date. Caller must hold the user's write lock.
 * <ol>
 *   <li>No period yet → open the current month (first activity, SPEC §4.4).</li>
 *   <li>Close each ended day (DAY_CLOSE units), oldest first, up to yesterday.</li>
 *   <li>Close each week whose last day has closed (WEEK_CLOSE units).</li>
 *   <li>If the open period's month has ended → month close, open the next month, repeat.</li>
 * </ol>
 */
@Component
public class PeriodProcessor {

    static final String DAY_CLOSE = "DAY_CLOSE";
    static final String WEEK_CLOSE = "WEEK_CLOSE";

    private final PeriodStore periods;
    private final JobRunLog jobRunLog;
    private final MonthCloser monthCloser;
    private final ObjectProvider<PeriodCloseStep> steps;
    private final ObjectProvider<DailyStep> dailySteps;
    private final SalaryReminders salaryReminders;
    private final ProfileApi profiles;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    PeriodProcessor(PeriodStore periods, JobRunLog jobRunLog, MonthCloser monthCloser,
                    ObjectProvider<PeriodCloseStep> steps, ObjectProvider<DailyStep> dailySteps,
                    SalaryReminders salaryReminders, ProfileApi profiles, JdbcTemplate jdbc, Clock clock) {
        this.periods = periods;
        this.jobRunLog = jobRunLog;
        this.monthCloser = monthCloser;
        this.steps = steps;
        this.dailySteps = dailySteps;
        this.salaryReminders = salaryReminders;
        this.profiles = profiles;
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
            units += closeWeeks(userId, zone, through);
            if (!period.end().isBefore(today)) {
                return units;
            }
            monthCloser.close(userId, period);
            units++;
            period = periods.open(userId, period.yearMonth().plusMonths(1), clock.instant());
        }
    }

    /**
     * Time-based work: salary reminders, then every {@link DailyStep} (due bills, evening and FD reminders).
     * Run from {@link com.fintrack.budgeting.JobRunner} (hourly tick and lazy catch-up) only, not before every
     * write, so recording the salary doesn't first trigger "did you receive it?".
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int sendReminders(UUID userId, ZoneId zone, LocalDate today) {
        int units = salaryReminders.run(userId, zone, today);
        java.time.ZonedDateTime now = clock.instant().atZone(zone);
        for (DailyStep step : dailySteps.orderedStream().toList()) {
            units += step.run(userId, now);
        }
        return units;
    }

    /** Non-prod: close an OPEN period now, even if its month hasn't ended (SPEC §4.9 manual trigger). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void closeEarly(UUID userId, ZoneId zone, LocalDate today, PeriodView period) {
        LocalDate through = min(today.minusDays(1), period.end());
        closeDays(userId, zone, through);
        closeWeeks(userId, zone, through);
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

    /** Closes every week whose last day is on or before {@code through}, oldest first (WEEK_CLOSE units). */
    private int closeWeeks(UUID userId, ZoneId zone, LocalDate through) {
        DayOfWeek weekStart = profiles.weekStartOf(userId).orElse(DayOfWeek.MONDAY);
        int units = 0;
        for (LocalDate start = nextWeekStart(userId, zone, weekStart); !start.plusDays(6).isAfter(through);
             start = start.plusDays(7)) {
            if (jobRunLog.tryClaim(WEEK_CLOSE, userId, start.toString())) {
                for (PeriodCloseStep step : steps) {
                    step.closeWeek(userId, start);
                }
                units++;
            }
        }
        return units;
    }

    /**
     * The week after the last closed one; the first week is the one containing the first period's opening day.
     * If the user changed their week start, the next week may overlap the last closed one by a few days.
     */
    private LocalDate nextWeekStart(UUID userId, ZoneId zone, DayOfWeek weekStart) {
        String max = jdbc.queryForObject("select max(run_key) from job_run where job = ? and user_id = ?",
                String.class, WEEK_CLOSE, userId);
        LocalDate from = max != null
                ? LocalDate.parse(max).plusDays(7)
                : periods.firstOpenedAt(userId).map(at -> LocalDate.ofInstant(at, zone))
                .orElseGet(() -> LocalDate.ofInstant(clock.instant(), zone));
        return from.with(TemporalAdjusters.previousOrSame(weekStart));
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
