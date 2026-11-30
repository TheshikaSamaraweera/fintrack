package com.fintrack.goals;

import com.fintrack.shared.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.ChronoUnit;

/**
 * Derived goal values (SPEC §4.12). Pure: everything comes from the arguments.
 *
 * @param requiredPerMonth {@code remaining ÷ monthsLeft} (months rounded up, min 1); null without a target date
 * @param requiredPerDay   {@code remaining ÷ daysLeft} (min 1 day); null without a target date
 * @param pacePerDay       average daily net contribution over the last 30 days (display value)
 * @param projectedDate    {@code today + ⌈remaining ÷ pace⌉}; null when pace is 0 ("not enough data")
 * @param days             how far ahead/behind the target date the projection is (AHEAD/BEHIND), else 0
 */
public record GoalProjection(Money saved, Money remaining, int progressPercent, Money requiredPerMonth,
                             Money requiredPerDay, Money pacePerDay, LocalDate projectedDate, Pace pace, long days,
                             String statusLine) {

    public static final int PACE_WINDOW_DAYS = 30;

    public enum Pace { ACHIEVED, ON_TRACK, AHEAD, BEHIND, NO_TARGET_DATE, NOT_ENOUGH_DATA }

    /**
     * @param netLast30Days net amount moved into the goal over the last 30 days including today (negative if
     *                      more was withdrawn than added)
     */
    public static GoalProjection of(Money target, Money saved, LocalDate targetDate, LocalDate today,
                                    Money netLast30Days) {
        Money remaining = saved.compareTo(target) >= 0 ? Money.ZERO : target.minus(saved);
        int percent = progressPercent(saved, target);
        Money net = netLast30Days.isPositive() ? netLast30Days : Money.ZERO;
        Money pacePerDay = net.dividedBy(PACE_WINDOW_DAYS);

        Money perMonth = null;
        Money perDay = null;
        if (targetDate != null) {
            perMonth = remaining.dividedBy(monthsLeft(today, targetDate));
            perDay = remaining.dividedBy(Math.max(1, ChronoUnit.DAYS.between(today, targetDate)));
        }

        if (remaining.isZero()) {
            return new GoalProjection(saved, remaining, percent, perMonth, perDay, pacePerDay, today, Pace.ACHIEVED,
                    0, "Goal reached");
        }
        LocalDate projected = net.isZero() ? null : today.plusDays(daysToFinish(remaining, net));
        if (projected == null) {
            return new GoalProjection(saved, remaining, percent, perMonth, perDay, pacePerDay, null,
                    Pace.NOT_ENOUGH_DATA, 0, "Not enough data yet");
        }
        if (targetDate == null) {
            return new GoalProjection(saved, remaining, percent, null, null, pacePerDay, projected,
                    Pace.NO_TARGET_DATE, 0, "No target date");
        }
        long diff = ChronoUnit.DAYS.between(projected, targetDate);
        if (diff == 0) {
            return new GoalProjection(saved, remaining, percent, perMonth, perDay, pacePerDay, projected,
                    Pace.ON_TRACK, 0, "On track");
        }
        if (diff > 0) {
            return new GoalProjection(saved, remaining, percent, perMonth, perDay, pacePerDay, projected, Pace.AHEAD,
                    diff, "Ahead by " + days(diff));
        }
        return new GoalProjection(saved, remaining, percent, perMonth, perDay, pacePerDay, projected, Pace.BEHIND,
                -diff, "Behind by " + days(-diff));
    }

    /** Whole calendar months from today to the target date, rounded up, at least 1. */
    static long monthsLeft(LocalDate today, LocalDate targetDate) {
        if (!targetDate.isAfter(today)) {
            return 1;
        }
        Period p = Period.between(today, targetDate);
        long months = p.toTotalMonths() + (p.getDays() > 0 ? 1 : 0);
        return Math.max(1, months);
    }

    /** ⌈remaining × 30 ÷ net⌉, computed exactly (the pace is never rounded first). */
    static long daysToFinish(Money remaining, Money netLast30Days) {
        return remaining.amount().multiply(BigDecimal.valueOf(PACE_WINDOW_DAYS))
                .divide(netLast30Days.amount(), 0, RoundingMode.CEILING).longValueExact();
    }

    static int progressPercent(Money saved, Money target) {
        if (!saved.isPositive()) {
            return 0;
        }
        int percent = saved.amount().multiply(BigDecimal.valueOf(100))
                .divide(target.amount(), 0, RoundingMode.FLOOR).intValue();
        return Math.min(percent, 100);
    }

    private static String days(long n) {
        return n == 1 ? "1 day" : n + " days";
    }
}
