import { useState, type FormEvent } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { templatesApi } from '../api/endpoints';
import type { AllocationTemplate, TemplateLine, TemplateTarget } from '../api/types';
import { ErrorText } from '../components/ErrorText';
import { Icon } from '../components/Icon';
import { Money } from '../components/Money';
import { Sheet } from '../components/Sheet';
import { useAccounts, useGoals, useRefreshMoney, useTemplates } from '../hooks/useMoneyData';
import { fieldErrors } from '../lib/errors';
import { parseAmountInput, sum } from '../lib/money';

/** Allocation templates (SPEC §4.6): the usual monthly split, applied from "Allocate" in one tap. */
export function TemplatesPage() {
  const { data: templates, isPending } = useTemplates();
  const [editing, setEditing] = useState<AllocationTemplate | 'new' | null>(null);
  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/settings" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="flex-1 text-2xl font-bold">Allocation templates</h1>
        <button type="button" className="btn-primary min-h-10 px-3" onClick={() => setEditing('new')}>
          + Add
        </button>
      </header>
      <p className="text-sm text-muted">Save how you usually split your income, then apply it from Allocate on Home.</p>
      {isPending && <div className="card h-24 animate-pulse" aria-label="Loading" />}
      {templates?.length === 0 && <div className="card text-sm text-muted">No templates yet.</div>}
      {templates?.map((t) => (
        <button key={t.id} type="button" onClick={() => setEditing(t)} className="card flex items-center gap-3 text-left">
          <div className="min-w-0 flex-1">
            <p className="font-semibold">{t.name}</p>
            <p className="text-xs text-muted">
              {t.lines.length} {t.lines.length === 1 ? 'line' : 'lines'}
            </p>
          </div>
          <span className="font-semibold">
            <Money amount={t.total} />
          </span>
          <Icon name="chevron" className="size-5 text-muted" />
        </button>
      ))}
      <Sheet open={editing !== null} onClose={() => setEditing(null)} title={editing === 'new' ? 'New template' : 'Edit template'}>
        {editing !== null && (
          <TemplateForm key={editing === 'new' ? 'new' : editing.id} template={editing === 'new' ? undefined : editing} onDone={() => setEditing(null)} />
        )}
      </Sheet>
    </div>
  );
}

interface DraftLine {
  target: string; // "ACCOUNT:id" | "GOAL:id"
  amount: string;
}

function TemplateForm({ template, onDone }: { template?: AllocationTemplate; onDone: () => void }) {
  const refresh = useRefreshMoney();
  const { data: accounts = [] } = useAccounts();
  const { data: goals = [] } = useGoals();
  const [name, setName] = useState(template?.name ?? '');
  const [lines, setLines] = useState<DraftLine[]>(
    template?.lines.map((l) => ({ target: `${l.toType}:${l.toId}`, amount: l.amount })) ?? [{ target: '', amount: '' }],
  );
  const [touched, setTouched] = useState(false);
  const parsed = lines.map((l) => parseAmountInput(l.amount));
  const valid = name.trim() && lines.length > 0 && lines.every((l, i) => l.target && parsed[i]);
  const targets = [
    ...accounts.map((a) => ({ value: `ACCOUNT:${a.id}`, label: a.name })),
    ...goals.filter((g) => g.status === 'ACTIVE').map((g) => ({ value: `GOAL:${g.id}`, label: `${g.name} (goal)` })),
  ];

  const save = useMutation({
    mutationFn: () => {
      const body = {
        name: name.trim(),
        lines: lines.map((l, i): TemplateLine => {
          const [toType, toId] = l.target.split(':') as [TemplateTarget, string];
          return { toType, toId, amount: parsed[i] ?? '' };
        }),
      };
      return template ? templatesApi.update(template.id, body) : templatesApi.create(body);
    },
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });
  const remove = useMutation({
    mutationFn: () => templatesApi.remove(template?.id ?? ''),
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });
  const server = fieldErrors(save.error);
  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (valid) save.mutate();
  };
  const update = (i: number, patch: Partial<DraftLine>) => setLines(lines.map((l, j) => (j === i ? { ...l, ...patch } : l)));

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <div>
        <label htmlFor="tpl-name" className="field-label">
          Name
        </label>
        <input id="tpl-name" maxLength={40} value={name} onChange={(e) => setName(e.target.value)} className="field-input" placeholder="Usual split" />
        {((touched && !name.trim()) || server.name) && <p className="field-error">{server.name ?? 'Enter a name'}</p>}
      </div>
      <fieldset className="flex flex-col gap-3">
        <legend className="field-label">Split</legend>
        {lines.map((l, i) => (
          <div key={i} className="flex items-start gap-2">
            <div className="min-w-0 flex-1">
              <label htmlFor={`tpl-target-${i}`} className="sr-only">
                Line {i + 1} account or goal
              </label>
              <select id={`tpl-target-${i}`} value={l.target} onChange={(e) => update(i, { target: e.target.value })} className="field-input">
                <option value="">Choose…</option>
                {targets.map((t) => (
                  <option key={t.value} value={t.value}>
                    {t.label}
                  </option>
                ))}
              </select>
              {(server[`lines[${i}].toId`] || (touched && !l.target)) && (
                <p className="field-error">{server[`lines[${i}].toId`] ?? 'Choose where it goes'}</p>
              )}
            </div>
            <div className="w-32">
              <label htmlFor={`tpl-amount-${i}`} className="sr-only">
                Line {i + 1} amount
              </label>
              <input
                id={`tpl-amount-${i}`}
                inputMode="decimal"
                value={l.amount}
                onChange={(e) => update(i, { amount: e.target.value })}
                aria-invalid={touched && !parsed[i]}
                className="field-input tabular-nums"
                placeholder="0.00"
              />
            </div>
            <button
              type="button"
              aria-label={`Remove line ${i + 1}`}
              className="btn-icon"
              disabled={lines.length === 1}
              onClick={() => setLines(lines.filter((_, j) => j !== i))}
            >
              <Icon name="close" className="size-5" />
            </button>
          </div>
        ))}
        <button type="button" className="btn-secondary" disabled={lines.length >= 20} onClick={() => setLines([...lines, { target: '', amount: '' }])}>
          + Add a line
        </button>
        <p className="text-sm text-muted">
          Total: <Money amount={sum(parsed)} />
        </p>
      </fieldset>
      <ErrorText error={Object.keys(server).length ? null : (save.error ?? remove.error)} />
      <button type="submit" className="btn-primary" disabled={save.isPending}>
        {save.isPending ? 'Saving…' : 'Save template'}
      </button>
      {template && (
        <button type="button" className="btn-secondary text-exceeded" disabled={remove.isPending} onClick={() => remove.mutate()}>
          <Icon name="trash" className="mr-1.5 size-5" /> Delete template
        </button>
      )}
    </form>
  );
}
