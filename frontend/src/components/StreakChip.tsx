import type { Streak } from '../api/types';
import { streakText } from '../lib/streaks';
import { Icon } from './Icon';

/** "5-day streak" with an icon (never color alone), or the neutral restart line. */
export function StreakChip({ streak }: { streak: Streak | null | undefined }) {
  const text = streakText(streak);
  if (!text) return null;
  const active = (streak?.current ?? 0) > 0;
  return (
    <span
      className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium ${
        active ? 'bg-saved/10 text-saved' : 'bg-line/70 text-muted'
      }`}
    >
      <Icon name={active ? 'flame' : 'repeat'} className="size-3.5" />
      {text}
    </span>
  );
}
