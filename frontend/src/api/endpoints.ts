import { request } from './client';
import type {
  CategorySuggestion,
  AccountStreak,
  AllocationTemplate,
  BillDue,
  DueStatus,
  NotificationSettings,
  PushConfig,
  RecurringBill,
  RecurringBillRequest,
  TemplateApplyResult,
  TemplateLine,
  Account,
  AccountOverview,
  AnomalyAlert,
  AnomalyLabel,
  Goal,
  GoalDetail,
  GoalRequest,
  Heatmap,
  MonthlyResponse,
  NotificationPage,
  SweepSuggestion,
  WeeklyResponse,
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
  suggest: (note: string, signal?: AbortSignal) =>
    request<CategorySuggestion>(`/categories/suggest${query({ note })}`, { signal }),
};

export const moneyApi = {
  pool: () => request<Pool>('/pool'),
  incomeSources: () => request<IncomeSource[]>('/income-sources'),
  createIncomeSource: (body: IncomeSourceRequest) =>
    request<IncomeSource>('/income-sources', { method: 'POST', body }),
  recordIncome: (body: { incomeSourceId: string; amount: Amount; date?: string }, key?: string) =>
    request<Movement>('/incomes', { method: 'POST', body, headers: idem(key) }),
  allocate: (body: { toType: 'ACCOUNT' | 'GOAL'; toId: string; amount: Amount }, key?: string) =>
    request<Movement>('/allocations', { method: 'POST', body, headers: idem(key) }),
  transfer: (body: { from: string; to: string; amount: Amount; note?: string }, key?: string) =>
    request<Movement>('/transfers', { method: 'POST', body, headers: idem(key) }),
  currentPeriod: () => request<Period>('/periods/current'),
  categoryBreakdown: (month?: string, accountId?: string) =>
    request<CategoryBreakdown>(`/insights/category-breakdown${query({ month, accountId })}`),
};

export const goalsApi = {
  list: (includeArchived = false) => request<Goal[]>(`/goals${query({ includeArchived })}`),
  get: (id: string) => request<GoalDetail>(`/goals/${id}`),
  create: (body: GoalRequest) => request<Goal>('/goals', { method: 'POST', body }),
  update: (id: string, body: GoalRequest) => request<Goal>(`/goals/${id}`, { method: 'PUT', body }),
  remove: (id: string) => request<undefined>(`/goals/${id}`, { method: 'DELETE' }),
  reorder: (goalIds: string[]) => request<Goal[]>('/goals/priorities', { method: 'PUT', body: { goalIds } }),
  /** from: "pool" or an account id */
  contribute: (id: string, body: { from: string; amount: Amount }, key?: string) =>
    request<Movement>(`/goals/${id}/contributions`, { method: 'POST', body, headers: idem(key) }),
  /** to: "pool" or an account id */
  withdraw: (id: string, body: { to: string; amount: Amount }, key?: string) =>
    request<Movement>(`/goals/${id}/withdrawals`, { method: 'POST', body, headers: idem(key) }),
};

export const sweepsApi = {
  list: () => request<SweepSuggestion[]>('/sweep-suggestions'),
  accept: (id: string, goalId?: string) =>
    request<SweepSuggestion>(`/sweep-suggestions/${id}/accept`, { method: 'POST', body: { goalId: goalId ?? null } }),
  dismiss: (id: string) => request<SweepSuggestion>(`/sweep-suggestions/${id}/dismiss`, { method: 'POST' }),
};

export const insightsApi = {
  weekly: (weekStart?: string, accountId?: string) =>
    request<WeeklyResponse>(`/insights/weekly${query({ weekStart, accountId })}`),
  monthly: (month?: string) => request<MonthlyResponse>(`/insights/monthly${query({ month })}`),
  heatmap: (accountId: string, month?: string) => request<Heatmap>(`/insights/heatmap${query({ month, accountId })}`),
  anomalies: (params: { from?: string; to?: string; accountId?: string } = {}) =>
    request<AnomalyAlert[]>(`/insights/anomalies${query(params)}`),
  label: (id: string, label: AnomalyLabel | null) =>
    request<AnomalyAlert>(`/insights/anomalies/${id}/label`, { method: 'POST', body: { label } }),
};

export const notificationsApi = {
  list: (cursor?: string | null, limit = 30) => request<NotificationPage>(`/notifications${query({ cursor, limit })}`),
  read: (id: string) => request<undefined>(`/notifications/${id}/read`, { method: 'POST' }),
  readAll: () => request<undefined>('/notifications/read-all', { method: 'POST' }),
};

export const recurringApi = {
  list: () => request<RecurringBill[]>('/recurring-expenses'),
  create: (body: RecurringBillRequest) => request<RecurringBill>('/recurring-expenses', { method: 'POST', body }),
  update: (id: string, body: RecurringBillRequest) =>
    request<RecurringBill>(`/recurring-expenses/${id}`, { method: 'PUT', body }),
  remove: (id: string) => request<undefined>(`/recurring-expenses/${id}`, { method: 'DELETE' }),
  dues: (status: DueStatus | 'ALL' = 'PENDING') => request<BillDue[]>(`/recurring-dues${query({ status })}`),
  confirm: (id: string, amount: Amount | null, key?: string) =>
    request<Expense>(`/recurring-dues/${id}/confirm`, { method: 'POST', body: { amount }, headers: idem(key) }),
  skip: (id: string) => request<BillDue>(`/recurring-dues/${id}/skip`, { method: 'POST' }),
};

export const templatesApi = {
  list: () => request<AllocationTemplate[]>('/allocation-templates'),
  create: (body: { name: string; lines: TemplateLine[] }) =>
    request<AllocationTemplate>('/allocation-templates', { method: 'POST', body }),
  update: (id: string, body: { name: string; lines: TemplateLine[] }) =>
    request<AllocationTemplate>(`/allocation-templates/${id}`, { method: 'PUT', body }),
  remove: (id: string) => request<undefined>(`/allocation-templates/${id}`, { method: 'DELETE' }),
  /** amounts: one per line ("0" skips a line); omitted = the saved amounts */
  apply: (id: string, amounts: (Amount | null)[] | null, key?: string) =>
    request<TemplateApplyResult>(`/allocation-templates/${id}/apply`, {
      method: 'POST',
      body: { amounts },
      headers: idem(key),
    }),
};

export const pushApi = {
  config: () => request<PushConfig>('/push/config'),
  subscribe: (subscription: PushSubscriptionJSON) =>
    request<undefined>('/push-subscriptions', { method: 'POST', body: subscription }),
  unsubscribe: (endpoint: string) => request<undefined>('/push-subscriptions', { method: 'DELETE', body: { endpoint } }),
  test: () => request<{ sent: number }>('/push/test', { method: 'POST' }),
  settings: () => request<NotificationSettings>('/notification-settings'),
  saveSettings: (body: { eveningHour: number | null; pushTypes: string[] }) =>
    request<NotificationSettings>('/notification-settings', { method: 'PUT', body }),
};

export const streaksApi = {
  list: () => request<AccountStreak[]>('/streaks'),
};

/** The CSV comes back as a file (Content-Disposition), so it goes through fetch with the bearer token. */
export const exportApi = {
  transactionsCsvPath: (from: string, to: string) => `/export/transactions.csv${query({ from, to })}`,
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
  categorySuggestion: (note: string) => ['categories', 'suggest', note] as const,
  pool: ['pool'] as const,
  incomeSources: ['income-sources'] as const,
  period: ['period'] as const,
  breakdown: (month?: string, accountId?: string) => ['breakdown', month, accountId] as const,
  goals: ['goals'] as const,
  goal: (id: string) => ['goals', id] as const,
  sweeps: ['sweeps'] as const,
  anomalies: (params: object = {}) => ['insights', 'anomalies', params] as const,
  weekly: (weekStart?: string, accountId?: string) => ['insights', 'weekly', weekStart, accountId] as const,
  monthly: (month?: string) => ['insights', 'monthly', month] as const,
  heatmap: (accountId: string, month?: string) => ['insights', 'heatmap', accountId, month] as const,
  notifications: ['notifications'] as const,
  bills: ['bills'] as const,
  dues: ['bills', 'dues'] as const,
  templates: ['templates'] as const,
  streaks: ['accounts', 'streaks'] as const,
  pushConfig: ['push', 'config'] as const,
  notificationSettings: ['push', 'settings'] as const,
};
