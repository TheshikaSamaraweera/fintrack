import { useQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import { insightsApi, queryKeys } from '../api/endpoints';
import type { AccountWeek } from '../api/types';
import { AnomalyCard } from '../components/AnomalyCard';
import { WeekBars } from '../components/Charts';
import { Icon } from '../components/Icon';
import { Money } from '../components/Money';
import { useProfile } from '../hooks/useProfile';
import { addDays, formatDay, startOfWeek, todayIn } from '../lib/dates';

/** Weekly summary (SPEC §4.10): bars with the limit line, net result, saved/exceeded days, top categories. */
export function WeeklySummaryPage() {
  const { data: profile } = useProfile();
  const [params, setParams] = useSearchParams();
  const thisWeek = startOfWeek(todayIn(profile?.timeZone), profile?.weekStart);
  const weekStart = startOfWeek(params.get('weekStart') ?? thisWeek, profile?.weekStart);
  const accountId = params.get('accountId') ?? undefined;
  const weekly = useQuery({
    queryKey: queryKeys.weekly(weekStart, accountId),
    queryFn: () => insightsApi.weekly(weekStart, accountId),
  });
  const go = (days: number) => {
    const next = new URLSearchParams(params);
    next.set('weekStart', addDays(weekStart, days));
    setParams(next, { replace: true });
  };
  const s = weekly.data?.summary;

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/insights" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="flex-1 text-2xl font-bold">Week</h1>
      </header>
      <nav className="flex items-center justify-between" aria-label="Choose week">
        <button type="button" className="btn-icon" aria-label="Previous week" onClick={() => go(-7)}>
          <Icon name="back" className="size-5" />
        </button>
        <p className="font-semibold">
          {formatDay(weekStart, profile?.locale, { weekday: undefined })} –{' '}
          {formatDay(addDays(weekStart, 6), profile?.locale, {
            weekday: undefined,
          })}
          {weekly.data && !weekly.data.closed && <span className="ml-2 text-sm font-normal text-muted">so far</span>}
        </p>
        <button
          type="button"
          className="btn-icon"
          aria-label="Next week"
          disabled={weekStart >= thisWeek}
          onClick={() => go(7)}
        >
          <Icon name="chevron" className="size-5" />
        </button>
      </nav>

      {!s ? (
        <div className="card h-48 animate-pulse" aria-label="Loading" />
      ) : (
        <>
          <section className="card grid grid-cols-3 gap-2 text-center text-sm" aria-label="Week totals">
            <div>
              <p className="text-muted">Spent</p>
              <p className="font-bold">
                <Money amount={s.totalSpent} />
              </p>
            </div>
            <div>
              <p className="text-muted">Net</p>
              <p className={`font-bold ${s.netResult.startsWith('-') ? 'text-exceeded' : 'text-saved'}`}>
                <Money amount={s.netResult} signed />
              </p>
            </div>
            <div>
              <p className="text-muted">Days</p>
              <p className="font-bold">
                <span className="text-saved">▲{s.savedDays} saved</span>
                <br />
                <span className="text-exceeded">▼{s.exceededDays} over</span>
              </p>
            </div>
          </section>

          {s.accounts
            .filter((a) => a.days.some((d) => d.limit))
            .map((a) => (
              <AccountWeekCard key={a.accountId} week={a} locale={profile?.locale} />
            ))}

          <section className="card" aria-labelledby="top-title">
            <h2 id="top-title" className="font-semibold">
              Top categories
            </h2>
            {s.topCategories.length === 0 ? (
              <p className="mt-2 text-sm text-muted">No spending this week.</p>
            ) : (
              <ul className="mt-2 flex flex-col gap-2 text-sm">
                {s.topCategories.map((c) => (
                  <li key={c.categoryId} className="flex items-center gap-2">
                    <span className="flex-1">{c.name}</span>
                    <span className="font-semibold">
                      <Money amount={c.amount} />
                    </span>
                    <span
                      className={`w-24 text-right text-xs ${c.changePercent == null ? 'text-muted' : c.changePercent > 0 ? 'text-exceeded' : 'text-saved'}`}
                    >
                      {c.changePercent == null
                        ? 'new'
                        : `${c.changePercent > 0 ? '▲' : c.changePercent < 0 ? '▼' : ''}${Math.abs(c.changePercent)}% vs avg`}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </section>

          {weekly.data && weekly.data.anomalies.length > 0 && (
            <section aria-labelledby="week-alerts" className="flex flex-col gap-3">
              <h2 id="week-alerts" className="font-semibold">
                Unusual this week
              </h2>
              {weekly.data.anomalies.map((a) => (
                <AnomalyCard key={a.id} alert={a} />
              ))}
            </section>
          )}
        </>
      )}
    </div>
  );
}

function AccountWeekCard({ week, locale }: { week: AccountWeek; locale?: string }) {
  return (
    <section className="card" aria-label={`${week.name} this week`}>
      <div className="mb-2 flex items-center justify-between">
        <h2 className="font-semibold">{week.name}</h2>
        <span className={`text-sm font-semibold ${week.netResult.startsWith('-') ? 'text-exceeded' : 'text-saved'}`}>
          <Money amount={week.netResult} signed />
        </span>
      </div>
      <WeekBars
        days={week.days.map((d) => ({
          date: d.date,
          label: formatDay(d.date, locale, {
            weekday: 'narrow',
            day: undefined,
            month: undefined,
          }),
          spent: d.spent,
          limit: d.limit,
        }))}
      />
    </section>
  );
}
