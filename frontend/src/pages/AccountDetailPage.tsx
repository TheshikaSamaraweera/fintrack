import { useMemo, useState } from 'react';
import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import { accountsApi, categoriesApi, insightsApi, moneyApi, queryKeys } from '../api/endpoints';
import type { AccountOverview, DayResult, Expense, FixedDeposit } from '../api/types';
import { CategoryDonut, WeekBars, type DayBar } from '../components/Charts';
import { Heatmap } from '../components/Heatmap';
import { Icon } from '../components/Icon';
import { LimitRing } from '../components/LimitRing';
import { ForecastLine } from '../components/ForecastLine';
import { Money } from '../components/Money';
import { MoveMoneySheet } from '../components/MoveMoneySheet';
import { useQuickAdd } from '../components/quickAddContext';
import { ResultBadge } from '../components/ResultBadge';
import { StreakChip } from '../components/StreakChip';
import { useOverview } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { addDays, formatDay, startOfWeek, timeIn, todayIn } from '../lib/dates';
import { accountTypeLabel } from '../lib/labels';
import { sum } from '../lib/money';

type Tab = 'today' | 'week' | 'month';

export function AccountDetailPage() {
  const { id = '' } = useParams();
  const { data: profile } = useProfile();
  const quickAdd = useQuickAdd();
  const [tab, setTab] = useState<Tab>('today');
  const [moving, setMoving] = useState(false);
  const account = useQuery({ queryKey: queryKeys.account(id), queryFn: () => accountsApi.get(id) });
  const overview = useOverview(id);
  const today = overview.data?.today.date ?? todayIn(profile?.timeZone);
  const monthStart = `${today.slice(0, 8)}01`;
  const weekStart = startOfWeek(today, profile?.weekStart);
  const from = tab === 'today' ? today : tab === 'week' ? weekStart : monthStart;

  const dayResults = useQuery({
    queryKey: queryKeys.dayResults(id, monthStart < weekStart ? monthStart : weekStart, today),
    queryFn: () => accountsApi.dayResults(id, monthStart < weekStart ? monthStart : weekStart, today),
  });
  const expenses = useInfiniteQuery({
    queryKey: [...queryKeys.expenses(id), from, today],
    queryFn: ({ pageParam }) => accountsApi.expenses(id, { from, to: today, limit: 50, cursor: pageParam }),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
  });
  const categories = useQuery({ queryKey: [...queryKeys.categories, 'all'], queryFn: () => categoriesApi.list(true) });
  const breakdown = useQuery({
    queryKey: queryKeys.breakdown(today.slice(0, 7), id),
    queryFn: () => moneyApi.categoryBreakdown(today.slice(0, 7), id),
    enabled: tab === 'month',
  });

  const weekly = useQuery({
    queryKey: queryKeys.weekly(weekStart, id),
    queryFn: () => insightsApi.weekly(weekStart, id),
    enabled: tab === 'week',
  });
  const heat = useQuery({
    queryKey: queryKeys.heatmap(id, today.slice(0, 7)),
    queryFn: () => insightsApi.heatmap(id, today.slice(0, 7)),
    enabled: tab === 'month' && !!overview.data?.today.limit,
  });

  const results = useMemo(() => new Map((dayResults.data ?? []).map((r) => [r.date, r])), [dayResults.data]);
  const categoryById = useMemo(() => new Map((categories.data ?? []).map((c) => [c.id, c])), [categories.data]);
  const items = expenses.data?.pages.flatMap((p) => p.items) ?? [];

  if (account.isError) return <p className="text-muted">Account not found.</p>;
  const a = account.data;

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/accounts" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <div className="min-w-0 flex-1">
          <h1 className="truncate text-2xl font-bold">{a?.name ?? '…'}</h1>
          {a && <p className="text-sm text-muted">{accountTypeLabel(a.type)}{a.archived ? ' · Archived' : ''}</p>}
        </div>
        <Link to={`/accounts/${id}/edit`} aria-label="Edit account" className="btn-icon">
          <Icon name="edit" className="size-5" />
        </Link>
      </header>

      {overview.data ? <Header overview={overview.data} /> : <div className="card h-40 animate-pulse" aria-label="Loading" />}

      {a?.fd && <FixedDepositPanel fd={a.fd} balance={a.balance} locale={profile?.locale} />}

      {overview.data && <ForecastLine forecast={overview.data.forecast} />}

      {overview.data?.runway && (
        <div role="status" className="flex gap-3 rounded-2xl border border-exceeded/40 bg-exceeded/10 p-3 text-sm">
          <Icon name="alert" className="size-5 shrink-0 text-exceeded" />
          <p>
            At your daily limit, this account runs out on{' '}
            <strong>{formatDay(overview.data.runway.runOutDate, profile?.locale, { weekday: 'long' })}</strong>.
          </p>
        </div>
      )}

      {overview.data?.learning && !overview.data.learning.ready && (
        <p className="text-sm text-muted" role="status">
          Learning your pattern ({overview.data.learning.days}/{overview.data.learning.required} days) — spending alerts
          start after that.
        </p>
      )}

      {a && !a.archived && (
        <div className="grid grid-cols-2 gap-2">
          <button type="button" className="btn-secondary" onClick={() => setMoving(true)}>
            <Icon name="swap" className="mr-1.5 size-5" /> Move money
          </button>
          <button type="button" className="btn-primary" onClick={() => quickAdd.open({ accountId: id })}>
            <Icon name="plus" className="mr-1.5 size-5" /> Expense
          </button>
        </div>
      )}

      <div role="tablist" aria-label="Range" className="grid grid-cols-3 rounded-xl bg-line/60 p-1">
        {(['today', 'week', 'month'] as Tab[]).map((t) => (
          <button
            key={t}
            role="tab"
            type="button"
            aria-selected={tab === t}
            onClick={() => setTab(t)}
            className={`min-h-10 rounded-lg text-sm font-semibold capitalize ${tab === t ? 'bg-surface shadow-sm' : 'text-muted'}`}
          >
            {t}
          </button>
        ))}
      </div>

      <section className="card" aria-label={`${tab} summary`}>
        {tab === 'today' && overview.data && <LimitRing today={overview.data.today} />}
        {tab === 'week' && overview.data && (
          <>
            <WeekBars
              days={
                weekly.data?.summary.accounts[0]?.days.map((d) => ({
                  date: d.date,
                  label: formatDay(d.date, profile?.locale, { weekday: 'narrow', day: undefined, month: undefined }),
                  spent: d.spent,
                  limit: d.limit,
                })) ?? weekBars(weekStart, today, results, overview.data, profile?.locale)
              }
            />
            {weekly.data && (
              <Link to={`/insights/weekly?weekStart=${weekStart}&accountId=${id}`} className="mt-2 block text-sm font-medium text-brand">
                Week summary →
              </Link>
            )}
          </>
        )}
        {tab === 'month' && (
          <div className="flex flex-col gap-4">
            {heat.data && <Heatmap days={heat.data.days} weekStart={profile?.weekStart} locale={profile?.locale} />}
            {breakdown.data ? (
              <CategoryDonut total={breakdown.data.total} categories={breakdown.data.categories} />
            ) : (
              <div className="h-44 animate-pulse rounded-xl bg-line" aria-label="Loading" />
            )}
          </div>
        )}
      </section>

      <ExpenseList
        items={items}
        results={results}
        today={today}
        todayStatus={overview.data?.today}
        categoryName={(cid) => categoryById.get(cid)?.name ?? 'Expense'}
        categoryIcon={(cid) => categoryById.get(cid)?.icon ?? 'dots'}
        timeZone={profile?.timeZone}
        locale={profile?.locale}
      />
      {expenses.hasNextPage && (
        <button type="button" className="btn-secondary" onClick={() => void expenses.fetchNextPage()} disabled={expenses.isFetchingNextPage}>
          Load more
        </button>
      )}

      <MoveMoneySheet open={moving} onClose={() => setMoving(false)} initialFrom="pool" initialTo={id} />
    </div>
  );
}

function Header({ overview: o }: { overview: AccountOverview }) {
  const negative = o.balance.startsWith('-');
  const net = o.netSavedThisPeriod;
  const reserved = o.reservedForBills !== '0.00';
  return (
    <section className="card" aria-label="Account summary">
      <div className="flex items-start justify-between gap-2">
        <p className="text-sm text-muted">Balance</p>
        <StreakChip streak={o.streak} />
      </div>
      <p className={`text-3xl font-bold ${negative ? 'text-exceeded' : ''}`}>
        <Money amount={o.balance} />
      </p>
      {negative && <p className="text-sm text-exceeded">This account is overdrawn.</p>}
      {reserved && (
        <p className="mt-1 flex items-center gap-1.5 text-sm text-muted">
          <Icon name="repeat" className="size-4" />
          <span>
            <Money amount={o.reservedForBills} /> reserved for upcoming bills this month
          </span>
        </p>
      )}
      <dl className="mt-3 grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
        <Stat label="Opening this month" value={<Money amount={o.openingAmount} />} />
        <Stat label="Spent this month" value={<Money amount={o.spentThisPeriod} />} />
        <Stat
          label="Net saved so far"
          value={
            <span className={net.startsWith('-') ? 'text-exceeded' : net === '0.00' ? '' : 'text-saved'}>
              <Money amount={net} signed />
            </span>
          }
        />
        <Stat label="Days left" value={`${o.daysLeft}`} />
        <Stat label="Safe to spend / day" value={<Money amount={o.safeToSpendPerDay} />} />
        {o.today.limit && <Stat label="Daily limit" value={<Money amount={o.today.limit} />} />}
      </dl>
    </section>
  );
}

/** Deposit terms with display-only figures (SPEC §4.5). */
function FixedDepositPanel({ fd, balance, locale }: { fd: FixedDeposit; balance: string; locale?: string }) {
  const soon = fd.daysToMaturity <= 7;
  return (
    <section className="card" aria-label="Fixed deposit">
      <h2 className="font-semibold">Fixed deposit</h2>
      <dl className="mt-2 grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
        <Stat label="Principal" value={<Money amount={fd.principal} />} />
        <Stat label="Rate" value={`${fd.ratePct}% a year`} />
        <Stat label="Started" value={formatDay(fd.startDate, locale, { year: 'numeric', weekday: undefined })} />
        <Stat label="Matures" value={formatDay(fd.maturityDate, locale, { year: 'numeric', weekday: undefined })} />
        <Stat label="Expected interest" value={<Money amount={fd.expectedInterest} />} />
        <Stat label="At maturity" value={<Money amount={fd.maturityValue} />} />
      </dl>
      <p className={`mt-3 text-sm ${soon ? 'font-medium text-brand' : 'text-muted'}`} role={soon ? 'status' : undefined}>
        {fd.daysToMaturity === 0
          ? 'Matured.'
          : `${fd.daysToMaturity} ${fd.daysToMaturity === 1 ? 'day' : 'days'} to maturity.`}{' '}
        {fd.autoRenew ? 'Set to renew automatically.' : 'Not set to renew.'}
      </p>
      {balance === '0.00' && (
        <p className="mt-1 text-xs text-muted">
          Figures are estimates (simple interest). Move the deposit's money into this account to track it in your balance.
        </p>
      )}
    </section>
  );
}

function Stat({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div>
      <dt className="text-muted">{label}</dt>
      <dd className="font-semibold tabular-nums">{value}</dd>
    </div>
  );
}

function weekBars(weekStart: string, today: string, results: Map<string, DayResult>, o: AccountOverview, locale?: string): DayBar[] {
  return Array.from({ length: 7 }, (_, i) => {
    const date = addDays(weekStart, i);
    const label = formatDay(date, locale, { weekday: 'narrow', day: undefined, month: undefined });
    if (date === today) return { date, label, spent: o.today.spent, limit: o.today.limit };
    const r = results.get(date);
    return { date, label, spent: date > today ? '0.00' : (r?.spent ?? '0.00'), limit: r?.limit ?? o.today.limit };
  });
}

function ExpenseList({ items, results, today, todayStatus, categoryName, categoryIcon, timeZone, locale }: {
  items: Expense[];
  results: Map<string, DayResult>;
  today: string;
  todayStatus?: AccountOverview['today'];
  categoryName: (id: string) => string;
  categoryIcon: (id: string) => string;
  timeZone?: string;
  locale?: string;
}) {
  const groups = useMemo(() => {
    const map = new Map<string, Expense[]>();
    for (const e of items) map.set(e.businessDate, [...(map.get(e.businessDate) ?? []), e]);
    return [...map.entries()];
  }, [items]);

  if (items.length === 0) {
    return <p className="py-6 text-center text-sm text-muted">No expenses in this range.</p>;
  }
  return (
    <div className="flex flex-col gap-4">
      {groups.map(([date, list]) => {
        const r = date === today ? null : results.get(date);
        const live = date === today && todayStatus?.status;
        return (
          <section key={date} aria-labelledby={`day-${date}`}>
            <div className="mb-2 flex items-center justify-between gap-2">
              <h3 id={`day-${date}`} className="text-sm font-semibold">
                {date === today ? 'Today' : formatDay(date, locale)}
                <span className="ml-2 font-normal text-muted">
                  <Money amount={sum(list.map((e) => e.amount))} />
                </span>
              </h3>
              {r && <ResultBadge status={r.status} amount={r.result} />}
              {live && todayStatus?.remaining && (
                <span className="text-xs font-semibold text-muted">
                  {todayStatus.remaining.startsWith('-') ? (
                    <span className="text-exceeded">
                      ▼ Over by <Money amount={todayStatus.remaining.slice(1)} />
                    </span>
                  ) : (
                    <>
                      <Money amount={todayStatus.remaining} /> left today
                    </>
                  )}
                </span>
              )}
            </div>
            <ul className="card divide-y divide-line p-0">
              {list.map((e) => (
                <li key={e.id}>
                  <Link to={`/expenses/${e.id}`} className="flex min-h-14 items-center gap-3 px-4 py-2">
                    <Icon name={categoryIcon(e.categoryId)} className="size-5 text-muted" />
                    <div className="min-w-0 flex-1">
                      <p className="truncate font-medium">{categoryName(e.categoryId)}</p>
                      <p className="truncate text-xs text-muted">
                        {timeIn(e.occurredAt, timeZone)}
                        {e.note ? ` · ${e.note}` : ''}
                        {e.excludedFromLimit ? ' · not counted in limit' : ''}
                      </p>
                    </div>
                    <span className="font-semibold">
                      <Money amount={e.amount} />
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          </section>
        );
      })}
    </div>
  );
}
