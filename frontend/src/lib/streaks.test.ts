import { describe, expect, it } from 'vitest';
import { streakText } from './streaks';

describe('streakText', () => {
  it('shows the current streak, and the best when it is longer', () => {
    expect(streakText({ current: 5, best: 5, currentSince: '2026-11-20', brokenOn: null })).toBe('5-day streak');
    expect(streakText({ current: 2, best: 9, currentSince: '2026-11-23', brokenOn: '2026-11-22' })).toBe(
      '2-day streak · best 9',
    );
  });

  it('stays neutral after a break, and says nothing before the first closed day', () => {
    expect(streakText({ current: 0, best: 4, currentSince: null, brokenOn: '2026-11-24' })).toBe('New streak starts today');
    expect(streakText({ current: 0, best: 0, currentSince: null, brokenOn: null })).toBeNull();
    expect(streakText(null)).toBeNull();
  });
});
