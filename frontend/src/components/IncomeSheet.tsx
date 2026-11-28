import { useState, type FormEvent } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { moneyApi, newIdempotencyKey, queryKeys } from '../api/endpoints';
import { useRefreshMoney } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { todayIn } from '../lib/dates';
import { fieldErrors } from '../lib/errors';
import { parseAmountInput } from '../lib/money';
import { ErrorText } from './ErrorText';
import { Sheet } from './Sheet';

/** Record income received (SPEC §4.3). Creates a "Salary" source on first use. */
export function IncomeSheet({ open, onClose }: { open: boolean; onClose: () => void }) {
  return (
    <Sheet open={open} onClose={onClose} title="Record income">
      <IncomeForm onDone={onClose} />
    </Sheet>
  );
}

function IncomeForm({ onDone }: { onDone: () => void }) {
  const refresh = useRefreshMoney();
  const { data: profile } = useProfile();
  const today = todayIn(profile?.timeZone);
  const sources = useQuery({ queryKey: queryKeys.incomeSources, queryFn: moneyApi.incomeSources });
  const [sourceId, setSourceId] = useState('');
  const [amount, setAmount] = useState('');
  const [date, setDate] = useState(today);
  const [touched, setTouched] = useState(false);
  const [key] = useState(newIdempotencyKey);
  const chosen = sourceId || sources.data?.[0]?.id || '';
  const parsed = parseAmountInput(amount);

  const record = useMutation({
    mutationFn: async () => {
      let id = chosen;
      if (!id) {
        id = (await moneyApi.createIncomeSource({ name: 'Salary', type: 'SALARY', recurrence: 'MONTHLY', dayOfMonth: 25 })).id;
      }
      return moneyApi.recordIncome({ incomeSourceId: id, amount: parsed ?? '', date }, key);
    },
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (parsed) record.mutate();
  };
  const server = fieldErrors(record.error);

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-4">
      {(sources.data?.length ?? 0) > 1 && (
        <div>
          <label htmlFor="income-source" className="field-label">
            Source
          </label>
          <select id="income-source" value={chosen} onChange={(e) => setSourceId(e.target.value)} className="field-input">
            {sources.data?.map((s) => (
              <option key={s.id} value={s.id}>
                {s.name}
              </option>
            ))}
          </select>
        </div>
      )}
      <div>
        <label htmlFor="income-amount" className="field-label">
          Amount received ({profile?.currency})
        </label>
        <input
          id="income-amount"
          inputMode="decimal"
          value={amount}
          onChange={(e) => setAmount(e.target.value)}
          aria-invalid={touched && !parsed}
          className="field-input text-2xl font-bold tabular-nums"
          placeholder={sources.data?.find((s) => s.id === chosen)?.expectedAmount ?? '0.00'}
        />
        {((touched && !parsed) || server.amount) && <p className="field-error">{server.amount ?? 'Enter an amount'}</p>}
      </div>
      <div>
        <label htmlFor="income-date" className="field-label">
          Date received
        </label>
        <input id="income-date" type="date" max={today} value={date} onChange={(e) => setDate(e.target.value || today)} className="field-input" />
        {server.date && <p className="field-error">{server.date}</p>}
      </div>
      <ErrorText error={Object.keys(server).length ? null : record.error} />
      <button type="submit" disabled={record.isPending} className="btn-primary">
        {record.isPending ? 'Saving…' : 'Add to main pool'}
      </button>
    </form>
  );
}
