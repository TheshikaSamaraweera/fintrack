package com.fintrack.insights.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.accounts.DailyLimits;
import com.fintrack.budgeting.PeriodCloseStep;
import com.fintrack.insights.DayResult;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Money;
import com.fintrack.transactions.ExpenseQueries;
import com.fintrack.transactions.ExpenseRecorded;
import com.fintrack.transactions.ExpenseReversed;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Writes {@code day_result} rows. Runs at day close (via budgeting's JobRunner) and again whenever an
 * expense on an already-ended day is added, edited or deleted. Because results are derived from limit
 * rules and expenses, recomputing gives the same numbers as an on-time close.
 */
@Component
class DayCloser implements PeriodCloseStep {

    private final AccountsApi accounts;
    private final ExpenseQueries expenses;
    private final DayResultStore results;
    private final ProfileApi profiles;
    private final Clock clock;

    DayCloser(AccountsApi accounts, ExpenseQueries expenses, DayResultStore results, ProfileApi profiles, Clock clock) {
        this.accounts = accounts;
        this.expenses = expenses;
        this.results = results;
        this.profiles = profiles;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void closeDay(UUID userId, LocalDate date) {
        for (AccountInfo account : accounts.list(userId, false)) {
            compute(userId, account.id(), date);
        }
    }

    @EventListener
    void onRecorded(ExpenseRecorded e) {
        recomputeIfEnded(e.userId(), e.accountId(), e.businessDate());
    }

    @EventListener
    void onReversed(ExpenseReversed e) {
        recomputeIfEnded(e.userId(), e.accountId(), e.businessDate());
    }

    private void recomputeIfEnded(UUID userId, UUID accountId, LocalDate date) {
        if (date.isBefore(profiles.today(userId))) {
            compute(userId, accountId, date);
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
