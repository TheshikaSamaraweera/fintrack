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

export type Account = WithNull<Present<Schemas['AccountResponse']>, 'dailyLimit' | 'leftoverTargetId'>;
export type AccountRequest = {
  name: string;
  type: AccountType;
  color: string;
  icon: string;
  sortOrder?: number;
  leftoverPolicy?: LeftoverPolicy;
  leftoverTargetId?: string | null;
};
export type LimitRule = WithNull<Present<Schemas['LimitRule']>, 'amount'>;
export type DailyLimit = Omit<WithNull<Present<Schemas['DailyLimitResponse']>, 'amount' | 'effectiveFrom'>, 'history'> & {
  history: LimitRule[];
};
export type TodayValues = WithNull<Present<Schemas['Today']>, 'limit' | 'remaining' | 'status'>;
export type RunwayWarning = Present<Schemas['RunwayWarning']>;
export type AccountOverview = Omit<Present<Schemas['AccountOverview']>, 'today' | 'runway'> & {
  today: TodayValues;
  runway: RunwayWarning | null;
};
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
