package com.fintrack.budgeting.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.accounts.GoalDirectory;
import com.fintrack.accounts.LeftoverPolicy;
import com.fintrack.budgeting.MonthClosed;
import com.fintrack.budgeting.PeriodView;
import com.fintrack.ledger.JournalCommand;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.shared.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Month close (SPEC §4.9): apply each account's leftover policy, mark the period CLOSED.
 * Days are closed by {@link PeriodProcessor} before this runs; it opens the next period after.
 * Idempotent: claimed once per (user, month) in job_run.
 */
@Component
class MonthCloser {

    static final String MONTH_CLOSE = "MONTH_CLOSE";

    private final AccountsApi accounts;
    private final GoalDirectory goals;
    private final LedgerService ledger;
    private final PeriodStore periods;
    private final JobRunLog jobRunLog;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    MonthCloser(AccountsApi accounts, GoalDirectory goals, LedgerService ledger, PeriodStore periods,
                JobRunLog jobRunLog, ApplicationEventPublisher events, Clock clock) {
        this.accounts = accounts;
        this.goals = goals;
        this.ledger = ledger;
        this.periods = periods;
        this.jobRunLog = jobRunLog;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void close(UUID userId, PeriodView period) {
        if (jobRunLog.tryClaim(MONTH_CLOSE, userId, period.yearMonth().toString())) {
            applyLeftoverPolicies(userId, period);
            events.publishEvent(new MonthClosed(userId, period.yearMonth()));
        }
        periods.close(period.id(), clock.instant());
    }

    /**
     * Balances are snapshotted first, so each account sweeps only its own leftover: money swept into an
     * account during this close stays there even if that account also sweeps. Negative balances are always
     * carried forward. Sweeps are TRANSFER-like SWEEP journals dated the last day of the month.
     */
    private void applyLeftoverPolicies(UUID userId, PeriodView period) {
        LocalDate lastDay = period.end();
        Map<AccountInfo, Money> leftovers = new LinkedHashMap<>();
        for (AccountInfo account : accounts.list(userId, false)) {
            if (account.leftoverPolicy() != LeftoverPolicy.CARRY_FORWARD) {
                Money balance = ledger.balanceThrough(userId, LedgerAccountRef.account(account.id()), lastDay);
                if (balance.isPositive()) {
                    leftovers.put(account, balance);
                }
            }
        }
        leftovers.forEach((account, amount) -> target(userId, account).ifPresent(to ->
                ledger.post(JournalCommand.transfer(userId, JournalType.SWEEP, lastDay, clock.instant(), period.id(),
                        LedgerAccountRef.account(account.id()), to, amount, "Month-end leftover sweep", null, null))));
    }

    private Optional<LedgerAccountRef> target(UUID userId, AccountInfo account) {
        return switch (account.leftoverPolicy()) {
            case SWEEP_TO_POOL -> Optional.of(LedgerAccountRef.mainPool());
            case SWEEP_TO_ACCOUNT -> accounts.find(userId, account.leftoverTargetId())
                    .filter(t -> !t.archived())
                    .map(t -> LedgerAccountRef.account(t.id()));
            case SWEEP_TO_GOAL -> Optional.ofNullable(account.leftoverTargetId())
                    .filter(goalId -> goals.isOpen(userId, goalId))
                    .map(LedgerAccountRef::goal);
            case CARRY_FORWARD -> Optional.empty();
        };
    }
}
