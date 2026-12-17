# Ordinary completion and durable delivery — 13 November 2026

Use the latest `verification-summary.json` and `AUDIT_REPORT.md` for actual results.
This handover describes implementation, not production approval. All execution
defaults remain OFF; no Node source, deployment, live datastore or provider was changed.

## Final observed verification

- Clean full build: **7,476 passed**, zero failures/errors/skips, **246 suites**;
  59 additional local checks above the previous reconnect pass.
- Final default log: `maven-completion-accounting-verified-v2-20261113.log`.
- Separate real-datastore log: `maven-completion-accounting-datastore-20261113.log`.
  All **63 test methods compiled**, but Docker setup failed before any method ran:
  zero executed methods, one setup error. This is NOT integration success.
- Canonical counts: `verification-summary.json`; full migration remains
  **NOT_CERTIFIED / NO-GO**. Running-server Node/Java comparison, TEST providers and
  production-like load/soak were not executed. The approved single atomic refund
  remains implemented and gated; this pass does not authorize live money.

## Observed -> expected -> implemented

Source: local `Repos/new-app-server` `origin/production` Git object
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a verified deployed SHA.

Trace: mobile `end_call` / admin end / timeout or carrier completion -> Java
completion service -> original snapshot / accepted Redis attempt -> shared Mongo
settlement -> durable delivery job -> original-attempt Redis/clock/pending cleanup
-> leave events, data-only ended pushes and checkpointed next caller or grace.

Ordinary Java completion previously accepted a Redis attempt without comparing
it with Mongo's attempt. A missing Mongo owner could be adopted. Room-only cleanup
ran inline after commit and swallowed errors; a crash could lose leave/push/next
work, and an old request could delete a newer hash/clock/lookup. Admin/socket end
also passed just IDs after the actor-scoped guard, allowing a later re-read to
retarget that earlier decision.

### Financial boundary and ingress

- `CallCompletionEvidence` captures original parties, room, Java attempt, Mongo
  start, quote end and optional rejoin ID. Dates are defensively copied; its
  stable completion ID includes original room/parties/attempt, not retry time.
- Ordinary accepted Redis and explicit Mongo Java ownership/attempt must agree.
  The original authenticated socket/admin guard snapshot is carried into service;
  a replacement between that guard and later reads is rejected before wallet reads.
- The ordinary quote's end time is used by the financial write, not recomputed
  later. The money CAS repeats owner/attempt/parties/start/rejoin and pending guards.
  Existing prices, prepaid/refund/overtime rules, wallet shortage behaviour and
  numerical calculator are not changed. Scheduled terminal settlement remains its
  separate existing parent transaction; it does not get duplicate ordinary effects.
- All non-terminal shared claims (ordinary/timer/carrier) record completion ID and
  pending-delivery marker and require a typed `CALL_COMPLETION_EFFECTS` outbox in
  the same money transaction, alongside existing post-call work. No inline
  best-effort transport/next-caller tail remains in the completion service.

### Recoverable delivery

- Delivery validates current completed receipt, Java owner, attempt and both
  parties before each uncompleted step; outbox checkpoints and completion are
  lease-token fenced. A known changed owner/attempt retires old work without
  touching its replacement. Missing/unproven receipts remain errors, not success.
- One Redis Lua operation checks original owner/attempt/parties/rejoin and no
  pending terminal/ARMING transition, then removes only that hash and matching
  consultant lease. An absent hash is NOT authority to remove a possibly new lease.
- Timer cleanup is original-attempt/revision fenced. Pending record deletion is
  transactional, repeats parent completion receipt in a WRITE fence and matches
  owner/attempt/room/parties (including a null userPayload).
- Both ordinary leave payloads retain threadId as mobile roomId and waitlistId
  separately, endedBy and replay flag. Audio/video ended pushes retain source
  title/body/role/data-only fields. Failed/disabled transports are not checkpointed
  as delivered. The live-event branch keeps its namespace and never enters the
  private queue; new completion metadata is removed from its full-row payload.
- Next-caller selection is saved once, pending session cache precedes ordinary
  queue, and only the observed cache value is compare-deleted. Both immediate
  selection and actual grace callback use Node's explicit `callBy:system`, not
  the selector's `cons` role. The thirty-second deadline is anchored to original
  completion and inserted once, so retry does not grant another grace window.
- A call-status read no longer deletes room data. Durable original-receipt work
  owns cleanup. Abandoned legacy room-only cleanup/continuation methods explicitly
  refuse execution rather than remain unsafe fallback paths.

### Follow-up: consultant busy-time reporting

The pinned Node completion method calls `consultantOnlineTime.trackBusy` after
the winning waitlist claim for ordinary as well as scheduled calls. Java had
only wired this helper on the scheduled-terminal path. A regression demonstrated
that ordinary delivery could finish without recording busy time.

Ordinary completion delivery now records the source busy history and IST daily
minutes/count in a separate receipt- and lease-fenced Mongo transaction. The
same transaction writes `session_info.completionBusyId` (the original completion
ID). Retry after commit but before the outer outbox checkpoint sees this marker
and does not increment again. An older completion's marker cannot skip a newer
receipt. Missing original end or invalid duration fails closed.

Reporting runs after the existing notification/continuation delivery steps. A
reporting outage cannot reverse or rerun the already-committed wallet settlement;
its durable retry cannot duplicate already-checkpointed delivery. Final delivery
completion requires the original busy marker. No new public payload field is
introduced; this marker is stripped from the live-event full-row payload too.
Scheduled-terminal accounting remains its existing transaction and is not run a
second time by the ordinary consumer. Source modes, two-decimal minutes, IST day
slices and first-day count are reused from the source-derived helper.

Real-datastore test source additionally covers busy-history/daily/marker
idempotency and rollback. Those are not proved until the Docker profile actually
runs. The older carrier datastore fixtures were aligned with the now-required
Java attempt and the required second completion outbox record; no production
ownership guard or financial assertion was weakened to accommodate fixtures.

## File-by-file review

Paths are under `src/main/java/com/vedicmeet/appserver`.

| File | Change |
|---|---|
| `call/CallCompletionEvidence.java` | Internal immutable original quote/attempt and stable completion identity |
| `call/CallCompletionService.java`, `CallCompletionStore.java` | Strict owner/attempt, original guard entry and bound ordinary claim; no inline delivery |
| `call/MongoRedisCallCompletionStore.java` | Repeated financial CAS, receipt/pending fields, required delivery outbox; reject unsafe old helper entry |
| `call/CallCompletionDeliveryStore.java` | Committed receipt, transactional pending cleanup/finish, original absolute grace |
| `call/CallCompletionDeliveryStore.java`, `CallTerminalAvailabilityStore.java` | Original-completion busy history/daily accounting and transactional dedupe marker; helper shared without duplicating scheduled settlement |
| `call/CallCompletionRuntimeRepository.java` | Attempt/parties/rejoin-aware single Lua hash/lease cleanup |
| `call/CallCompletionEffectsService.java` | Recoverable clocks, leave/push and one checkpointed continuation, no money |
| `call/CallIntegrationOutboxWorker.java` | Typed fenced completion delivery; transient failures do not abandon committed work after eight attempts |
| `call/CallContinuationService.java` | Actual grace callback uses pinned Node system role |
| `realtime/CallSocketBackend.java`, backend and dispatcher | Carry original guard snapshot; status read does not mutate Redis |
| `realtime/SocketEventPublisher.java` | Strict submission supports the live-event namespace as well as /app |
| `admin/AdminWaitlistService.java` | Preserve full original guard snapshot through settlement, not an ID-only re-read |

## Regression/evidence scope

Two regressions first failed against the accepted-A/Mongo-B and unowned-Mongo
behaviour: `maven-completion-ownership-red-20261113.log`. Existing direct-tail tests
were moved to assert no inline cleanup and complemented with durable transaction/
consumer tests for those actual effects; payload and policy assertions were not
discarded. Explicit Java ownership/attempt fields were added to legitimate fixtures.

The first focused run passed 638 checks; the expanded run passed 670. New checks
cover snapshot replacement, immutable evidence, captured CAS/outbox commands,
required delivery failure, receipt/lease guards, replacement cleanup, both leave
payloads and ended pushes, failed delivery checkpoints, saved selection, cache
compare-delete, absolute grace, live-event isolation and actual ingress/callback.
The actual pinned numerical settlement and 192-case socket-handler source oracles
remain part of the suite. These do not equal running Node/Java contract comparison.

The busy-accounting follow-up's regression failed before consumer wiring
(`maven-completion-busy-red-20261113.log`). The first follow-up compile exposed two
ambiguous Mongo `updateOne` overloads in test matchers; explicitly typed BSON
matchers fixed the compile error, with no weakened assertions or changed business
expectation. The focused retry passed 109 checks
(`maven-completion-busy-focused-v2-20261113.log`). The final clean run also includes
internal-marker payload filtering and mandatory final busy-receipt assertions.
The first final-run compile caught a test assuming the publisher's generic
`Object` argument was a map; an explicit map-type check fixed the matcher. The
assertion still requires every internal completion field to be absent from the
public payload and the original server receipt to be retained.

Real datastore source adds required-delivery rollback, original-attempt lost CAS
and actual Redis replacement/lease cleanup cases. No in-memory substitute proves
multi-document rollback or Lua. The final audit must record whether those methods
actually ran; unavailable Docker is a setup failure, never a pass or skip claim.

The local cached Spring Data MongoDB 4.3.4 bytecode was inspected: collection access
uses MongoDatabaseUtils and its session-bound factory path during transactions.
The existing `MongoTransactionParticipationTest` also exercises actual Spring
session dispatch with a mocked driver and checks native collection writes receive
the bound ClientSession. `MongoConfig` uses PRIMARY reads and majority writes.
These support the intended transaction boundary; neither is a live rollback test.

## Compatibility differences and remaining gates

Transport/next-caller work is now asynchronous and recoverable after the money
commit. Source fields/messages/calculations are retained, not a claim of identical
delivery order or latency. Independent legacy post-call analytics/wallet-notice
work can interleave with leave delivery. Exactly-once external delivery is not
possible here: a crash after submission but before checkpoint can repeat an event.
An already-submitted packet cannot be recalled; actual client waitlist correlation
and provider delivery need TEST verification. No mobile request field was added.

The legacy packet-without-attempt problem remains: original server snapshots
protect replacement AFTER that read, not an old packet first received AFTER a new
same-waitlist attempt began. Call ownership must stay sticky; arbitrary Node
handoff or hard deletion/reuse of completed rows is not certified. Redis Cluster
hash-slot compatibility is not established by local script-command tests.

Still open: complete opening/unknown-commit/push/timer recovery, old post-call
reward/analytics job authority and failed-job operations, carrier supersession,
stale availability epochs, pending TTL, model/index parity, and the wider
payment/media/mobile/admin requirements. Actual replica-set/Redis, running-server
contract, TEST-provider and load/soak verification remain release gates.

## Reproduce / rollback

From the Java project, using fake process-scoped settings only:

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-completion-accounting-20261113 `
  -LogFile audit-20261112/maven-completion-accounting-verified-v2-20261113.log
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-completion-accounting-20261113 `
  -LogFile audit-20261112/maven-completion-accounting-datastore-20261113.log
```

No deployment was performed. Keep gates OFF. Do not downgrade while new completion
delivery/grace jobs or active calls exist; drain/reconcile those original records
first. Never delete financial receipts, ledgers or outbox records to clear errors.

Optional local process (NOT executed in this pass): first provide disposable local
Mongo replica set `auditRs0` on 127.0.0.1:37017 and Redis on 127.0.0.1:16379, then
use `./tools/run-consultation-qa.ps1 -Offline -SmokeStart` from this Java project.
The wrapper ignores `.env`, binds only 127.0.0.1:18081 and retains OFF gates. This
is a boot smoke check, not an enabled consultation journey. Do not substitute
Atlas or production Redis/provider settings to make either test mode run.
