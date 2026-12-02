import { Link } from 'react-router-dom';
import type { Account, Streak } from '../api/types';
import { useOverview } from '../hooks/useMoneyData';
import { accountTypeLabel } from '../lib/labels';
import { Icon } from './Icon';
import { LimitRing } from './LimitRing';
import { Money } from './Money';
import { StreakChip } from './StreakChip';

/** Account summary: balance, streak, and today's limit ring for accounts with a daily limit. */
export function AccountCard({ account, streak }: { account: Account; streak?: Streak | null }) {
  const overview = useOverview(account.dailyLimit ? account.id : undefined);
  const negative = account.balance.startsWith('-');
  return (
    <Link to={`/accounts/${account.id}`} className="card flex flex-col gap-3 active:scale-[0.99]">
      <div className="flex items-center gap-3">
        <span
          className="flex size-10 shrink-0 items-center justify-center rounded-xl text-white"
          style={{ background: account.color }}
          aria-hidden
        >
          <Icon name={account.icon} className="size-5" />
        </span>
        <div className="min-w-0 flex-1">
          <p className="truncate font-semibold">{account.name}</p>
          <p className="text-xs text-muted">{accountTypeLabel(account.type)}</p>
          {streak && streak.current > 0 && (
            <div className="mt-1">
              <StreakChip streak={streak} />
            </div>
          )}
        </div>
        <div className="text-right">
          <p className={`font-bold ${negative ? 'text-exceeded' : ''}`}>
            <Money amount={account.balance} />
          </p>
          {negative && <p className="text-xs text-exceeded">Overdrawn</p>}
        </div>
        <Icon name="chevron" className="size-5 text-muted" />
      </div>
      {overview.data && <LimitRing today={overview.data.today} size="sm" />}
    </Link>
  );
}
