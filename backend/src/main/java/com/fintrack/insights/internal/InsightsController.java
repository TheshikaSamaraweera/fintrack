package com.fintrack.insights.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.budgeting.PeriodApi;
import com.fintrack.budgeting.PeriodView;
import com.fintrack.identity.CurrentUser;
import com.fintrack.insights.AnomalyRules;
import com.fintrack.insights.DayResult;
import com.fintrack.insights.DayStatus;
import com.fintrack.insights.Forecast;
import com.fintrack.insights.Runway;
import com.fintrack.insights.Streak;
import com.fintrack.transactions.RecurringBillsApi;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.Money;
import com.fintrack.shared.ValidationFailedException;
import com.fintrack.transactions.CategoryTotal;
import com.fintrack.transactions.ExpenseQueries;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
class InsightsController {

    static final int MAX_RANGE_DAYS = 366;

    private final AccountsApi accounts;
    private final PeriodApi periods;
    private final LedgerService ledger;
    private final ExpenseQueries expenses;
    private final DayResultStore results;
    private final ProfileApi profiles;
    private final RecurringBillsApi bills;
    private final ForecastStore forecasts;
    private final Clock clock;

    InsightsController(AccountsApi accounts, PeriodApi periods, LedgerService ledger, ExpenseQueries expenses,
                       DayResultStore results, ProfileApi profiles, RecurringBillsApi bills, ForecastStore forecasts,
                       Clock clock) {
        this.bills = bills;
        this.forecasts = forecasts;
        this.clock = clock;
        this.accounts = accounts;
        this.periods = periods;
        this.ledger = ledger;
        this.expenses = expenses;
        this.results = results;
        this.profiles = profiles;
    }

    /** Today's live numbers. {@code limit}/{@code remaining}/{@code status} are null when there is no limit. */
    record Today(LocalDate date, Money limit, Money spent, Money remaining, DayStatus status) {
    }

    /** Present only when the balance won't last the period at the daily limit. */
    record RunwayWarning(LocalDate runOutDate, String message) {
    }

    /** Anomaly learning gate (SPEC §4.11): "Learning your pattern ({days}/21 days)". */
    record Learning(int days, int required, boolean ready) {
    }

    /** Account header values (SPEC §4.8). {@code learning} is null for accounts without daily limits. */
    /**
     * Account header values (SPEC §4.8). {@code streak} is null for accounts without daily limits;
     * {@code reservedForBills} is what this month's unconfirmed recurring bills will take (SPEC §4.14);
     * {@code forecast} is the month-end projection from the nightly model, null when there is no recent one.
     */
    record AccountOverview(UUID accountId, String yearMonth, Money openingAmount, Money spentThisPeriod, Money balance,
                           long daysLeft, Today today, Money netSavedThisPeriod, Money safeToSpendPerDay,
                           RunwayWarning runway, Learning learning, Streak streak, Money reservedForBills,
                           Forecast forecast) {
    }

    record AccountStreak(UUID accountId, int current, int best, LocalDate currentSince, LocalDate brokenOn) {
    }

    record CategoryBreakdown(String month, UUID accountId, Money total, List<CategoryTotal> categories) {
    }

    @GetMapping("/api/v1/accounts/{id}/overview")
    @Transactional(readOnly = true)
    AccountOverview overview(@PathVariable UUID id) {
        UUID userId = CurrentUser.require();
        AccountInfo account = accounts.find(userId, id).orElseThrow(() -> ApiException.notFound("Account not found"));
        LocalDate today = profiles.today(userId);
        PeriodView period = periods.currentMonth(userId);
        LedgerAccountRef ref = LedgerAccountRef.account(account.id());

        Money carried = ledger.balanceThrough(userId, ref, period.start().minusDays(1));
        Money allocated = ledger.netFlows(userId, ref, period.start(), period.end())
                .getOrDefault(JournalType.ALLOCATION, Money.ZERO);
        Money balance = ledger.balance(userId, ref);
        long daysLeft = ChronoUnit.DAYS.between(today, period.end()) + 1;

        Money limit = accounts.dailyLimits(userId, id).on(today).orElse(null);
        Money spentToday = expenses.limitSpendByDay(userId, id, today, today).getOrDefault(today, Money.ZERO);
        DayResult live = limit == null ? null : DayResult.of(today, limit, spentToday);
        Today todayValues = new Today(today, limit, spentToday, live == null ? null : live.result(),
                live == null ? null : live.status());

        RunwayWarning runway = Runway.runOutDate(balance, limit, today, daysLeft)
                .map(date -> new RunwayWarning(date, "At your daily limit, this account runs out on " + date + "."))
                .orElse(null);

        Money spent = expenses.totalSpent(userId, id, period.start(), period.end());
        Money reserved = bills.reservedThisMonth(userId, id, period.yearMonth());
        Forecast forecast = null;
        if (account.type().supportsDailyLimit()) {
            ForecastStore.Expected expected = forecasts.expected(userId, id, today, period.end());
            forecast = Forecast.project(new Forecast.Inputs(spent, balance, spentToday, reserved, today,
                    period.end()), expected.byDay(), expected.computedAt(), clock.instant()).orElse(null);
        }

        return new AccountOverview(id, period.yearMonth().toString(), carried.plus(allocated), spent, balance,
                daysLeft, todayValues, results.netResult(userId, id, period.start(), today.minusDays(1)),
                Runway.safeToSpendPerDay(balance, daysLeft), runway, learning(userId, account, today),
                account.type().supportsDailyLimit()
                        ? Streak.of(results.list(userId, id, LocalDate.of(2000, 1, 1), today)) : null,
                reserved, forecast);
    }

    /** Streaks of every active spending/family account (SPEC §4.13), for the account cards. */
    @GetMapping("/api/v1/streaks")
    @Transactional(readOnly = true)
    List<AccountStreak> streaks() {
        UUID userId = CurrentUser.require();
        Map<UUID, List<DayResult>> all = results.allByAccount(userId);
        return accounts.list(userId, false).stream().filter(a -> a.type().supportsDailyLimit()).map(a -> {
            Streak s = Streak.of(all.getOrDefault(a.id(), List.of()));
            return new AccountStreak(a.id(), s.current(), s.best(), s.currentSince(), s.brokenOn());
        }).toList();
    }

    private Learning learning(UUID userId, AccountInfo account, LocalDate today) {
        if (!account.type().supportsDailyLimit()) {
            return null;
        }
        int days = expenses.daysWithLimitSpend(userId, account.id(), today);
        return new Learning(Math.min(days, AnomalyRules.LEARNING_DAYS), AnomalyRules.LEARNING_DAYS,
                AnomalyRules.learned(days));
    }

    /** Closed days only (today is live in the overview). Defaults to the current month. */
    @GetMapping("/api/v1/accounts/{id}/day-results")
    @Transactional(readOnly = true)
    List<DayResult> dayResults(@PathVariable UUID id, @RequestParam(required = false) LocalDate from,
                               @RequestParam(required = false) LocalDate to) {
        UUID userId = CurrentUser.require();
        accounts.find(userId, id).orElseThrow(() -> ApiException.notFound("Account not found"));
        PeriodView period = periods.currentMonth(userId);
        LocalDate start = from != null ? from : period.start();
        LocalDate end = to != null ? to : period.end();
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) > MAX_RANGE_DAYS) {
            throw new ValidationFailedException(Map.of("to", "Range must be 0–366 days"));
        }
        return results.list(userId, id, start, end);
    }

    /** Spend per category for a month (the basic monthly donut). {@code accountId} omitted = all accounts. */
    @GetMapping("/api/v1/insights/category-breakdown")
    @Transactional(readOnly = true)
    CategoryBreakdown categoryBreakdown(@RequestParam(required = false) String month,
                                       @RequestParam(required = false) UUID accountId) {
        UUID userId = CurrentUser.require();
        if (accountId != null) {
            accounts.find(userId, accountId).orElseThrow(() -> ApiException.notFound("Account not found"));
        }
        YearMonth ym;
        try {
            ym = month == null ? YearMonth.from(profiles.today(userId)) : YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new ValidationFailedException(Map.of("month", "Use YYYY-MM"));
        }
        List<CategoryTotal> totals = expenses.byCategory(userId, accountId, ym.atDay(1), ym.atEndOfMonth());
        Money total = totals.stream().map(CategoryTotal::amount).reduce(Money.ZERO, Money::plus);
        return new CategoryBreakdown(ym.toString(), accountId, total, totals);
    }
}
