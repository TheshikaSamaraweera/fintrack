import { useState, type FormEvent, type ReactNode } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Navigate, useNavigate, useSearchParams } from 'react-router-dom';
import { accountsApi, moneyApi, newIdempotencyKey, profileApi, queryKeys } from '../api/endpoints';
import type { AccountType, IncomeType } from '../api/types';
import { AuthLayout } from '../components/AuthLayout';
import { ErrorText } from '../components/ErrorText';
import { Money } from '../components/Money';
import { ProfileForm } from '../components/ProfileForm';
import { useAccounts, usePool, useRefreshMoney } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { ACCOUNT_COLORS } from '../lib/labels';
import Big from 'big.js';
import { big, parseAmountInput, sum } from '../lib/money';

const STEPS = 4;

/**
 * Onboarding wizard (SPEC §4.2): profile (currency, time zone) → first income → accounts with
 * allocations → optional daily limits. Steps after the profile can be skipped; each one is saved as
 * it's completed, so leaving midway loses nothing.
 */
export function OnboardingPage() {
  const profile = useProfile();
  const [params, setParams] = useSearchParams();
  const navigate = useNavigate();
  const step = Number(params.get('step') ?? '1');
  // Set once the profile step is submitted: the profile flips to onboarded before the step-2 navigation
  // lands (router navigations are transitions), and that must not send the user home mid-wizard.
  const [inWizard, setInWizard] = useState(false);
  const go = (n: number) => (n > STEPS ? navigate('/', { replace: true }) : setParams({ step: String(n) }, { replace: true }));

  if (profile.data?.onboarded && step === 1 && !inWizard) return <Navigate to="/" replace />;
  if (profile.data && !profile.data.onboarded && step !== 1) return <Navigate to="/onboarding" replace />;

  switch (step) {
    case 2:
      return <IncomeStep next={() => go(3)} />;
    case 3:
      return <AccountsStep next={() => go(4)} />;
    case 4:
      return <LimitsStep next={() => go(5)} />;
    default:
      return <ProfileStep onStart={() => setInWizard(true)} next={() => go(2)} />;
  }
}

function Step({ n, title, subtitle, children }: { n: number; title: string; subtitle: string; children: ReactNode }) {
  return (
    <AuthLayout title={title} subtitle={`Step ${n} of ${STEPS} · ${subtitle}`}>
      <div className="mb-4 flex gap-1.5" aria-hidden>
        {Array.from({ length: STEPS }, (_, i) => (
          <span key={i} className={`h-1.5 flex-1 rounded-full ${i < n ? 'bg-brand' : 'bg-line'}`} />
        ))}
      </div>
      {children}
    </AuthLayout>
  );
}

function SkipButton({ onClick, label = 'Skip for now' }: { onClick: () => void; label?: string }) {
  return (
    <button type="button" onClick={onClick} className="btn-secondary w-full">
      {label}
    </button>
  );
}

function ProfileStep({ onStart, next }: { onStart: () => void; next: () => void }) {
  const qc = useQueryClient();
  const onboard = useMutation({
    mutationFn: profileApi.onboard,
    onSuccess: (data) => {
      qc.setQueryData(queryKeys.profile, data);
      void qc.invalidateQueries({ queryKey: queryKeys.categories });
      next();
    },
  });
  return (
    <Step n={1} title="Set up your profile" subtitle="Currency and time zone">
      <ProfileForm
        submitLabel="Continue"
        onSubmit={async (values) => {
          onStart();
          await onboard.mutateAsync(values);
        }}
      />
    </Step>
  );
}

const INCOME_TYPES: { value: IncomeType; label: string }[] = [
  { value: 'SALARY', label: 'Salary' },
  { value: 'FREELANCE', label: 'Freelance' },
  { value: 'RENTAL', label: 'Rental' },
  { value: 'OTHER', label: 'Other' },
];

function IncomeStep({ next }: { next: () => void }) {
  const refresh = useRefreshMoney();
  const { data: profile } = useProfile();
  const [name, setName] = useState('Salary');
  const [type, setType] = useState<IncomeType>('SALARY');
  const [day, setDay] = useState('25');
  const [expected, setExpected] = useState('');
  const [received, setReceived] = useState('');
  const [touched, setTouched] = useState(false);
  const [key] = useState(newIdempotencyKey);
  const [sourceId, setSourceId] = useState<string | null>(null);
  const expectedParsed = expected.trim() ? parseAmountInput(expected) : null;
  const receivedParsed = received.trim() ? parseAmountInput(received) : null;
  const dayNum = Number(day);
  const invalid =
    !name.trim() ||
    !(dayNum >= 1 && dayNum <= 31) ||
    (expected.trim() !== '' && !expectedParsed) ||
    (received.trim() !== '' && !receivedParsed);

  const save = useMutation({
    mutationFn: async () => {
      let id = sourceId;
      if (!id) {
        id = (await moneyApi.createIncomeSource({
          name: name.trim(),
          type,
          expectedAmount: expectedParsed,
          recurrence: 'MONTHLY',
          dayOfMonth: dayNum,
        })).id;
        setSourceId(id);
      }
      if (receivedParsed) await moneyApi.recordIncome({ incomeSourceId: id, amount: receivedParsed }, key);
    },
    onSuccess: async () => {
      await refresh();
      next();
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (!invalid) save.mutate();
  };

  return (
    <Step n={2} title="Your income" subtitle="Where your money comes from">
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <div className="grid grid-cols-2 gap-3">
          <div>
            <label htmlFor="inc-name" className="field-label">
              Name
            </label>
            <input id="inc-name" maxLength={40} value={name} onChange={(e) => setName(e.target.value)} className="field-input" />
          </div>
          <div>
            <label htmlFor="inc-type" className="field-label">
              Type
            </label>
            <select id="inc-type" value={type} onChange={(e) => setType(e.target.value as IncomeType)} className="field-input">
              {INCOME_TYPES.map((t) => (
                <option key={t.value} value={t.value}>
                  {t.label}
                </option>
              ))}
            </select>
          </div>
        </div>
        <div className="grid grid-cols-2 gap-3">
          <div>
            <label htmlFor="inc-day" className="field-label">
              Paid on day
            </label>
            <input id="inc-day" inputMode="numeric" value={day} onChange={(e) => setDay(e.target.value)} className="field-input" />
          </div>
          <div>
            <label htmlFor="inc-expected" className="field-label">
              Usual amount
            </label>
            <input id="inc-expected" inputMode="decimal" value={expected} onChange={(e) => setExpected(e.target.value)} className="field-input" placeholder="Optional" />
          </div>
        </div>
        <div>
          <label htmlFor="inc-received" className="field-label">
            Received this month ({profile?.currency})
          </label>
          <input
            id="inc-received"
            inputMode="decimal"
            value={received}
            onChange={(e) => setReceived(e.target.value)}
            className="field-input text-2xl font-bold tabular-nums"
            placeholder={expectedParsed ?? '0.00'}
          />
          <p className="mt-1 text-sm text-muted">This goes into your main pool, ready to allocate.</p>
        </div>
        {touched && invalid && <p className="field-error">Check the name, day (1–31) and amounts.</p>}
        <ErrorText error={save.error} />
        <button type="submit" className="btn-primary" disabled={save.isPending}>
          {save.isPending ? 'Saving…' : 'Continue'}
        </button>
        <SkipButton onClick={next} />
      </form>
    </Step>
  );
}

interface Row {
  name: string;
  type: AccountType;
  amount: string;
  key: string;
  createdId?: string;
  allocated?: boolean;
}

function AccountsStep({ next }: { next: () => void }) {
  const refresh = useRefreshMoney();
  const pool = usePool();
  const [rows, setRows] = useState<Row[]>(() => [
    { name: 'Personal', type: 'SPENDING', amount: '', key: newIdempotencyKey() },
    { name: 'Family', type: 'FAMILY', amount: '', key: newIdempotencyKey() },
  ]);
  const [touched, setTouched] = useState(false);
  const amounts = rows.map((r) => (r.amount.trim() ? parseAmountInput(r.amount) : '0.00'));
  const badAmount = amounts.some((a) => a === null);
  const allocated = sum(amounts);
  const remaining = big(pool.data?.balance).minus(big(allocated)).toFixed(2);
  const overPool = big(remaining).lt(0);
  const update = (i: number, patch: Partial<Row>) => setRows((rs) => rs.map((r, j) => (j === i ? { ...r, ...patch } : r)));

  const save = useMutation({
    mutationFn: async () => {
      for (const [i, row] of rows.entries()) {
        if (!row.name.trim()) continue;
        let id = row.createdId;
        if (!id) {
          id = (await accountsApi.create({
            name: row.name.trim(),
            type: row.type,
            color: ACCOUNT_COLORS[i % ACCOUNT_COLORS.length] ?? '#0f766e',
            icon: row.type === 'FAMILY' ? 'users' : row.type === 'SAVINGS' ? 'piggy' : 'wallet',
          })).id;
          update(i, { createdId: id });
        }
        const amount = amounts[i];
        if (!row.allocated && amount && big(amount).gt(0)) {
          await moneyApi.allocate({ toType: 'ACCOUNT', toId: id, amount }, row.key);
          update(i, { allocated: true });
        }
      }
    },
    onSuccess: async () => {
      await refresh();
      next();
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (!badAmount && !overPool && rows.some((r) => r.name.trim())) save.mutate();
  };

  return (
    <Step n={3} title="Your accounts" subtitle="Split your money into envelopes">
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <div className="card flex items-center justify-between text-sm">
          <span className="text-muted">Left in main pool</span>
          <span className={`text-lg font-bold ${overPool ? 'text-exceeded' : ''}`}>
            <Money amount={remaining} />
          </span>
        </div>
        {rows.map((row, i) => (
          <fieldset key={row.key} className="card flex flex-col gap-2" disabled={!!row.createdId && !!row.allocated}>
            <legend className="sr-only">Account {i + 1}</legend>
            <div className="grid grid-cols-[1fr_auto] gap-2">
              <label className="sr-only" htmlFor={`row-name-${i}`}>
                Account name
              </label>
              <input id={`row-name-${i}`} maxLength={40} value={row.name} onChange={(e) => update(i, { name: e.target.value })} className="field-input" placeholder="Name" />
              <label className="sr-only" htmlFor={`row-type-${i}`}>
                Type
              </label>
              <select id={`row-type-${i}`} value={row.type} onChange={(e) => update(i, { type: e.target.value as AccountType })} className="field-input w-32">
                <option value="SPENDING">Spending</option>
                <option value="FAMILY">Family</option>
                <option value="SAVINGS">Savings</option>
                <option value="FIXED_DEPOSIT">Fixed deposit</option>
              </select>
            </div>
            <label className="sr-only" htmlFor={`row-amount-${i}`}>
              Amount to allocate to {row.name || `account ${i + 1}`}
            </label>
            <input
              id={`row-amount-${i}`}
              inputMode="decimal"
              value={row.amount}
              onChange={(e) => update(i, { amount: e.target.value })}
              aria-invalid={touched && amounts[i] === null}
              className="field-input tabular-nums"
              placeholder="Amount to allocate (optional)"
            />
          </fieldset>
        ))}
        <button
          type="button"
          className="self-start text-sm font-medium text-brand"
          onClick={() => setRows((rs) => [...rs, { name: '', type: 'SAVINGS', amount: '', key: newIdempotencyKey() }])}
        >
          + Add another account
        </button>
        {touched && badAmount && <p className="field-error">Amounts look like 25000 or 25000.50.</p>}
        {overPool && <p className="field-error">That's more than your main pool. Lower an amount.</p>}
        <ErrorText error={save.error} />
        <button type="submit" className="btn-primary" disabled={save.isPending}>
          {save.isPending ? 'Saving…' : 'Create accounts'}
        </button>
        <SkipButton onClick={next} />
      </form>
    </Step>
  );
}

function LimitsStep({ next }: { next: () => void }) {
  const refresh = useRefreshMoney();
  const { data: accounts = [] } = useAccounts();
  const period = useQuery({ queryKey: queryKeys.period, queryFn: moneyApi.currentPeriod });
  const eligible = accounts.filter((a) => a.type === 'SPENDING' || a.type === 'FAMILY');
  const [values, setValues] = useState<Record<string, string>>({});
  const [touched, setTouched] = useState(false);
  const suggestion = (balance: string) => {
    const days = period.data?.daysLeft ?? 30;
    return big(balance).gt(0) && days > 0 ? big(balance).div(days).round(0, Big.roundDown).toFixed(2) : '';
  };
  const parsed = Object.fromEntries(eligible.map((a) => [a.id, (values[a.id] ?? '').trim() ? parseAmountInput(values[a.id] ?? '') : '']));
  const invalid = Object.values(parsed).some((v) => v === null);

  const save = useMutation({
    mutationFn: async () => {
      for (const a of eligible) {
        const v = parsed[a.id];
        if (v) await accountsApi.setDailyLimit(a.id, v);
      }
    },
    onSuccess: async () => {
      await refresh();
      next();
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (!invalid) save.mutate();
  };

  return (
    <Step n={4} title="Daily limits" subtitle="Optional — a fixed amount per day">
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <p className="text-sm text-muted">
          Each day closes as <strong>saved</strong> or <strong>exceeded</strong>. Savings stay in the account; tomorrow's
          limit is always the same amount.
        </p>
        {eligible.length === 0 && <p className="text-sm">No spending or family accounts yet — you can add limits later.</p>}
        {eligible.map((a) => {
          const s = suggestion(a.balance);
          return (
            <div key={a.id}>
              <label htmlFor={`limit-${a.id}`} className="field-label">
                {a.name}
              </label>
              <input
                id={`limit-${a.id}`}
                inputMode="decimal"
                value={values[a.id] ?? ''}
                onChange={(e) => setValues((v) => ({ ...v, [a.id]: e.target.value }))}
                aria-invalid={touched && parsed[a.id] === null}
                className="field-input tabular-nums"
                placeholder={s || '1500.00'}
              />
              {s && !values[a.id] && (
                <button type="button" className="mt-1 text-sm font-medium text-brand" onClick={() => setValues((v) => ({ ...v, [a.id]: s }))}>
                  Use <Money amount={s} /> a day (balance ÷ days left)
                </button>
              )}
            </div>
          );
        })}
        {touched && invalid && <p className="field-error">Limits look like 1500 or 1500.50.</p>}
        <ErrorText error={save.error} />
        <button type="submit" className="btn-primary" disabled={save.isPending}>
          {save.isPending ? 'Saving…' : 'Finish'}
        </button>
        <SkipButton onClick={next} label="Skip and finish" />
      </form>
    </Step>
  );
}
