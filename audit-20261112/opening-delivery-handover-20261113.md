# Durable call-opening delivery — 13 November 2026

IMPLEMENTED LOCALLY, execution defaults OFF. Full migration remains
NOT_CERTIFIED / NO-GO. See verification-summary.json for final report totals;
this document is not provider-delivery, datastore or human release sign-off.

## Source and trace

Cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1
(deployed SHA is not verified). Screen -> session booking / call-initiation
API or socket -> lifecycle guards -> CallOpenService -> waitlist/private outbox
-> worker admission -> pending cache -> FCM/VoIP or Exotel -> missed timer ->
two-party acceptance/billing. Node source call.js:835-925 sets the notification
order, seven-second consultant delay and 30/60-second initial ring clocks.

## Problem and replacement

The prior runtime deleted/recreated the room hash before its Mongo claim, dropped
boolean notification failures, used an in-process delayed task, and had no durable
opening handoff. A retry could lose its effects, conflict with a prior missed
attempt, or incorrectly recreate state. The staged preparation/admission work in
the preceding handovers was not itself a runtime fix.

The new runtime entry uses prepareReady ONLY. The parent claim and ready recovery
job commit in one proxied Mongo transaction. It does NOT invoke the old opener.
Existing staged HELD work is not automatically promoted and v1 receipts are not
inferred. This also changes dispatch to the gated outbox poll, not a promise that
notifications have reached a phone before the internal entry returns.

| Files | What changed |
|---|---|
| call/CallOpenService, CallRuntimeConfiguration | Single replacement entry using the transaction-proxied preparation store; internal correlation return, no Redis deletion or provider send |
| call/CallOpeningPreparationStore | Fresh ready work plus unchanged diagnostic HELD mode; exact original replay; committed missed-predecessor receipt captured privately |
| call/CallOpeningAdmissionStore | Current-claim and current-parent write fence for pending/clock transactions |
| call/CallOpeningRingStore | One pending ID/timestamp/checkpoint; clock intent, timer reservation and parent/private checkpoints in one transaction; revision repair retains original deadline |
| call/CallOpeningClockRepository | Atomic Redis absolute-remaining-time arm; preserves newer versions, rejects unknown clocks, no full-minute retry reset |
| call/AtomicCallOpeningRepository | Separate compare-and-delete for an exact retired committed missed predecessor; not a blind room delete |
| call/CallOpeningDeliveryService | Current authority checks; original-device success/revocation checkpoints; original sentAt; boolean failures retry; durable consultant delay; carrier and acceptance recovery |
| call/CallIntegrationOutboxService, CallIntegrationOutboxWorker | Opening dispatch, token-fenced completion/defer/retry; expected delay does not consume failure budget; invalid evidence and unknown carrier outcome need review |
| notification/PushNotificationService | Checked incoming FCM send with bounded Android lifetime and app-call APNs expiration |
| telephony/ExotelConsultationDialService | Attempt/party/SID-bound cache repair after a durable known SID; protect terminal/newer carrier bindings |
| call/CallOpeningPublicProjection, config/JacksonConfig, realtime/SocketEventPublisher | Remove only the v2 private opening anchor from HTTP/socket output; preserve original persisted documents, nulls, ObjectIds and dates |

The old algorithm is now LegacyCallOpenReference under src/test ONLY. Its older
tests are retained as historical reference checks, NOT evidence for the new
production entry. New entry/worker/delivery/ring/clock/projection/transport tests
exercise the replacement explicitly.

## Timing, retries and money

- Pending createdAt stays at FIRST admission. Once its creation/checkpoint commits,
  a TTL deletion does not recreate it or grant another 45 seconds. Acceptance
  authority is the bound parent/Redis attempt, not this short-lived cache.
- Immediate app notifications run in source order (user FCM/VoIP, consultant
  FCM/eligible VoIP), then commit the source missed-clock scheduling point.
- Delayed consultant notifications use a committed not-before date seven seconds
  after scheduling; the worker defers rather than sleeps. The missed deadline
  remains sixty seconds after the original scheduling point.
- False sends do not become success checkpoints. The first notification round
  still schedules the missed clock as Node does; retries reuse that clock and
  do not ring after its deadline. Only the original still-present device hashes
  are eligible. New devices do not inherit the old attempt's ring.
- Exotel has its own durable provider reservation. Known SID replay repairs only
  that binding. UNKNOWN submission is review-required and is never blindly POSTed
  again. An already-committed callback clock is inherited, not reset to 30 seconds.
- Redis accepted with Mongo initiated resumes the ORIGINAL second acceptor's
  guarded acceptance, not a new ring or an unproven completed-work acknowledgement.
- No refund or settlement formula changed. The user-approved scheduled
  cancellation is ONE atomic refund: booked minutes multiplied by session price.
  This remains distinct from support refund and scheduled missed/rejoin settlement.

## Verification and honest limits

Initial focused pass: 226 checks, zero failures/errors/skips. FINAL clean suite:
8,443 passed in 274 suites, zero failures/errors/skips (66 added local checks over the prior
8,377-test admission pass). Includes later transport/clock/projection regressions,
UNKNOWN carrier review and original consultant-device eligibility.
Actual report totals and separate datastore status are in verification-summary.json.
Final default log: maven-opening-delivery-releasecheck-20261113.log.
Final datastore log: maven-opening-delivery-datastore-20261113.log.
Build: C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-delivery-20261113.

The real-datastore preflight and FINAL profile compiled 91 methods but Docker
discovery failed before ANY test method executed: 0 executed methods, 1 setup
error, 0 skips. Five added real-datastore methods cover pending/checkpoint
rollback, clock/parent/private checkpoint rollback, actual Redis TTL replay/repair,
TTL cache loss and scoped predecessor cleanup. Compilation or Lua text inspection
is NOT proof those tests passed. The FINAL profile status must remain visible.

Default tests use fake settings/stores/transports, not production credentials.
External notifications remain at-least-once: a process can die between provider
success and a checkpoint; a previously in-flight send cannot be recalled. Generic
stale outbox recovery is five minutes, not immediate failover. An incoming payload
whose original sentAt is old is not made fresh to hide that delay. An uncertain
carrier POST still requires reconciliation/operator review, not an automatic redial.

## Remaining release gates

1. Execute real replica-set Mongo/Redis tests with a working LOCAL Docker engine.
2. Running Node-vs-Java HTTP and Socket.IO diff, including opening API response
   timing, null/date/ID output and private-anchor removal at actual boundaries.
   Shared-database Node reads also need verification: Java filtering does not
   change the unmodified Node serializers or prove their handling of new metadata.
3. TEST provider delivery, killed/background-device behavior, callback-before-POST,
   provider-success/checkpoint-crash, terminal/acceptance races and lost Redis keys.
4. Source per-client join ACK retries (three attempts, 2500 ms) remain another
   real-time implementation/verification gap; checked room submission is not ACK.
5. TEST outbox/pending/timer indexes, schema/retention, Redis persistence/eviction,
   clock synchronization, five-minute recovery behavior and operational alerting.
6. 100-user load/soak and human money/call-ownership sign-off before any canary.

No Node source, live data/provider, execution default, gateway or deployment was
changed. Do not run old/new openers together, promote old HELD jobs, or roll a
different protocol over in-flight Java calls. Deployment/rollback needs quiesced
ownership, reconciliation of existing attempts/work and an approved runbook;
switching off a worker alone is not a safe refund/call rollback.

## Reproduce with fake process-scoped settings

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-delivery-20261113 `
  -LogFile audit-20261112/maven-opening-delivery-releasecheck-20261113.log
# Requires an already working local Docker engine; missing Docker is a failure.
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-delivery-20261113 `
  -LogFile audit-20261112/maven-opening-delivery-datastore-20261113.log
```
