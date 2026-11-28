import { useServerWaking } from '../api/serverStatus';

/** Shown while the client retries a cold start. Never an error: the free API is just asleep. */
export function WakingBanner() {
  const waking = useServerWaking();
  if (!waking) return null;
  return (
    <div
      role="status"
      aria-live="polite"
      className="fixed inset-x-0 top-0 z-50 flex items-center justify-center gap-2 bg-brand px-4 py-2 pt-[max(0.5rem,env(safe-area-inset-top))] text-sm font-medium text-white"
    >
      <span className="inline-block size-3 animate-spin rounded-full border-2 border-white/40 border-t-white" aria-hidden />
      Waking up the server… this can take up to a minute.
    </div>
  );
}
