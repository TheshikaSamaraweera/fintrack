import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { accountsApi } from '../api/endpoints';
import { AccountCard } from '../components/AccountCard';
import { Icon } from '../components/Icon';
import { Money } from '../components/Money';
import { MoveMoneySheet } from '../components/MoveMoneySheet';
import { useAccounts, usePool } from '../hooks/useMoneyData';
import { sum } from '../lib/money';

export function AccountsPage() {
  const accounts = useAccounts();
  const pool = usePool();
  const [moving, setMoving] = useState(false);
  const [showArchived, setShowArchived] = useState(false);
  const archived = useQuery({
    queryKey: ['accounts', 'archived'],
    queryFn: async () => (await accountsApi.list(true)).filter((a) => a.archived),
    enabled: showArchived,
  });
  const total = sum(accounts.data?.map((a) => a.balance) ?? []);

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center justify-between">
        <h1 className="text-2xl font-bold">Accounts</h1>
        <Link to="/accounts/new" className="btn-icon border border-line bg-surface" aria-label="New account">
          <Icon name="plus" className="size-5" />
        </Link>
      </header>

      <section className="card grid grid-cols-2 gap-2 text-sm" aria-label="Totals">
        <div>
          <p className="text-muted">In accounts</p>
          <p className="text-lg font-bold">
            <Money amount={total} />
          </p>
        </div>
        <div>
          <p className="text-muted">Unallocated pool</p>
          <p className="text-lg font-bold">
            <Money amount={pool.data?.balance} />
          </p>
        </div>
        <button type="button" onClick={() => setMoving(true)} className="btn-secondary col-span-2 mt-1">
          <Icon name="swap" className="mr-1.5 size-5" /> Allocate or transfer
        </button>
      </section>

      {accounts.data?.length === 0 && (
        <Link to="/accounts/new" className="btn-primary">
          Create your first account
        </Link>
      )}
      {accounts.data?.map((a) => <AccountCard key={a.id} account={a} />)}

      <button type="button" onClick={() => setShowArchived((s) => !s)} className="self-start text-sm font-medium text-muted">
        {showArchived ? 'Hide archived' : 'Show archived'}
      </button>
      {showArchived &&
        (archived.data?.length ? (
          archived.data.map((a) => <AccountCard key={a.id} account={a} />)
        ) : (
          <p className="text-sm text-muted">No archived accounts.</p>
        ))}

      <MoveMoneySheet open={moving} onClose={() => setMoving(false)} />
    </div>
  );
}
