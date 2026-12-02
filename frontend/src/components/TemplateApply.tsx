import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { newIdempotencyKey, templatesApi } from '../api/endpoints';
import type { AllocationTemplate } from '../api/types';
import { useAccounts, useGoals, useRefreshMoney, useTemplates } from '../hooks/useMoneyData';
import { fieldErrors } from '../lib/errors';
import { ErrorText } from './ErrorText';
import { Money } from './Money';

/** "Use a saved split": applies an allocation template in one tap (SPEC §4.6). All lines or none. */
export function TemplateApply({ onDone }: { onDone: () => void }) {
  const { data: templates = [] } = useTemplates();
  const [chosen, setChosen] = useState<string | null>(null);
  if (templates.length === 0) {
    return (
      <p className="text-sm text-muted">
        Allocate the same way every month?{' '}
        <Link to="/settings/templates" className="font-medium text-brand" onClick={onDone}>
          Save a template
        </Link>
      </p>
    );
  }
  const template = templates.find((t) => t.id === chosen);
  return (
    <section aria-labelledby="templates-title" className="flex flex-col gap-2">
      <h3 id="templates-title" className="text-sm font-semibold">
        Saved splits
      </h3>
      <div className="flex flex-wrap gap-2">
        {templates.map((t) => (
          <button
            key={t.id}
            type="button"
            aria-pressed={chosen === t.id}
            onClick={() => setChosen(chosen === t.id ? null : t.id)}
            className={`min-h-11 rounded-full border px-3 text-sm ${chosen === t.id ? 'border-brand bg-brand/10 font-semibold text-brand' : 'border-line'}`}
          >
            {t.name} · <Money amount={t.total} />
          </button>
        ))}
      </div>
      {template && <TemplatePreview key={template.id} template={template} onDone={onDone} />}
    </section>
  );
}

function TemplatePreview({ template, onDone }: { template: AllocationTemplate; onDone: () => void }) {
  const refresh = useRefreshMoney();
  const { data: accounts = [] } = useAccounts();
  const { data: goals = [] } = useGoals();
  const [key] = useState(newIdempotencyKey);
  const apply = useMutation({
    mutationFn: () => templatesApi.apply(template.id, null, key),
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });
  const stale = fieldErrors(apply.error);
  const name = (type: string, id: string) =>
    type === 'GOAL' ? (goals.find((g) => g.id === id)?.name ?? 'Closed goal') : (accounts.find((a) => a.id === id)?.name ?? 'Archived account');
  return (
    <div className="rounded-xl border border-line p-3">
      <ul className="flex flex-col gap-1 text-sm">
        {template.lines.map((l, i) => (
          <li key={`${l.toId}-${i}`} className="flex justify-between gap-2">
            <span className={stale[`lines[${i}].toId`] ? 'text-exceeded' : ''}>
              {name(l.toType, l.toId)}
              {l.toType === 'GOAL' ? ' (goal)' : ''}
            </span>
            <Money amount={l.amount} />
          </li>
        ))}
      </ul>
      {Object.keys(stale).length > 0 ? (
        <p role="alert" className="field-error">
          Part of this split points to an account or goal that's closed.{' '}
          <Link to="/settings/templates" className="underline" onClick={onDone}>
            Edit the template
          </Link>
        </p>
      ) : (
        <ErrorText error={apply.error} />
      )}
      <button type="button" className="btn-primary mt-3 w-full" disabled={apply.isPending} onClick={() => apply.mutate()}>
        {apply.isPending ? 'Allocating…' : <>Allocate <Money amount={template.total} /></>}
      </button>
    </div>
  );
}
