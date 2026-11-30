/** Goal progress. The percentage is also given as text, so the bar is decorative. */
export function ProgressBar({ percent, label }: { percent: number; label?: string }) {
  const p = Math.max(0, Math.min(100, percent));
  return (
    <div className="flex items-center gap-2">
      <div className="h-2.5 flex-1 overflow-hidden rounded-full bg-line" aria-hidden>
        <div className="h-full rounded-full bg-brand" style={{ width: `${p}%` }} />
      </div>
      <span className="w-10 text-right text-sm font-semibold tabular-nums">{label ?? `${p}%`}</span>
    </div>
  );
}
