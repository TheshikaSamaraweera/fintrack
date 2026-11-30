import { useState } from 'react';
import type { HeatDay } from '../api/types';
import { useMoneyFormat } from '../hooks/useMoneyFormat';
import { formatDay } from '../lib/dates';

const SAVED = ['bg-saved/15', 'bg-saved/25', 'bg-saved/45', 'bg-saved/65', 'bg-saved/85'];
const EXCEEDED = ['bg-exceeded/15', 'bg-exceeded/25', 'bg-exceeded/45', 'bg-exceeded/65', 'bg-exceeded/85'];

function cellStyle(d: HeatDay): string {
  if (d.kind === 'SAVED') return SAVED[d.intensity] ?? 'bg-saved/25';
  if (d.kind === 'EXCEEDED') return EXCEEDED[d.intensity] ?? 'bg-exceeded/25';
  if (d.kind === 'TODAY') return 'border-2 border-brand';
  if (d.kind === 'FUTURE') return 'opacity-40';
  return 'bg-line';
}

/** A +/−/= sign so the result is readable without color (SPEC §8.3). */
function sign(d: HeatDay): string {
  if (d.kind === 'SAVED') return '+';
  if (d.kind === 'EXCEEDED') return '−';
  if (d.kind === 'ON_TARGET') return '=';
  return '';
}

function describe(d: HeatDay, fmt: (a: string | null) => string): string {
  switch (d.kind) {
    case 'SAVED':
      return `saved ${fmt(d.result)} (spent ${fmt(d.spent)} of ${fmt(d.limit)})`;
    case 'EXCEEDED':
      return `over by ${fmt((d.result ?? '0').replace('-', ''))} (spent ${fmt(d.spent)} of ${fmt(d.limit)})`;
    case 'ON_TARGET':
      return `exactly on the limit (${fmt(d.limit)})`;
    case 'TODAY':
      return `today so far: ${fmt(d.spent)}`;
    case 'FUTURE':
      return 'not yet';
    default:
      return `no limit, spent ${fmt(d.spent)}`;
  }
}

/** Calendar heatmap (SPEC §4.10). Tap a day to see its numbers. Weeks start on {@code weekStart}. */
export function Heatmap({
  days,
  weekStart = 'MONDAY',
  locale,
}: {
  days: HeatDay[];
  weekStart?: string;
  locale?: string;
}) {
  const fmt = useMoneyFormat();
  const [selected, setSelected] = useState<string | null>(null);
  const first = days[0];
  if (!first) return null;
  const order = ['SUNDAY', 'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'];
  const startIdx = Math.max(0, order.indexOf(weekStart));
  const firstDow = new Date(`${first.date}T00:00:00Z`).getUTCDay();
  const lead = (firstDow - startIdx + 7) % 7;
  const headers = Array.from({ length: 7 }, (_, i) =>
    new Intl.DateTimeFormat(locale, {
      weekday: 'narrow',
      timeZone: 'UTC',
    }).format(
      new Date(Date.UTC(2024, 0, 7 + ((startIdx + i) % 7))), // 7 Jan 2024 was a Sunday
    ),
  );
  const picked = days.find((d) => d.date === selected);

  return (
    <div>
      <div className="grid grid-cols-7 gap-1 text-center text-xs text-muted" aria-hidden>
        {headers.map((h, i) => (
          <span key={i}>{h}</span>
        ))}
      </div>
      <div className="mt-1 grid grid-cols-7 gap-1">
        {Array.from({ length: lead }, (_, i) => (
          <span key={`lead-${i}`} />
        ))}
        {days.map((d) => (
          <button
            key={d.date}
            type="button"
            onClick={() => setSelected(d.date === selected ? null : d.date)}
            aria-pressed={d.date === selected}
            aria-label={`${formatDay(d.date, locale)}: ${describe(d, fmt)}`}
            className={`flex aspect-square min-h-9 flex-col items-center justify-center rounded-lg text-xs tabular-nums ${cellStyle(d)} ${
              d.date === selected ? 'ring-2 ring-ink' : ''
            }`}
          >
            <span>{Number(d.date.slice(8))}</span>
            <span aria-hidden className="text-[10px] font-bold leading-none">
              {sign(d)}
            </span>
          </button>
        ))}
      </div>
      <p className="mt-2 min-h-5 text-sm" role="status">
        {picked ? `${formatDay(picked.date, locale)}: ${describe(picked, fmt)}` : 'Tap a day to see its numbers.'}
      </p>
      <p className="mt-1 text-xs text-muted">+ saved · − over the limit · darker = further from the limit</p>
    </div>
  );
}
