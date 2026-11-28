import { describe, expect, it } from 'vitest';
import { formatMoney, fraction, parseAmountInput, sum } from './money';

describe('money display helpers', () => {
  it('normalizes typed amounts and rejects anything that is not a positive 2-decimal amount', () => {
    expect(parseAmountInput('1500')).toBe('1500.00');
    expect(parseAmountInput(' 1,500.5 ')).toBe('1500.50');
    expect(parseAmountInput('0.1')).toBe('0.10');
    expect(parseAmountInput('10.555')).toBeNull();
    expect(parseAmountInput('0')).toBeNull();
    expect(parseAmountInput('-5')).toBeNull();
    expect(parseAmountInput('abc')).toBeNull();
    expect(parseAmountInput('1000000000000')).toBeNull();
  });

  it('sums decimal strings exactly (no float drift)', () => {
    expect(sum(['0.10', '0.20'])).toBe('0.30');
    expect(sum(['1200.00', '2000.00', '900.00'])).toBe('4100.00');
    expect(sum([])).toBe('0.00');
  });

  it('formats with sign and keeps cents exact', () => {
    expect(formatMoney('1234.56', 'USD', { locale: 'en-US' })).toBe('$1,234.56');
    expect(formatMoney('-500.00', 'USD', { locale: 'en-US' })).toBe('−$500.00');
    expect(formatMoney('300.00', 'USD', { locale: 'en-US', signed: true })).toBe('+$300.00');
    expect(formatMoney('9007199254740993.01', 'USD', { locale: 'en-US' })).toContain('993.01');
  });

  it('clamps ring fractions to [0, 1]', () => {
    expect(fraction('1200.00', '1500.00')).toBeCloseTo(0.8);
    expect(fraction('2000.00', '1500.00')).toBe(1);
    expect(fraction('5.00', null)).toBe(0);
  });
});
