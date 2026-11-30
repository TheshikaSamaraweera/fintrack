package com.fintrack.goals.internal;

import com.fintrack.accounts.AccountsApi;
import com.fintrack.budgeting.PeriodApi;
import com.fintrack.budgeting.WriteContext;
import com.fintrack.goals.GoalMilestoneReached;
import com.fintrack.goals.GoalProjection;
import com.fintrack.goals.GoalStatus;
import com.fintrack.goals.Milestones;
import com.fintrack.ledger.Idempotency;
import com.fintrack.ledger.JournalCommand;
import com.fintrack.ledger.JournalPosted;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountKind;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.ledger.PostedJournal;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Amounts;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import com.fintrack.shared.Fingerprint;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
class GoalService {

    static final String POOL = "pool";
    private static final Pattern ICON = Pattern.compile("^[a-z0-9-]{1,30}$");
    static final int HISTORY_LIMIT = 50;

    private final GoalStore goals;
    private final LedgerService ledger;
    private final PeriodApi periods;
    private final AccountsApi accounts;
    private final ProfileApi profiles;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    GoalService(GoalStore goals, LedgerService ledger, PeriodApi periods, AccountsApi accounts, ProfileApi profiles,
                ApplicationEventPublisher events, Clock clock) {
        this.goals = goals;
        this.ledger = ledger;
        this.periods = periods;
        this.accounts = accounts;
        this.profiles = profiles;
        this.events = events;
        this.clock = clock;
    }

    record GoalValues(String name, String icon, Money targetAmount, LocalDate targetDate) {
    }

    /** A goal with its derived values. {@code contributedLast30Days} lets the UI compute the impact hint exactly. */
    record GoalView(UUID id, String name, String icon, Money targetAmount, LocalDate targetDate, int priority,
                    GoalStatus status, java.time.Instant achievedAt, Money contributedLast30Days,
                    GoalProjection projection) {
    }

    record MovementResponse(UUID journalId, JournalType type, Money amount, LocalDate businessDate, String from,
                            String to) {
    }

    // ---- reads -----------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    List<GoalView> list(UUID userId, boolean includeArchived) {
        LocalDate today = profiles.today(userId);
        Map<UUID, Money> balances = ledger.balances(userId, LedgerAccountKind.GOAL);
        return goals.list(userId, includeArchived).stream()
                .map(g -> view(userId, g, balances.getOrDefault(g.id(), Money.ZERO), today))
                .toList();
    }

    @Transactional(readOnly = true)
    GoalView get(UUID userId, UUID goalId) {
        GoalStore.Goal goal = require(userId, goalId);
        return view(userId, goal, ledger.balance(userId, ref(goal.id())), profiles.today(userId));
    }

    @Transactional(readOnly = true)
    List<GoalStore.MilestoneRow> milestones(UUID userId, UUID goalId) {
        return goals.milestones(require(userId, goalId).id());
    }

    @Transactional(readOnly = true)
    List<LedgerService.Movement> history(UUID userId, UUID goalId) {
        return ledger.movements(userId, ref(require(userId, goalId).id()), HISTORY_LIMIT);
    }

    private GoalView view(UUID userId, GoalStore.Goal g, Money saved, LocalDate today) {
        Money net = netInflow(userId, g.id(), today.minusDays(GoalProjection.PACE_WINDOW_DAYS - 1), today);
        return new GoalView(g.id(), g.name(), g.icon(), g.targetAmount(), g.targetDate(), g.priority(), g.status(),
                g.achievedAt(), net, GoalProjection.of(g.targetAmount(), saved, g.targetDate(), today, net));
    }

    Money netInflow(UUID userId, UUID goalId, LocalDate from, LocalDate to) {
        return ledger.netFlows(userId, ref(goalId), from, to).values().stream().reduce(Money.ZERO, Money::plus);
    }

    // ---- writes ----------------------------------------------------------------------------------------------

    @Transactional
    GoalView create(UUID userId, GoalValues v) {
        LocalDate today = profiles.today(userId);
        validate(userId, null, v, today);
        GoalStore.Goal goal = new GoalStore.Goal(UUID.randomUUID(), userId, v.name(), v.icon(), v.targetAmount(),
                v.targetDate(), goals.nextPriority(userId), GoalStatus.ACTIVE, null, clock.instant());
        goals.insert(goal);
        return view(userId, goal, Money.ZERO, today);
    }

    @Transactional
    GoalView update(UUID userId, UUID goalId, GoalValues v) {
        GoalStore.Goal current = requireOpen(userId, goalId);
        LocalDate today = profiles.today(userId);
        validate(userId, goalId, v, today);
        GoalStore.Goal updated = current.withValues(v.name(), v.icon(), v.targetAmount(), v.targetDate());
        Money saved = ledger.balance(userId, ref(goalId));
        if (updated.status() == GoalStatus.ACHIEVED && saved.compareTo(updated.targetAmount()) < 0) {
            // Raising the target re-opens the goal; milestones already reached stay reached.
            updated = updated.withStatus(GoalStatus.ACTIVE, null);
        }
        goals.update(updated);
        checkMilestones(userId, goalId);
        return get(userId, goalId);
    }

    /**
     * Never used → deleted. Used but empty → archived (history stays in the ledger).
     * Money still in it → {@code 409 GOAL_NOT_EMPTY}: withdraw first.
     */
    @Transactional
    void delete(UUID userId, UUID goalId) {
        GoalStore.Goal goal = require(userId, goalId);
        periods.beginWrite(userId, profiles.today(userId));
        LedgerAccountRef ref = ref(goalId);
        if (!ledger.hasPostings(userId, ref)) {
            goals.delete(userId, goalId);
            return;
        }
        if (!ledger.balance(userId, ref).isZero()) {
            throw ApiException.conflict(ErrorCode.GOAL_NOT_EMPTY,
                    "Withdraw the money saved in this goal before deleting it");
        }
        goals.update(goal.withStatus(GoalStatus.ARCHIVED, goal.achievedAt()));
    }

    /** @param goalIds every non-archived goal, highest priority first */
    @Transactional
    List<GoalView> reorder(UUID userId, List<String> goalIds) {
        List<GoalStore.Goal> open = goals.list(userId, false);
        Validation v = new Validation();
        List<UUID> ids = new java.util.ArrayList<>();
        if (goalIds == null) {
            v.reject("goalIds", "Required");
        } else {
            for (String raw : goalIds) {
                UUID id = v.uuid("goalIds", raw, true);
                if (id != null) {
                    ids.add(id);
                }
            }
        }
        Set<UUID> expected = new HashSet<>(open.stream().map(GoalStore.Goal::id).toList());
        if (!v.has("goalIds") && (ids.size() != expected.size() || !expected.equals(new HashSet<>(ids)))) {
            v.reject("goalIds", "List every open goal exactly once");
        }
        v.throwIfInvalid();
        for (int i = 0; i < ids.size(); i++) {
            goals.setPriority(userId, ids.get(i), i + 1);
        }
        return list(userId, false);
    }

    /** From the main pool or an account into the goal (SPEC §4.12). The source can't go below zero. */
    @Transactional
    MovementResponse contribute(UUID userId, UUID goalId, String rawFrom, String rawAmount, String idempotencyKey) {
        Validation v = new Validation();
        LedgerAccountRef from = endpoint(v, "from", rawFrom);
        Money amount = Amounts.positive("amount", rawAmount, v.errors());
        v.throwIfInvalid();
        Idempotency idem = Idempotency.fromHeader(idempotencyKey,
                Fingerprint.of("goal-contribution", goalId, from, amount));

        WriteContext ctx = periods.beginWrite(userId, profiles.today(userId));
        Optional<PostedJournal> replay = ledger.findReplay(userId, idem);
        if (replay.isPresent()) {
            return replayed(userId, replay.get().journalId());
        }
        requireOpen(userId, goalId);
        requireCovers(userId, from, amount);
        PostedJournal posted = ledger.post(JournalCommand.transfer(userId, JournalType.GOAL_CONTRIBUTION, ctx.today(),
                clock.instant(), ctx.periodId(), from, ref(goalId), amount, null, null, idem));
        return new MovementResponse(posted.journalId(), JournalType.GOAL_CONTRIBUTION, amount, ctx.today(),
                label(from), label(ref(goalId)));
    }

    /** Back to the main pool or an account. At most what's saved in the goal. */
    @Transactional
    MovementResponse withdraw(UUID userId, UUID goalId, String rawTo, String rawAmount, String idempotencyKey) {
        Validation v = new Validation();
        LedgerAccountRef to = endpoint(v, "to", rawTo);
        Money amount = Amounts.positive("amount", rawAmount, v.errors());
        v.throwIfInvalid();
        Idempotency idem = Idempotency.fromHeader(idempotencyKey, Fingerprint.of("goal-withdrawal", goalId, to, amount));

        WriteContext ctx = periods.beginWrite(userId, profiles.today(userId));
        Optional<PostedJournal> replay = ledger.findReplay(userId, idem);
        if (replay.isPresent()) {
            return replayed(userId, replay.get().journalId());
        }
        requireOpen(userId, goalId);
        if (to.kind() == LedgerAccountKind.ACCOUNT) {
            accounts.requireActive(userId, to.refId());
        }
        Money saved = ledger.balance(userId, ref(goalId));
        if (saved.compareTo(amount) < 0) {
            throw ApiException.unprocessable(ErrorCode.INSUFFICIENT_BALANCE,
                    "This goal has " + saved + " saved, less than " + amount);
        }
        PostedJournal posted = ledger.post(JournalCommand.transfer(userId, JournalType.GOAL_WITHDRAWAL, ctx.today(),
                clock.instant(), ctx.periodId(), ref(goalId), to, amount, null, null, idem));
        return new MovementResponse(posted.journalId(), JournalType.GOAL_WITHDRAWAL, amount, ctx.today(),
                label(ref(goalId)), label(to));
    }

    /** Posts a contribution for an accepted sweep suggestion. Caller holds the write lock and checked the goal. */
    PostedJournal contributeFromAccount(UUID userId, UUID goalId, UUID accountId, Money amount, WriteContext ctx,
                                        String description) {
        LedgerAccountRef from = LedgerAccountRef.account(accountId);
        requireCovers(userId, from, amount);
        return ledger.post(JournalCommand.transfer(userId, JournalType.GOAL_CONTRIBUTION, ctx.today(), clock.instant(),
                ctx.periodId(), from, ref(goalId), amount, description, null, null));
    }

    // ---- milestones ------------------------------------------------------------------------------------------

    /** Any journal touching a goal (contribution, allocation, month-end sweep, withdrawal) re-checks milestones. */
    @EventListener
    void onJournalPosted(JournalPosted e) {
        for (LedgerAccountRef ref : e.touched()) {
            if (ref.kind() == LedgerAccountKind.GOAL) {
                checkMilestones(e.userId(), ref.refId());
            }
        }
    }

    private void checkMilestones(UUID userId, UUID goalId) {
        Optional<GoalStore.Goal> found = goals.find(userId, goalId);
        if (found.isEmpty() || found.get().status() == GoalStatus.ARCHIVED) {
            return;
        }
        GoalStore.Goal goal = found.get();
        Money saved = ledger.balance(userId, ref(goalId));
        for (int percent : Milestones.newlyReached(saved, goal.targetAmount(), goals.reachedPercents(goalId))) {
            if (goals.recordMilestone(goalId, percent, clock.instant())) {
                events.publishEvent(new GoalMilestoneReached(userId, goalId, goal.name(), percent));
            }
        }
        if (goal.status() == GoalStatus.ACTIVE && saved.compareTo(goal.targetAmount()) >= 0) {
            goals.update(goal.withStatus(GoalStatus.ACHIEVED, clock.instant()));
        }
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    GoalStore.Goal require(UUID userId, UUID goalId) {
        return goals.find(userId, goalId).orElseThrow(() -> ApiException.notFound("Goal not found"));
    }

    GoalStore.Goal requireOpen(UUID userId, UUID goalId) {
        return goals.find(userId, goalId).filter(g -> g.status() != GoalStatus.ARCHIVED)
                .orElseThrow(() -> ApiException.notFound("Goal not found"));
    }

    private void requireCovers(UUID userId, LedgerAccountRef from, Money amount) {
        if (from.kind() == LedgerAccountKind.ACCOUNT) {
            accounts.requireActive(userId, from.refId());
        }
        Money available = ledger.balance(userId, from);
        if (available.compareTo(amount) < 0) {
            boolean pool = from.kind() == LedgerAccountKind.MAIN_POOL;
            throw ApiException.unprocessable(pool ? ErrorCode.INSUFFICIENT_POOL : ErrorCode.INSUFFICIENT_BALANCE,
                    (pool ? "The main pool has " : "The account balance is ") + available + ", less than " + amount);
        }
    }

    private void validate(UUID userId, UUID selfId, GoalValues v, LocalDate today) {
        Validation errors = new Validation();
        if (v.name() != null && goals.nameTaken(userId, v.name(), selfId)) {
            errors.reject("name", "You already have a goal with this name");
        }
        if (v.icon() != null && !ICON.matcher(v.icon()).matches()) {
            errors.reject("icon", "Unknown icon");
        }
        if (v.targetDate() != null && !v.targetDate().isAfter(today) && selfId == null) {
            errors.reject("targetDate", "Choose a date after today");
        }
        errors.throwIfInvalid();
    }

    static GoalValues parse(String name, String icon, String targetAmount, String targetDate) {
        Validation v = new Validation();
        String n = v.requiredText("name", name, 40);
        String i = icon == null || icon.isBlank() ? "target" : icon.strip();
        Money target = Amounts.positive("targetAmount", targetAmount, v.errors());
        LocalDate date = null;
        if (targetDate != null && !targetDate.isBlank()) {
            try {
                date = LocalDate.parse(targetDate.strip());
            } catch (DateTimeParseException e) {
                v.reject("targetDate", "Use YYYY-MM-DD");
            }
        }
        v.throwIfInvalid();
        return new GoalValues(n, i, target, date);
    }

    private MovementResponse replayed(UUID userId, UUID journalId) {
        LedgerService.JournalInfo info = ledger.find(userId, journalId).orElseThrow();
        JournalCommand.Leg out = info.legs().stream().filter(l -> l.amount().isNegative()).findFirst().orElseThrow();
        JournalCommand.Leg in = info.legs().stream().filter(l -> l.amount().isPositive()).findFirst().orElseThrow();
        return new MovementResponse(journalId, info.type(), in.amount(), info.businessDate(), label(out.account()),
                label(in.account()));
    }

    static LedgerAccountRef ref(UUID goalId) {
        return LedgerAccountRef.goal(goalId);
    }

    static String label(LedgerAccountRef ref) {
        return switch (ref.kind()) {
            case MAIN_POOL -> POOL;
            case GOAL -> "goal:" + ref.refId();
            default -> ref.refId().toString();
        };
    }

    private static LedgerAccountRef endpoint(Validation v, String field, String raw) {
        if (raw != null && raw.strip().equalsIgnoreCase(POOL)) {
            return LedgerAccountRef.mainPool();
        }
        UUID id = v.uuid(field, raw, true);
        return id == null ? null : LedgerAccountRef.account(id);
    }
}
