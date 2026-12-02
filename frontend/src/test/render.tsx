import type { ReactNode } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { queryKeys } from '../api/endpoints';
import type { Account, Category, Goal, ProfileResponse } from '../api/types';

export const PROFILE: ProfileResponse = {
  onboarded: true,
  displayName: 'Navod',
  currency: 'LKR',
  timeZone: 'Asia/Colombo',
  weekStart: 'MONDAY',
  locale: 'en-LK',
};

export function account(overrides: Partial<Account> = {}): Account {
  return {
    id: 'acc-1',
    name: 'Personal',
    type: 'SPENDING',
    color: '#0f766e',
    icon: 'wallet',
    sortOrder: 0,
    leftoverPolicy: 'CARRY_FORWARD',
    leftoverTargetId: null,
    archived: false,
    balance: '50000.00',
    dailyLimit: '1500.00',
    fd: null,
    ...overrides,
  };
}

export function category(id: string, name: string, recentUses = 0, sortOrder = 0): Category {
  return { id, name, icon: 'utensils', sortOrder, archived: false, recentUses, lastUsed: null };
}

/** Renders with a QueryClient pre-seeded with a profile, no goals, and optional extra cache entries. */
export function renderWithData(
  ui: ReactNode,
  seed: { accounts?: Account[]; categories?: Category[]; goals?: Goal[] } = {},
) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(queryKeys.profile, PROFILE);
  if (seed.accounts) client.setQueryData(queryKeys.accounts, seed.accounts);
  if (seed.categories) client.setQueryData(queryKeys.categories, seed.categories);
  client.setQueryData(queryKeys.goals, seed.goals ?? []);
  client.setQueryData(queryKeys.templates, []);
  const result = render(
    <QueryClientProvider client={client}>
      <MemoryRouter future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>{ui}</MemoryRouter>
    </QueryClientProvider>,
  );
  return { ...result, client };
}
