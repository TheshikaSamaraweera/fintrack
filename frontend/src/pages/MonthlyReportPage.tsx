import { useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import { insightsApi, queryKeys } from '../api/endpoints';
import { Icon } from '../components/Icon';
import { Money } from '../components/Money';
import { useProfile } from '../hooks/useProfile';
import { formatDay, todayIn } from '../lib/dates';
import { fraction } from '../lib/money';

/**
 * Printable monthly report (SPEC §4.16). The browser's "Save as PDF" makes the PDF; there is no server-side PDF,
 * which keeps the native image small. Print styles live in index.css (@media print).
 */
export function MonthlyReportPage() {
  const { month = '' } = useParams();
  const { data: profile } = useProfile();
  const report = useQuery({ queryKey: queryKeys.monthly(month), queryFn: () => insightsApi.monthly(month) });
  const s = report.data?.summary;
  const title = new Intl.DateTimeFormat(profile?.locale, { month: 'long', year: 'numeric', timeZone: 'UTC' }).format(
    new Date(`${month}-01T00:00:00Z`),
  );
  const previous = shiftMonth(month, -1);
  const next = shiftMonth(month, 1);
  const thisMonth = todayIn(profile?.timeZone).slice(0, 7);

  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-5 px-4 py-6 print:max-w-none print:p-0">
      <div className="no-print flex items-center gap-2">
        <Link to="/settings" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <Link to={`/reports/${previous}`} className="btn-secondary min-h-10 px-3" aria-label="Previous month">
          ‹
        </Link>
        {next <= thisMonth && (
          <Link to={`/reports/${next}`} className="btn-secondary min-h-10 px-3" aria-label="Next month">
            ›
          </Link>
        )}
        <span className="flex-1" />
        <button type="button" className="btn-primary min-h-10 px-4" onClick={() => window.print()} disabled={!s}>
          <Icon name="printer" className="mr-1.5 size-5" /> Print / Save as PDF
        </button>
      </div>

      <header>
        <p className="text-sm text-muted">FinTrack monthly report</p>
        <h1 className="text-3xl font-bold">{title}</h1>
        <p className="text-sm text-muted">
          {profile?.displayName}
          {report.data && !report.data.closed ? ' · month still open, figures so far' : ''}
        </p>
      </header>

      {report.isPending && <p className="text-muted">Loading…</p>}
      {report.isError && <p className="text-muted">No report for this month.</p>}

      {s && (
        <>
          <section className="report-section" aria-labelledby="r-totals">
            <h2 id="r-totals" className="mb-2 text-lg font-semibold">
              Totals
            </h2>
            <table className="w-full text-sm">
              <tbody className="divide-y divide-line">
                {[
                  ['Income', s.totals.income],
                  ['Allocated to accounts and goals', s.totals.allocated],
                  ['Spent', s.totals.spent],
                  ['Saved under daily limits', s.totals.saved],
                  ['Put into goals', s.totals.goalContributions],
                  ['Change in unallocated pool', s.totals.poolChange],
                ].map(([label, amount]) => (
                  <tr key={label}>
                    <th scope="row" className="py-1.5 text-left font-normal">
                      {label}
                    </th>
                    <td className="py-1.5 text-right font-semibold">
                      <Money amount={amount} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>

          <section className="report-section" aria-labelledby="r-accounts">
            <h2 id="r-accounts" className="mb-2 text-lg font-semibold">
              Accounts
            </h2>
            <table className="w-full text-sm">
              <thead className="text-left text-muted">
                <tr>
                  <th className="py-1 font-medium">Account</th>
                  <th className="py-1 text-right font-medium">Allocated</th>
                  <th className="py-1 text-right font-medium">Spent</th>
                  <th className="py-1 text-right font-medium">Net vs limit</th>
                  <th className="py-1 text-right font-medium">Days under / over</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-line">
                {s.accounts.map((a) => (
                  <tr key={a.accountId}>
                    <td className="py-1.5">{a.name}</td>
                    <td className="py-1.5 text-right"><Money amount={a.allocated} /></td>
                    <td className="py-1.5 text-right"><Money amount={a.spent} /></td>
                    <td className="py-1.5 text-right"><Money amount={a.netResult} signed /></td>
                    <td className="py-1.5 text-right">
                      {a.savedDays} / {a.exceededDays}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>

          <section className="report-section" aria-labelledby="r-categories">
            <h2 id="r-categories" className="mb-2 text-lg font-semibold">
              Spending by category
            </h2>
            {s.categories.length === 0 ? (
              <p className="text-sm text-muted">No spending this month.</p>
            ) : (
              <table className="w-full text-sm">
                <tbody className="divide-y divide-line">
                  {s.categories.map((c) => (
                    <tr key={c.categoryId}>
                      <td className="py-1.5">{c.name}</td>
                      <td className="py-1.5 text-right text-muted">{Math.round(fraction(c.amount, s.totals.spent) * 100)}%</td>
                      <td className="py-1.5 text-right font-semibold"><Money amount={c.amount} /></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>

          {(s.bestDay || s.worstDay) && (
            <section className="report-section text-sm" aria-labelledby="r-days">
              <h2 id="r-days" className="mb-2 text-lg font-semibold">
                Highlights
              </h2>
              {s.bestDay && (
                <p>
                  Best day: {formatDay(s.bestDay.date, profile?.locale)} in {s.bestDay.accountName},{' '}
                  <Money amount={s.bestDay.result} signed /> against the limit.
                </p>
              )}
              {s.worstDay && (
                <p>
                  Hardest day: {formatDay(s.worstDay.date, profile?.locale)} in {s.worstDay.accountName},{' '}
                  <Money amount={s.worstDay.result} signed /> against the limit.
                </p>
              )}
            </section>
          )}

          {s.goals.length > 0 && (
            <section className="report-section" aria-labelledby="r-goals">
              <h2 id="r-goals" className="mb-2 text-lg font-semibold">
                Goals
              </h2>
              <table className="w-full text-sm">
                <tbody className="divide-y divide-line">
                  {s.goals.map((g) => (
                    <tr key={g.goalId}>
                      <td className="py-1.5">{g.name}</td>
                      <td className="py-1.5 text-right">
                        +<Money amount={g.contributed} /> this month
                      </td>
                      <td className="py-1.5 text-right font-semibold">
                        <Money amount={g.saved} /> of <Money amount={g.target} /> ({g.progressPercent}%)
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
          )}
          <p className="text-xs text-muted">Generated {new Date().toLocaleString(profile?.locale)} · amounts in {profile?.currency}</p>
        </>
      )}
    </div>
  );
}

function shiftMonth(month: string, delta: number): string {
  const [y, m] = month.split('-').map(Number) as [number, number];
  const d = new Date(Date.UTC(y, m - 1 + delta, 1));
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}`;
}
