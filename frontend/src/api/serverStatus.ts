import { useSyncExternalStore } from 'react';

/**
 * Tracks whether the API looks asleep (free-tier instance scaled to zero).
 * The client flips this on while it retries a cold start, so the UI can say
 * "Waking up the server…" instead of showing an error.
 */
type Listener = () => void;

let waking = false;
const listeners = new Set<Listener>();

export function setWaking(next: boolean): void {
  if (waking === next) return;
  waking = next;
  listeners.forEach((l) => l());
}

export function isWaking(): boolean {
  return waking;
}

function subscribe(listener: Listener): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function useServerWaking(): boolean {
  return useSyncExternalStore(subscribe, isWaking, () => false);
}
