# Scheduled consultant reconnect — 13 November 2026

**Final CLEAN BUILD SUCCESS: 7,417 local tests, zero failures/errors/skips, 239
suites.** This adds 57 local checks above 7,360. Canonical evidence:
`verification-summary.json` and `AUDIT_REPORT.md`. Local green tests do not imply
real datastore/provider/mobile verification or production approval. Gates stay OFF.

Final log: `maven-scheduled-rejoin-verified-v2-20261113.log`.
Actual output: `C:\Users\tiwaris5\vedicmeet-build\runs\qa-scheduled-rejoin-20261113`.
The earlier 7,415-test clean run was intermediate, before the queued-lookup refinement.
The separate **58-method** real-datastore source compiled, then Docker setup failed
BEFORE any method ran (one setup error). Evidence:
`maven-scheduled-rejoin-datastore-20261113.log`. No running Node/Java server diff,
TEST-provider delivery or production-like load/soak was executed.

## Observed -> expected -> implemented

Pinned Node source: `Repos/new-app-server` origin/production
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a verified deployed SHA.

Consultant early `end_call` -> dispatcher progress-session guard -> first rejoin ->
consultant-only incoming notification -> consultant app `onJoinNavigate` -> HTTP
accept with `type:session_connect_again` -> accepted original session. The source
rejoin adds 60 seconds to the existing duration clock and creates a 60-second
missed deadline, without booking again or resetting Mongo start/prepayment.

Previously Java delegated to ordinary initiation, which rejects a progressing
session. Original acceptance recovery could also restore `accepted` over the
intentional rejoin partial phase and cancel the new missed timer. Acceptance
records were updated by actor alone, without room or attempt scoping.

### Durable protocol

1. Authenticated consultant and original progress snapshot -> one Mongo CAS.
   Set the existing `isConsultantCancelled` flag and a deterministic internal
   `session_info.scheduledRejoin` ID/state. Reserve new timer revisions/generations,
   insert a consultant-only pending record and required outbox in that transaction.
   No wallet, prepaid amount, session start or booking is changed.
2. Worker atomically validates the original Java Redis call, extends a still-live
   duration clock ONCE, creates the missed clock and puts the hash into an internal
   ARMING rejoin phase. Retry returns the original deadlines, never another +60s.
3. One Mongo transaction arms those exact reserved timer records and marks READY.
   Redis publishes READY only after that durable step. Acceptance and terminal
   reservation are held off while ARMING; they do not manufacture a live hash.
   If queue delay outlived the pending lookup, readiness restores it and anchors
   its payload timestamp/createdAt once to the original Redis ring start. It is
   not refreshed into another incoming-call window on each later retry.
4. Send only the consultant FCM payload, with source fields and up to 45s TTL
   (bounded by the remaining original ring deadline on a late retry). No user
   push, APNs call or Exotel redial is introduced. Per-device fingerprints—not
   device tokens—checkpoint ordinary delivery retries.
5. Keep the SAME outbox job as a fenced watchdog until acceptance/terminal state.
   Expected waiting does not spend the retry budget. Transient rejoin failures
   remain retryable with bounded backoff instead of silently abandoning clocks
   after the ordinary outbox attempt limit.
6. Atomic acceptance changes rejoin to ACCEPTED without resetting original start,
   and stops only its own missed clock with a revision fence. The watchdog records
   that acceptance, cancels the original Mongo missed generation and updates the
   exact pending record even if the accepting JVM/device never retries.

Old original-acceptance repair is superseded by the durable rejoin marker, in both
Mongo checks and Redis restore/rollback guards. Its initial-ring cancellation is
now original-attempt and callType=call scoped, excluding rejoin IDs. Old initial
clock reservation cannot overwrite a newer rejoin timer. Normal accepted-call
rejoin replies/accessibilities remain in the existing service.

An already-expired billing clock is NOT recreated. The new reservation is marked
EXPIRED and original timeout work is released to ordinary expiry. Missing/foreign
runtime, unknown commits and corrupt proofs fail closed and remain recoverable;
they are not treated as proof of a successful reconnect.

## File-by-file

Paths are under `src/main/java/com/vedicmeet/appserver/`.

| File | Responsibility |
|---|---|
| `call/ScheduledSessionRejoinStore.java` | Transactional once-only preparation, original timer reservation, readiness/acceptance/expiry, scoped pending record |
| `call/ScheduledSessionRejoinRedis.java` | Original-attempt/revision Lua clock mutation and readiness publication; original deadlines on replay |
| `call/ScheduledSessionRejoinService.java` | Durable worker/watchdog and consultant-only FCM delivery |
| `realtime/CallSocketBackend.java`, `MongoRedisCallSocketBackend.java`, `CallSocketDispatcher.java` | Authenticated first reconnect, no ordinary initiation fallback |
| `call/CallIntegrationOutboxService.java`, worker | Fenced expected-wait deferral, typed execution and completion, bounded-backoff durable retry |
| `call/CallAcceptStore.java`, service, `MongoRedisCallRuntimeStore.java` | Acceptance record room/attempt/parties, transactional authority fence, scoped initial-ring cancellation |
| `call/AtomicCallAcceptanceRepository.java` | Rejoin acceptance with original clock/start; protect against old recovery/rollback |
| `call/AtomicCallTerminalRepository.java` | Do not reserve a half-armed rejoin; ready-state acceptance/terminal still serialize |
| `call/JavaCallTimerService.java`, `CallAcceptanceRecoveryService.java` | Old acceptance work cannot cancel/rearm the newer operation's clocks |

## Verification to inspect

- Two initial regression checks fail on the old ordinary-initiation/actor-only
  composition (`maven-scheduled-rejoin-red-20261113.log`).
- `generate-scheduled-rejoin-fixtures.cjs` executes the ACTUAL pinned Node method
  with fake dependencies: 12 source payload/delivery/timer plans. It does not
  prove state persistence, timer execution, provider acceptance or live parity.
- Source payload and command/fault tests cover original ID mapping, source
  fallback name/image, only-consultant push, null userPayload, preserved prepayment
  and start, stable operation identity, required outbox and timer reservation loss.
- Service tests cover ordinary retries without another clock extension, failed
  Mongo/Redis stage before publish, unknown outcomes, delivery checkpoint failure,
  no devices, original deadline expiry and Redis-accepted/Mongo-not-yet-updated
  recovery without a second client action.
- Acceptance/recovery guard tests cover exact pending record scope, failed
  authority, old recovery isolation and fenced non-error waiting.
- Real datastore profile has additional methods for once-only real Lua extension,
  ARMING accept/terminal exclusion, watchdog acceptance, original start/ledger
  preservation and transaction rollback on required-outbox failure. Compilation
  is not proof that those methods executed. Missing Docker must remain a setup
  failure, never a skipped/pass claim.

## Compatibility and operational limits

The public first-end callback remains false / `Consultant has cancelled the session`.
The first notification is now durable/asynchronous rather than awaited inline.
Private operation metadata is not added to the mobile payload. Source generic
reconnect accepts either authenticated participant with the reconnect type; the
normal consultant acceptance also cannot accidentally restart a progress session.

At-least-once push can duplicate after a provider accepted it but before its
checkpoint committed. A packet can race the final pre-send ownership check;
actual mobile/provider tests remain required. There is no exactly-once external
delivery claim. Redis scripts assume the same multi-key execution support as the
existing call scripts; Redis Cluster hash-slot compatibility is not certified.

The existing pending-record TTL and timer-worker FAILED-job operations still
need operational review. Old mobile packets without an attempt ID remain a
client/cutover limitation. General ordinary completion and opening cleanup,
carrier supersession, stale availability epochs and the full wider migration
and live verification gates remain in scope. No full parity/sign-off is implied.

## Safe run and rollback

Use `tools/run-consultation-qa.ps1` with the new `qa-scheduled-rejoin-20261113`
output directory under `USERPROFILE/vedicmeet-build/runs`; it injects fake
process-scoped settings and never imports production .env. Add `-Datastores` only
with a working local Docker engine. Use the exact final logs in the latest audit.

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-scheduled-rejoin-20261113 `
  -LogFile audit-20261112/maven-scheduled-rejoin-verified-v2-20261113.log
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-scheduled-rejoin-20261113 `
  -LogFile audit-20261112/maven-scheduled-rejoin-datastore-20261113.log
```

No Node code, production DB, index/TTL, provider, gate or deployment was changed.
Do not downgrade while new rejoin jobs, timer reservations or active calls exist.
Drain/reconcile those original operations first; do not delete their receipts,
ledger records or outbox entries, and do not transfer an active call to Node.
