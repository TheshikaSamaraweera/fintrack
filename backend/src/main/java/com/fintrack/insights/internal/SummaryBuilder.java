package com.fintrack.insights.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.accounts.DailyLimits;
import com.fintrack.insights.DayResult;
import com.fintrack.insights.DayStatus;
import com.fintrack.insights.GoalProgressSource;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.shared.Money;
import com.fintrack.transactions.CategoryTotal;
import com.fintrack.transactions.ExpenseQueries;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Computes summaries from derived data (day results, expenses, the ledger). The same code produces the
 * live view and the snapshot, so a snapshot equals what a live computation would have shown at close.
 */
@Component
class SummaryBuilder {

    static final int TOP_CATEGORIES = 3;
    static final int TREND_MONTHS = 6;

    private final AccountsApi accounts;
    private final ExpenseQueries expenses;
    private final DayResultStore results;
    private final LedgerService ledger;
    private final GoalProgressSource goals;

    SummaryBuilder(AccountsApi accounts, ExpenseQueries expenses, DayResultStore results, LedgerService ledger,
                   GoalProgressSource goals) {
        this.accounts = accounts;
        this.expenses = expenses;
        this.results = results;
        this.ledger = ledger;
        this.goals = goals;
    }

    /** @param accountId null = every open account */
    Summaries.WeeklySummary weekly(UUID userId, UUID accountId, LocalDate weekStart, LocalDate today) {
        LocalDate weekEnd = weekStart.plusDays(6);
        List<AccountInfo> scope = accountId == null
                ? accounts.list(userId, false)
                : List.of(accounts.find(userId, accountId).orElseThrow());

        List<Summaries.AccountWeek> weeks = new ArrayList<>();
        Money spent = Money.ZERO;
        Money net = Money.ZERO;
        int saved = 0;
        int exceeded = 0;
        for (AccountInfo account : scope) {
            Summaries.AccountWeek week = accountWeek(userId, account, weekStart, weekEnd, today);
            weeks.add(week);
            spent = spent.plus(week.spent());
            net = net.plus(week.netResult());
            saved += week.savedDays();
            exceeded += week.exceededDays();
        }
        return new Summaries.WeeklySummary(weekStart, weekEnd, accountId, spent, net, saved, exceeded, weeks,
                topCategories(userId, accountId, weekStart, weekEnd));
    }

    private Summaries.AccountWeek accountWeek(UUID userId, AccountInfo account, LocalDate start, LocalDate end,
                                              LocalDate today) {
        Map<LocalDate, DayResult> closed = new HashMap<>();
        for (DayResult r : results.list(userId, account.id(), start, end)) {
            if (r.date().isBefore(today)) {
                closed.put(r.date(), r);
            }
        }
        Map<LocalDate, Money> limitSpend = expenses.limitSpendByDay(userId, account.id(), start, end);
        DailyLimits limits = accounts.dailyLimits(userId, account.id());
        List<Summaries.DayBar> days = new ArrayList<>();
        Money net = Money.ZERO;
        int saved = 0;
        int exceeded = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            DayResult r = closed.get(d);
            if (r != null) {
                days.add(new Summaries.DayBar(d, r.spent(), r.limit(), r.status(), r.result()));
                net = net.plus(r.result());
                saved += r.status() == DayStatus.SAVED ? 1 : 0;
                exceeded += r.status() == DayStatus.EXCEEDED ? 1 : 0;
            } else {
                Money limit = limits.on(d).orElse(null);
                days.add(new Summaries.DayBar(d, limitSpend.getOrDefault(d, Money.ZERO), limit, null, null));
            }
        }
        return new Summaries.AccountWeek(account.id(), account.name(), account.color(),
                expenses.totalSpent(userId, account.id(), start, end), net, saved, exceeded, days);
    }

    private List<Summaries.CategoryTrend> topCategories(UUID userId, UUID accountId, LocalDate start, LocalDate end) {
        List<CategoryTotal> week = expenses.byCategory(userId, accountId, start, end);
        Map<UUID, Money> previous = new HashMap<>();
        for (CategoryTotal t : expenses.byCategory(userId, accountId, start.minusWeeks(4), start.minusDays(1))) {
            previous.put(t.categoryId(), t.amount());
        }
        return week.stream().limit(TOP_CATEGORIES).map(t -> {
            Money average = previous.getOrDefault(t.categoryId(), Money.ZERO).dividedBy(4);
            Integer change = average.isPositive()
                    ? t.amount().amount().subtract(average.amount()).multiply(BigDecimal.valueOf(100))
                    .divide(average.amount(), 0, RoundingMode.HALF_EVEN).intValue()
                    : null;
            return new Summaries.CategoryTrend(t.categoryId(), t.name(), t.icon(), t.amount(), average, change);
        }).toList();
    }

    Summaries.MonthlySummary monthly(UUID userId, YearMonth month, LocalDate today) {
        LocalDate start = month.atDay(1);
        LocalDate end = month.atEndOfMonth();
        LocalDate asOf = end.isBefore(today) ? end : today;
        LedgerAccountRef pool = LedgerAccountRef.mainPool();
        Map<JournalType, Money> poolFlows = ledger.netFlows(userId, pool, start, end);

        List<Summaries.AccountMonth> accountMonths = new ArrayList<>();
        Money saved = Money.ZERO;
        Summaries.DayHighlight best = null;
        Summaries.DayHighlight worst = null;
        for (AccountInfo account : accounts.list(userId, true)) {
            LedgerAccountRef ref = LedgerAccountRef.account(account.id());
            Money allocated = ledger.netFlows(userId, ref, start, end).getOrDefault(JournalType.ALLOCATION, Money.ZERO);
            Money spent = expenses.totalSpent(userId, account.id(), start, end);
            if (account.archived() && allocated.isZero() && spent.isZero()) {
                continue;
            }
            Money net = Money.ZERO;
            int savedDays = 0;
            int exceededDays = 0;
            for (DayResult r : results.list(userId, account.id(), start, end)) {
                if (!r.date().isBefore(today)) {
                    continue;
                }
                net = net.plus(r.result());
                savedDays += r.status() == DayStatus.SAVED ? 1 : 0;
                exceededDays += r.status() == DayStatus.EXCEEDED ? 1 : 0;
                Summaries.DayHighlight h = new Summaries.DayHighlight(account.id(), account.name(), r.date(), r.result());
                if (best == null || r.result().compareTo(best.result()) > 0) {
                    best = h;
                }
                if (worst == null || r.result().compareTo(worst.result()) < 0) {
                    worst = h;
                }
            }
            saved = saved.plus(net);
            accountMonths.add(new Summaries.AccountMonth(account.id(), account.name(), account.color(), allocated,
                    spent, net, savedDays, exceededDays));
        }
        if (best != null && best == worst) {
            worst = null; // one day can't be both
        }

        List<GoalProgressSource.GoalProgress> goalProgress = goals.progress(userId, start, asOf);
        Money contributed = goalProgress.stream().map(GoalProgressSource.GoalProgress::contributed)
                .reduce(Money.ZERO, Money::plus);
        Money poolChange = ledger.balanceThrough(userId, pool, end)
                .minus(ledger.balanceThrough(userId, pool, start.minusDays(1)));

        List<Summaries.TrendPoint> trend = new ArrayList<>();
        for (int i = TREND_MONTHS - 1; i >= 0; i--) {
            YearMonth m = month.minusMonths(i);
            trend.add(new Summaries.TrendPoint(m.toString(),
                    expenses.totalSpentAll(userId, m.atDay(1), m.atEndOfMonth())));
        }

        Summaries.Totals totals = new Summaries.Totals(
                poolFlows.getOrDefault(JournalType.INCOME, Money.ZERO),
                poolFlows.getOrDefault(JournalType.ALLOCATION, Money.ZERO).negate(),
                expenses.totalSpentAll(userId, start, end), saved, contributed, poolChange);
        accountMonths.sort(Comparator.comparing(Summaries.AccountMonth::name, String.CASE_INSENSITIVE_ORDER));
        return new Summaries.MonthlySummary(month.toString(), start, end, totals, accountMonths,
                expenses.byCategory(userId, null, start, end), trend, best, worst, goalProgress);
    }

    Optional<Money> limitOn(UUID userId, UUID accountId, LocalDate date) {
        return accounts.dailyLimits(userId, accountId).on(date);
    }
}
