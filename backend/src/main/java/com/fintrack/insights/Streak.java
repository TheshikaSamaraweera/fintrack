package com.fintrack.insights;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * Consecutive closed days at or under the daily limit (SPEC §4.13). Days without a limit have no result
 * row, so they neither extend nor break a streak. Derived from day results on read, never stored.
 *
 * @param currentSince first day of the current streak, null when {@code current} is 0
 * @param brokenOn     the most recent day over the limit, null if there never was one
 */
public record Streak(int current, int best, LocalDate currentSince, LocalDate brokenOn) {

    public static Streak of(List<DayResult> closedDays) {
        int current = 0;
        int best = 0;
        LocalDate since = null;
        LocalDate broken = null;
        for (DayResult r : closedDays.stream().sorted(Comparator.comparing(DayResult::date)).toList()) {
            if (r.result().isNegative()) {
                current = 0;
                since = null;
                broken = r.date();
            } else {
                if (current == 0) {
                    since = r.date();
                }
                current++;
                best = Math.max(best, current);
            }
        }
        return new Streak(current, best, since, broken);
    }
}
