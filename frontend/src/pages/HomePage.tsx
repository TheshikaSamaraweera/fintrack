import { useState } from 'react';
import { Link } from 'react-router-dom';
import { AccountCard } from '../components/AccountCard';
import { Icon } from '../components/Icon';
import { IncomeSheet } from '../components/IncomeSheet';
import { Money } from '../components/Money';
import { MoveMoneySheet } from '../components/MoveMoneySheet';
import { useAccounts, usePool } from '../hooks/useMoneyData';
import { useProfile } from '../hooks/useProfile';
import { big } from '../lib/money';

function greeting(timeZone: string | undefined): string {
  let hour = 12;
  try {
    hour = Number(new Intl.DateTimeFormat('en-GB', { hour: 'numeric', hourCycle: 'h23', timeZone }).format(new Date()));
  } catch {
    /* unknown zone: fall back to a neutral greeting */
  }
  if (hour < 12) return 'Good morning';
  if (hour < 18) return 'Good afternoon';
  return 'Good evening';
}

export function HomePage() {
  const { data: profile } = useProfile();
  const pool = usePool();
  const accounts = useAccounts();
  const [sheet, setSheet] = useState<'income' | 'move' | null>(null);
  const hasPool = pool.data && big(pool.data.balance).gt(0);

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center justify-between">
        <div>
          <p className="text-sm text-muted">{greeting(profile?.timeZone)}</p>
          <h1 className="text-2xl font-bold">{profile?.displayName}</h1>
        </div>
        <Link to="/settings" aria-label="Settings" className="btn-icon border border-line bg-surface">
          <Icon name="user" className="size-5" />
        </Link>
      </header>

      <section className="card" aria-labelledby="pool-title">
        <h2 id="pool-title" className="text-sm font-medium text-muted">
          Main pool · unallocated
        </h2>
        {pool.data ? (
          <>
            <p className="mt-1 text-3xl font-bold">
              <Money amount={pool.data.balance} />
            </p>
            <dl className="mt-3 grid grid-cols-2 gap-2 text-sm">
              <div>
                <dt className="text-muted">Income this month</dt>
                <dd className="font-semibold">
                  <Money amount={pool.data.incomeThisPeriod} />
                </dd>
              </div>
              <div>
                <dt className="text-muted">Allocated this month</dt>
                <dd className="font-semibold">
                  <Money amount={pool.data.allocatedThisPeriod} />
                </dd>
              </div>
            </dl>
          </>
        ) : (
          <div className="mt-2 h-9 w-40 animate-pulse rounded-lg bg-line" aria-label="Loading" />
        )}
        <div className="mt-4 grid grid-cols-2 gap-2">
          <button type="button" className="btn-secondary" onClick={() => setSheet('income')}>
            <Icon name="cash" className="mr-1.5 size-5" /> Income
          </button>
          <button
            type="button"
            className={hasPool ? 'btn-primary' : 'btn-secondary'}
            onClick={() => setSheet('move')}
            disabled={(accounts.data?.length ?? 0) === 0}
          >
            <Icon name="swap" className="mr-1.5 size-5" /> Allocate
          </button>
        </div>
      </section>

      <section aria-labelledby="accounts-title" className="flex flex-col gap-3">
        <div className="flex items-center justify-between">
          <h2 id="accounts-title" className="font-semibold">
            Accounts
          </h2>
          <Link to="/accounts/new" className="text-sm font-medium text-brand">
            + New
          </Link>
        </div>
        {accounts.isPending && <div className="card h-24 animate-pulse" aria-label="Loading" />}
        {accounts.data?.length === 0 && (
          <div className="card text-sm">
            <p className="font-medium">No accounts yet</p>
            <p className="mt-1 text-muted">Create envelopes like Personal or Family, then allocate money to them.</p>
            <Link to="/accounts/new" className="btn-primary mt-3 w-full">
              Create an account
            </Link>
          </div>
        )}
        {accounts.data?.map((a) => <AccountCard key={a.id} account={a} />)}
      </section>

      <IncomeSheet open={sheet === 'income'} onClose={() => setSheet(null)} />
      <MoveMoneySheet open={sheet === 'move'} onClose={() => setSheet(null)} />
    </div>
  );
}
