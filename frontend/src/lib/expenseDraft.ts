import type { Category, ExpenseRequest } from '../api/types';
import { zonedDateTimeToIso } from './dates';
import { parseAmountInput } from './money';

export interface ExpenseDraft {
  amount: string;
  accountId: string;
  categoryId: string;
  note: string;
  date: string; // YYYY-MM-DD in the user's zone
  excludedFromLimit: boolean;
}

export function emptyDraft(accountId: string, today: string): ExpenseDraft {
  return { amount: '', accountId, categoryId: '', note: '', date: today, excludedFromLimit: false };
}

/** Most-used categories first (last 90 days), then the user's own order. */
export function sortCategories(categories: Category[]): Category[] {
  return [...categories].sort((a, b) => b.recentUses - a.recentUses || a.sortOrder - b.sortOrder);
}

/**
 * Builds the request. Today's expenses are stamped "now" by the server; other days are recorded at
 * noon in the user's zone so they land on the chosen business date. {@code keepOccurredAt} preserves the
 * original time when editing without changing the date.
 */
export function toRequest(d: ExpenseDraft, timeZone: string, today: string, keepOccurredAt?: string): ExpenseRequest {
  const amount = parseAmountInput(d.amount);
  if (!amount) throw new Error('invalid amount');
  return {
    accountId: d.accountId,
    amount,
    categoryId: d.categoryId,
    note: d.note.trim() || null,
    occurredAt: keepOccurredAt ?? (d.date === today ? null : zonedDateTimeToIso(d.date, '12:00', timeZone)),
    excludedFromLimit: d.excludedFromLimit,
  };
}
