import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  accountsApi,
  categoriesApi,
  goalsApi,
  moneyApi,
  notificationsApi,
  queryKeys,
  recurringApi,
  streaksApi,
  sweepsApi,
  templatesApi,
} from '../api/endpoints';

export function useAccounts() {
  return useQuery({ queryKey: queryKeys.accounts, queryFn: () => accountsApi.list() });
}

export function useCategories() {
  return useQuery({ queryKey: queryKeys.categories, queryFn: () => categoriesApi.list() });
}

export function usePool() {
  return useQuery({ queryKey: queryKeys.pool, queryFn: moneyApi.pool });
}

export function useOverview(accountId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.overview(accountId ?? ''),
    queryFn: () => accountsApi.overview(accountId ?? ''),
    enabled: !!accountId,
  });
}

export function useGoals() {
  return useQuery({ queryKey: queryKeys.goals, queryFn: () => goalsApi.list() });
}

export function useSweepSuggestions() {
  return useQuery({ queryKey: queryKeys.sweeps, queryFn: sweepsApi.list });
}

/** First page plus the unread count; refreshed every minute while the app is open. */
export function useNotifications() {
  return useQuery({
    queryKey: queryKeys.notifications,
    queryFn: () => notificationsApi.list(),
    refetchInterval: 60_000,
  });
}

export function usePendingBills() {
  return useQuery({ queryKey: queryKeys.dues, queryFn: () => recurringApi.dues() });
}

export function useBills() {
  return useQuery({ queryKey: queryKeys.bills, queryFn: recurringApi.list });
}

export function useTemplates() {
  return useQuery({ queryKey: queryKeys.templates, queryFn: templatesApi.list });
}

export function useStreaks() {
  return useQuery({ queryKey: queryKeys.streaks, queryFn: streaksApi.list });
}

/**
 * After any money movement: balances, pool, overviews, day results, goals, summaries and notifications
 * may all change.
 */
export function useRefreshMoney() {
  const qc = useQueryClient();
  return () =>
    Promise.all([
      qc.invalidateQueries({ queryKey: queryKeys.accounts }),
      qc.invalidateQueries({ queryKey: queryKeys.pool }),
      qc.invalidateQueries({ queryKey: queryKeys.categories }),
      qc.invalidateQueries({ queryKey: ['breakdown'] }),
      qc.invalidateQueries({ queryKey: ['expenses'] }),
      qc.invalidateQueries({ queryKey: queryKeys.goals }),
      qc.invalidateQueries({ queryKey: queryKeys.sweeps }),
      qc.invalidateQueries({ queryKey: ['insights'] }),
      qc.invalidateQueries({ queryKey: queryKeys.notifications }),
      qc.invalidateQueries({ queryKey: queryKeys.bills }),
    ]);
}
