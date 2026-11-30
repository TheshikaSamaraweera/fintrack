import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import { insightsApi, queryKeys } from '../api/endpoints';
import type { DayHighlight } from '../api/types';
import { AllocationBars, CategoryDonut, TrendLine } from '../components/Charts';
import { Heatmap } from '../components/Heatmap';
import { Icon } from '../components/Icon';
import { Money } from '../components/Money';
import { ProgressBar } from '../components/ProgressBar';
import { useAccounts } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { formatDay, todayIn } from '../lib/dates';

function shiftMonth(month: string, by: number): string {
  const [y, m] = month.split('-').map(Number) as [number, number];
  const d = new Date(Date.UTC(y, m - 1 + by, 1));
  return d.toISOString().slice(0, 7);
}

/** Monthly summary (SPEC §4.10). */
export function MonthlySummaryPage() {
  const { data: profile } = useProfile();
  const { data: accounts = [] } = useAccounts();
  const [params, setParams] = useSearchParams();
  const thisMonth = todayIn(profile?.timeZone).slice(0, 7);
  const month = params.get('month') ?? thisMonth;
  const monthly = useQuery({
    queryKey: queryKeys.monthly(month),
    queryFn: () => insightsApi.monthly(month),
  });
  const limited = accounts.filter((a) => a.type === 'SPENDING' || a.type === 'FAMILY');
  const [heatAccount, setHeatAccount] = useState<string>('');
  const heatId = heatAccount || limited[0]?.id || '';
  const heat = useQuery({
    queryKey: queryKeys.heatmap(heatId, month),
    queryFn: () => insightsApi.heatmap(heatId, month),
    enabled: !!heatId,
  });
  const s = monthly.data?.summary;
  const title = new Intl.DateTimeFormat(profile?.locale, {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(`${month}-01T00:00:00Z`));

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/insights" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="flex-1 text-2xl font-bold">Month</h1>
      </header>
      <nav className="flex items-center justify-between" aria-label="Choose month">
        <button
          type="button"
          className="btn-icon"
          aria-label="Previous month"
          onClick={() => setParams({ month: shiftMonth(month, -1) }, { replace: true })}
        >
          <Icon name="back" className="size-5" />
        </button>
        <p className="font-semibold">
          {title}
          {monthly.data && !monthly.data.closed && <span className="ml-2 text-sm font-normal text-muted">so far</span>}
        </p>
        <button
          type="button"
          className="btn-icon"
          aria-label="Next month"
          disabled={month >= thisMonth}
          onClick={() => setParams({ month: shiftMonth(month, 1) }, { replace: true })}
        >
          <Icon name="chevron" className="size-5" />
        </button>
      </nav>

      {!s ? (
        <div className="card h-48 animate-pulse" aria-label="Loading" />
      ) : (
        <>
          <section className="card" aria-label="Month totals">
            <dl className="grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
              <Stat label="Income" value={<Money amount={s.totals.income} />} />
              <Stat label="Allocated" value={<Money amount={s.totals.allocated} />} />
              <Stat label="Spent" value={<Money amount={s.totals.spent} />} />
              <Stat
                label="Saved vs limits"
                value={
                  <span className={s.totals.saved.startsWith('-') ? 'text-exceeded' : 'text-saved'}>
                    <Money amount={s.totals.saved} signed />
                  </span>
                }
              />
              <Stat label="Into goals" value={<Money amount={s.totals.goalContributions} />} />
              <Stat label="Main pool change" value={<Money amount={s.totals.poolChange} signed />} />
            </dl>
          </section>

          {(s.bestDay || s.worstDay) && (
            <section className="grid grid-cols-2 gap-2">
              {s.bestDay && <Highlight title="Best day" day={s.bestDay} locale={profile?.locale} />}
              {s.worstDay && <Highlight title="Toughest day" day={s.worstDay} locale={profile?.locale} />}
            </section>
          )}

          {heatId && (
            <section className="card" aria-labelledby="heat-title">
              <div className="mb-3 flex items-center justify-between gap-2">
                <h2 id="heat-title" className="font-semibold">
                  Daily results
                </h2>
                {limited.length > 1 && (
                  <select
                    aria-label="Account"
                    value={heatId}
                    onChange={(e) => setHeatAccount(e.target.value)}
                    className="field-input w-auto py-1 text-sm"
                  >
                    {limited.map((a) => (
                      <option key={a.id} value={a.id}>
                        {a.name}
                      </option>
                    ))}
                  </select>
                )}
              </div>
              {heat.data ? (
                <Heatmap days={heat.data.days} weekStart={profile?.weekStart} locale={profile?.locale} />
              ) : (
                <div className="h-56 animate-pulse rounded-xl bg-line" />
              )}
            </section>
          )}

          <section className="card" aria-labelledby="alloc-title">
            <h2 id="alloc-title" className="mb-2 font-semibold">
              Allocated vs spent
            </h2>
            <AllocationBars accounts={s.accounts} />
          </section>

          <section className="card" aria-labelledby="cat-title">
            <h2 id="cat-title" className="mb-2 font-semibold">
              Categories
            </h2>
            <CategoryDonut total={s.totals.spent} categories={s.categories} />
          </section>

          <section className="card" aria-labelledby="trend-title">
            <h2 id="trend-title" className="mb-2 font-semibold">
              Last 6 months
            </h2>
            <TrendLine points={s.trend} locale={profile?.locale} />
          </section>

          {s.goals.length > 0 && (
            <section className="card" aria-labelledby="goals-title">
              <h2 id="goals-title" className="mb-2 font-semibold">
                Goals
              </h2>
              <ul className="flex flex-col gap-3 text-sm">
                {s.goals.map((g) => (
                  <li key={g.goalId}>
                    <div className="flex justify-between">
                      <span className="font-medium">{g.name}</span>
                      <span className="text-muted">
                        +<Money amount={g.contributed} /> this month
                      </span>
                    </div>
                    <ProgressBar percent={g.progressPercent} />
                  </li>
                ))}
              </ul>
            </section>
          )}
        </>
      )}
    </div>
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

function Highlight({ title, day, locale }: { title: string; day: DayHighlight; locale?: string }) {
  const over = day.result.startsWith('-');
  return (
    <div className="card text-sm">
      <p className="text-muted">{title}</p>
      <p className={`font-bold ${over ? 'text-exceeded' : 'text-saved'}`}>
        {over ? '▼ ' : '▲ '}
        <Money amount={day.result} signed />
      </p>
      <p className="text-xs text-muted">
        {formatDay(day.date, locale)} · {day.accountName}
      </p>
    </div>
  );
}
