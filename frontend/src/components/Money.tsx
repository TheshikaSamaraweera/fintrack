import { useProfile } from '../hooks/useProfile';
import { formatMoney } from '../lib/money';

/** Renders a decimal-string amount in the user's currency. */
export function Money({ amount, signed, className }: { amount: string | null | undefined; signed?: boolean; className?: string }) {
  const { data: profile } = useProfile();
  return (
    <span className={`tabular-nums ${className ?? ''}`}>
      {formatMoney(amount, profile?.currency ?? 'LKR', { signed, locale: profile?.locale })}
    </span>
  );
}
