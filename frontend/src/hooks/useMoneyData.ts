import { useQuery, useQueryClient } from '@tanstack/react-query';
import { accountsApi, categoriesApi, moneyApi, queryKeys } from '../api/endpoints';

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

/** After any money movement: balances, pool, overviews, day results and lists may all change. */
export function useRefreshMoney() {
  const qc = useQueryClient();
  return () =>
    Promise.all([
      qc.invalidateQueries({ queryKey: queryKeys.accounts }),
      qc.invalidateQueries({ queryKey: queryKeys.pool }),
      qc.invalidateQueries({ queryKey: queryKeys.categories }),
      qc.invalidateQueries({ queryKey: ['breakdown'] }),
      qc.invalidateQueries({ queryKey: ['expenses'] }),
    ]);
}
