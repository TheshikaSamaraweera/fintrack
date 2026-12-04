/**
 * API types. `npm run gen:api` regenerates `schema.d.ts` from the running API's OpenAPI document.
 * springdoc marks every record component optional, but the API always sends every key (null when
 * empty), so responses are mapped to required fields here and the nullable ones are listed explicitly.
 */
import type { components } from './schema';

type Schemas = components['schemas'];

/** All keys present; nested objects/arrays too. */
type Present<T> = {
  [K in keyof T]-?: NonNullable<T[K]> extends (infer U)[]
    ? U extends object
      ? Present<U>[]
      : U[]
    : NonNullable<T[K]> extends object
      ? Present<NonNullable<T[K]>>
      : NonNullable<T[K]>;
};

/** Marks keys that the API sends as null when there is no value. */
type WithNull<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null };

export type AuthResponse = Schemas['AuthResponse'];
export type UserView = Schemas['UserView'];
export type ProfileResponse = Schemas['ProfileResponse'];
export type ProfileRequest = Schemas['ProfileRequest'];
export type WeekStart = NonNullable<ProfileRequest['weekStart']>;

/** Decimal amount as a string, e.g. "1500.00". Never parse into a JS number for arithmetic. */
export type Amount = string;

export type AccountType = NonNullable<Schemas['AccountResponse']['type']>;
export type LeftoverPolicy = NonNullable<Schemas['AccountResponse']['leftoverPolicy']>;
export type DayStatus = NonNullable<Schemas['DayResult']['status']>;

export type Account = Omit<WithNull<Present<Schemas['AccountResponse']>, 'dailyLimit' | 'leftoverTargetId'>, 'fd'> & {
  /** Only on FIXED_DEPOSIT accounts. */
  fd: FixedDeposit | null;
};
export type AccountRequest = {
  name: string;
  type: AccountType;
  color: string;
  icon: string;
  sortOrder?: number;
  leftoverPolicy?: LeftoverPolicy;
  leftoverTargetId?: string | null;
  fd?: FixedDepositRequest | null;
};

/** Fixed deposit terms with display-only figures (simple interest, actual/365). */
export interface FixedDeposit {
  principal: Amount;
  /** percent per year, e.g. 10.5 */
  ratePct: number;
  startDate: string;
  maturityDate: string;
  autoRenew: boolean;
  termDays: number;
  expectedInterest: Amount;
  maturityValue: Amount;
  daysToMaturity: number;
}
export interface FixedDepositRequest {
  principal: Amount;
  ratePct: string;
  startDate: string;
  maturityDate: string;
  autoRenew: boolean;
}
export type LimitRule = WithNull<Present<Schemas['LimitRule']>, 'amount'>;
export type DailyLimit = Omit<WithNull<Present<Schemas['DailyLimitResponse']>, 'amount' | 'effectiveFrom'>, 'history'> & {
  history: LimitRule[];
};
export type TodayValues = WithNull<Present<Schemas['Today']>, 'limit' | 'remaining' | 'status'>;
export type RunwayWarning = Present<Schemas['RunwayWarning']>;
export type AccountOverview = Omit<
  Present<Schemas['AccountOverview']>,
  'today' | 'runway' | 'learning' | 'streak' | 'reservedForBills' | 'forecast'
> & {
  today: TodayValues;
  runway: RunwayWarning | null;
  /** null for accounts without daily limits */
  learning: Learning | null;
  /** null for accounts without daily limits */
  streak: Streak | null;
  /** this month's recurring bills not yet confirmed or skipped */
  reservedForBills: Amount;
  /** month-end projection from the nightly model; null when there is no recent one */
  forecast: Forecast | null;
};

/** Month-end projection (SPEC §11 Phase 4): spent so far + the model's expected spend for the days left. */
export interface Forecast {
  projectedSpend: Amount;
  projectedBalance: Amount;
  /** how far the balance is projected to go below zero; null when it isn't */
  overspendBy: Amount | null;
  computedAt: string;
}

export type SuggestionSource = 'MODEL' | 'KEYWORD' | 'MOST_USED' | 'NONE';

export interface CategorySuggestion {
  categoryId: string | null;
  source: SuggestionSource;
  /** the model's probability (0–1); null for other sources */
  confidence: number | null;
}

/** Consecutive closed days at or under the limit (SPEC §4.13). */
export interface Streak {
  current: number;
  best: number;
  currentSince: string | null;
  /** the latest day over the limit, if any */
  brokenOn: string | null;
}
export interface AccountStreak extends Streak {
  accountId: string;
}
export type DayResult = Present<Schemas['DayResult']>;
export type Expense = WithNull<Present<Schemas['ExpenseResponse']>, 'note' | 'replaces'>;
export type ExpensePage = { items: Expense[]; nextCursor: string | null };
export type ExpenseRequest = {
  accountId: string;
  amount: Amount;
  categoryId: string;
  note?: string | null;
  occurredAt?: string | null;
  excludedFromLimit?: boolean;
};
export type Category = WithNull<Present<Schemas['CategoryResponse']>, 'lastUsed'>;
export type CategoryTotal = Present<Schemas['CategoryTotal']>;
export type CategoryBreakdown = WithNull<Present<Schemas['CategoryBreakdown']>, 'accountId'>;
export type IncomeSource = WithNull<Present<Schemas['IncomeSourceResponse']>, 'expectedAmount' | 'dayOfMonth'>;
export type IncomeType = IncomeSource['type'];
export type IncomeSourceRequest = {
  name: string;
  type: IncomeType;
  expectedAmount?: Amount | null;
  recurrence: IncomeSource['recurrence'];
  dayOfMonth?: number | null;
};
export type Movement = Present<Schemas['MovementResponse']>;
export type Pool = Present<Schemas['PoolResponse']>;
export type Period = Present<Schemas['PeriodResponse']>;

// ---- Phase 2 -----------------------------------------------------------------------------------------
// Written out by hand (nullable fields stated exactly); `schema.d.ts` stays the reference for names.

export type GoalStatus = 'ACTIVE' | 'ACHIEVED' | 'ARCHIVED';
export type GoalPace = 'ACHIEVED' | 'ON_TRACK' | 'AHEAD' | 'BEHIND' | 'NO_TARGET_DATE' | 'NOT_ENOUGH_DATA';

export interface GoalProjection {
  saved: Amount;
  remaining: Amount;
  progressPercent: number;
  requiredPerMonth: Amount | null;
  requiredPerDay: Amount | null;
  pacePerDay: Amount;
  projectedDate: string | null;
  pace: GoalPace;
  days: number;
  statusLine: string;
}

export interface Goal {
  id: string;
  name: string;
  icon: string;
  targetAmount: Amount;
  targetDate: string | null;
  priority: number;
  status: GoalStatus;
  achievedAt: string | null;
  contributedLast30Days: Amount;
  projection: GoalProjection;
}

export interface GoalRequest {
  name: string;
  icon: string;
  targetAmount: Amount;
  targetDate?: string | null;
}

export interface GoalHistoryEntry {
  journalId: string;
  type: string;
  amount: Amount;
  businessDate: string;
  occurredAt: string;
  /** "pool", an account id, or "goal:{id}" */
  counterparty: string;
  description: string | null;
}

export interface GoalDetail {
  goal: Goal;
  milestones: { percent: number; reachedAt: string }[];
  history: GoalHistoryEntry[];
}

export type SuggestionStatus = 'PENDING' | 'ACCEPTED' | 'DISMISSED' | 'EXPIRED';

export interface SweepSuggestion {
  id: string;
  accountId: string;
  accountName: string;
  goalId: string;
  goalName: string;
  amount: Amount;
  businessDate: string;
  expiresOn: string;
  status: SuggestionStatus;
  journalId: string | null;
  message: string;
}

export type AnomalyLabel = 'EXPECTED' | 'ONE_TIME';

export interface AnomalyAlert {
  id: string;
  accountId: string;
  accountName: string;
  categoryId: string;
  categoryName: string | null;
  scope: 'DAY' | 'WEEK';
  businessDate: string;
  observed: Amount;
  baseline: Amount;
  ratio: string | null;
  message: string;
  label: AnomalyLabel | null;
  createdAt: string;
  /** a rule alert and a model alert for the same day are one alert */
  sources: ('RULE' | 'ML')[];
}

export interface SummaryDayBar {
  date: string;
  spent: Amount;
  limit: Amount | null;
  status: DayStatus | null;
  result: Amount | null;
}

export interface AccountWeek {
  accountId: string;
  name: string;
  color: string;
  spent: Amount;
  netResult: Amount;
  savedDays: number;
  exceededDays: number;
  days: SummaryDayBar[];
}

export interface CategoryTrend {
  categoryId: string;
  name: string;
  icon: string;
  amount: Amount;
  fourWeekAverage: Amount;
  changePercent: number | null;
}

export interface WeeklySummary {
  weekStart: string;
  weekEnd: string;
  accountId: string | null;
  totalSpent: Amount;
  netResult: Amount;
  savedDays: number;
  exceededDays: number;
  accounts: AccountWeek[];
  topCategories: CategoryTrend[];
}

export interface WeeklyResponse {
  summary: WeeklySummary;
  closed: boolean;
  anomalies: AnomalyAlert[];
}

export interface GoalProgress {
  goalId: string;
  name: string;
  icon: string;
  target: Amount;
  saved: Amount;
  contributed: Amount;
  progressPercent: number;
}

export interface DayHighlight {
  accountId: string;
  accountName: string;
  date: string;
  result: Amount;
}

export interface MonthlySummary {
  month: string;
  start: string;
  end: string;
  totals: {
    income: Amount;
    allocated: Amount;
    spent: Amount;
    saved: Amount;
    goalContributions: Amount;
    poolChange: Amount;
  };
  accounts: {
    accountId: string;
    name: string;
    color: string;
    allocated: Amount;
    spent: Amount;
    netResult: Amount;
    savedDays: number;
    exceededDays: number;
  }[];
  categories: CategoryTotal[];
  trend: { month: string; spent: Amount }[];
  bestDay: DayHighlight | null;
  worstDay: DayHighlight | null;
  goals: GoalProgress[];
}

export interface MonthlyResponse {
  summary: MonthlySummary;
  closed: boolean;
}

export type HeatKind = 'SAVED' | 'EXCEEDED' | 'ON_TARGET' | 'NO_LIMIT' | 'TODAY' | 'FUTURE';

export interface HeatDay {
  date: string;
  kind: HeatKind;
  spent: Amount | null;
  limit: Amount | null;
  result: Amount | null;
  intensity: number;
}

export interface Heatmap {
  month: string;
  accountId: string;
  days: HeatDay[];
}

export interface Learning {
  days: number;
  required: number;
  ready: boolean;
}

export type NotificationType =
  | 'LIMIT_NEAR'
  | 'LIMIT_EXCEEDED'
  | 'WEEKLY_SUMMARY'
  | 'MONTHLY_SUMMARY'
  | 'ANOMALY'
  | 'GOAL_MILESTONE'
  | 'SALARY_EXPECTED'
  | 'EVENING_REMINDER'
  | 'BILL_DUE'
  | 'FD_MATURITY';

export interface AppNotification {
  id: string;
  type: NotificationType;
  title: string;
  body: string;
  link: string | null;
  read: boolean;
  createdAt: string;
}

export interface NotificationPage {
  items: AppNotification[];
  unreadCount: number;
  nextCursor: string | null;
}

export type AnomalySensitivity = 'LOW' | 'NORMAL' | 'HIGH';

// ---- Phase 3 ------------------------------------------------------------------------------------------------

export interface RecurringBill {
  id: string;
  name: string;
  accountId: string;
  categoryId: string;
  amount: Amount;
  dayOfMonth: number;
  active: boolean;
  /** null when paused */
  nextDueDate: string | null;
}
export interface RecurringBillRequest {
  name: string;
  accountId: string;
  categoryId: string;
  amount: Amount;
  dayOfMonth: number;
  active?: boolean;
}
export type DueStatus = 'PENDING' | 'CONFIRMED' | 'SKIPPED' | 'MISSED';
export interface BillDue {
  id: string;
  recurringId: string;
  name: string;
  accountId: string;
  categoryId: string;
  amount: Amount;
  dueDate: string;
  status: DueStatus;
  expenseId: string | null;
}

export type TemplateTarget = 'ACCOUNT' | 'GOAL';
export interface TemplateLine {
  toType: TemplateTarget;
  toId: string;
  amount: Amount;
}
export interface AllocationTemplate {
  id: string;
  name: string;
  total: Amount;
  lines: TemplateLine[];
}
export interface TemplateApplyResult {
  templateId: string;
  total: Amount;
  movements: Movement[];
}

export interface PushConfig {
  enabled: boolean;
  publicKey: string | null;
}
export interface NotificationSettings {
  /** local hour 0–23 for the evening log reminder; null = off */
  eveningHour: number | null;
  pushTypes: NotificationType[];
  /** devices subscribed to push */
  devices: number;
}
