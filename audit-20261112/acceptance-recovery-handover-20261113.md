# Acceptance recovery: attempt retirement and worker ownership — 13 November 2026

Status: local clean compile/test passed; real datastore setup is blocked below.
Full migration remains NOT_CERTIFIED / NO-GO. No production/provider/data changes.

## Trace and evidence

Cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
not an independently verified deployed commit:
- sockets/namespaces/app.js:499–512 accepts mobile accept_call under /app.
- utils/classes/call.js:1579 onward handles two-party acceptance.
- Its progress branch starts Mongo billing at the first successful progress,
  uses requested duration and sends phase-two join to the other actor.
- Java: SocketIoConfig -> CallAcceptService -> MongoRedisCallRuntimeStore ->
  waitlists / initiation records / Java integration outbox -> Redis call hash,
  missed clock and duration timer -> join_call_room.

Join payload stays waitlistId=session ID, roomId=chat threadId, plus channel and
the existing accessbilities spelling/value rules. No refund formula or payment
flow was changed. The user's separately approved SINGLE ATOMIC scheduled-session
cancellation refund is retained; the legacy support-refund failure path is not
silently converted into a working refund.

## Confirmed defects and changes

1. CallAcceptanceRecoveryService trusted a stale claimed payload/checkpoint,
   had no current lease check and checkpointed by ID only. It now reads current
   leased work, validates the original parent receipt and checkpoints by token.
   Delivery remains at-least-once; an already in-flight socket send cannot be
   recalled when another worker takes over or a call ends.
2. MongoRedisCallRuntimeStore now records policy acceptance-recovery-v2 and the
   deterministic job ID in the SAME progress/outbox transaction. The worker
   validates parties, attempt, second actor, start and receipt before effects.
   Direct accepted retries also require the original receipt before Redis repair.
   Recovery reuses the ORIGINAL Mongo billing start/deadline and re-reads current
   Mongo after clock I/O; no old snapshot is returned as join authority.
3. Redis restore used to recreate a missing hash. AtomicCallTerminalRepository
   and CallCompletionRuntimeRepository now record an attempt-specific retirement
   marker atomically with finalization/deletion (also when the hash is already
   absent). AtomicCallAcceptanceRepository refuses restoration of that attempt.
   A retired A does not block a distinct replacement B.
4. CallIntegrationOutboxWorker now token-fences acceptance completion, logs only
   error class for this work, keeps transient repair retryable with capped
   backoff and parks invalid evidence for review instead of looping forever.
5. SocketEventPublisher has a checked acceptance-send path, used by runtime
   join_call_room. Disabled/missing local transport, failed submission and a
   worker-only zero/unknown Redis subscriber count now throw before checkpoint.
   Ordinary best-effort and existing terminal publication behavior is unchanged.
   Nonzero subscribers prove only bus submission, not a ready gateway or mobile
   receipt. This checked-send method does NOT implement Node's per-client
   three-attempt ACK retry. That remains an implementation AND TEST-parity gap,
   not simply an already completed feature waiting for a test.

MIGRATION_SPEC.md section 31 defines the internal protocol and compatibility
boundary. Existing default-OFF execution gates are unchanged.

## Tests and honest limits

Two initial regression cases failed against the previous code: lost worker
ownership was ignored, and a missing original receipt still authorized repair.
The first implementation run also found a Mockito re-stubbing setup error; that
test-fixture issue was corrected, not counted as a production application bug.

Added/extended:
- CallAcceptanceEvidenceTest (new), CallAcceptanceRecoveryTest,
  CallIntegrationOutboxWorkerTest, AtomicCallTerminalRepositoryTest,
  CompletionDeliveryStoreTest, SocketEventPublisherTest and the separate
  consultation/ConsultationDatastoreTest profile.
- persisted versus stale payload/step snapshot; current lease lost at entry and
  after clock repair; unbound/mismatched receipt and terminal/replaced/rejoined
  calls; original start and deadline; normal phase-two join payload;
- token-bound worker acknowledgement, persistent transient retries and explicit
  evidence-review failure;
- real datastore cases for completion before/after restore, already absent
  hashes, old proof versus replacement attempt, and two-thread cleanup/repair.
  Lua text assertions are command-contract checks, NOT executed concurrency proof.

Focused recovery/clock/worker run: 145 passed; subsequent checked-transport/
recovery focused run: 99 passed. An intermediate full clean run
passed 8,203 tests; the subsequent checked-transport addition requires its OWN
final clean verification below. Do not use that intermediate result as final.
FINAL clean compile/test: **8,212 passed, zero failures/errors/skips, 263 suites**.
This is 50 additional local checks above the preceding 8,162-test run. Final log:
audit-20261112/maven-acceptance-fence-transport-verified-20261113.log.
Build output: C:/Users/tiwaris5/vedicmeet-build/runs/qa-acceptance-fence-20261113.

Real-datastore profile: all **76 methods compiled**, but Docker discovery failed
before ANY method executed (one setup error, zero skips). The five new real
datastore methods are NOT passed tests. Log:
audit-20261112/maven-acceptance-fence-datastore-20261113.log.
verification-summary.json contains the regenerated report totals. Legacy Node
tracked worktree/index remain clean and the cached source SHA is unchanged.
All existing source execution defaults remain OFF; deployed settings are unverified.

Behaviorally certified endpoint total for this pass: not established. Static
690 Java mappings / 785 Node declarations, including 69/69 consultation mappings,
are presence only, not behavioral certification.
No running Node/Java HTTP/socket comparison, TEST provider delivery, 100-user
load/soak or gateway rollout has been performed in this pass.

## Safe rollout / rollback

1. Keep migration, call, socket, timer and outbox execution OFF until the required
   TEST validations and human approval. Do not run Node and Java as simultaneous
   owners of the same calls.
2. Stop/drain older Java workers and in-flight calls before adopting this protocol.
   Old unversioned jobs/parents are NOT automatically upgraded, replayed or
   authorized; reconcile each against original Mongo, timers and delivery state.
3. Retirement markers intentionally have no automatic TTL while stale work can
   replay. Retention/compaction requires a reviewed reconciliation policy, not
   deleting all java:call-retired keys or guessing a short expiry.
4. Redis restart/loss/eviction can lose fences. Verify persistence/eviction and
   reconcile Mongo before resuming workers after loss. These changes do not
   create a distributed transaction across Mongo, Redis and Socket.IO.
5. Roll back traffic/ownership to the prior safe owner with Java work stopped.
   Do NOT roll back to a worker that ignores the new receipts/fences while old
   jobs are still active. No financial reversal or live data rewrite is needed
   for this local-only pass.

## Remaining core work

CallOpenService still performs opening/push work outside a durable opening
outbox; push/timer failure after Mongo initiation can strand that opening.
It deletes/writes the runtime hash before the Mongo claim; app-side error cleanup
can release a room-valued lock after a partial opening. Its delayed consultant
notification is in-process, and an already-initiated retry is a lifecycle no-op.
These are source-inspected Java gaps, not proven production incidents. A durable
opening design must preserve the original parties/attempt, source timings and
the existing Exotel uncertainty/receipt rules; never blindly retry a carrier POST.
This acceptance repair does NOT close those separate gaps. Per-client ACK retry,
actual Mongo/Redis execution, TEST end-to-end transport recovery and the broader
migration parity matrix still gate release.

## Reproduce (isolated fake configuration, never production)

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-acceptance-fence-20261113 `
  -LogFile audit-20261112/maven-acceptance-fence-transport-verified-20261113.log

# Requires an already working LOCAL Docker engine; missing engine is not a pass.
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-acceptance-fence-20261113 `
  -LogFile audit-20261112/maven-acceptance-fence-datastore-20261113.log
```
