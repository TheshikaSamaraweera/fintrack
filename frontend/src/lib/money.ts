import Big from 'big.js';

/**
 * Display-only money helpers. Amounts arrive as decimal strings; the server owns every calculation that
 * gets persisted. big.js is used where the UI needs to compare or combine amounts for display.
 */

export function big(amount: string | null | undefined): Big {
  try {
    return new Big(amount ?? '0');
  } catch {
    return new Big(0);
  }
}

const formatters = new Map<string, Intl.NumberFormat>();

function formatter(currency: string, locale?: string): Intl.NumberFormat {
  const key = `${locale ?? ''}|${currency}`;
  let f = formatters.get(key);
  if (!f) {
    try {
      f = new Intl.NumberFormat(locale, { style: 'currency', currency, currencyDisplay: 'narrowSymbol' });
    } catch {
      f = new Intl.NumberFormat(locale, { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    }
    formatters.set(key, f);
  }
  return f;
}

/**
 * Formats a decimal string as currency without converting through a float: Intl accepts exact decimal
 * strings (ES2023). Falls back to the number path only on very old engines, which is fine for display.
 */
export function formatMoney(
  amount: string | null | undefined,
  currency = 'LKR',
  { signed = false, locale }: { signed?: boolean; locale?: string } = {},
): string {
  const value = big(amount);
  const fixed = value.abs().toFixed(2);
  const text = (formatter(currency, locale).format as (v: string) => string)(fixed);
  if (value.lt(0)) return `−${text}`;
  if (signed && value.gt(0)) return `+${text}`;
  return text;
}

/** spent ÷ limit clamped to [0, 1], for drawing rings and bars only. */
export function fraction(part: string | null | undefined, whole: string | null | undefined): number {
  const w = big(whole);
  if (w.lte(0)) return 0;
  const f = Number(big(part).div(w).toFixed(4));
  return Math.max(0, Math.min(1, f));
}

/**
 * Normalizes what a person typed into an amount the API accepts ("1,500.5" → "1500.50").
 * Returns null when it isn't a positive amount with at most 2 decimals.
 */
export function parseAmountInput(raw: string): string | null {
  const cleaned = raw.replace(/[\s,]/g, '');
  if (!/^\d+(\.\d{0,2})?$/.test(cleaned)) return null;
  const value = big(cleaned);
  if (value.lte(0) || value.gt('999999999999.99')) return null;
  return value.toFixed(2);
}

export function sum(amounts: (string | null | undefined)[]): string {
  return amounts.reduce((acc, a) => acc.plus(big(a)), new Big(0)).toFixed(2);
}
