import { useState, type FormEvent } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { recurringApi } from '../api/endpoints';
import type { RecurringBill, RecurringBillRequest } from '../api/types';
import { ErrorText } from '../components/ErrorText';
import { Icon } from '../components/Icon';
import { Money } from '../components/Money';
import { Sheet } from '../components/Sheet';
import { useAccounts, useBills, useCategories, useRefreshMoney } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { formatDay } from '../lib/dates';
import { fieldErrors } from '../lib/errors';
import { parseAmountInput } from '../lib/money';

/** Recurring bills (SPEC §4.14): rent, loan instalments, subscriptions. Confirmed on the due day, never auto-posted. */
export function BillsPage() {
  const { data: bills, isPending } = useBills();
  const { data: accounts = [] } = useAccounts();
  const { data: profile } = useProfile();
  const [editing, setEditing] = useState<RecurringBill | 'new' | null>(null);

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/settings" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="flex-1 text-2xl font-bold">Recurring bills</h1>
        <button type="button" className="btn-primary min-h-10 px-3" onClick={() => setEditing('new')}>
          + Add
        </button>
      </header>
      <p className="text-sm text-muted">
        On the due day you'll be asked to confirm each bill. Confirmed bills don't count against your daily limit.
      </p>

      {isPending && <div className="card h-24 animate-pulse" aria-label="Loading" />}
      {bills?.length === 0 && (
        <div className="card text-sm">
          <p className="font-medium">No bills yet</p>
          <p className="mt-1 text-muted">Add rent, loan instalments or subscriptions you pay every month.</p>
        </div>
      )}
      {bills && bills.length > 0 && (
        <ul className="card divide-y divide-line p-0">
          {bills.map((b) => (
            <li key={b.id}>
              <button
                type="button"
                onClick={() => setEditing(b)}
                className="flex min-h-16 w-full items-center gap-3 px-4 py-2 text-left"
              >
                <Icon name="repeat" className={`size-5 ${b.active ? 'text-brand' : 'text-muted'}`} />
                <div className="min-w-0 flex-1">
                  <p className="truncate font-medium">{b.name}</p>
                  <p className="truncate text-xs text-muted">
                    Day {b.dayOfMonth} · {accounts.find((a) => a.id === b.accountId)?.name ?? 'Archived account'}
                    {b.active && b.nextDueDate ? ` · next ${formatDay(b.nextDueDate, profile?.locale)}` : ' · paused'}
                  </p>
                </div>
                <span className="font-semibold">
                  <Money amount={b.amount} />
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}

      <Sheet open={editing !== null} onClose={() => setEditing(null)} title={editing === 'new' ? 'New bill' : 'Edit bill'}>
        {editing !== null && (
          <BillForm key={editing === 'new' ? 'new' : editing.id} bill={editing === 'new' ? undefined : editing} onDone={() => setEditing(null)} />
        )}
      </Sheet>
    </div>
  );
}

function BillForm({ bill, onDone }: { bill?: RecurringBill; onDone: () => void }) {
  const refresh = useRefreshMoney();
  const { data: accounts = [] } = useAccounts();
  const { data: categories = [] } = useCategories();
  const [name, setName] = useState(bill?.name ?? '');
  const [amount, setAmount] = useState(bill?.amount ?? '');
  const [accountId, setAccountId] = useState(bill?.accountId ?? accounts[0]?.id ?? '');
  const [categoryId, setCategoryId] = useState(
    bill?.categoryId ?? categories.find((c) => c.name === 'Bills & Utilities')?.id ?? '',
  );
  const [day, setDay] = useState(String(bill?.dayOfMonth ?? 1));
  const [active, setActive] = useState(bill?.active ?? true);
  const [touched, setTouched] = useState(false);
  const parsed = parseAmountInput(amount);
  const dayNumber = Number(day);

  const save = useMutation({
    mutationFn: () => {
      const body: RecurringBillRequest = { name: name.trim(), amount: parsed ?? '', accountId, categoryId, dayOfMonth: dayNumber, active };
      return bill ? recurringApi.update(bill.id, body) : recurringApi.create(body);
    },
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });
  const remove = useMutation({
    mutationFn: () => recurringApi.remove(bill?.id ?? ''),
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (name.trim() && parsed && accountId && categoryId) save.mutate();
  };
  const server = fieldErrors(save.error);

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <div>
        <label htmlFor="bill-name" className="field-label">
          Name
        </label>
        <input id="bill-name" maxLength={40} value={name} onChange={(e) => setName(e.target.value)} className="field-input" placeholder="Rent" />
        {((touched && !name.trim()) || server.name) && <p className="field-error">{server.name ?? 'Enter a name'}</p>}
      </div>
      <div className="grid grid-cols-2 gap-3">
        <div>
          <label htmlFor="bill-amount" className="field-label">
            Amount
          </label>
          <input
            id="bill-amount"
            inputMode="decimal"
            value={amount}
            onChange={(e) => setAmount(e.target.value)}
            aria-invalid={touched && !parsed}
            className="field-input tabular-nums"
            placeholder="0.00"
          />
          {((touched && !parsed) || server.amount) && <p className="field-error">{server.amount ?? 'Enter an amount'}</p>}
        </div>
        <div>
          <label htmlFor="bill-day" className="field-label">
            Day of month
          </label>
          <select id="bill-day" value={day} onChange={(e) => setDay(e.target.value)} className="field-input">
            {Array.from({ length: 31 }, (_, i) => i + 1).map((d) => (
              <option key={d} value={d}>
                {d}
              </option>
            ))}
          </select>
        </div>
      </div>
      {dayNumber > 28 && <p className="-mt-2 text-sm text-muted">In shorter months it's due on the last day.</p>}
      <div>
        <label htmlFor="bill-account" className="field-label">
          Paid from
        </label>
        <select id="bill-account" value={accountId} onChange={(e) => setAccountId(e.target.value)} className="field-input">
          <option value="">Choose an account…</option>
          {accounts.map((a) => (
            <option key={a.id} value={a.id}>
              {a.name}
            </option>
          ))}
        </select>
        {((touched && !accountId) || server.accountId) && <p className="field-error">{server.accountId ?? 'Choose an account'}</p>}
      </div>
      <div>
        <label htmlFor="bill-category" className="field-label">
          Category
        </label>
        <select id="bill-category" value={categoryId} onChange={(e) => setCategoryId(e.target.value)} className="field-input">
          <option value="">Choose a category…</option>
          {categories.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </select>
        {((touched && !categoryId) || server.categoryId) && (
          <p className="field-error">{server.categoryId ?? 'Choose a category'}</p>
        )}
      </div>
      <label className="flex min-h-11 items-center gap-3 text-sm">
        <input type="checkbox" checked={active} onChange={(e) => setActive(e.target.checked)} className="size-5 accent-[var(--color-brand)]" />
        Active (uncheck to pause)
      </label>
      <ErrorText error={Object.keys(server).length ? null : (save.error ?? remove.error)} />
      <button type="submit" className="btn-primary" disabled={save.isPending}>
        {save.isPending ? 'Saving…' : bill ? 'Save bill' : 'Add bill'}
      </button>
      {bill && (
        <button type="button" className="btn-secondary text-exceeded" disabled={remove.isPending} onClick={() => remove.mutate()}>
          <Icon name="trash" className="mr-1.5 size-5" /> Delete bill
        </button>
      )}
    </form>
  );
}
