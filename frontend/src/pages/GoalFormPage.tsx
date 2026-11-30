import { useState, type FormEvent } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { goalsApi, queryKeys } from '../api/endpoints';
import type { Goal } from '../api/types';
import { ErrorText } from '../components/ErrorText';
import { Icon } from '../components/Icon';
import { useRefreshMoney } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { addDays, todayIn } from '../lib/dates';
import { fieldErrors } from '../lib/errors';
import { isIconName, type IconName } from '../lib/icons';
import { parseAmountInput } from '../lib/money';

const GOAL_ICONS: IconName[] = [
  'target',
  'piggy',
  'plane',
  'home',
  'heart',
  'book',
  'gift',
  'sparkles',
  'bag',
  'bus',
  'lock',
  'trophy',
];

export function GoalFormPage() {
  const { id } = useParams();
  const goal = useQuery({
    queryKey: queryKeys.goal(id ?? ''),
    queryFn: () => goalsApi.get(id ?? ''),
    enabled: !!id,
  });
  if (id && !goal.data)
    return goal.isError ? <p className="text-muted">Goal not found.</p> : <div className="card h-64 animate-pulse" />;
  return <GoalForm key={id ?? 'new'} goal={goal.data?.goal} />;
}

function GoalForm({ goal }: { goal?: Goal }) {
  const navigate = useNavigate();
  const refresh = useRefreshMoney();
  const { data: profile } = useProfile();
  const [name, setName] = useState(goal?.name ?? '');
  const [icon, setIcon] = useState(goal?.icon ?? 'target');
  const [target, setTarget] = useState(goal?.targetAmount ?? '');
  const [date, setDate] = useState(goal?.targetDate ?? '');
  const [touched, setTouched] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const parsed = parseAmountInput(target);
  const minDate = addDays(todayIn(profile?.timeZone), 1);

  const save = useMutation({
    mutationFn: () => {
      const body = {
        name: name.trim(),
        icon,
        targetAmount: parsed ?? '',
        targetDate: date || null,
      };
      return goal ? goalsApi.update(goal.id, body) : goalsApi.create(body);
    },
    onSuccess: async (saved) => {
      await refresh();
      navigate(`/goals/${saved.id}`, { replace: true });
    },
  });
  const remove = useMutation({
    mutationFn: () => goalsApi.remove(goal?.id ?? ''),
    onSuccess: async () => {
      await refresh();
      navigate('/goals', { replace: true });
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (name.trim() && parsed) save.mutate();
  };
  const server = fieldErrors(save.error);

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to={goal ? `/goals/${goal.id}` : '/goals'} aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="text-2xl font-bold">{goal ? 'Edit goal' : 'New goal'}</h1>
      </header>
      <form onSubmit={submit} noValidate className="card flex flex-col gap-4">
        <div>
          <label htmlFor="goal-name" className="field-label">
            Name
          </label>
          <input
            id="goal-name"
            value={name}
            maxLength={40}
            onChange={(e) => setName(e.target.value)}
            className="field-input"
            aria-invalid={touched && !name.trim()}
            placeholder="e.g. Emergency fund"
          />
          {((touched && !name.trim()) || server.name) && (
            <p className="field-error">{server.name ?? 'Give it a name'}</p>
          )}
        </div>
        <fieldset>
          <legend className="field-label">Icon</legend>
          <div className="grid grid-cols-6 gap-2">
            {GOAL_ICONS.map((i) => (
              <button
                key={i}
                type="button"
                aria-label={i}
                aria-pressed={icon === i}
                onClick={() => setIcon(i)}
                className={`flex aspect-square items-center justify-center rounded-xl border ${icon === i ? 'border-brand bg-brand/10 text-brand' : 'border-line'}`}
              >
                <Icon name={i} className="size-6" />
              </button>
            ))}
          </div>
          {!isIconName(icon) && <p className="field-error">Pick an icon</p>}
        </fieldset>
        <div>
          <label htmlFor="goal-target" className="field-label">
            Target amount
          </label>
          <input
            id="goal-target"
            inputMode="decimal"
            value={target}
            onChange={(e) => setTarget(e.target.value)}
            aria-invalid={touched && !parsed}
            className="field-input text-xl font-bold tabular-nums"
            placeholder="0.00"
          />
          {((touched && !parsed) || server.targetAmount) && (
            <p className="field-error">{server.targetAmount ?? 'Enter an amount'}</p>
          )}
        </div>
        <div>
          <label htmlFor="goal-date" className="field-label">
            Target date <span className="font-normal text-muted">(optional)</span>
          </label>
          <input
            id="goal-date"
            type="date"
            min={goal ? undefined : minDate}
            value={date}
            onChange={(e) => setDate(e.target.value)}
            className="field-input"
          />
          {server.targetDate && <p className="field-error">{server.targetDate}</p>}
          <p className="mt-1 text-sm text-muted">With a date we'll show how much to save each month.</p>
        </div>
        <ErrorText error={Object.keys(server).length ? null : save.error} />
        <button type="submit" disabled={save.isPending} className="btn-primary">
          {save.isPending ? 'Saving…' : goal ? 'Save changes' : 'Create goal'}
        </button>
      </form>
      {goal && (
        <section className="card flex flex-col gap-2">
          {confirmDelete ? (
            <>
              <p className="text-sm">
                Delete “{goal.name}”? A goal that still holds money can't be deleted — withdraw it first.
              </p>
              <ErrorText error={remove.error} />
              <div className="grid grid-cols-2 gap-2">
                <button type="button" className="btn-secondary" onClick={() => setConfirmDelete(false)}>
                  Cancel
                </button>
                <button
                  type="button"
                  className="btn-primary bg-exceeded"
                  disabled={remove.isPending}
                  onClick={() => remove.mutate()}
                >
                  Delete
                </button>
              </div>
            </>
          ) : (
            <button type="button" className="btn-secondary text-exceeded" onClick={() => setConfirmDelete(true)}>
              <Icon name="trash" className="mr-1.5 size-5" /> Delete goal
            </button>
          )}
        </section>
      )}
    </div>
  );
}
