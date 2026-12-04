import { useMemo, useState, type FormEvent } from 'react';
import type { Account, Category } from '../api/types';
import { sortCategories, type ExpenseDraft } from '../lib/expenseDraft';
import { useProfile } from '../hooks/useProfile';
import { todayIn } from '../lib/dates';
import { fieldErrors } from '../lib/errors';
import { parseAmountInput } from '../lib/money';
import { ErrorText } from './ErrorText';
import { Icon } from './Icon';

interface Props {
  draft: ExpenseDraft;
  onChange: (d: ExpenseDraft) => void;
  accounts: Account[];
  categories: Category[];
  submitLabel: string;
  submitting?: boolean;
  error?: unknown;
  onSubmit: () => void;
  autoFocus?: boolean;
  /** shown first and marked "Suggested" while no category is picked (from the note) */
  suggestedCategoryId?: string | null;
}

/** Amount first (large, numeric keypad), then category chips, then optional details. */
export function ExpenseForm({
  draft,
  onChange,
  accounts,
  categories,
  submitLabel,
  submitting,
  error,
  onSubmit,
  autoFocus,
  suggestedCategoryId,
}: Props) {
  const { data: profile } = useProfile();
  const [touched, setTouched] = useState(false);
  const [showMore, setShowMore] = useState(draft.note !== '' || draft.excludedFromLimit);
  const today = todayIn(profile?.timeZone);
  const suggested = !draft.categoryId && categories.some((c) => c.id === suggestedCategoryId) ? suggestedCategoryId : null;
  const sorted = useMemo(() => {
    const all = sortCategories(categories);
    const pick = all.find((c) => c.id === suggested);
    return pick ? [pick, ...all.filter((c) => c !== pick)] : all;
  }, [categories, suggested]);
  const server = fieldErrors(error);
  const amountOk = parseAmountInput(draft.amount) !== null;
  const set = (patch: Partial<ExpenseDraft>) => onChange({ ...draft, ...patch });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (amountOk && draft.categoryId && draft.accountId) onSubmit();
  };

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <div>
        <label htmlFor="expense-amount" className="field-label">
          Amount ({profile?.currency})
        </label>
        <input
          id="expense-amount"
          inputMode="decimal"
          autoComplete="off"
          autoFocus={autoFocus}
          placeholder="0.00"
          value={draft.amount}
          onChange={(e) => set({ amount: e.target.value })}
          aria-invalid={(touched && !amountOk) || !!server.amount}
          aria-describedby="expense-amount-error"
          className="field-input min-h-16 text-center text-4xl font-bold tabular-nums"
        />
        <p id="expense-amount-error" className="field-error" aria-live="polite">
          {(touched && !amountOk && 'Enter an amount like 1500 or 1500.50') || server.amount}
        </p>
      </div>

      {accounts.length > 1 && (
        <fieldset>
          <legend className="field-label">Account</legend>
          <div className="flex gap-2 overflow-x-auto pb-1">
            {accounts.map((a) => (
              <button
                type="button"
                key={a.id}
                aria-pressed={draft.accountId === a.id}
                onClick={() => set({ accountId: a.id })}
                className={`min-h-11 shrink-0 rounded-full border px-4 text-sm font-medium ${
                  draft.accountId === a.id ? 'border-brand bg-brand/10 text-brand' : 'border-line'
                }`}
              >
                {a.name}
              </button>
            ))}
          </div>
        </fieldset>
      )}

      <fieldset>
        <legend className="field-label">Category</legend>
        <div className="flex flex-wrap gap-2">
          {sorted.map((c) => (
            <button
              type="button"
              key={c.id}
              aria-pressed={draft.categoryId === c.id}
              onClick={() => set({ categoryId: c.id })}
              className={`inline-flex min-h-11 items-center gap-1.5 rounded-full border px-3 text-sm ${
                draft.categoryId === c.id ? 'border-brand bg-brand/10 font-semibold text-brand' : 'border-line'
              }`}
            >
              <Icon name={c.icon} className="size-4" />
              {c.name}
              {c.id === suggested && (
                <span className="ml-1 rounded-full bg-brand/10 px-1.5 text-xs font-medium text-brand">Suggested</span>
              )}
            </button>
          ))}
        </div>
        {((touched && !draft.categoryId) || server.categoryId) && (
          <p className="field-error">{server.categoryId ?? 'Choose a category'}</p>
        )}
      </fieldset>

      {!showMore ? (
        <button type="button" onClick={() => setShowMore(true)} className="self-start text-sm font-medium text-brand">
          Add note, date or exclude from limit
        </button>
      ) : (
        <>
          <div>
            <label htmlFor="expense-note" className="field-label">
              Note <span className="font-normal text-muted">(optional)</span>
            </label>
            <input
              id="expense-note"
              maxLength={200}
              value={draft.note}
              onChange={(e) => set({ note: e.target.value })}
              className="field-input"
            />
            {server.note && <p className="field-error">{server.note}</p>}
          </div>
          <div>
            <label htmlFor="expense-date" className="field-label">
              Date
            </label>
            <input
              id="expense-date"
              type="date"
              max={today}
              value={draft.date}
              onChange={(e) => set({ date: e.target.value || today })}
              className="field-input"
            />
            {server.occurredAt && <p className="field-error">{server.occurredAt}</p>}
          </div>
          <label className="flex min-h-11 items-center gap-3">
            <input
              type="checkbox"
              checked={draft.excludedFromLimit}
              onChange={(e) => set({ excludedFromLimit: e.target.checked })}
              className="size-5 accent-[var(--color-brand)]"
            />
            <span>
              Exclude from daily limit
              <span className="block text-sm text-muted">For planned one-off purchases and bills</span>
            </span>
          </label>
        </>
      )}

      <ErrorText error={Object.keys(server).length ? null : error} />
      <button type="submit" disabled={submitting} className="btn-primary w-full">
        {submitting ? 'Saving…' : submitLabel}
      </button>
    </form>
  );
}
