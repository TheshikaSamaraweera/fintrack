import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { newIdempotencyKey, recurringApi } from '../api/endpoints';
import type { BillDue } from '../api/types';
import { useAccounts, useRefreshMoney } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { formatDay } from '../lib/dates';
import { parseAmountInput } from '../lib/money';
import { ErrorText } from './ErrorText';
import { Icon } from './Icon';
import { Money } from './Money';

/**
 * A recurring bill that is due (SPEC §4.14): "Rent is due. Paid it?" Confirming records it as an expense that
 * doesn't count against the daily limit; the amount can be changed first. Nothing is ever posted by itself.
 */
export function BillDueCard({ due }: { due: BillDue }) {
  const refresh = useRefreshMoney();
  const { data: profile } = useProfile();
  const { data: accounts = [] } = useAccounts();
  const [editing, setEditing] = useState(false);
  const [amount, setAmount] = useState(due.amount);
  const [key] = useState(newIdempotencyKey);
  const parsed = parseAmountInput(amount);
  const account = accounts.find((a) => a.id === due.accountId)?.name;

  const confirm = useMutation({
    mutationFn: () => recurringApi.confirm(due.id, parsed === due.amount ? null : parsed, key),
    onSuccess: () => refresh(),
  });
  const skip = useMutation({ mutationFn: () => recurringApi.skip(due.id), onSuccess: () => refresh() });
  const busy = confirm.isPending || skip.isPending;

  return (
    <article className="card flex flex-col gap-3" aria-label={`${due.name} bill`}>
      <div className="flex gap-3">
        <span className="flex size-10 shrink-0 items-center justify-center rounded-full bg-brand/10 text-brand">
          <Icon name="repeat" className="size-5" />
        </span>
        <p className="text-sm">
          <strong>{due.name}</strong> (<Money amount={due.amount} />) was due {formatDay(due.dueDate, profile?.locale)}
          {account ? ` from ${account}` : ''}. Paid it?
        </p>
      </div>
      {editing && (
        <div>
          <label htmlFor={`bill-amount-${due.id}`} className="field-label">
            Amount paid
          </label>
          <input
            id={`bill-amount-${due.id}`}
            inputMode="decimal"
            value={amount}
            onChange={(e) => setAmount(e.target.value)}
            aria-invalid={!parsed}
            className="field-input"
          />
          {!parsed && <p className="field-error">Enter an amount</p>}
        </div>
      )}
      <ErrorText error={confirm.error ?? skip.error} />
      <div className="grid grid-cols-3 gap-2">
        <button type="button" className="btn-primary" disabled={busy || !parsed} onClick={() => confirm.mutate()}>
          {confirm.isPending ? 'Saving…' : 'Paid'}
        </button>
        <button type="button" className="btn-secondary" disabled={busy} onClick={() => setEditing((e) => !e)}>
          Amount
        </button>
        <button type="button" className="btn-secondary" disabled={busy} onClick={() => skip.mutate()}>
          Skip
        </button>
      </div>
    </article>
  );
}
