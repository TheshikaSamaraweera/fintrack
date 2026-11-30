package com.fintrack.insights.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.accounts.DailyLimits;
import com.fintrack.budgeting.PeriodCloseStep;
import com.fintrack.insights.DailyLimitAlert;
import com.fintrack.insights.DayClosed;
import com.fintrack.insights.DayResult;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Money;
import com.fintrack.transactions.ExpenseQueries;
import com.fintrack.transactions.ExpenseRecorded;
import com.fintrack.transactions.ExpenseReversed;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Writes {@code day_result} rows and drives the other close-time work in insights (anomalies, week
 * snapshots). Runs at day/week close (via budgeting's JobRunner); day results are recomputed whenever an
 * expense on an already-ended day is added, edited or deleted. Because results are derived from limit
 * rules and expenses, recomputing gives the same numbers as an on-time close.
 */
@Component
class DayCloser implements PeriodCloseStep {

    private final AccountsApi accounts;
    private final ExpenseQueries expenses;
    private final DayResultStore results;
    private final ProfileApi profiles;
    private final AnomalyDetector anomalies;
    private final SummaryService summaries;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    DayCloser(AccountsApi accounts, ExpenseQueries expenses, DayResultStore results, ProfileApi profiles,
              AnomalyDetector anomalies, SummaryService summaries, ApplicationEventPublisher events, Clock clock) {
        this.accounts = accounts;
        this.expenses = expenses;
        this.results = results;
        this.profiles = profiles;
        this.anomalies = anomalies;
        this.summaries = summaries;
        this.events = events;
        this.clock = clock;
    }

    /** First close of a day: day results, then {@link DayClosed} (sweep prompts), then the daily anomaly check. */
    @Override
    @Transactional
    public void closeDay(UUID userId, LocalDate date) {
        for (AccountInfo account : accounts.list(userId, false)) {
            Optional<DayResult> result = compute(userId, account.id(), date);
            result.ifPresent(r -> events.publishEvent(new DayClosed(userId, account.id(), r)));
            anomalies.daily(userId, account, date, result.map(DayResult::limit));
        }
    }

    /** Week close: the weekly anomaly check, then the summary snapshots (SPEC §4.10, §4.11). */
    @Override
    @Transactional
    public void closeWeek(UUID userId, LocalDate weekStart) {
        LocalDate weekEnd = weekStart.plusDays(6);
        for (AccountInfo account : accounts.list(userId, false)) {
            anomalies.weekly(userId, account, weekStart, accounts.dailyLimits(userId, account.id()).on(weekEnd));
        }
        summaries.closeWeek(userId, weekStart);
    }

    @EventListener
    void onRecorded(ExpenseRecorded e) {
        recomputeIfEnded(e.userId(), e.accountId(), e.businessDate());
        alertIfToday(e.userId(), e.accountId(), e.businessDate());
    }

    /** 80% of today's limit reached, or exceeded (SPEC §4.15). Notifications de-duplicate per account and day. */
    private void alertIfToday(UUID userId, UUID accountId, LocalDate date) {
        if (!date.equals(profiles.today(userId))) {
            return;
        }
        Optional<Money> limit = accounts.dailyLimits(userId, accountId).on(date);
        if (limit.isEmpty() || !limit.get().isPositive()) {
            return;
        }
        Money spent = expenses.limitSpendByDay(userId, accountId, date, date).getOrDefault(date, Money.ZERO);
        DailyLimitAlert.Kind kind = null;
        if (spent.compareTo(limit.get()) > 0) {
            kind = DailyLimitAlert.Kind.EXCEEDED;
        } else if (spent.amount().multiply(java.math.BigDecimal.valueOf(100))
                .compareTo(limit.get().amount().multiply(java.math.BigDecimal.valueOf(80))) >= 0) {
            kind = DailyLimitAlert.Kind.NEAR;
        }
        if (kind != null) {
            String name = accounts.find(userId, accountId).map(AccountInfo::name).orElse("Account");
            events.publishEvent(new DailyLimitAlert(userId, accountId, name, date, kind, spent, limit.get()));
        }
    }

    @EventListener
    void onReversed(ExpenseReversed e) {
        recomputeIfEnded(e.userId(), e.accountId(), e.businessDate());
    }

    /** A past day changed: recompute its result, then any week/month snapshot that contains it. */
    private void recomputeIfEnded(UUID userId, UUID accountId, LocalDate date) {
        if (date.isBefore(profiles.today(userId))) {
            compute(userId, accountId, date);
            summaries.rebuildCovering(userId, date);
        }
    }

    Optional<DayResult> compute(UUID userId, UUID accountId, LocalDate date) {
        DailyLimits limits = accounts.dailyLimits(userId, accountId);
        Optional<Money> limit = limits.on(date);
        if (limit.isEmpty()) {
            results.delete(userId, accountId, date);
            return Optional.empty();
        }
        Money spent = expenses.limitSpendByDay(userId, accountId, date, date).getOrDefault(date, Money.ZERO);
        DayResult result = DayResult.of(date, limit.get(), spent);
        results.upsert(userId, accountId, result, clock.instant());
        return Optional.of(result);
    }
}
