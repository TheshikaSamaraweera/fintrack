package com.fintrack.goals.internal;

import com.fintrack.accounts.GoalDirectory;
import com.fintrack.goals.GoalProjection;
import com.fintrack.goals.GoalStatus;
import com.fintrack.insights.GoalProgressSource;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.shared.Money;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The goals module's answers to interfaces owned by lower modules (accounts, insights). Depends only on
 * the store and the ledger so it can be wired before the services that use it.
 */
@Component
class GoalLookups implements GoalDirectory, GoalProgressSource {

    private final GoalStore goals;
    private final LedgerService ledger;

    GoalLookups(GoalStore goals, LedgerService ledger) {
        this.goals = goals;
        this.ledger = ledger;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isOpen(UUID userId, UUID goalId) {
        return goals.find(userId, goalId).filter(g -> g.status() != GoalStatus.ARCHIVED).isPresent();
    }

    @Override
    @Transactional(readOnly = true)
    public List<GoalProgress> progress(UUID userId, LocalDate from, LocalDate to) {
        return goals.list(userId, false).stream().map(g -> {
            LedgerAccountRef ref = LedgerAccountRef.goal(g.id());
            Money saved = ledger.balanceThrough(userId, ref, to);
            Money contributed = ledger.netFlows(userId, ref, from, to).values().stream()
                    .reduce(Money.ZERO, Money::plus);
            int percent = GoalProjection.of(g.targetAmount(), saved, null, to, Money.ZERO).progressPercent();
            return new GoalProgress(g.id(), g.name(), g.icon(), g.targetAmount(), saved, contributed, percent);
        }).toList();
    }
}
