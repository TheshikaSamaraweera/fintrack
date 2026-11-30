import { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import { goalsApi, queryKeys } from '../api/endpoints';
import type { Goal } from '../api/types';
import { GoalMoneySheet } from '../components/GoalMoneySheet';
import { Icon } from '../components/Icon';
import { Money } from '../components/Money';
import { useAccounts } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { formatDay } from '../lib/dates';
import { counterpartyName } from '../lib/goals';
import { isIconName } from '../lib/icons';

const CELEBRATED_KEY = 'fintrack.celebrated';

function celebrated(id: string): boolean {
  try {
    return (localStorage.getItem(CELEBRATED_KEY) ?? '').split(',').includes(id);
  } catch {
    return true;
  }
}

function markCelebrated(id: string) {
  try {
    const list = (localStorage.getItem(CELEBRATED_KEY) ?? '').split(',').filter(Boolean);
    localStorage.setItem(CELEBRATED_KEY, [...list, id].slice(-50).join(','));
  } catch {
    /* private mode: it may show again, which is harmless */
  }
}

export function GoalDetailPage() {
  const { id = '' } = useParams();
  const { data: profile } = useProfile();
  const { data: accounts = [] } = useAccounts();
  const detail = useQuery({
    queryKey: queryKeys.goal(id),
    queryFn: () => goalsApi.get(id),
  });
  const [sheet, setSheet] = useState<'contribute' | 'withdraw' | null>(null);
  const [celebrate, setCelebrate] = useState(false);
  const goal = detail.data?.goal;

  useEffect(() => {
    if (goal?.status === 'ACHIEVED' && !celebrated(goal.id)) {
      setCelebrate(true);
      markCelebrated(goal.id);
    }
  }, [goal?.status, goal?.id]);

  if (detail.isError) return <p className="text-muted">Goal not found.</p>;
  if (!goal || !detail.data) return <div className="card h-64 animate-pulse" aria-label="Loading" />;
  const p = goal.projection;
  const accountName = (aid: string) => accounts.find((a) => a.id === aid)?.name;
  const reached = new Set(detail.data.milestones.map((m) => m.percent));

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/goals" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="min-w-0 flex-1 truncate text-2xl font-bold">{goal.name}</h1>
        <Link to={`/goals/${id}/edit`} aria-label="Edit goal" className="btn-icon">
          <Icon name="edit" className="size-5" />
        </Link>
      </header>

      {celebrate && <Celebration goal={goal} onClose={() => setCelebrate(false)} />}

      <section className="card flex items-center gap-4" aria-label="Progress">
        <Ring percent={p.progressPercent} icon={goal.icon} />
        <div className="min-w-0 text-sm">
          <p className="text-2xl font-bold">
            <Money amount={p.saved} />
          </p>
          <p className="text-muted">
            of <Money amount={goal.targetAmount} /> · {p.progressPercent}%
          </p>
          <p className="mt-1">
            <Money amount={p.remaining} /> to go
          </p>
          <p
            className={`mt-1 font-semibold ${p.pace === 'BEHIND' ? 'text-exceeded' : p.pace === 'NOT_ENOUGH_DATA' || p.pace === 'NO_TARGET_DATE' ? 'text-muted' : 'text-saved'}`}
          >
            {p.statusLine}
          </p>
        </div>
      </section>

      {goal.status !== 'ARCHIVED' && (
        <div className="grid grid-cols-2 gap-2">
          <button
            type="button"
            className="btn-secondary"
            onClick={() => setSheet('withdraw')}
            disabled={p.saved === '0.00'}
          >
            Withdraw
          </button>
          <button type="button" className="btn-primary" onClick={() => setSheet('contribute')}>
            <Icon name="plus" className="mr-1.5 size-5" /> Add money
          </button>
        </div>
      )}

      <section className="card" aria-labelledby="plan-title">
        <h2 id="plan-title" className="font-semibold">
          Plan
        </h2>
        <dl className="mt-2 grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
          {goal.targetDate && (
            <Stat
              label="Target date"
              value={formatDay(goal.targetDate, profile?.locale, {
                year: 'numeric',
              })}
            />
          )}
          {p.requiredPerMonth && <Stat label="Needed / month" value={<Money amount={p.requiredPerMonth} />} />}
          {p.requiredPerDay && <Stat label="Needed / day" value={<Money amount={p.requiredPerDay} />} />}
          <Stat label="Your pace / day" value={<Money amount={p.pacePerDay} />} />
          <Stat
            label="At this pace"
            value={
              p.projectedDate
                ? formatDay(p.projectedDate, profile?.locale, {
                    year: 'numeric',
                  })
                : 'Not enough data yet'
            }
          />
        </dl>
      </section>

      <section className="card" aria-labelledby="milestones-title">
        <h2 id="milestones-title" className="font-semibold">
          Milestones
        </h2>
        <ol className="mt-2 grid grid-cols-4 gap-2 text-center text-sm">
          {[25, 50, 75, 100].map((m) => (
            <li
              key={m}
              className={`rounded-xl border p-2 ${reached.has(m) ? 'border-saved bg-saved/10 text-saved' : 'border-line text-muted'}`}
            >
              <span className="block font-bold">{m}%</span>
              <span className="text-xs">{reached.has(m) ? '✓ Reached' : 'Not yet'}</span>
            </li>
          ))}
        </ol>
      </section>

      <section aria-labelledby="history-title" className="flex flex-col gap-2">
        <h2 id="history-title" className="font-semibold">
          History
        </h2>
        {detail.data.history.length === 0 ? (
          <p className="text-sm text-muted">No money moved yet.</p>
        ) : (
          <ul className="card divide-y divide-line p-0">
            {detail.data.history.map((h) => {
              const incoming = !h.amount.startsWith('-');
              return (
                <li key={h.journalId} className="flex min-h-14 items-center gap-3 px-4 py-2 text-sm">
                  <Icon
                    name={incoming ? 'up' : 'down'}
                    className={`size-5 ${incoming ? 'text-saved' : 'text-muted'}`}
                  />
                  <div className="min-w-0 flex-1">
                    <p className="font-medium">
                      {incoming ? 'From' : 'To'} {counterpartyName(h.counterparty, accountName)}
                    </p>
                    <p className="text-xs text-muted">
                      {formatDay(h.businessDate, profile?.locale)}
                      {h.type === 'SWEEP' ? ' · month-end leftover' : h.description ? ` · ${h.description}` : ''}
                    </p>
                  </div>
                  <span className="font-semibold">
                    <Money amount={h.amount} signed />
                  </span>
                </li>
              );
            })}
          </ul>
        )}
      </section>

      <GoalMoneySheet goal={goal} mode={sheet} onClose={() => setSheet(null)} />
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

function Ring({ percent, icon }: { percent: number; icon: string }) {
  const px = 112;
  const stroke = 10;
  const r = (px - stroke) / 2;
  const c = 2 * Math.PI * r;
  return (
    <div className="relative shrink-0" style={{ width: px, height: px }} aria-hidden>
      <svg width={px} height={px} className="-rotate-90">
        <circle cx={px / 2} cy={px / 2} r={r} fill="none" stroke="var(--color-line)" strokeWidth={stroke} />
        <circle
          cx={px / 2}
          cy={px / 2}
          r={r}
          fill="none"
          stroke="var(--color-brand)"
          strokeWidth={stroke}
          strokeLinecap="round"
          strokeDasharray={`${(Math.min(percent, 100) / 100) * c} ${c}`}
        />
      </svg>
      <div className="absolute inset-0 flex items-center justify-center text-brand">
        <Icon name={isIconName(icon) ? icon : 'target'} className="size-9" />
      </div>
    </div>
  );
}

function Celebration({ goal, onClose }: { goal: Goal; onClose: () => void }) {
  return (
    <section
      role="alertdialog"
      aria-labelledby="celebrate-title"
      className="card flex flex-col items-center gap-2 border-saved bg-saved/10 py-6 text-center"
    >
      <Icon name="trophy" className="size-12 text-saved" />
      <h2 id="celebrate-title" className="text-xl font-bold">
        You did it!
      </h2>
      <p className="text-sm">
        You reached your goal “{goal.name}” — <Money amount={goal.targetAmount} /> saved.
      </p>
      <button type="button" className="btn-primary mt-2 px-6" onClick={onClose}>
        Nice!
      </button>
    </section>
  );
}
