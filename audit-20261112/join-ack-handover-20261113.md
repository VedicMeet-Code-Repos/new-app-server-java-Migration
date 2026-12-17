# Durable join ACK delivery — 13 November 2026

Local implementation and verification only. Default execution gates remain OFF;
full migration is NOT_CERTIFIED / NO-GO. Read verification-summary.json for the
FINAL actual suite totals and separate datastore failure. No production approval.

## Evidence and flow

Cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
call.js:335-408 and :1740-1801 (deployed SHA not independently checked).
Mobile accept -> CallAcceptService -> Mongo progress/recovery receipt ->
CALL_JOIN_DELIVERY job -> Java room ACK coordinator -> connected participant
devices -> bounded outcome -> token-fenced durable checkpoint.

The mobile payload stays waitlistId, roomId (CHAT THREAD, not waitlist ID), channel
and the existing misspelling accessbilities. No internal lease/protocol fields are
added to the event. Authenticated participant room membership is checked.

## Why this was needed

The prior checked publisher proved only Socket.IO/Redis submission, not a mobile
acknowledgement. A Redis listener is not a phone. Also an in-memory retry loop
alone could be lost after the recovery job was marked complete.

Node waits at most 2500 ms per room attempt, tries at most three times, and backs
off 250 then 500 ms. It requires NO timeout/error plus at least one status='ok'.
All expected replies with no OK stop immediately. An OK plus another timeout
must retry the WHOLE room. Empty rooms are not success. Late/duplicate replies
must not settle a different round. The implementation preserves these decisions.

## File-level changes

| Area | Change |
|---|---|
| call/CallJoinAuthority | Original Java-owned progress, parties, attempt, start and exact source join payload bind internal tickets; rechecked before retries/sends |
| call/CallJoinDeliveryStore | Parent fence + outbox enqueue in a Mongo transaction; deterministic initial-recovery child and JOIN_ENQUEUED checkpoint commit together; rejoin requests get fresh jobs |
| call/CallJoinDeliveryService | Async ACK consumption; completion follows actual bounded outcome, not mere admission; interrupted shutdown/executor work stays recoverable |
| realtime/JoinCallAckService | Room aggregation, per-client native ACKs, 2500-ms deadlines, source retry/backoff decisions, per-round IDs, Java-fleet request/reply aggregation |
| realtime/JoinAckTasks, JoinAckExecutors | Separate timer and bounded I/O work; no sleeps or one-thread-per-device loops; native callback timeout cleans up after the stricter application deadline |
| realtime/SocketEventPublisher, SocketRedisFanoutConfiguration | Durable join queue route, namespace attach/detach and dedicated ACK request/reply channels; ordinary non-call Node fanout unchanged |
| call/MongoRedisCallRuntimeStore, CallAcceptanceRecoveryService | Runtime uses durable child delivery; initial recovery delegates atomic receipt validation instead of treating JOIN_EMITTED as ACK proof |
| call/CallIntegrationOutboxWorker, CallIntegrationOutboxService | Async dispatch; consumer owns completion; this job alone has 30-second stale-claim recovery, other work retains five minutes |
| realtime/SocketIoConfig, application.yml, QA runner | New Java socket ownership approval defaults FALSE; call startup fails before binding if not approved; QA explicitly forces FALSE |
| call/CallOpeningPublicProjection | Join parent-fence metadata removed from Java public projections without modifying persisted documents |

An old JOIN_EMITTED marker without the new child receipt requires protocol review;
it is not automatically relabelled ACKED or silently upgraded. Invalid private
jobs require review. ACKED is not accepted as a status label with zero OK replies.
An old acceptance worker cannot enqueue delivery for replacement attempt B after
its original attempt A changes inside the transaction. Money/billing are untouched.

## Distributed ownership and rollout limit

The old Node socket:io:emit bridge CANNOT return mobile ACKs to Java. Therefore
JAVA_JOIN_ACK_OWNERSHIP_APPROVED defaults FALSE. It must not be enabled until
call participants' /app sockets are drained/routed onto this Java ACK protocol
and every participating Java listener has been validated. A mixed Node/Java
Socket.IO ACK fleet is NOT certified. No fallback silently claims Node clients
received or acknowledged a Java-owned call.

The new Redis channels are socket:java:join-ack:request and
socket:java:join-ack:reply. TEST Redis ACLs, subscriber readiness, failover and real
multi-instance behavior require verification. In-memory bus tests are not actual
Redis transport proof. Shared Mongo Node read projections remain a contract gate;
Java filtering does not change unmodified Node serializers.

Implementation resource bounds (NOT measured capacity claims): 512 origin flights,
2048 peer rounds, 128 connected clients per target room, 4-8 I/O threads with a
256-task queue and two timer threads. Overflow/interruption fails closed/retries;
it does not fall back to unacknowledged 'success'. TEST load/soak must validate them.

## Verification

Initial focused suite: 292 passed. Transport-focused suite: 92 passed, including
two ACTUAL loopback Engine.IO v4 / Socket.IO namespace event+ACK tests (OK and
explicit error), not merely mock assertions. They use a standalone Java server
and a JDK WebSocket protocol client, fake authority, loopback only, and no app
database/provider credentials. They are NOT a running Node/mobile comparison or
proof of production authentication/provider integration.

Virtual-time checks cover the source retry decisions, exact deadlines/backoffs,
multi-client partial replies, late/duplicate ACKs, foreign room membership,
replacement, shutdown, and Java-fleet replies arriving before PUBLISH returns.
Store/service checks cover current authority, atomic receipt intent, old protocol
review, claim loss, non-fabricated outcomes and async worker completion boundaries.

FINAL CLEAN default result: 8,489 passed, zero failures/errors/skips, 279 suites
(46 additional checks above the prior opening-delivery pass).
FINAL clean default log: maven-join-ack-final-20261113.log.
FINAL datastore log: maven-join-ack-datastore-20261113.log.
Build: C:/Users/tiwaris5/vedicmeet-build/runs/qa-join-ack-20261113.
Actual final counts are in verification-summary.json, not inferred from compilation.

Datastore preflight and FINAL profile compiled 94 methods but Docker discovery
failed before ANY method ran: 0 executed methods, 1 setup error, 0 skips.
Three added methods cover parent-fence rollback, child/checkpoint rollback and
30-second reclaim with stale-worker checkpoint rejection. They are not passed
transaction evidence until a real local Docker replica set/Redis run succeeds.

## Remaining parity/release gates

- Execute real Mongo/Redis transaction and ACK pubsub tests, process-loss and
  multi-instance failover, TEST device foreground/background/disconnect behavior.
- Node's already-accepted branch awaits ACK helpers before returning; this Java
  handler durably queues delivery rather than waiting on a phone. That response
  timing/waiter integration remains a parity gap, not claimed solved by payload
  equality. Source API/socket golden diff and client retry behavior are mandatory.
- Actual Node/Java/mobile end-to-end comparison, TEST provider calls and 100-user
  load/soak remain unexecuted. Static mapping presence is not endpoint certification.
- Review observability for NON_OK/TIMEOUT/NO_CLIENT_ACK, queue age, stale claims,
  clock synchronization, new Redis channel ACLs, ownership and draining runbook.

No Node source, live data/provider, wallet/refund/billing formula, gateway or
deployed setting was changed. Stop/rollback requires ownership drain and pending
job reconciliation, not merely killing a process or disabling a worker flag.

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-join-ack-20261113 `
  -LogFile audit-20261112/maven-join-ack-final-20261113.log
# Requires an already working LOCAL Docker engine.
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-join-ack-20261113 `
  -LogFile audit-20261112/maven-join-ack-datastore-20261113.log
```
