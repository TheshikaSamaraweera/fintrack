package com.fintrack.insights.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.identity.CurrentUser;
import com.fintrack.insights.DayResult;
import com.fintrack.insights.DayStatus;
import com.fintrack.insights.HeatmapScale;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import com.fintrack.shared.ValidationFailedException;
import com.fintrack.transactions.CategoryRef;
import com.fintrack.transactions.CategoryTotal;
import com.fintrack.transactions.ExpenseQueries;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Phase 2 insights: weekly/monthly summaries, heatmap, daily view, anomaly alerts (SPEC §4.10, §4.11, §6). */
@RestController
class SummaryController {

    static final int DEFAULT_ANOMALY_DAYS = 30;

    private final SummaryService summaries;
    private final AnomalyStore anomalies;
    private final DayResultStore results;
    private final AccountsApi accounts;
    private final ExpenseQueries expenses;
    private final ProfileApi profiles;
    private final java.time.Clock clock;

    SummaryController(SummaryService summaries, AnomalyStore anomalies, DayResultStore results, AccountsApi accounts,
                      ExpenseQueries expenses, ProfileApi profiles, java.time.Clock clock) {
        this.summaries = summaries;
        this.anomalies = anomalies;
        this.results = results;
        this.accounts = accounts;
        this.expenses = expenses;
        this.profiles = profiles;
        this.clock = clock;
    }

    /** @param closed true once the week/month has ended (served from the snapshot) */
    record WeeklyResponse(Summaries.WeeklySummary summary, boolean closed, List<AlertView> anomalies) {
    }

    record MonthlyResponse(Summaries.MonthlySummary summary, boolean closed) {
    }

    /** @param kind SAVED, EXCEEDED, ON_TARGET, NO_LIMIT (closed, no limit), TODAY or FUTURE */
    record HeatDay(LocalDate date, String kind, Money spent, Money limit, Money result, int intensity) {
    }

    record Heatmap(String month, UUID accountId, List<HeatDay> days) {
    }

    /** {@code limit}/{@code result}/{@code status} are null without a limit; {@code status} is null until closed. */
    record DailyInsight(LocalDate date, UUID accountId, boolean closed, Money limit, Money limitSpent, Money totalSpent,
                        Money result, DayStatus status, List<CategoryTotal> categories) {
    }

    /**
     * One alert as the user sees it: a rule alert and an ML alert for the same account, category and day are
     * merged (SPEC §11 Phase 4). {@code sources}: "RULE", "ML" or both.
     */
    record AlertView(UUID id, UUID accountId, String accountName, UUID categoryId, String categoryName, String scope,
                     LocalDate businessDate, Money observed, Money baseline, BigDecimal ratio, String message,
                     String label, Instant createdAt, List<String> sources) {
    }

    /** @param label EXPECTED, ONE_TIME, or null to clear */
    record LabelRequest(String label) {
    }

    @GetMapping("/api/v1/insights/weekly")
    @Transactional(readOnly = true)
    WeeklyResponse weekly(@RequestParam(required = false) LocalDate weekStart,
                          @RequestParam(required = false) UUID accountId) {
        UUID userId = CurrentUser.require();
        requireAccount(userId, accountId);
        LocalDate today = profiles.today(userId);
        DayOfWeek first = profiles.weekStartOf(userId).orElse(DayOfWeek.MONDAY);
        LocalDate start = (weekStart != null ? weekStart : today).with(TemporalAdjusters.previousOrSame(first));
        LocalDate end = start.plusDays(6);
        List<AlertView> alerts = alertViews(userId, anomalies.list(userId, start, end, accountId));
        return new WeeklyResponse(summaries.weekly(userId, accountId, start), end.isBefore(today), alerts);
    }

    @GetMapping("/api/v1/insights/monthly")
    @Transactional(readOnly = true)
    MonthlyResponse monthly(@RequestParam(required = false) String month) {
        UUID userId = CurrentUser.require();
        LocalDate today = profiles.today(userId);
        YearMonth ym = month(month, today);
        return new MonthlyResponse(summaries.monthly(userId, ym), ym.atEndOfMonth().isBefore(today));
    }

    @GetMapping("/api/v1/insights/heatmap")
    @Transactional(readOnly = true)
    Heatmap heatmap(@RequestParam(required = false) String month, @RequestParam UUID accountId) {
        UUID userId = CurrentUser.require();
        requireAccount(userId, accountId);
        LocalDate today = profiles.today(userId);
        YearMonth ym = month(month, today);
        Map<LocalDate, DayResult> closed = new HashMap<>();
        for (DayResult r : results.list(userId, accountId, ym.atDay(1), ym.atEndOfMonth())) {
            closed.put(r.date(), r);
        }
        Map<LocalDate, Money> spend = expenses.limitSpendByDay(userId, accountId, ym.atDay(1), ym.atEndOfMonth());
        var limits = accounts.dailyLimits(userId, accountId);
        List<HeatDay> days = new java.util.ArrayList<>();
        for (LocalDate d = ym.atDay(1); !d.isAfter(ym.atEndOfMonth()); d = d.plusDays(1)) {
            DayResult r = closed.get(d);
            if (d.isAfter(today)) {
                days.add(new HeatDay(d, "FUTURE", null, limits.on(d).orElse(null), null, 0));
            } else if (d.equals(today)) {
                days.add(new HeatDay(d, "TODAY", spend.getOrDefault(d, Money.ZERO), limits.on(d).orElse(null), null, 0));
            } else if (r == null) {
                days.add(new HeatDay(d, "NO_LIMIT", spend.getOrDefault(d, Money.ZERO), null, null, 0));
            } else {
                days.add(new HeatDay(d, r.status().name(), r.spent(), r.limit(), r.result(),
                        HeatmapScale.intensity(r.result(), r.limit())));
            }
        }
        return new Heatmap(ym.toString(), accountId, days);
    }

    @GetMapping("/api/v1/insights/daily")
    @Transactional(readOnly = true)
    DailyInsight daily(@RequestParam(required = false) LocalDate date, @RequestParam UUID accountId) {
        UUID userId = CurrentUser.require();
        requireAccount(userId, accountId);
        LocalDate today = profiles.today(userId);
        LocalDate d = date != null ? date : today;
        boolean closed = d.isBefore(today);
        Money limit = accounts.dailyLimits(userId, accountId).on(d).orElse(null);
        Money limitSpent = expenses.limitSpendByDay(userId, accountId, d, d).getOrDefault(d, Money.ZERO);
        DayResult result = limit == null ? null : DayResult.of(d, limit, limitSpent);
        return new DailyInsight(d, accountId, closed, limit, limitSpent, expenses.totalSpent(userId, accountId, d, d),
                result == null ? null : result.result(), closed && result != null ? result.status() : null,
                expenses.byCategory(userId, accountId, d, d));
    }

    /** Newest first. Defaults to the last 30 days. */
    @GetMapping("/api/v1/insights/anomalies")
    @Transactional(readOnly = true)
    List<AlertView> anomalies(@RequestParam(required = false) LocalDate from,
                              @RequestParam(required = false) LocalDate to,
                              @RequestParam(required = false) UUID accountId) {
        UUID userId = CurrentUser.require();
        requireAccount(userId, accountId);
        LocalDate today = profiles.today(userId);
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_ANOMALY_DAYS - 1L);
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) > InsightsController.MAX_RANGE_DAYS) {
            throw new ValidationFailedException(Map.of("to", "Range must be 0–366 days"));
        }
        // Weekly alerts are dated on their week's first day, which can be up to 6 days before {@code from}.
        return alertViews(userId, anomalies.list(userId, start.minusDays(6), end, accountId).stream()
                .filter(a -> a.scope() == AnomalyStore.Scope.WEEK || !a.businessDate().isBefore(start))
                .filter(a -> a.scope() == AnomalyStore.Scope.DAY || !a.businessDate().plusDays(6).isBefore(start))
                .toList());
    }

    /** "Expected" or "One-time" (SPEC §4.11). One-time days/weeks are left out of future baselines. */
    @PostMapping("/api/v1/insights/anomalies/{id}/label")
    @Transactional
    AlertView label(@PathVariable UUID id, @RequestBody LabelRequest r) {
        UUID userId = CurrentUser.require();
        anomalies.find(userId, id).orElseThrow(() -> ApiException.notFound("Alert not found"));
        Validation v = new Validation();
        AnomalyStore.Label label = r.label() == null || r.label().isBlank() ? null
                : v.enumValue("label", AnomalyStore.Label.class, r.label(), null);
        v.throwIfInvalid();
        anomalies.label(userId, id, label, clock.instant());
        return alertViews(userId, anomalies.unitOf(userId, id)).get(0);
    }

    private List<AlertView> alertViews(UUID userId, List<AnomalyStore.Alert> alerts) {
        if (alerts.isEmpty()) {
            return List.of();
        }
        Map<UUID, CategoryRef> categories = expenses.categories(userId);
        Map<UUID, String> accountNames = new HashMap<>();
        for (AccountInfo a : accounts.list(userId, true)) {
            accountNames.put(a.id(), a.name());
        }
        return EnsembleDetector.merge(alerts).stream().map(m -> {
            AnomalyStore.Alert a = m.primary();
            return new AlertView(a.id(), a.accountId(), accountNames.getOrDefault(a.accountId(), "Account"),
                    a.categoryId(), categories.containsKey(a.categoryId()) ? categories.get(a.categoryId()).name()
                    : null, a.scope().name(), a.businessDate(), a.observed(), a.baseline(), a.ratio(), a.message(),
                    m.label() == null ? null : m.label().name(), a.createdAt(), m.sources());
        }).toList();
    }

    private void requireAccount(UUID userId, UUID accountId) {
        if (accountId != null) {
            accounts.find(userId, accountId).orElseThrow(() -> ApiException.notFound("Account not found"));
        }
    }

    private static YearMonth month(String raw, LocalDate today) {
        try {
            return raw == null || raw.isBlank() ? YearMonth.from(today) : YearMonth.parse(raw.strip());
        } catch (DateTimeParseException e) {
            throw new ValidationFailedException(Map.of("month", "Use YYYY-MM"));
        }
    }
}
