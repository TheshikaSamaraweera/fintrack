import { useState, type FormEvent } from 'react';
import { useMutation } from '@tanstack/react-query';
import { goalsApi, newIdempotencyKey } from '../api/endpoints';
import type { Goal } from '../api/types';
import { useAccounts, usePool, useRefreshMoney } from '../hooks/useMoneyData';
import { fieldErrors } from '../lib/errors';
import { parseAmountInput } from '../lib/money';
import { ErrorText } from './ErrorText';
import { Money } from './Money';
import { Sheet } from './Sheet';

const POOL = 'pool';

/** Contribute to a goal from the pool or an account, or withdraw back (SPEC §4.12). */
export function GoalMoneySheet({
  goal,
  mode,
  onClose,
}: {
  goal: Goal;
  mode: 'contribute' | 'withdraw' | null;
  onClose: () => void;
}) {
  return (
    <Sheet open={mode !== null} onClose={onClose} title={mode === 'withdraw' ? 'Withdraw from goal' : 'Add to goal'}>
      {mode && <GoalMoneyForm goal={goal} mode={mode} onDone={onClose} />}
    </Sheet>
  );
}

function GoalMoneyForm({ goal, mode, onDone }: { goal: Goal; mode: 'contribute' | 'withdraw'; onDone: () => void }) {
  const refresh = useRefreshMoney();
  const { data: accounts = [] } = useAccounts();
  const { data: pool } = usePool();
  const [other, setOther] = useState(POOL);
  const [amount, setAmount] = useState('');
  const [touched, setTouched] = useState(false);
  const [key, setKey] = useState(newIdempotencyKey);
  const parsed = parseAmountInput(amount);
  const options = [{ id: POOL, name: 'Main pool', balance: pool?.balance ?? '0.00' }, ...accounts];
  const available = mode === 'contribute' ? options.find((o) => o.id === other)?.balance : goal.projection.saved;

  const move = useMutation({
    mutationFn: () =>
      mode === 'contribute'
        ? goalsApi.contribute(goal.id, { from: other, amount: parsed ?? '' }, key)
        : goalsApi.withdraw(goal.id, { to: other, amount: parsed ?? '' }, key),
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });
  const changed = (fn: () => void) => {
    fn();
    setKey(newIdempotencyKey());
    if (move.isError) move.reset();
  };
  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (parsed) move.mutate();
  };
  const server = fieldErrors(move.error);

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      <div>
        <label htmlFor="goal-other" className="field-label">
          {mode === 'contribute' ? 'From' : 'To'}
        </label>
        <select
          id="goal-other"
          value={other}
          onChange={(e) => changed(() => setOther(e.target.value))}
          className="field-input"
        >
          {options.map((o) => (
            <option key={o.id} value={o.id}>
              {o.name}
            </option>
          ))}
        </select>
        <p className="mt-1 text-sm text-muted">
          {mode === 'contribute' ? 'Available' : 'Saved in this goal'}: <Money amount={available} />
        </p>
      </div>
      <div>
        <label htmlFor="goal-amount" className="field-label">
          Amount
        </label>
        <input
          id="goal-amount"
          inputMode="decimal"
          value={amount}
          onChange={(e) => changed(() => setAmount(e.target.value))}
          aria-invalid={touched && !parsed}
          className="field-input text-2xl font-bold tabular-nums"
          placeholder="0.00"
        />
        {((touched && !parsed) || server.amount) && <p className="field-error">{server.amount ?? 'Enter an amount'}</p>}
      </div>
      <ErrorText error={Object.keys(server).length ? null : move.error} />
      <button type="submit" disabled={move.isPending} className="btn-primary">
        {move.isPending ? 'Saving…' : mode === 'contribute' ? 'Add to goal' : 'Withdraw'}
      </button>
    </form>
  );
}
