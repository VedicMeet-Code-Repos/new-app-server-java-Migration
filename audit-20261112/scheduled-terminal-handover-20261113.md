# Scheduled consultant terminal handover — 13 November 2026

Follow-up: this is the preceding force-end pass. First consultant reconnect was
subsequently wired; see `scheduled-rejoin-handover-20261113.md` and the latest audit
for current changes/counts and unresolved release gates. Historical notes below
describe the state at this pass, not the newest implementation.

Status: **CLEAN BUILD SUCCESS, 7,360 local tests, zero failures/errors/skips,
234 suites** (282 additional local checks above 7,078). Final verification is
recorded in `verification-summary.json` and `AUDIT_REPORT.md`.
All execution defaults remain OFF. This is not production approval.

The separate **56-method** Mongo replica-set/Redis source compiled, then Docker
setup failed before any test method ran (one setup error). No Node/Java running
server comparison, TEST-provider delivery or production-like load/soak was run.

## Source and end-to-end trace

Pinned, local `Repos/new-app-server` Git object:
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1` (`origin/production`). This is not a
claim about the currently deployed SHA. Legacy code was not changed or started.

Consultant incoming-call component -> `isCallSessionType` cancel / `end_call`
Socket.IO event -> `CallSocketDispatcher` -> `MongoRedisCallSocketBackend` ->
`CallTerminalEntryService.endScheduled` -> coordinator/Redis reservation -> Mongo
transaction (waitlist + original-start settlement + wallets/ledgers + required
outbox) -> durable clock cleanup, leave events, pending-record cleanup and next caller.

The consultant app's production incoming-call component also sends
`session_connect_again` through `acceptIncomingSessionRequest` when
`onJoinNavigate` is present. That is the separate first-rejoin path below, not
proof that this terminal patch implements reconnect.

## Observed and corrected

- Scheduled consultant cancellation previously did an unconditional Redis
  `status=accepted` write then ordinary completion. It could mutate an unrelated
  replacement attempt and did not use the existing terminal intent protocol.
- The second early consultant end used the same blind force-accept operation.
- Those two branches now reserve the explicitly Java-owned original attempt and
  use the existing mandatory Mongo settlement transaction. They do not reset the
  original `timeLap.startTime`, repay the prepaid booking, or invent another
  financial implementation.
- Distinct internal kinds preserve the source logs: scheduled `cancel_call` ->
  `completed` / `cons`; second early `end_call` -> `ended` / `consultant`.
- Explicit consultant terminals must not invoke `consultantMissedCall`. Only the
  missed-rejoin kind applies that deferred helper after next-caller processing.
  Normal offline-session penalties inside settlement remain unchanged.
- Pending-record cleanup now matches Java owner, original attempt, both actors
  and internal waitlist room ID. It also handles a scheduled rejoin's null
  `userPayload` without deleting another attempt's lookup.
- Actual pinned `end_call` replies have only `success` and `message`. Java's
  internal settlement `data` field is now excluded from serialization. Source
  end errors identify `waitlistId`, not `roomId`; the Java payload now agrees.

## File-by-file review

Paths below are relative to `src/main/java/com/vedicmeet/appserver`.

| File | Change |
|---|---|
| `realtime/CallSocketBackend.java` | Remove raw status-write API; require bound scheduled terminal port |
| `realtime/MongoRedisCallSocketBackend.java` | Inject terminal entry and pass authenticated consultant plus original guard snapshot |
| `realtime/CallSocketDispatcher.java` | Wire both force-end branches; preserve first retry, booked-time boundary and Exotel ordering; serialize source reply fields |
| `call/CallTerminalEntryService.java` | Validate original snapshot, re-read owner/attempt/actors and require exact committed receipt/outcome |
| `call/CallTerminalPolicy.java` | Two scheduled-terminal origins, explicit-consultant authority, existing accepted/partial phase only, no missed-helper plan |
| `call/AtomicCallTerminalRepository.java` | Reserve both new kinds atomically without manufacturing an accepted hash |
| `call/CallCompletionStore.java` | Typed internal terminal evidence carries its exact origin |
| `call/CallCompletionService.java` | Shared mandatory original-start financial calculation for missed/cancel/end |
| `call/MongoRedisCallCompletionStore.java` | Repeat exact origin on transactional receipt WRITE fence; preserve source log fields |
| `call/MongoCallTerminalStore.java` | Validate origin authority; no missed penalty on explicit end; exact-attempt pending cleanup |
| `call/CallTerminalEffectsService.java` | Preserve source ended-by value in both thread-ID leave events |

## Compatibility and explicit reliability changes

Preserved: actor comes from authentication, first early end requests one consultant
rejoin, second early end forces settlement, `bookedSeconds > elapsedTime` remains
strict, and Exotel guard stays after the first-retry decision. At the booked-time
boundary and later, Node requires ordinary accepted completion: this patch does
not broaden it into forced partial-phase settlement. A session cancel event has
no `end_call`-style Exotel guard in Node; that distinction is retained.

Reliability changes: missing/foreign/corrupt runtime evidence is rejected instead
of creating an accepted ghost hash; Mongo/Redis work is original-attempt fenced;
unknown commit is not reported as proven settlement. The forced Java end awaits
its durable financial decision before its acknowledgement; Node dispatches
completion asynchronously then acknowledges. Fields/messages are pinned, but
production response latency and actual mobile/socket delivery are not verified.

No production DB index, TTL, infrastructure, routing, secret or execution flag was changed.

## Verification and reproduction

1. `tools/generate-scheduled-socket-fixtures.cjs` extracts the actual pinned
   cancel/end handlers and executes 192 cases with fake guard queries and fake
   downstream effects. It does not start Node, use its installed dependencies,
   connect to infrastructure or execute financial settlement.
2. `ScheduledSocketNodeParityTest` compares Java routing, reply fields and error
   payloads against those source results. The removed unsafe status HSET is an
   explicit mechanism difference, not normalized financial behaviour.
3. `ScheduledTerminalSettlementTest` compares all three origins against 30
   original Node numerical fixtures (90 adapter cases). The calculation uses
   the original Mongo start and prepaid price, including existing overtime.
4. Entry, policy, Mongo-command/fault, delivery and composition tests cover stale
   attempts, wrong actors, corrupted receipts, unknown commits, lost money claim,
   no invented missed penalty, source log identity and bound cleanup.
5. The initial three regressions failed on the old dependency/raw-write/reply
   wiring; log `maven-scheduled-socket-red-20261113.log`. The first focused run
   passed 679 checks before two booked-boundary checks and delivery-origin checks
   were added. Final clean proof must come from the latest verification summary.
6. Three additional datastore methods cover real entry duplicate settlement,
   Lua cancel/end contention and required-outbox rollback. They require a real
   local Mongo replica set and Redis via Testcontainers. Compiling them is not
   running them; an unavailable Docker daemon is a failed setup, never a pass.

Run from the Java directory, in PowerShell (fake process-scoped settings only):

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-scheduled-terminal-20261113 `
  -LogFile audit-20261112/maven-scheduled-terminal-verified-20261113.log
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-scheduled-terminal-20261113 `
  -LogFile audit-20261112/maven-scheduled-terminal-datastore-20261113.log
```

## Still open — do not hide behind local green tests

- First consultant rejoin is still incorrectly delegated to ordinary initiation
  (which rejects an already-progressing session). It needs a durable rejoin
  operation, consultant-only push, one-time +60-second extension, a versioned
  missed deadline and recovery without resetting start/prepayment or redialling.
- Original acceptance recovery must not heal a deliberate rejoin partial phase
  or cancel its missed timer. Acceptance record updates remain actor-only and
  need exact room/attempt scoping. Rejoin acceptance must be coordinated with
  terminal reservation and its old recovery jobs.
- Ordinary completion outside these two forced branches still needs its own
  original-attempt/durable cleanup review. This patch does not certify it.
- Other carried-forward gates remain: ambiguous opening recovery, failed-job
  operations, stale availability epochs, full carrier supersession/cleanup,
  legacy packets without an attempt ID, pending TTL and Node/Java owner-aware
  cutover. Node workers are not made Java-owner-aware by Java guards.
- Real datastore execution, running Node-versus-Java HTTP/socket comparison,
  TEST-provider delivery and production-like load/soak remain release gates.
  All wider mobile/admin/payment/media migration requirements remain in scope.

## Deployment / rollback

No deployment was performed. Keep current gates OFF. Validate on isolated TEST
data first, with one runtime owner per call for its entire lifetime. Do not switch
an active Java-owned attempt to Node or downgrade code while new scheduled
terminal receipts/jobs are pending. Any rollback must first drain/reconcile those
jobs and active calls; do not delete financial receipts, ledgers or outbox jobs.
