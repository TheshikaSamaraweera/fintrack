import { describe, expect, it } from 'vitest';
import { addDays, startOfWeek, todayIn, zonedDateTimeToIso } from './dates';

describe('business date helpers', () => {
  it('computes today in the user zone, not the device zone', () => {
    const at = new Date('2026-11-24T19:00:00Z');
    expect(todayIn('Asia/Colombo', at)).toBe('2026-11-25');
    expect(todayIn('America/Los_Angeles', at)).toBe('2026-11-24');
  });

  it('turns a local date and time in a zone into the right instant', () => {
    expect(zonedDateTimeToIso('2026-11-24', '12:00', 'Asia/Colombo')).toBe('2026-11-24T06:30:00.000Z');
    expect(zonedDateTimeToIso('2026-07-01', '12:00', 'America/Los_Angeles')).toBe('2026-07-01T19:00:00.000Z');
  });

  it('finds the week start and adds days across months', () => {
    expect(startOfWeek('2026-11-26', 'MONDAY')).toBe('2026-11-23');
    expect(startOfWeek('2026-11-26', 'SUNDAY')).toBe('2026-11-22');
    expect(addDays('2026-11-30', 1)).toBe('2026-12-01');
  });
});
