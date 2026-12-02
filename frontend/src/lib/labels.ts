import type { NotificationType, AccountType, LeftoverPolicy } from '../api/types';

export const ACCOUNT_TYPES: { value: AccountType; label: string; hint: string }[] = [
  { value: 'SPENDING', label: 'Spending', hint: 'Day-to-day money with a daily limit' },
  { value: 'FAMILY', label: 'Family', hint: 'Household spending, can have a daily limit' },
  { value: 'SAVINGS', label: 'Savings', hint: 'Money you set aside' },
  { value: 'FIXED_DEPOSIT', label: 'Fixed deposit', hint: 'Locked deposit (details in a later version)' },
];

export function accountTypeLabel(type: AccountType): string {
  return ACCOUNT_TYPES.find((t) => t.value === type)?.label ?? type;
}

export const LEFTOVER_POLICIES: { value: LeftoverPolicy; label: string }[] = [
  { value: 'CARRY_FORWARD', label: 'Keep it in this account' },
  { value: 'SWEEP_TO_POOL', label: 'Move it back to the main pool' },
  { value: 'SWEEP_TO_ACCOUNT', label: 'Move it to another account' },
  { value: 'SWEEP_TO_GOAL', label: 'Move it to a goal' },
];

export const SENSITIVITIES = [
  { value: 'LOW', label: 'Low', hint: 'Only big spikes' },
  { value: 'NORMAL', label: 'Normal', hint: 'Recommended' },
  { value: 'HIGH', label: 'High', hint: 'Flag smaller spikes too' },
] as const;

export const ACCOUNT_COLORS = ['#0f766e', '#2563eb', '#7c3aed', '#db2777', '#d97706', '#65a30d', '#0891b2', '#475569'];

/** Notification types people can choose to receive as push (in-app always shows everything). */
export const PUSH_TYPES: { value: NotificationType; label: string }[] = [
  { value: 'LIMIT_NEAR', label: '80% of a daily limit used' },
  { value: 'LIMIT_EXCEEDED', label: 'Daily limit exceeded' },
  { value: 'EVENING_REMINDER', label: 'Evening reminder to log spending' },
  { value: 'BILL_DUE', label: 'A bill is due' },
  { value: 'SALARY_EXPECTED', label: 'Salary expected' },
  { value: 'ANOMALY', label: 'Unusual spending' },
  { value: 'WEEKLY_SUMMARY', label: 'Weekly summary ready' },
  { value: 'MONTHLY_SUMMARY', label: 'Monthly summary ready' },
  { value: 'GOAL_MILESTONE', label: 'Goal milestones' },
  { value: 'FD_MATURITY', label: 'Fixed deposit maturing' },
];
