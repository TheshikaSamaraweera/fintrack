import { useMutation, useQueryClient } from '@tanstack/react-query';
import { insightsApi } from '../api/endpoints';
import type { AnomalyAlert, AnomalyLabel } from '../api/types';
import { useProfile } from '../hooks/useProfile';
import { formatDay } from '../lib/dates';
import { ErrorText } from './ErrorText';
import { Icon } from './Icon';

const LABELS: { value: AnomalyLabel; text: string }[] = [
  { value: 'EXPECTED', text: 'Expected' },
  { value: 'ONE_TIME', text: 'One-time' },
];

/** An overspend alert with its specific message and the Expected / One-time feedback buttons (SPEC §4.11). */
export function AnomalyCard({ alert }: { alert: AnomalyAlert }) {
  const qc = useQueryClient();
  const { data: profile } = useProfile();
  const label = useMutation({
    mutationFn: (value: AnomalyLabel | null) => insightsApi.label(alert.id, value),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['insights'] }),
  });
  const current = label.isPending ? label.variables : alert.label;

  return (
    <article className="card flex flex-col gap-3" aria-label="Spending alert">
      <div className="flex gap-3">
        <Icon name="alert" className="size-5 shrink-0 text-exceeded" />
        <div className="min-w-0">
          <p className="text-sm font-medium">{alert.message}</p>
          <p className="mt-0.5 text-xs text-muted">
            {alert.accountName} ·{' '}
            {alert.scope === 'WEEK'
              ? `week of ${formatDay(alert.businessDate, profile?.locale)}`
              : formatDay(alert.businessDate, profile?.locale)}
          </p>
          {alert.sources.includes('ML') && (
            <p className="mt-1 flex items-center gap-1 text-xs text-muted">
              <Icon name="sparkles" className="size-3.5" />
              {alert.sources.includes('RULE') ? 'Also found by your pattern model' : 'Found by your pattern model'}
            </p>
          )}
        </div>
      </div>
      <div role="group" aria-label="Was this expected?" className="grid grid-cols-2 gap-2">
        {LABELS.map((l) => (
          <button
            key={l.value}
            type="button"
            aria-pressed={current === l.value}
            disabled={label.isPending}
            onClick={() => label.mutate(current === l.value ? null : l.value)}
            className={`min-h-11 rounded-xl border text-sm font-medium ${
              current === l.value ? 'border-brand bg-brand/10 text-brand' : 'border-line'
            }`}
          >
            {current === l.value && <span aria-hidden>✓ </span>}
            {l.text}
          </button>
        ))}
      </div>
      {current === 'ONE_TIME' && <p className="text-xs text-muted">Won't count toward your usual spending.</p>}
      <ErrorText error={label.error} />
    </article>
  );
}
