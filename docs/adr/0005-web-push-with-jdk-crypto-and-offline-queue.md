# ADR 0005 — Web Push with JDK crypto, and an offline expense queue

Date: 2026-12-02 · Status: Accepted

## Context
Phase 3 adds Web Push and offline expense entry. Push needs RFC 8291 message encryption and RFC 8292 (VAPID)
signatures from an API that ships as a GraalVM native image on a 512 MB free instance. Offline entry must
never record an expense twice, even when a sync request reaches the server but its response is lost.

## Decisions
1. **Push crypto with the JDK only.** `WebPushCrypto` implements `aes128gcm` (ECDH P-256, HKDF-SHA256 via
   `HmacSHA256`, AES-128-GCM) and ES256 JWTs (`SHA256withECDSAinP1363Format`) with SunEC/SunJCE. No
   BouncyCastle or web-push library: no extra reflection config, a smaller image, nothing to keep patched.
   It is tested against the RFC 8291 Appendix A vector byte for byte. At startup, when VAPID keys are set, the
   API signs and verifies a test JWT and encrypts a test message, so a wrong key pair or a missing crypto
   provider in the native image fails the CI smoke test instead of failing silently later.
2. **Push is a side channel.** Every notification is stored in-app first; push is sent after the transaction
   commits (on a virtual thread), so a slow or failing push service never slows or fails the action. `404`/`410`
   delete the subscription. Subscription endpoints must be HTTPS on a known push service, so the API can't be
   made to call arbitrary hosts (SSRF).
3. **Time-based work through a `DailyStep` port.** Due bills (transactions), the evening reminder and FD maturity
   (notifications) implement `budgeting.DailyStep`, run by `JobRunner` from the hourly tick and lazy catch-up.
   Each keeps its own unique key (`recurring_due` per bill and date, notification `dedupe_key`), so repeated
   runs are harmless — the same pattern as `PeriodCloseStep` (ADR 0004).
4. **Offline queue in the page, keyed by Idempotency-Key.** Quick-add stores an offline expense in IndexedDB
   with the key it was created with and the time it was added, and the page sends the queue when it can. A retry
   always reuses the key, so a lost response can't create a duplicate (the e2e test drops one on purpose).
   Rejected items (`4xx`) wait for the user instead of retrying forever. We don't use service-worker
   Background Sync: the access token lives only in page memory and the refresh token rotates, so a worker
   syncing on its own would need its own credentials and could race the page. Syncing needs the app open,
   which is when people add expenses anyway.
5. **Streaks are derived, not stored.** They are computed from `day_result` on read (a few hundred rows per
   account per year), so a past edit updates them with no extra recomputation path.

## Consequences
- The `aes128gcm` implementation is ours to maintain; the RFC vector test guards it.
- Push on iOS needs the app installed to the Home Screen (iOS 16.4+); the settings screen says so.
- An expense queued offline syncs only after the app is opened again.
