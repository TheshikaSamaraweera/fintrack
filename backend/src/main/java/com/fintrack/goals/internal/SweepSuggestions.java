package com.fintrack.goals.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.budgeting.PeriodApi;
import com.fintrack.budgeting.WriteContext;
import com.fintrack.goals.GoalStatus;
import com.fintrack.insights.DayClosed;
import com.fintrack.insights.DayStatus;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.ledger.PostedJournal;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import com.fintrack.shared.Money;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Sweep-to-goal prompts (SPEC §4.12): after a SAVED day closes, suggest moving that amount to the
 * top-priority active goal. Suggestions expire 3 days after the day they're for.
 */
@Service
class SweepSuggestions {

    static final int VALID_DAYS = 3;

    private final SweepSuggestionStore store;
    private final GoalStore goals;
    private final GoalService goalService;
    private final AccountsApi accounts;
    private final LedgerService ledger;
    private final PeriodApi periods;
    private final ProfileApi profiles;
    private final Clock clock;

    SweepSuggestions(SweepSuggestionStore store, GoalStore goals, GoalService goalService, AccountsApi accounts,
                     LedgerService ledger, PeriodApi periods, ProfileApi profiles, Clock clock) {
        this.store = store;
        this.goals = goals;
        this.goalService = goalService;
        this.accounts = accounts;
        this.ledger = ledger;
        this.periods = periods;
        this.profiles = profiles;
        this.clock = clock;
    }

    /** @param status PENDING, ACCEPTED, DISMISSED or EXPIRED (pending past {@code expiresOn}) */
    record SuggestionView(UUID id, UUID accountId, String accountName, UUID goalId, String goalName, Money amount,
                          LocalDate businessDate, LocalDate expiresOn, String status, UUID journalId, String message) {
    }

    @EventListener
    void onDayClosed(DayClosed e) {
        if (e.result().status() != DayStatus.SAVED) {
            return;
        }
        LocalDate expiresOn = e.result().date().plusDays(VALID_DAYS);
        if (expiresOn.isBefore(profiles.today(e.userId()))) {
            return; // a late catch-up of an old day: the prompt would already be expired
        }
        Optional<GoalStore.Goal> goal = goals.topPriorityActive(e.userId());
        if (goal.isEmpty()) {
            return;
        }
        Money balance = ledger.balance(e.userId(), LedgerAccountRef.account(e.accountId()));
        Money amount = balance.compareTo(e.result().result()) < 0 ? balance : e.result().result();
        if (!amount.isPositive()) {
            return;
        }
        store.insertIfAbsent(new SweepSuggestionStore.Suggestion(UUID.randomUUID(), e.userId(), e.accountId(),
                goal.get().id(), amount, e.result().date(), expiresOn, SweepSuggestionStore.Status.PENDING, null),
                clock.instant());
    }

    @Transactional(readOnly = true)
    List<SuggestionView> pending(UUID userId) {
        LocalDate today = profiles.today(userId);
        return store.pending(userId, today).stream().map(s -> view(userId, s, today)).toList();
    }

    /**
     * Moves the suggested amount from the account into the suggested goal (or {@code goalId}, "Change goal").
     * Accepting twice returns the first result; a dismissed or expired suggestion is {@code 409}.
     */
    @Transactional
    SuggestionView accept(UUID userId, UUID id, UUID goalId) {
        WriteContext ctx = periods.beginWrite(userId, profiles.today(userId));
        SweepSuggestionStore.Suggestion s = store.find(userId, id)
                .orElseThrow(() -> ApiException.notFound("Suggestion not found"));
        if (s.status() == SweepSuggestionStore.Status.ACCEPTED) {
            return view(userId, s, ctx.today());
        }
        if (s.status() != SweepSuggestionStore.Status.PENDING || s.expired(ctx.today())) {
            throw ApiException.conflict(ErrorCode.SUGGESTION_NOT_PENDING, "This suggestion is no longer available");
        }
        UUID target = goalId != null ? goalId : s.goalId();
        GoalStore.Goal goal = goalService.requireOpen(userId, target);
        PostedJournal posted = goalService.contributeFromAccount(userId, goal.id(), s.accountId(), s.amount(), ctx,
                "Saved on " + s.businessDate());
        store.resolve(s.id(), SweepSuggestionStore.Status.ACCEPTED, goal.id(), posted.journalId(), clock.instant());
        return view(userId, store.find(userId, id).orElseThrow(), ctx.today());
    }

    @Transactional
    SuggestionView dismiss(UUID userId, UUID id) {
        LocalDate today = profiles.today(userId);
        SweepSuggestionStore.Suggestion s = store.find(userId, id)
                .orElseThrow(() -> ApiException.notFound("Suggestion not found"));
        if (s.status() == SweepSuggestionStore.Status.ACCEPTED) {
            throw ApiException.conflict(ErrorCode.SUGGESTION_NOT_PENDING, "This suggestion was already accepted");
        }
        if (s.status() == SweepSuggestionStore.Status.PENDING) {
            store.resolve(s.id(), SweepSuggestionStore.Status.DISMISSED, s.goalId(), null, clock.instant());
        }
        return view(userId, store.find(userId, id).orElseThrow(), today);
    }

    private SuggestionView view(UUID userId, SweepSuggestionStore.Suggestion s, LocalDate today) {
        String accountName = accounts.find(userId, s.accountId()).map(AccountInfo::name).orElse("Account");
        String goalName = goals.find(userId, s.goalId()).filter(g -> g.status() != GoalStatus.ARCHIVED)
                .map(GoalStore.Goal::name).orElse("your goal");
        String status = s.expired(today) ? "EXPIRED" : s.status().name();
        String day = s.businessDate().equals(today.minusDays(1)) ? "yesterday" : "on " + s.businessDate();
        return new SuggestionView(s.id(), s.accountId(), accountName, s.goalId(), goalName, s.amount(),
                s.businessDate(), s.expiresOn(), status, s.journalId(),
                "You saved " + s.amount() + " " + day + " in " + accountName + ". Move it to " + goalName + "?");
    }
}
