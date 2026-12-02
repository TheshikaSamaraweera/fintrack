package com.fintrack.budgeting.internal;

import com.fintrack.accounts.AccountsApi;
import com.fintrack.accounts.GoalDirectory;
import com.fintrack.budgeting.PeriodApi;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Amounts;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import com.fintrack.shared.Fingerprint;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Allocation templates (SPEC §4.6): a saved split of the main pool, applied in one tap. Applying posts one
 * ALLOCATION journal per line in a single transaction, so either every line is allocated or none is.
 */
@Service
class AllocationTemplates {

    static final int MAX_LINES = 20;
    static final int MAX_TEMPLATES = 20;

    private final AllocationTemplateStore store;
    private final MoneyMovements movements;
    private final AccountsApi accounts;
    private final GoalDirectory goals;
    private final LedgerService ledger;
    private final PeriodApi periods;
    private final ProfileApi profiles;
    private final Clock clock;

    AllocationTemplates(AllocationTemplateStore store, MoneyMovements movements, AccountsApi accounts,
                        GoalDirectory goals, LedgerService ledger, PeriodApi periods, ProfileApi profiles, Clock clock) {
        this.store = store;
        this.movements = movements;
        this.accounts = accounts;
        this.goals = goals;
        this.ledger = ledger;
        this.periods = periods;
        this.profiles = profiles;
        this.clock = clock;
    }

    record LineRequest(String toType, String toId, String amount) {
    }

    record TemplateRequest(String name, List<LineRequest> lines) {
    }

    /** {@code amounts}: optional one-off amounts, aligned with the template's lines; "0" or "0.00" skips a line. */
    record ApplyRequest(List<String> amounts) {
    }

    record ApplyResult(UUID templateId, Money total, List<MoneyMovements.MovementResponse> movements) {
    }

    @Transactional(readOnly = true)
    List<AllocationTemplateStore.Template> list(UUID userId) {
        return store.list(userId);
    }

    @Transactional
    AllocationTemplateStore.Template create(UUID userId, TemplateRequest request) {
        profiles.requireTimeZone(userId);
        if (store.count(userId) >= MAX_TEMPLATES) {
            new Validation().reject("name", "You can keep up to " + MAX_TEMPLATES + " templates").throwIfInvalid();
        }
        var template = parse(userId, UUID.randomUUID(), request);
        store.save(userId, template);
        return template;
    }

    @Transactional
    AllocationTemplateStore.Template update(UUID userId, UUID id, TemplateRequest request) {
        var current = require(userId, id);
        var parsed = parse(userId, id, request);
        var template = new AllocationTemplateStore.Template(id, parsed.name(), parsed.lines(), current.createdAt());
        store.save(userId, template);
        return template;
    }

    @Transactional
    void delete(UUID userId, UUID id) {
        if (!store.delete(userId, id)) {
            throw ApiException.notFound("Template not found");
        }
    }

    /**
     * Applies every line. The {@code Idempotency-Key} covers the whole apply: each line uses a key derived from
     * it, so a retry replays every line and a retry with different amounts is {@code 409 DUPLICATE_REQUEST}.
     */
    @Transactional
    ApplyResult apply(UUID userId, UUID id, ApplyRequest request, String idempotencyKey) {
        var template = require(userId, id);
        List<String> overrides = request == null || request.amounts() == null ? List.of() : request.amounts();
        Validation v = new Validation();
        if (!overrides.isEmpty() && overrides.size() != template.lines().size()) {
            v.reject("amounts", "Give one amount per line");
        }
        v.throwIfInvalid();
        List<Money> amounts = new ArrayList<>();
        for (int i = 0; i < template.lines().size(); i++) {
            String raw = overrides.isEmpty() ? null : overrides.get(i);
            amounts.add(raw == null ? template.lines().get(i).amount()
                    : Amounts.nonNegative("amounts[" + i + "]", raw, v.errors()));
        }
        v.throwIfInvalid();
        Money total = amounts.stream().filter(a -> a != null).reduce(Money.ZERO, Money::plus);
        if (!total.isPositive()) {
            v.reject("amounts", "Nothing to allocate").throwIfInvalid();
        }

        periods.beginWrite(userId, profiles.today(userId));
        for (int i = 0; i < template.lines().size(); i++) {
            var line = template.lines().get(i);
            if (amounts.get(i).isPositive() && !targetOpen(userId, line)) {
                v.reject("lines[" + i + "].toId", line.toType().equals("GOAL")
                        ? "This goal is no longer open; edit the template" : "This account is archived; edit the template");
            }
        }
        v.throwIfInvalid();
        String baseKey = idempotencyKey == null || idempotencyKey.isBlank() ? null
                : "tpl:" + Fingerprint.of(idempotencyKey.strip()).substring(0, 40);
        boolean replay = baseKey != null && ledger.findReplay(userId, lineKey(baseKey, firstApplied(amounts),
                template, amounts)).isPresent();
        if (!replay) {
            Money pool = ledger.balance(userId, LedgerAccountRef.mainPool());
            if (pool.compareTo(total) < 0) {
                throw ApiException.unprocessable(ErrorCode.INSUFFICIENT_POOL,
                        "The main pool has " + pool + ", less than the template's " + total);
            }
        }
        List<MoneyMovements.MovementResponse> posted = new ArrayList<>();
        for (int i = 0; i < template.lines().size(); i++) {
            if (!amounts.get(i).isPositive()) {
                continue;
            }
            var line = template.lines().get(i);
            posted.add(movements.allocate(userId, line.toType(), line.toId().toString(), amounts.get(i).toString(),
                    baseKey == null ? null : baseKey + ":" + i));
        }
        return new ApplyResult(id, total, posted);
    }

    private static int firstApplied(List<Money> amounts) {
        for (int i = 0; i < amounts.size(); i++) {
            if (amounts.get(i).isPositive()) {
                return i;
            }
        }
        return 0;
    }

    /** The idempotency record of line {@code i}, as {@link MoneyMovements#allocate} would build it. */
    private static com.fintrack.ledger.Idempotency lineKey(String baseKey, int i,
                                                           AllocationTemplateStore.Template t, List<Money> amounts) {
        var line = t.lines().get(i);
        boolean goal = line.toType().equals("GOAL");
        return new com.fintrack.ledger.Idempotency(baseKey + ":" + i, goal
                ? Fingerprint.of("allocation", "goal", line.toId(), amounts.get(i))
                : Fingerprint.of("allocation", line.toId(), amounts.get(i)));
    }

    private boolean targetOpen(UUID userId, AllocationTemplateStore.Line line) {
        return line.toType().equals("GOAL") ? goals.isOpen(userId, line.toId())
                : accounts.find(userId, line.toId()).filter(a -> !a.archived()).isPresent();
    }

    private AllocationTemplateStore.Template require(UUID userId, UUID id) {
        return store.find(userId, id).orElseThrow(() -> ApiException.notFound("Template not found"));
    }

    private AllocationTemplateStore.Template parse(UUID userId, UUID id, TemplateRequest request) {
        Validation v = new Validation();
        String name = v.requiredText("name", request.name(), 40);
        List<LineRequest> raw = request.lines() == null ? List.of() : request.lines();
        if (raw.isEmpty() || raw.size() > MAX_LINES) {
            v.reject("lines", "Add 1–" + MAX_LINES + " lines");
        }
        List<AllocationTemplateStore.Line> lines = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < raw.size() && i < MAX_LINES; i++) {
            LineRequest l = raw.get(i);
            String prefix = "lines[" + i + "].";
            String type = l.toType() == null ? null : l.toType().strip().toUpperCase(java.util.Locale.ROOT);
            if (!"ACCOUNT".equals(type) && !"GOAL".equals(type)) {
                v.reject(prefix + "toType", "Must be ACCOUNT or GOAL");
            }
            UUID target = v.uuid(prefix + "toId", l.toId(), true);
            Money amount = Amounts.positive(prefix + "amount", l.amount(), v.errors());
            if (target != null && type != null && !seen.add(type + target)) {
                v.reject(prefix + "toId", "Each account or goal can appear once");
            }
            if (target != null && ("ACCOUNT".equals(type) || "GOAL".equals(type))) {
                var line = new AllocationTemplateStore.Line(type, target, amount);
                if (!targetOpen(userId, line)) {
                    v.reject(prefix + "toId", "GOAL".equals(type) ? "Choose an open goal" : "Choose an active account");
                }
                lines.add(line);
            }
        }
        if (name != null && store.nameTaken(userId, name, id)) {
            v.reject("name", "You already have a template with this name");
        }
        v.throwIfInvalid();
        return new AllocationTemplateStore.Template(id, name, lines, clock.instant());
    }
}
