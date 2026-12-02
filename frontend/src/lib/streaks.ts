import type { Streak } from '../api/types';

/**
 * Streak wording (SPEC §4.13). After a break the message stays neutral: it never mentions the loss or
 * the overspend, only that a new streak can start.
 */
export function streakText(s: Streak | null | undefined): string | null {
  if (!s) return null;
  if (s.current > 0) {
    const days = `${s.current}-day streak`;
    return s.best > s.current ? `${days} · best ${s.best}` : days;
  }
  if (s.brokenOn) return 'New streak starts today';
  return null;
}
