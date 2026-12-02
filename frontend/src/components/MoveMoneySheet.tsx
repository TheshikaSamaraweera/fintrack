import { useState, type FormEvent } from 'react';
import { useMutation } from '@tanstack/react-query';
import { moneyApi, newIdempotencyKey } from '../api/endpoints';
import { useAccounts, usePool, useRefreshMoney } from '../hooks/useMoneyData';
import { fieldErrors } from '../lib/errors';
import { parseAmountInput } from '../lib/money';
import { ErrorText } from './ErrorText';
import { Money } from './Money';
import { Sheet } from './Sheet';
import { TemplateApply } from './TemplateApply';

const POOL = 'pool';

/**
 * Allocate from the main pool, or transfer between accounts and the pool. "From pool" is an allocation
 * (counts as allocated this month); anything else is a transfer.
 */
export function MoveMoneySheet({ open, onClose, initialFrom, initialTo }: {
  open: boolean;
  onClose: () => void;
  initialFrom?: string;
  initialTo?: string;
}) {
  return (
    <Sheet open={open} onClose={onClose} title="Move money">
      {(initialFrom ?? POOL) === POOL && !initialTo && (
        <div className="mb-5 border-b border-line pb-5">
          <TemplateApply onDone={onClose} />
        </div>
      )}
      <MoveMoneyForm onDone={onClose} initialFrom={initialFrom} initialTo={initialTo} />
    </Sheet>
  );
}

function MoveMoneyForm({ onDone, initialFrom, initialTo }: { onDone: () => void; initialFrom?: string; initialTo?: string }) {
  const refresh = useRefreshMoney();
  const { data: accounts = [] } = useAccounts();
  const { data: pool } = usePool();
  const [from, setFrom] = useState(initialFrom ?? POOL);
  const [to, setTo] = useState(initialTo ?? accounts.find((a) => a.id !== initialFrom)?.id ?? '');
  const [amount, setAmount] = useState('');
  const [note, setNote] = useState('');
  const [touched, setTouched] = useState(false);
  const [key, setKey] = useState(newIdempotencyKey);
  const parsed = parseAmountInput(amount);
  const options = [{ id: POOL, name: 'Main pool', balance: pool?.balance ?? '0.00' }, ...accounts];
  const available = options.find((o) => o.id === from)?.balance;

  const move = useMutation({
    mutationFn: () =>
      from === POOL
        ? moneyApi.allocate({ toType: 'ACCOUNT', toId: to, amount: parsed ?? '' }, key)
        : moneyApi.transfer({ from, to, amount: parsed ?? '', note: note.trim() || undefined }, key),
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (parsed && to && from !== to) move.mutate();
  };
  const changed = (fn: () => void) => {
    fn();
    setKey(newIdempotencyKey());
    if (move.isError) move.reset();
  };
  const server = fieldErrors(move.error);

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <div>
        <label htmlFor="move-from" className="field-label">
          From
        </label>
        <select id="move-from" value={from} onChange={(e) => changed(() => setFrom(e.target.value))} className="field-input">
          {options.map((o) => (
            <option key={o.id} value={o.id}>
              {o.name}
            </option>
          ))}
        </select>
        <p className="mt-1 text-sm text-muted">
          Available: <Money amount={available} />
        </p>
      </div>
      <div>
        <label htmlFor="move-to" className="field-label">
          To
        </label>
        <select id="move-to" value={to} onChange={(e) => changed(() => setTo(e.target.value))} className="field-input">
          <option value="" disabled>
            Choose…
          </option>
          {options
            .filter((o) => o.id !== from)
            .map((o) => (
              <option key={o.id} value={o.id}>
                {o.name}
              </option>
            ))}
        </select>
        {touched && !to && <p className="field-error">Choose where the money goes</p>}
      </div>
      <div>
        <label htmlFor="move-amount" className="field-label">
          Amount
        </label>
        <input
          id="move-amount"
          inputMode="decimal"
          value={amount}
          onChange={(e) => changed(() => setAmount(e.target.value))}
          aria-invalid={touched && !parsed}
          className="field-input text-2xl font-bold tabular-nums"
          placeholder="0.00"
        />
        {((touched && !parsed) || server.amount) && <p className="field-error">{server.amount ?? 'Enter an amount'}</p>}
      </div>
      {from !== POOL && (
        <div>
          <label htmlFor="move-note" className="field-label">
            Note <span className="font-normal text-muted">(optional)</span>
          </label>
          <input id="move-note" maxLength={200} value={note} onChange={(e) => changed(() => setNote(e.target.value))} className="field-input" />
        </div>
      )}
      <ErrorText error={Object.keys(server).length ? null : move.error} />
      <button type="submit" disabled={move.isPending} className="btn-primary">
        {move.isPending ? 'Moving…' : from === POOL ? 'Allocate' : 'Transfer'}
      </button>
    </form>
  );
}
