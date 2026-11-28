import { Bar, BarChart, Cell, Pie, PieChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis } from 'recharts';
import type { CategoryTotal } from '../api/types';
import { big } from '../lib/money';
import { useMoneyFormat } from '../hooks/useMoneyFormat';

const PALETTE = ['#0f766e', '#2563eb', '#d97706', '#7c3aed', '#db2777', '#0891b2', '#65a30d', '#64748b'];

export interface DayBar {
  date: string;
  label: string;
  spent: string;
  limit: string | null;
}

/** 7-day spend bars with the daily-limit line. Numbers are also listed in text for screen readers. */
export function WeekBars({ days }: { days: DayBar[] }) {
  const fmt = useMoneyFormat();
  const limit = days.map((d) => d.limit).find((l) => l != null) ?? null;
  const data = days.map((d) => ({
    label: d.label,
    spent: Number(big(d.spent).toFixed(2)), // chart geometry only
    over: d.limit != null && big(d.spent).gt(big(d.limit)),
    raw: d.spent,
  }));
  return (
    <figure>
      <div className="h-40" aria-hidden>
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={data} margin={{ top: 8, right: 4, bottom: 0, left: 4 }}>
            <XAxis dataKey="label" tickLine={false} axisLine={false} tick={{ fontSize: 12, fill: 'var(--color-muted)' }} />
            <Tooltip
              cursor={{ fill: 'var(--color-line)', opacity: 0.4 }}
              formatter={(_v, _n, item) => fmt((item.payload as { raw: string }).raw)}
              contentStyle={{ background: 'var(--color-surface)', border: '1px solid var(--color-line)', borderRadius: 12 }}
            />
            {limit && (
              <ReferenceLine y={Number(big(limit).toFixed(2))} stroke="var(--color-muted)" strokeDasharray="4 4" />
            )}
            <Bar dataKey="spent" radius={[6, 6, 0, 0]}>
              {data.map((d) => (
                <Cell key={d.label} fill={d.over ? 'var(--color-exceeded)' : 'var(--color-brand)'} />
              ))}
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </div>
      <figcaption className="sr-only">
        {days.map((d) => `${d.label}: ${fmt(d.spent)}${d.limit ? ` of ${fmt(d.limit)}` : ''}`).join('; ')}
      </figcaption>
    </figure>
  );
}

/** Monthly category donut with a text legend (amount and share). */
export function CategoryDonut({ total, categories }: { total: string; categories: CategoryTotal[] }) {
  const fmt = useMoneyFormat();
  if (categories.length === 0) {
    return <p className="text-sm text-muted">No spending this month yet.</p>;
  }
  const data = categories.map((c) => ({ name: c.name, value: Number(big(c.amount).toFixed(2)) }));
  return (
    <div className="flex flex-col gap-3">
      <div className="relative mx-auto h-44 w-44" aria-hidden>
        <ResponsiveContainer width="100%" height="100%">
          <PieChart>
            <Pie data={data} dataKey="value" innerRadius="62%" outerRadius="100%" paddingAngle={1} stroke="none" isAnimationActive={false}>
              {data.map((d, i) => (
                <Cell key={d.name} fill={PALETTE[i % PALETTE.length]} />
              ))}
            </Pie>
          </PieChart>
        </ResponsiveContainer>
        <div className="absolute inset-0 flex flex-col items-center justify-center">
          <span className="text-xs text-muted">Total</span>
          <span className="font-bold tabular-nums">{fmt(total)}</span>
        </div>
      </div>
      <ul className="flex flex-col gap-1.5 text-sm">
        {categories.map((c, i) => (
          <li key={c.categoryId} className="flex items-center gap-2">
            <span className="size-3 shrink-0 rounded-sm" style={{ background: PALETTE[i % PALETTE.length] }} aria-hidden />
            <span className="flex-1">{c.name}</span>
            <span className="tabular-nums">{fmt(c.amount)}</span>
            <span className="w-10 text-right text-muted tabular-nums">
              {big(total).gt(0) ? `${big(c.amount).div(big(total)).times(100).round(0).toString()}%` : ''}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}
