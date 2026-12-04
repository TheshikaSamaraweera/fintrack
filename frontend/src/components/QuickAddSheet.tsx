import { useEffect, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { expensesApi, newIdempotencyKey, queryKeys } from '../api/endpoints';
import type { Account, AccountOverview, ExpenseRequest } from '../api/types';
import { useAccounts, useCategories, useGoals, useRefreshMoney } from '../hooks/useMoneyData';
import { useCategorySuggestion } from '../hooks/useCategorySuggestion';
import { useProfile } from '../hooks/useProfile';
import { todayIn } from '../lib/dates';
import { emptyDraft, toRequest, type ExpenseDraft } from '../lib/expenseDraft';
import { impactDays, topGoal } from '../lib/goals';
import { enqueue, isOfflineError } from '../lib/offlineQueue';
import { big, parseAmountInput } from '../lib/money';
import { ExpenseForm } from './ExpenseForm';
import { Sheet } from './Sheet';

const LAST_ACCOUNT_KEY = 'fintrack.lastAccount';

function lastAccount(): string | null {
  try {
    return localStorage.getItem(LAST_ACCOUNT_KEY);
  } catch {
    return null;
  }
}

function rememberAccount(id: string) {
  try {
    localStorage.setItem(LAST_ACCOUNT_KEY, id);
  } catch {
    /* private mode: just don't remember */
  }
}

interface Props {
  open: boolean;
  preselectAccountId?: string;
  onOpenChange: (open: boolean) => void;
}

/**
 * Quick-add (SPEC §8.2): amount → category → save. Optimistic: the sheet closes at once and balances
 * update in place; if the server rejects it, the cache is rolled back and the sheet reopens with the
 * draft and the error. A retry reuses the same Idempotency-Key, so it can't be recorded twice.
 * Offline, the expense goes to the offline queue (SPEC §8.3) with that key and syncs later.
 */
export function QuickAddSheet({ open, preselectAccountId, onOpenChange }: Props) {
  const qc = useQueryClient();
  const refresh = useRefreshMoney();
  const { data: profile } = useProfile();
  const { data: accounts = [] } = useAccounts();
  const { data: categories = [] } = useCategories();
  const { data: goals = [] } = useGoals();
  const today = todayIn(profile?.timeZone);
  const [draft, setDraft] = useState<ExpenseDraft>(() => emptyDraft('', today));
  const [key, setKey] = useState(newIdempotencyKey);
  const suggestion = useCategorySuggestion(draft.note, open && !draft.categoryId);

  useEffect(() => {
    if (!open) return;
    const preferred = [preselectAccountId, draft.accountId, lastAccount()].find((id) =>
      accounts.some((a) => a.id === id),
    );
    const accountId = preferred ?? accounts[0]?.id ?? '';
    if (accountId !== draft.accountId) setDraft((d) => ({ ...d, accountId }));
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only when opening or accounts load
  }, [open, preselectAccountId, accounts]);

  const save = useMutation({
    // Run even when the browser is offline (TanStack Query would otherwise pause it): offline means "queue it".
    networkMode: 'always',
    /** Offline (or the request can't get through): keep it on the device and sync later with the same key. */
    mutationFn: async (vars: { body: ExpenseRequest; key: string }): Promise<{ queued: boolean }> => {
      if (typeof navigator !== 'undefined' && navigator.onLine === false) {
        await enqueue(vars.body, vars.key);
        return { queued: true };
      }
      try {
        await expensesApi.create(vars.body, vars.key);
        return { queued: false };
      } catch (err) {
        if (!isOfflineError(err)) throw err;
        await enqueue(vars.body, vars.key);
        return { queued: true };
      }
    },
    onMutate: async ({ body }) => {
      await qc.cancelQueries({ queryKey: queryKeys.accounts });
      const prevAccounts = qc.getQueryData<Account[]>(queryKeys.accounts);
      const prevOverview = qc.getQueryData<AccountOverview>(queryKeys.overview(body.accountId));
      const minus = (a: string) => big(a).minus(big(body.amount)).toFixed(2);
      qc.setQueryData<Account[]>(queryKeys.accounts, (list) =>
        list?.map((a) => (a.id === body.accountId ? { ...a, balance: minus(a.balance) } : a)),
      );
      if (prevOverview && !body.occurredAt) {
        const t = prevOverview.today;
        const counts = !body.excludedFromLimit;
        const spent = counts ? big(t.spent).plus(big(body.amount)).toFixed(2) : t.spent;
        qc.setQueryData<AccountOverview>(queryKeys.overview(body.accountId), {
          ...prevOverview,
          balance: minus(prevOverview.balance),
          today: {
            ...t,
            spent,
            remaining: t.limit ? big(t.limit).minus(big(spent)).toFixed(2) : null,
          },
        });
      }
      return { prevAccounts, prevOverview };
    },
    onError: (_err, { body }, ctx) => {
      if (ctx?.prevAccounts) qc.setQueryData(queryKeys.accounts, ctx.prevAccounts);
      if (ctx?.prevOverview) qc.setQueryData(queryKeys.overview(body.accountId), ctx.prevOverview);
      onOpenChange(true);
    },
    onSuccess: () => {
      setDraft(emptyDraft(draft.accountId, todayIn(profile?.timeZone)));
      setKey(newIdempotencyKey());
    },
    onSettled: (result, _e, { body }) => {
      if (result?.queued) return; // keep the optimistic numbers until it syncs
      void refresh();
      void qc.invalidateQueries({ queryKey: ['accounts', body.accountId] });
    },
  });

  const goal = topGoal(goals);
  const impact = impactDays(parseAmountInput(draft.amount), goal);

  const submit = () => {
    if (!profile?.timeZone) return;
    const body = toRequest(draft, profile.timeZone, todayIn(profile.timeZone));
    rememberAccount(body.accountId);
    save.mutate({ body, key });
    onOpenChange(false);
  };

  return (
    <Sheet open={open} onClose={() => onOpenChange(false)} title="Add expense">
      {accounts.length === 0 ? (
        <p className="text-sm text-muted">Create an account first, then add expenses to it.</p>
      ) : (
        <>
          <ExpenseForm
            draft={draft}
            onChange={(d) => {
              if (save.isError) save.reset();
              setDraft(d);
            }}
            accounts={accounts}
            categories={categories}
            submitLabel="Save expense"
            suggestedCategoryId={suggestion}
            error={save.error}
            onSubmit={submit}
            autoFocus
          />
          {impact !== null && goal && (
            <p className="mt-3 text-center text-sm text-muted" role="status">
              This purchase delays <strong>{goal.name}</strong> by ~{impact} {impact === 1 ? 'day' : 'days'}.
            </p>
          )}
        </>
      )}
    </Sheet>
  );
}
