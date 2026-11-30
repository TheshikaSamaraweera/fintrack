import { Link } from 'react-router-dom';
import type { Goal } from '../api/types';
import { useProfile } from '../hooks/useProfile';
import { formatDay } from '../lib/dates';
import { isIconName } from '../lib/icons';
import { Icon } from './Icon';
import { Money } from './Money';
import { ProgressBar } from './ProgressBar';

const PACE_STYLE: Record<Goal['projection']['pace'], string> = {
  ACHIEVED: 'text-saved',
  AHEAD: 'text-saved',
  ON_TRACK: 'text-saved',
  BEHIND: 'text-exceeded',
  NO_TARGET_DATE: 'text-muted',
  NOT_ENOUGH_DATA: 'text-muted',
};

/** Goals list card: icon, progress, remaining, projected date and the on-track/behind line. */
export function GoalCard({ goal }: { goal: Goal }) {
  const { data: profile } = useProfile();
  const p = goal.projection;
  return (
    <Link
      to={`/goals/${goal.id}`}
      className="card flex flex-col gap-3"
      aria-label={`${goal.name}, ${p.progressPercent}% saved`}
    >
      <div className="flex items-center gap-3">
        <span className="flex size-11 shrink-0 items-center justify-center rounded-2xl bg-brand/10 text-brand">
          <Icon name={isIconName(goal.icon) ? goal.icon : 'target'} className="size-6" />
        </span>
        <div className="min-w-0 flex-1">
          <p className="truncate font-semibold">{goal.name}</p>
          <p className="text-sm text-muted">
            <Money amount={p.saved} /> of <Money amount={goal.targetAmount} />
          </p>
        </div>
        {goal.status === 'ACHIEVED' && (
          <span className="rounded-full bg-saved/10 px-2 py-0.5 text-xs font-semibold text-saved">✓ Achieved</span>
        )}
      </div>
      <ProgressBar percent={p.progressPercent} />
      <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1 text-sm">
        <span>
          <Money amount={p.remaining} /> to go
        </span>
        <span className={`font-medium ${PACE_STYLE[p.pace]}`}>
          {p.pace === 'BEHIND' && <span aria-hidden>▼ </span>}
          {(p.pace === 'AHEAD' || p.pace === 'ON_TRACK') && <span aria-hidden>▲ </span>}
          {p.statusLine}
        </span>
      </div>
      {p.projectedDate && p.pace !== 'ACHIEVED' && (
        <p className="text-xs text-muted">
          At your pace: {formatDay(p.projectedDate, profile?.locale, { year: 'numeric' })}
        </p>
      )}
    </Link>
  );
}
