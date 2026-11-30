import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { sweepsApi } from '../api/endpoints';
import type { Goal, SweepSuggestion } from '../api/types';
import { useRefreshMoney } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { formatDay } from '../lib/dates';
import { ErrorText } from './ErrorText';
import { Icon } from './Icon';
import { Money } from './Money';

/** "You saved X yesterday. Move it to {goal}?" with Accept / Change goal / Dismiss (SPEC §4.12). */
export function SweepSuggestionCard({ suggestion: s, goals }: { suggestion: SweepSuggestion; goals: Goal[] }) {
  const refresh = useRefreshMoney();
  const { data: profile } = useProfile();
  const [changing, setChanging] = useState(false);
  const [goalId, setGoalId] = useState(s.goalId);
  const open = goals.filter((g) => g.status !== 'ARCHIVED');
  const chosen = open.find((g) => g.id === goalId)?.name ?? s.goalName;

  const accept = useMutation({
    mutationFn: () => sweepsApi.accept(s.id, goalId),
    onSuccess: () => refresh(),
  });
  const dismiss = useMutation({
    mutationFn: () => sweepsApi.dismiss(s.id),
    onSuccess: () => refresh(),
  });
  const busy = accept.isPending || dismiss.isPending;

  return (
    <article className="card flex flex-col gap-3 border-saved/40" aria-label="Saved money suggestion">
      <div className="flex gap-3">
        <span className="flex size-10 shrink-0 items-center justify-center rounded-full bg-saved/10 text-saved">
          <Icon name="piggy" className="size-5" />
        </span>
        <p className="text-sm">
          You saved{' '}
          <strong>
            <Money amount={s.amount} />
          </strong>{' '}
          in {s.accountName} on {formatDay(s.businessDate, profile?.locale)}. Move it to <strong>{chosen}</strong>?
        </p>
      </div>
      {changing && (
        <div>
          <label htmlFor={`sweep-goal-${s.id}`} className="field-label">
            Goal
          </label>
          <select
            id={`sweep-goal-${s.id}`}
            value={goalId}
            onChange={(e) => setGoalId(e.target.value)}
            className="field-input"
          >
            {open.map((g) => (
              <option key={g.id} value={g.id}>
                {g.name}
              </option>
            ))}
          </select>
        </div>
      )}
      <ErrorText error={accept.error ?? dismiss.error} />
      <div className="grid grid-cols-3 gap-2">
        <button type="button" className="btn-primary" disabled={busy} onClick={() => accept.mutate()}>
          {accept.isPending ? 'Moving…' : 'Move it'}
        </button>
        <button
          type="button"
          className="btn-secondary"
          disabled={busy || open.length < 2}
          onClick={() => setChanging((c) => !c)}
        >
          Change goal
        </button>
        <button type="button" className="btn-secondary" disabled={busy} onClick={() => dismiss.mutate()}>
          Dismiss
        </button>
      </div>
    </article>
  );
}
