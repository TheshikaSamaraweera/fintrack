package com.fintrack.insights.internal;

import com.fintrack.insights.DayStatus;
import com.fintrack.insights.GoalProgressSource;
import com.fintrack.shared.Money;
import com.fintrack.transactions.CategoryTotal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Summary payloads (SPEC §4.10). Stored as JSON snapshots in {@code period_summary} at week/month close and
 * computed live for the current week/month. Anomalies are not part of the snapshot (their labels change);
 * they are attached when a summary is served.
 */
final class Summaries {

    private Summaries() {
    }

    /** One day bar: limit-counting spend, the day's limit (null = none), and the closed result (null = not closed). */
    record DayBar(LocalDate date, Money spent, Money limit, DayStatus status, Money result) {
    }

    record AccountWeek(UUID accountId, String name, String color, Money spent, Money netResult, int savedDays,
                       int exceededDays, List<DayBar> days) {
    }

    /** @param changePercent vs the 4-week average; null when that average is 0 */
    record CategoryTrend(UUID categoryId, String name, String icon, Money amount, Money fourWeekAverage,
                         Integer changePercent) {
    }

    /** @param accountId null = all accounts */
    record WeeklySummary(LocalDate weekStart, LocalDate weekEnd, UUID accountId, Money totalSpent, Money netResult,
                         int savedDays, int exceededDays, List<AccountWeek> accounts,
                         List<CategoryTrend> topCategories) {
    }

    /**
     * @param saved            net of closed day results (saved minus exceeded) on accounts with a limit
     * @param goalContributions net amount moved into goals
     * @param poolChange       main pool balance at month end minus at the start
     */
    record Totals(Money income, Money allocated, Money spent, Money saved, Money goalContributions,
                  Money poolChange) {
    }

    record AccountMonth(UUID accountId, String name, String color, Money allocated, Money spent, Money netResult,
                        int savedDays, int exceededDays) {
    }

    record TrendPoint(String month, Money spent) {
    }

    record DayHighlight(UUID accountId, String accountName, LocalDate date, Money result) {
    }

    record MonthlySummary(String month, LocalDate start, LocalDate end, Totals totals, List<AccountMonth> accounts,
                          List<CategoryTotal> categories, List<TrendPoint> trend, DayHighlight bestDay,
                          DayHighlight worstDay, List<GoalProgressSource.GoalProgress> goals) {
    }
}
