import type { Goal } from '../api/types';
import { big } from './money';

/** The goal sweep prompts and the impact hint refer to: highest priority, still active. */
export function topGoal(goals: Goal[]): Goal | undefined {
  return goals.filter((g) => g.status === 'ACTIVE').sort((a, b) => a.priority - b.priority)[0];
}

/**
 * Impact hint (SPEC §4.12): how many days of the goal's current pace this purchase is worth,
 * ⌈amount × 30 ÷ net contributed in the last 30 days⌉. Display only; null when there's no pace.
 */
export function impactDays(amount: string | null, goal: Goal | undefined): number | null {
  if (!amount || !goal) return null;
  const contributed = big(goal.contributedLast30Days);
  if (contributed.lte(0) || big(amount).lte(0)) return null;
  return Number(big(amount).times(30).div(contributed).round(0, 3 /* round up */).toFixed(0));
}

/** "goal:{id}" / "pool" / account id → a readable name. */
export function counterpartyName(counterparty: string, accountName: (id: string) => string | undefined): string {
  if (counterparty === 'pool') return 'Main pool';
  if (counterparty.startsWith('goal:')) return 'Another goal';
  return accountName(counterparty) ?? 'Account';
}
