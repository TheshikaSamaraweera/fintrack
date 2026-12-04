package com.fintrack.insights.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.insights.AnomalyDetected;
import com.fintrack.insights.AnomalyMessages;
import com.fintrack.insights.AnomalyRules;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Money;
import com.fintrack.transactions.CategoryRef;
import com.fintrack.transactions.ExpenseQueries;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Runs the §4.11 rules at day close (daily check) and week close (weekly check) for SPENDING and FAMILY
 * accounts. Alerts are written once and not revised by later edits (SPEC §4.11, clarified in Phase 2).
 */
@Component
class AnomalyDetector {

    private final ExpenseQueries expenses;
    private final AnomalyStore alerts;
    private final ProfileApi profiles;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    AnomalyDetector(ExpenseQueries expenses, AnomalyStore alerts, ProfileApi profiles,
                    ApplicationEventPublisher events, Clock clock) {
        this.expenses = expenses;
        this.alerts = alerts;
        this.profiles = profiles;
        this.events = events;
        this.clock = clock;
    }

    void daily(UUID userId, AccountInfo account, LocalDate date, Optional<Money> limit) {
        if (!eligible(account) || limit.isEmpty() || !limit.get().isPositive()) {
            return;
        }
        if (!AnomalyRules.learned(expenses.daysWithLimitSpend(userId, account.id(), date))) {
            return;
        }
        LocalDate first = expenses.firstLimitSpendDate(userId, account.id()).orElse(date);
        LocalDate from = date.minusWeeks(AnomalyRules.DAILY_OCCURRENCES + 8L);
        Map<LocalDate, Map<UUID, Money>> byDay = expenses.limitSpendByDayAndCategory(userId, account.id(), from, date);
        Map<UUID, Money> today = byDay.getOrDefault(date, Map.of());
        if (today.isEmpty()) {
            return;
        }
        Money minAbsolute = AnomalyRules.minAbsolute(limit.get());
        BigDecimal k = profiles.anomalySensitivityOf(userId).multiplier();
        Map<UUID, CategoryRef> categories = expenses.categories(userId);

        for (Map.Entry<UUID, Money> e : today.entrySet()) {
            UUID categoryId = e.getKey();
            Set<LocalDate> oneTime = alerts.oneTimeDates(account.id(), categoryId, AnomalyStore.Scope.DAY);
            List<Money> history = new ArrayList<>();
            for (LocalDate d = date.minusWeeks(1); !d.isBefore(first) && !d.isBefore(from)
                    && history.size() < AnomalyRules.DAILY_OCCURRENCES; d = d.minusWeeks(1)) {
                if (!oneTime.contains(d)) {
                    history.add(byDay.getOrDefault(d, Map.of()).getOrDefault(categoryId, Money.ZERO));
                }
            }
            AnomalyRules.daily(e.getValue(), history, minAbsolute, k).ifPresent(f -> save(userId, account, categoryId,
                    AnomalyStore.Scope.DAY, date, f,
                    AnomalyMessages.daily(name(categories, categoryId), date.getDayOfWeek(), f)));
        }
    }

    void weekly(UUID userId, AccountInfo account, LocalDate weekStart, Optional<Money> limitAtWeekEnd) {
        LocalDate weekEnd = weekStart.plusDays(6);
        if (!eligible(account) || limitAtWeekEnd.isEmpty() || !limitAtWeekEnd.get().isPositive()) {
            return;
        }
        if (!AnomalyRules.learned(expenses.daysWithLimitSpend(userId, account.id(), weekEnd))) {
            return;
        }
        LocalDate first = expenses.firstLimitSpendDate(userId, account.id()).orElse(weekStart);
        LocalDate from = weekStart.minusWeeks(AnomalyRules.WEEKLY_HISTORY + 8L);
        Map<LocalDate, Map<UUID, Money>> byDay = expenses.limitSpendByDayAndCategory(userId, account.id(), from,
                weekEnd);
        Map<UUID, CategoryRef> categories = expenses.categories(userId);
        Money minAbsolute = AnomalyRules.minAbsolute(limitAtWeekEnd.get());

        for (UUID categoryId : categoriesIn(byDay, weekStart, weekEnd)) {
            Set<LocalDate> oneTimeDays = alerts.oneTimeDates(account.id(), categoryId, AnomalyStore.Scope.DAY);
            Set<LocalDate> oneTimeWeeks = alerts.oneTimeDates(account.id(), categoryId, AnomalyStore.Scope.WEEK);
            Money thisWeek = weekTotal(byDay, categoryId, weekStart, oneTimeDays);
            List<Money> previous = new ArrayList<>();
            for (LocalDate s = weekStart.minusWeeks(1); !s.plusDays(6).isBefore(first) && !s.isBefore(from)
                    && previous.size() < AnomalyRules.WEEKLY_HISTORY; s = s.minusWeeks(1)) {
                if (!oneTimeWeeks.contains(s)) {
                    previous.add(weekTotal(byDay, categoryId, s, oneTimeDays));
                }
            }
            AnomalyRules.weekly(thisWeek, previous, minAbsolute).ifPresent(f -> save(userId, account, categoryId,
                    AnomalyStore.Scope.WEEK, weekStart, f,
                    AnomalyMessages.weekly(name(categories, categoryId), previous.size(), f)));
        }
    }

    private void save(UUID userId, AccountInfo account, UUID categoryId, AnomalyStore.Scope scope, LocalDate date,
                      AnomalyRules.Finding f, String message) {
        AnomalyStore.Alert alert = new AnomalyStore.Alert(UUID.randomUUID(), userId, account.id(), categoryId, scope,
                date, f.observed(), f.baseline(), f.ratio(), message, null, clock.instant(), AnomalyStore.Source.RULE,
                null);
        if (alerts.insertIfAbsent(alert)) {
            events.publishEvent(new AnomalyDetected(userId, alert.id(), account.id(), message));
        }
    }

    private static boolean eligible(AccountInfo account) {
        return !account.archived() && account.type().supportsDailyLimit();
    }

    private static Money weekTotal(Map<LocalDate, Map<UUID, Money>> byDay, UUID categoryId, LocalDate start,
                                   Set<LocalDate> excludedDays) {
        Money total = Money.ZERO;
        for (int i = 0; i < 7; i++) {
            LocalDate d = start.plusDays(i);
            if (!excludedDays.contains(d)) {
                total = total.plus(byDay.getOrDefault(d, Map.of()).getOrDefault(categoryId, Money.ZERO));
            }
        }
        return total;
    }

    private static Set<UUID> categoriesIn(Map<LocalDate, Map<UUID, Money>> byDay, LocalDate from, LocalDate to) {
        Set<UUID> ids = new java.util.LinkedHashSet<>();
        byDay.forEach((d, m) -> {
            if (!d.isBefore(from) && !d.isAfter(to)) {
                ids.addAll(m.keySet());
            }
        });
        return ids;
    }

    private static String name(Map<UUID, CategoryRef> categories, UUID id) {
        CategoryRef c = categories.get(id);
        return c == null ? "Spending" : c.name();
    }
}
