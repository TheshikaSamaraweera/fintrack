import { useEffect, useState } from 'react';
import { newIdempotencyKey } from '../api/endpoints';
import { useAccounts, useRefreshMoney } from '../hooks/useMoneyData';
import { useOfflineQueue } from '../hooks/useOfflineQueue';
import { useProfile } from '../hooks/useProfile';
import { formatDay, todayIn } from '../lib/dates';
import { errorMessage } from '../lib/errors';
import { redateToNow, remove } from '../lib/offlineQueue';
import { ApiError } from '../api/client';
import { Icon } from './Icon';
import { Money } from './Money';

const RETRY_MS = 30_000;

function useOnline(): boolean {
  const [online, setOnline] = useState(() => (typeof navigator === 'undefined' ? true : navigator.onLine));
  useEffect(() => {
    const on = () => setOnline(true);
    const off = () => setOnline(false);
    window.addEventListener('online', on);
    window.addEventListener('offline', off);
    return () => {
      window.removeEventListener('online', on);
      window.removeEventListener('offline', off);
    };
  }, []);
  return online;
}

/**
 * Sends queued offline expenses when the app starts, when the connection returns, when the app comes back to the
 * foreground, and every 30 s while some are waiting. Shows what's waiting and what needs attention.
 */
export function OfflineSync() {
  const online = useOnline();
  const { pending, failed, sync } = useOfflineQueue();
  const refresh = useRefreshMoney();
  const waiting = pending.length;

  useEffect(() => {
    if (!online || waiting === 0) return;
    const run = () =>
      sync().then((r) => {
        if (r.synced > 0 || r.failed > 0) void refresh();
      });
    void run();
    const timer = window.setInterval(run, RETRY_MS);
    const onVisible = () => document.visibilityState === 'visible' && void run();
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', onVisible);
    };
    // refresh is a new function each render; syncing is keyed on connectivity and the queue size
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [online, waiting, sync]);

  if (online && waiting === 0 && failed.length === 0) return null;
  return (
    <div className="flex flex-col gap-2 px-4 pt-2">
      {(!online || waiting > 0) && (
        <p role="status" className="flex items-center gap-2 rounded-xl bg-line/70 px-3 py-2 text-sm">
          <Icon name="cloud" className="size-4 shrink-0" />
          {!online ? "You're offline. " : ''}
          {waiting > 0
            ? `${waiting} ${waiting === 1 ? 'expense' : 'expenses'} saved on this device — will sync when you're back online.`
            : 'New expenses are saved on this device and sync later.'}
        </p>
      )}
      {failed.map((f) => (
        <FailedItem key={f.key} itemKey={f.key} amount={f.body.amount} occurredAt={f.body.occurredAt ?? null}
          accountId={f.body.accountId} code={f.error?.code ?? ''} message={f.error?.message ?? ''} />
      ))}
    </div>
  );
}

function FailedItem({ itemKey, amount, occurredAt, accountId, code, message }: {
  itemKey: string;
  amount: string;
  occurredAt: string | null;
  accountId: string;
  code: string;
  message: string;
}) {
  const { data: profile } = useProfile();
  const { data: accounts = [] } = useAccounts();
  const account = accounts.find((a) => a.id === accountId)?.name ?? 'an account';
  const day = occurredAt ? formatDay(todayIn(profile?.timeZone, new Date(occurredAt)), profile?.locale) : '';
  return (
    <article role="alert" className="rounded-xl border border-exceeded/40 bg-exceeded/10 p-3 text-sm">
      <p>
        An offline expense of <strong><Money amount={amount} /></strong> in {account}
        {day ? ` (${day})` : ''} couldn't be saved: {errorMessage(new ApiError({ status: 400, code, detail: message }))}
      </p>
      <div className="mt-2 grid grid-cols-2 gap-2">
        <button type="button" className="btn-secondary" onClick={() => void redateToNow(itemKey, newIdempotencyKey())}>
          Record it today
        </button>
        <button type="button" className="btn-secondary" onClick={() => void remove(itemKey)}>
          Discard
        </button>
      </div>
    </article>
  );
}
