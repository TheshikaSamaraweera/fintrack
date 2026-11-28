import { request } from './client';
import type {
  Account,
  AccountOverview,
  AccountRequest,
  AuthResponse,
  Amount,
  Category,
  CategoryBreakdown,
  DailyLimit,
  DayResult,
  Expense,
  ExpensePage,
  ExpenseRequest,
  IncomeSource,
  IncomeSourceRequest,
  Movement,
  Period,
  Pool,
  ProfileRequest,
  ProfileResponse,
} from './types';

export interface Credentials {
  email: string;
  password: string;
}

/** A fresh key per user action; reuse it when retrying the same action so the server records it once. */
export function newIdempotencyKey(): string {
  return crypto.randomUUID();
}

const idem = (key?: string) => (key ? { 'Idempotency-Key': key } : undefined);

function query(params: Record<string, string | number | boolean | null | undefined>): string {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== null && v !== '') q.set(k, String(v));
  const s = q.toString();
  return s ? `?${s}` : '';
}

export const authApi = {
  register: (body: Credentials) => request<AuthResponse>('/auth/register', { method: 'POST', body, auth: false }),
  login: (body: Credentials) => request<AuthResponse>('/auth/login', { method: 'POST', body, auth: false }),
  refresh: () => request<AuthResponse>('/auth/refresh', { method: 'POST', auth: false }),
  logout: () => request<undefined>('/auth/logout', { method: 'POST', auth: false }),
};

export const profileApi = {
  get: () => request<ProfileResponse>('/profile'),
  onboard: (body: ProfileRequest) => request<ProfileResponse>('/profile/onboarding', { method: 'POST', body }),
  update: (body: ProfileRequest) => request<ProfileResponse>('/profile', { method: 'PUT', body }),
};

export const accountsApi = {
  list: (includeArchived = false) => request<Account[]>(`/accounts${query({ includeArchived })}`),
  get: (id: string) => request<Account>(`/accounts/${id}`),
  create: (body: AccountRequest) => request<Account>('/accounts', { method: 'POST', body }),
  update: (id: string, body: AccountRequest) => request<Account>(`/accounts/${id}`, { method: 'PUT', body }),
  remove: (id: string) => request<undefined>(`/accounts/${id}`, { method: 'DELETE' }),
  overview: (id: string) => request<AccountOverview>(`/accounts/${id}/overview`),
  dailyLimit: (id: string) => request<DailyLimit>(`/accounts/${id}/daily-limit`),
  setDailyLimit: (id: string, amount: Amount | null) =>
    request<DailyLimit>(`/accounts/${id}/daily-limit`, { method: 'PUT', body: { amount } }),
  dayResults: (id: string, from?: string, to?: string) =>
    request<DayResult[]>(`/accounts/${id}/day-results${query({ from, to })}`),
  expenses: (id: string, params: { from?: string; to?: string; limit?: number; cursor?: string | null } = {}) =>
    request<ExpensePage>(`/accounts/${id}/expenses${query(params)}`),
};

export const expensesApi = {
  get: (id: string) => request<Expense>(`/expenses/${id}`),
  create: (body: ExpenseRequest, key?: string) =>
    request<Expense>('/expenses', { method: 'POST', body, headers: idem(key) }),
  update: (id: string, body: ExpenseRequest, key?: string) =>
    request<Expense>(`/expenses/${id}`, { method: 'PUT', body, headers: idem(key) }),
  remove: (id: string) => request<undefined>(`/expenses/${id}`, { method: 'DELETE' }),
};

export const categoriesApi = {
  list: (includeArchived = false) => request<Category[]>(`/categories${query({ includeArchived })}`),
  create: (body: { name: string; icon: string }) => request<Category>('/categories', { method: 'POST', body }),
  update: (id: string, body: { name: string; icon: string; sortOrder?: number }) =>
    request<Category>(`/categories/${id}`, { method: 'PUT', body }),
  remove: (id: string) => request<undefined>(`/categories/${id}`, { method: 'DELETE' }),
};

export const moneyApi = {
  pool: () => request<Pool>('/pool'),
  incomeSources: () => request<IncomeSource[]>('/income-sources'),
  createIncomeSource: (body: IncomeSourceRequest) =>
    request<IncomeSource>('/income-sources', { method: 'POST', body }),
  recordIncome: (body: { incomeSourceId: string; amount: Amount; date?: string }, key?: string) =>
    request<Movement>('/incomes', { method: 'POST', body, headers: idem(key) }),
  allocate: (body: { toType: 'ACCOUNT'; toId: string; amount: Amount }, key?: string) =>
    request<Movement>('/allocations', { method: 'POST', body, headers: idem(key) }),
  transfer: (body: { from: string; to: string; amount: Amount; note?: string }, key?: string) =>
    request<Movement>('/transfers', { method: 'POST', body, headers: idem(key) }),
  currentPeriod: () => request<Period>('/periods/current'),
  categoryBreakdown: (month?: string, accountId?: string) =>
    request<CategoryBreakdown>(`/insights/category-breakdown${query({ month, accountId })}`),
};

export const queryKeys = {
  profile: ['profile'] as const,
  accounts: ['accounts'] as const,
  account: (id: string) => ['accounts', id] as const,
  overview: (id: string) => ['accounts', id, 'overview'] as const,
  dailyLimit: (id: string) => ['accounts', id, 'daily-limit'] as const,
  dayResults: (id: string, from?: string, to?: string) => ['accounts', id, 'day-results', from, to] as const,
  expenses: (id: string) => ['accounts', id, 'expenses'] as const,
  expense: (id: string) => ['expenses', id] as const,
  categories: ['categories'] as const,
  pool: ['pool'] as const,
  incomeSources: ['income-sources'] as const,
  period: ['period'] as const,
  breakdown: (month?: string, accountId?: string) => ['breakdown', month, accountId] as const,
};
