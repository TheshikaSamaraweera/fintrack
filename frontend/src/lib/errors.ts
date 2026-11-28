import { ApiError } from '../api/client';

/** Turns an API problem into a sentence for people. */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'INSUFFICIENT_POOL':
        return "There isn't enough unallocated money in your main pool.";
      case 'INSUFFICIENT_BALANCE':
        return "That account doesn't have enough money for this transfer.";
      case 'PERIOD_CLOSED':
        return 'That month is closed, so it can no longer be changed.';
      case 'ACCOUNT_NOT_EMPTY':
        return 'Move the remaining balance out of this account first.';
      case 'ACCOUNT_TYPE_LOCKED':
        return "The type can't change once the account has transactions.";
      case 'DUPLICATE_REQUEST':
        return 'This was already submitted with different details. Please try again.';
      default:
        return error.message || 'Something went wrong.';
    }
  }
  return 'Something went wrong. Check your connection and try again.';
}

/** Field errors from a VALIDATION_FAILED problem, if any. */
export function fieldErrors(error: unknown): Record<string, string> {
  return error instanceof ApiError ? error.fieldErrors : {};
}
