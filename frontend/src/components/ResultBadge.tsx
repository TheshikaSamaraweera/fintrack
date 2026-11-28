import type { DayStatus } from '../api/types';
import { Icon } from './Icon';
import { useMoneyFormat } from '../hooks/useMoneyFormat';

const STYLE: Record<DayStatus, { label: string; icon: 'up' | 'down' | 'equal'; className: string }> = {
  SAVED: { label: 'Saved', icon: 'up', className: 'bg-saved/10 text-saved' },
  EXCEEDED: { label: 'Exceeded', icon: 'down', className: 'bg-exceeded/10 text-exceeded' },
  ON_TARGET: { label: 'On target', icon: 'equal', className: 'bg-line text-muted' },
};

/** Saved/exceeded with text + icon + color — color is never the only signal. */
export function ResultBadge({ status, amount }: { status: DayStatus; amount?: string }) {
  const s = STYLE[status];
  const fmt = useMoneyFormat();
  const shown = amount ? fmt(amount.replace(/^-/, '')) : null;
  return (
    <span className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-semibold ${s.className}`}>
      <Icon name={s.icon} className="size-3.5" />
      {s.label}
      {shown && status !== 'ON_TARGET' ? ` ${shown}` : ''}
    </span>
  );
}
