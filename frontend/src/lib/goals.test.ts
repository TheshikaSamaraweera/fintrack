import { describe, expect, it } from 'vitest';
import type { Goal } from '../api/types';
import { impactDays, topGoal } from './goals';

const goal = (over: Partial<Goal>): Goal => ({
  id: 'g',
  name: 'Bike',
  icon: 'target',
  targetAmount: '1000.00',
  targetDate: null,
  priority: 1,
  status: 'ACTIVE',
  achievedAt: null,
  contributedLast30Days: '3000.00',
  projection: {
    saved: '0.00',
    remaining: '1000.00',
    progressPercent: 0,
    requiredPerMonth: null,
    requiredPerDay: null,
    pacePerDay: '100.00',
    projectedDate: null,
    pace: 'NO_TARGET_DATE',
    days: 0,
    statusLine: '',
  },
  ...over,
});

describe('impactDays', () => {
  it('rounds up the days of pace a purchase costs', () => {
    expect(impactDays('250.00', goal({}))).toBe(3); // 250 × 30 ÷ 3000 = 2.5 → 3
    expect(impactDays('100.00', goal({}))).toBe(1);
  });
  it('is null without a pace or an amount', () => {
    expect(impactDays('100.00', goal({ contributedLast30Days: '0.00' }))).toBeNull();
    expect(impactDays(null, goal({}))).toBeNull();
    expect(impactDays('100.00', undefined)).toBeNull();
  });
});

describe('topGoal', () => {
  it('picks the highest-priority active goal', () => {
    const goals = [
      goal({ id: 'a', priority: 2 }),
      goal({ id: 'b', priority: 1, status: 'ACHIEVED' }),
      goal({ id: 'c', priority: 3 }),
    ];
    expect(topGoal(goals)?.id).toBe('a');
  });
});
