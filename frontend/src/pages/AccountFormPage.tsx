import { useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { accountsApi, queryKeys } from '../api/endpoints';
import type { Account, AccountRequest, AccountType, LeftoverPolicy } from '../api/types';
import { ErrorText } from '../components/ErrorText';
import { Icon } from '../components/Icon';
import { PICKABLE_ICONS } from '../lib/icons';
import { useAccounts, useGoals, useRefreshMoney } from '../hooks/useMoneyData';
import { fieldErrors } from '../lib/errors';
import { ACCOUNT_COLORS, ACCOUNT_TYPES, LEFTOVER_POLICIES } from '../lib/labels';
import { big, parseAmountInput } from '../lib/money';

export function AccountFormPage() {
  const { id } = useParams();
  const existing = useQuery({ queryKey: queryKeys.account(id ?? ''), queryFn: () => accountsApi.get(id ?? ''), enabled: !!id });
  if (id && !existing.data) {
    return <p className="text-muted">{existing.isError ? 'Account not found.' : 'Loading…'}</p>;
  }
  return <AccountForm key={id ?? 'new'} account={existing.data} />;
}

function AccountForm({ account }: { account?: Account }) {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const refresh = useRefreshMoney();
  const { data: accounts = [] } = useAccounts();
  const { data: goals = [] } = useGoals();
  const [name, setName] = useState(account?.name ?? '');
  const [type, setType] = useState<AccountType>(account?.type ?? 'SPENDING');
  const [color, setColor] = useState(account?.color ?? ACCOUNT_COLORS[accounts.length % ACCOUNT_COLORS.length] ?? '#0f766e');
  const [icon, setIcon] = useState(account?.icon ?? 'wallet');
  const [policy, setPolicy] = useState<LeftoverPolicy>(account?.leftoverPolicy ?? 'CARRY_FORWARD');
  const [target, setTarget] = useState(account?.leftoverTargetId ?? '');
  const [limit, setLimit] = useState(account?.dailyLimit ?? '');
  const [fd, setFd] = useState({
    principal: account?.fd?.principal ?? '',
    ratePct: account?.fd ? String(account.fd.ratePct) : '',
    startDate: account?.fd?.startDate ?? '',
    maturityDate: account?.fd?.maturityDate ?? '',
    autoRenew: account?.fd?.autoRenew ?? false,
  });
  const [touched, setTouched] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const limitAllowed = type === 'SPENDING' || type === 'FAMILY';
  const parsedLimit = limit.trim() ? parseAmountInput(limit) : null;
  const limitInvalid = limit.trim() !== '' && parsedLimit === null;
  const needsTarget = policy === 'SWEEP_TO_ACCOUNT' || policy === 'SWEEP_TO_GOAL';
  const isFd = type === 'FIXED_DEPOSIT';
  const fdPrincipal = parseAmountInput(fd.principal);
  const fdRateValid = /^\d{1,3}(\.\d{1,2})?$/.test(fd.ratePct.trim()) && Number(fd.ratePct) <= 100;
  const fdDatesValid = !!fd.startDate && !!fd.maturityDate && fd.maturityDate > fd.startDate;
  const fdInvalid = isFd && (!fdPrincipal || !fdRateValid || !fdDatesValid);

  const save = useMutation({
    mutationFn: async () => {
      const body: AccountRequest = {
        name,
        type,
        color,
        icon,
        leftoverPolicy: policy,
        leftoverTargetId: policy === 'SWEEP_TO_ACCOUNT' || policy === 'SWEEP_TO_GOAL' ? target || null : null,
        fd: isFd
          ? {
              principal: fdPrincipal ?? '',
              ratePct: fd.ratePct.trim(),
              startDate: fd.startDate,
              maturityDate: fd.maturityDate,
              autoRenew: fd.autoRenew,
            }
          : null,
      };
      const saved = account ? await accountsApi.update(account.id, body) : await accountsApi.create(body);
      const wanted = limitAllowed ? parsedLimit : null;
      const current = account?.dailyLimit ?? null;
      const changed = wanted === null ? current !== null : current === null || !big(current).eq(big(wanted));
      if (changed && (limitAllowed || current !== null)) await accountsApi.setDailyLimit(saved.id, wanted);
      return saved;
    },
    onSuccess: async (saved) => {
      await refresh();
      await qc.invalidateQueries({ queryKey: ['accounts', saved.id] });
      navigate(`/accounts/${saved.id}`, { replace: true });
    },
  });

  const remove = useMutation({
    mutationFn: () => accountsApi.remove(account?.id ?? ''),
    onSuccess: async () => {
      await refresh();
      navigate('/accounts', { replace: true });
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (!name.trim() || limitInvalid || (needsTarget && !target) || fdInvalid) return;
    save.mutate();
  };
  const server = fieldErrors(save.error);

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to={account ? `/accounts/${account.id}` : '/accounts'} aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="text-2xl font-bold">{account ? 'Edit account' : 'New account'}</h1>
      </header>

      <form onSubmit={submit} noValidate className="flex flex-col gap-5">
        <div>
          <label htmlFor="acc-name" className="field-label">
            Name
          </label>
          <input
            id="acc-name"
            maxLength={40}
            value={name}
            onChange={(e) => setName(e.target.value)}
            aria-invalid={(touched && !name.trim()) || !!server.name}
            className="field-input"
            placeholder="Personal"
          />
          {((touched && !name.trim()) || server.name) && <p className="field-error">{server.name ?? 'Enter a name'}</p>}
        </div>

        <fieldset>
          <legend className="field-label">Type</legend>
          <div className="grid grid-cols-2 gap-2">
            {ACCOUNT_TYPES.map((t) => (
              <label
                key={t.value}
                className={`flex min-h-12 cursor-pointer flex-col justify-center rounded-xl border px-3 py-2 text-sm ${
                  type === t.value ? 'border-brand bg-brand/10' : 'border-line'
                }`}
              >
                <input type="radio" name="type" value={t.value} checked={type === t.value} onChange={() => setType(t.value)} className="sr-only" />
                <span className="font-semibold">{t.label}</span>
                <span className="text-xs text-muted">{t.hint}</span>
              </label>
            ))}
          </div>
          {server.type && <p className="field-error">{server.type}</p>}
        </fieldset>

        {isFd && (
          <fieldset className="flex flex-col gap-3">
            <legend className="field-label">Deposit terms</legend>
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label htmlFor="fd-principal" className="field-label">
                  Principal
                </label>
                <input
                  id="fd-principal"
                  inputMode="decimal"
                  value={fd.principal}
                  onChange={(e) => setFd({ ...fd, principal: e.target.value })}
                  aria-invalid={touched && !fdPrincipal}
                  className="field-input tabular-nums"
                  placeholder="250000.00"
                />
                {((touched && !fdPrincipal) || server['fd.principal']) && (
                  <p className="field-error">{server['fd.principal'] ?? 'Enter an amount'}</p>
                )}
              </div>
              <div>
                <label htmlFor="fd-rate" className="field-label">
                  Rate (% a year)
                </label>
                <input
                  id="fd-rate"
                  inputMode="decimal"
                  value={fd.ratePct}
                  onChange={(e) => setFd({ ...fd, ratePct: e.target.value })}
                  aria-invalid={touched && !fdRateValid}
                  className="field-input tabular-nums"
                  placeholder="9.25"
                />
                {((touched && !fdRateValid) || server['fd.ratePct']) && (
                  <p className="field-error">{server['fd.ratePct'] ?? 'Like 9.25'}</p>
                )}
              </div>
              <div>
                <label htmlFor="fd-start" className="field-label">
                  Start date
                </label>
                <input
                  id="fd-start"
                  type="date"
                  value={fd.startDate}
                  onChange={(e) => setFd({ ...fd, startDate: e.target.value })}
                  className="field-input"
                />
              </div>
              <div>
                <label htmlFor="fd-maturity" className="field-label">
                  Maturity date
                </label>
                <input
                  id="fd-maturity"
                  type="date"
                  value={fd.maturityDate}
                  onChange={(e) => setFd({ ...fd, maturityDate: e.target.value })}
                  aria-invalid={touched && !fdDatesValid}
                  className="field-input"
                />
              </div>
            </div>
            {((touched && !fdDatesValid) || server['fd.maturityDate']) && (
              <p className="field-error">{server['fd.maturityDate'] ?? 'Choose a maturity date after the start date'}</p>
            )}
            <label className="flex min-h-11 items-center gap-3 text-sm">
              <input
                type="checkbox"
                checked={fd.autoRenew}
                onChange={(e) => setFd({ ...fd, autoRenew: e.target.checked })}
                className="size-5 accent-[var(--color-brand)]"
              />
              Renews automatically at maturity
            </label>
            <p className="text-sm text-muted">We'll remind you 7 days before it matures. Interest is an estimate.</p>
          </fieldset>
        )}

        {limitAllowed && (
          <div>
            <label htmlFor="acc-limit" className="field-label">
              Daily limit <span className="font-normal text-muted">(optional)</span>
            </label>
            <input
              id="acc-limit"
              inputMode="decimal"
              value={limit}
              onChange={(e) => setLimit(e.target.value)}
              aria-invalid={touched && limitInvalid}
              className="field-input tabular-nums"
              placeholder="1500.00"
            />
            <p className="mt-1 text-sm text-muted">
              Changes apply from today. Saving under the limit stays in the balance; it never raises tomorrow's limit.
            </p>
            {touched && limitInvalid && <p className="field-error">Enter an amount like 1500</p>}
          </div>
        )}

        <fieldset>
          <legend className="field-label">Color</legend>
          <div className="flex flex-wrap gap-2">
            {ACCOUNT_COLORS.map((c) => (
              <button
                key={c}
                type="button"
                aria-label={`Color ${c}`}
                aria-pressed={color === c}
                onClick={() => setColor(c)}
                className={`size-11 rounded-full ${color === c ? 'ring-4 ring-brand/40' : ''}`}
                style={{ background: c }}
              />
            ))}
          </div>
        </fieldset>

        <fieldset>
          <legend className="field-label">Icon</legend>
          <div className="flex flex-wrap gap-2">
            {PICKABLE_ICONS.map((i) => (
              <button
                key={i}
                type="button"
                aria-label={`Icon ${i}`}
                aria-pressed={icon === i}
                onClick={() => setIcon(i)}
                className={`flex size-11 items-center justify-center rounded-xl border ${
                  icon === i ? 'border-brand bg-brand/10 text-brand' : 'border-line'
                }`}
              >
                <Icon name={i} className="size-5" />
              </button>
            ))}
          </div>
        </fieldset>

        <fieldset>
          <legend className="field-label">At the end of the month, leftover money…</legend>
          <div className="flex flex-col gap-2">
            {LEFTOVER_POLICIES.map((p) => (
              <label key={p.value} className="flex min-h-11 items-center gap-3">
                <input type="radio" name="policy" checked={policy === p.value} onChange={() => {
                    setPolicy(p.value);
                    setTarget('');
                  }} className="size-5 accent-[var(--color-brand)]" />
                {p.label}
              </label>
            ))}
          </div>
          {policy === 'SWEEP_TO_ACCOUNT' && (
            <>
              <label htmlFor="acc-target" className="sr-only">
                Account to move leftovers to
              </label>
              <select id="acc-target" value={target} onChange={(e) => setTarget(e.target.value)} className="field-input mt-2">
                <option value="">Choose an account…</option>
                {accounts
                  .filter((a) => a.id !== account?.id)
                  .map((a) => (
                    <option key={a.id} value={a.id}>
                      {a.name}
                    </option>
                  ))}
              </select>
              {((touched && !target) || server.leftoverTargetId) && (
                <p className="field-error">{server.leftoverTargetId ?? 'Choose an account'}</p>
              )}
            </>
          )}
          {policy === 'SWEEP_TO_GOAL' && (
            <>
              <label htmlFor="acc-goal" className="sr-only">
                Goal to move leftovers to
              </label>
              <select id="acc-goal" value={target} onChange={(e) => setTarget(e.target.value)} className="field-input mt-2">
                <option value="">{goals.length ? 'Choose a goal…' : 'Create a goal first'}</option>
                {goals.map((g) => (
                  <option key={g.id} value={g.id}>
                    {g.name}
                  </option>
                ))}
              </select>
              {((touched && !target) || server.leftoverTargetId) && (
                <p className="field-error">{server.leftoverTargetId ?? 'Choose a goal'}</p>
              )}
            </>
          )}
          <p className="mt-1 text-sm text-muted">Negative balances always stay in the account.</p>
        </fieldset>

        <ErrorText error={Object.keys(server).length ? null : save.error} />
        <button type="submit" disabled={save.isPending} className="btn-primary">
          {save.isPending ? 'Saving…' : account ? 'Save changes' : 'Create account'}
        </button>
      </form>

      {account && !account.archived && (
        <section className="card mt-4 border-exceeded/40" aria-labelledby="danger-title">
          <h2 id="danger-title" className="font-semibold">
            Delete account
          </h2>
          <p className="mt-1 text-sm text-muted">
            Accounts with history are archived instead of deleted, and need a zero balance first.
          </p>
          {confirmDelete ? (
            <div className="mt-3 grid grid-cols-2 gap-2">
              <button type="button" className="btn-secondary" onClick={() => setConfirmDelete(false)}>
                Cancel
              </button>
              <button type="button" className="btn-primary bg-exceeded" onClick={() => remove.mutate()} disabled={remove.isPending}>
                Yes, delete
              </button>
            </div>
          ) : (
            <button type="button" className="btn-secondary mt-3 w-full text-exceeded" onClick={() => setConfirmDelete(true)}>
              <Icon name="trash" className="mr-1.5 size-5" /> Delete or archive
            </button>
          )}
          <ErrorText error={remove.error} />
        </section>
      )}
    </div>
  );
}
