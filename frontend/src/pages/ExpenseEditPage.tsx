import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { categoriesApi, expensesApi, newIdempotencyKey, queryKeys } from '../api/endpoints';
import type { Expense } from '../api/types';
import { ErrorText } from '../components/ErrorText';
import { ExpenseForm } from '../components/ExpenseForm';
import { Icon } from '../components/Icon';
import { useAccounts, useRefreshMoney } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { todayIn } from '../lib/dates';
import { toRequest, type ExpenseDraft } from '../lib/expenseDraft';

/** Edit = reversal + new expense on the server; the replacement gets a new id. Delete = reversal. */
export function ExpenseEditPage() {
  const { id = '' } = useParams();
  const expense = useQuery({ queryKey: queryKeys.expense(id), queryFn: () => expensesApi.get(id) });
  if (expense.isError) {
    return (
      <div className="flex flex-col gap-3">
        <p className="text-muted">This expense no longer exists (it may have been edited or deleted).</p>
        <Link to="/" className="btn-secondary">
          Back home
        </Link>
      </div>
    );
  }
  if (!expense.data) return <p className="text-muted">Loading…</p>;
  return <EditForm expense={expense.data} />;
}

function EditForm({ expense }: { expense: Expense }) {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const refresh = useRefreshMoney();
  const { data: profile } = useProfile();
  const { data: accounts = [] } = useAccounts();
  const { data: categories = [] } = useQuery({
    queryKey: [...queryKeys.categories, 'all'],
    queryFn: () => categoriesApi.list(true),
  });
  const [key] = useState(newIdempotencyKey);
  const [confirm, setConfirm] = useState(false);
  const [draft, setDraft] = useState<ExpenseDraft>({
    amount: expense.amount,
    accountId: expense.accountId,
    categoryId: expense.categoryId,
    note: expense.note ?? '',
    date: expense.businessDate,
    excludedFromLimit: expense.excludedFromLimit,
  });
  const back = () => navigate(`/accounts/${expense.accountId}`, { replace: true });
  const after = async () => {
    await refresh();
    await qc.invalidateQueries({ queryKey: ['accounts'] });
    back();
  };

  const save = useMutation({
    mutationFn: () => {
      const tz = profile?.timeZone ?? 'UTC';
      const keep = draft.date === expense.businessDate ? expense.occurredAt : undefined;
      return expensesApi.update(expense.id, toRequest(draft, tz, todayIn(tz), keep), key);
    },
    onSuccess: after,
  });
  const remove = useMutation({ mutationFn: () => expensesApi.remove(expense.id), onSuccess: after });
  // An archived category stays selectable for the expense that already uses it.
  const usable = categories.filter((c) => !c.archived || c.id === expense.categoryId);

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <button type="button" onClick={back} aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </button>
        <h1 className="text-2xl font-bold">Edit expense</h1>
      </header>
      <ExpenseForm
        draft={draft}
        onChange={setDraft}
        accounts={accounts}
        categories={usable}
        submitLabel="Save changes"
        submitting={save.isPending}
        error={save.error}
        onSubmit={() => save.mutate()}
      />
      <section className="card">
        {confirm ? (
          <div className="flex flex-col gap-2">
            <p className="text-sm">Delete this expense? The amount goes back to the account.</p>
            <div className="grid grid-cols-2 gap-2">
              <button type="button" className="btn-secondary" onClick={() => setConfirm(false)}>
                Cancel
              </button>
              <button type="button" className="btn-primary bg-exceeded" disabled={remove.isPending} onClick={() => remove.mutate()}>
                Delete
              </button>
            </div>
          </div>
        ) : (
          <button type="button" className="btn-secondary w-full text-exceeded" onClick={() => setConfirm(true)}>
            <Icon name="trash" className="mr-1.5 size-5" /> Delete expense
          </button>
        )}
        <ErrorText error={remove.error} />
      </section>
    </div>
  );
}
