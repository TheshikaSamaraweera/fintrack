import { useProfile } from './useProfile';
import { formatMoney } from '../lib/money';

export function useMoneyFormat() {
  const { data: profile } = useProfile();
  return (amount: string | null | undefined, signed = false) =>
    formatMoney(amount, profile?.currency ?? 'LKR', { signed, locale: profile?.locale });
}
