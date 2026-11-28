import type { TodayValues } from '../api/types';
import { big, fraction } from '../lib/money';
import { useMoneyFormat } from '../hooks/useMoneyFormat';

/** Today's spend against the daily limit. The text states the numbers, so the ring is decorative. */
export function LimitRing({ today, size = 'md' }: { today: TodayValues; size?: 'sm' | 'md' }) {
  const fmt = useMoneyFormat();
  const px = size === 'sm' ? 64 : 136;
  const stroke = size === 'sm' ? 7 : 12;
  const r = (px - stroke) / 2;
  const c = 2 * Math.PI * r;
  const exceeded = today.limit != null && big(today.spent).gt(big(today.limit));
  const f = today.limit ? fraction(today.spent, today.limit) : 0;
  const label = today.limit
    ? exceeded
      ? `Over by ${fmt(big(today.spent).minus(big(today.limit)).toFixed(2))}`
      : `${fmt(today.remaining)} left`
    : 'No daily limit';

  return (
    <div className="flex items-center gap-4">
      <div className="relative shrink-0" style={{ width: px, height: px }}>
        <svg width={px} height={px} viewBox={`0 0 ${px} ${px}`} aria-hidden className="-rotate-90">
          <circle cx={px / 2} cy={px / 2} r={r} fill="none" stroke="var(--color-line)" strokeWidth={stroke} />
          {today.limit && (
            <circle
              cx={px / 2}
              cy={px / 2}
              r={r}
              fill="none"
              stroke={exceeded ? 'var(--color-exceeded)' : 'var(--color-brand)'}
              strokeWidth={stroke}
              strokeLinecap="round"
              strokeDasharray={`${(exceeded ? 1 : f) * c} ${c}`}
            />
          )}
        </svg>
        {size === 'md' && (
          <div className="absolute inset-0 flex flex-col items-center justify-center text-center">
            <span className="text-xs text-muted">Spent today</span>
            <span className="text-lg font-bold tabular-nums">{fmt(today.spent)}</span>
          </div>
        )}
      </div>
      <div className="min-w-0">
        {size === 'sm' && <p className="text-sm tabular-nums">Spent {fmt(today.spent)}</p>}
        {today.limit && <p className="text-sm text-muted tabular-nums">of {fmt(today.limit)} today</p>}
        <p className={`font-semibold ${exceeded ? 'text-exceeded' : ''}`}>
          {exceeded && <span aria-hidden>▼ </span>}
          {label}
        </p>
      </div>
    </div>
  );
}
