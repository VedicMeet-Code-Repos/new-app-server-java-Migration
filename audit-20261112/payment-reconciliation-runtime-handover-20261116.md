# Reconciliation runtime handover — 16 November 2026

Status: runtime implementation and final clean regression complete locally.
Full migration remains NOT_CERTIFIED / NO-GO.
All execution switches remain OFF. No production/Node/git-state/secret changes.
The approved one-atomic-refund and terminal FAILED payment policies are unchanged.

## Evidence status

- Initial focused run: **147 passed, zero failures/errors/skips**; BUILD SUCCESS,
  1m12s. `maven-reconciliation-runtime-focused-20261116.log`.
- Follow-up worker run: **10 passed**, including an ACTUAL local owned Spring
  scheduler blocked in a synthetic provider while a separately invoked heartbeat
  renews. No provider HTTP, real Mongo or Redis involved. BUILD SUCCESS, 40s.
  `maven-reconciliation-worker-native-20261116.log`.
- FINAL CLEAN BUILD SUCCESS: **9,562 passed, zero failures/errors/skips, 314 suites**;
  490 main / 316 default-test source files compiled, 3m02s, finished
  16-Nov-2026 11:22:17 IST. `maven-reconciliation-runtime-verified-20261116.log`.
  Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-reconciliation-runtime-final-20261116`.
  The earlier 9,562 run preceded explicit background-failure/thread-name assertions;
  only this final clean result verifies the current test source.
- Real-datastore profile: **145 methods compiled; ZERO methods executed**. Docker
  bootstrap failed, **1 setup error, 0 skips**. No actual Redis renewal/failover,
  Mongo rollback/concurrency or provider proof claimed.
  `maven-reconciliation-runtime-datastore-20261116.log`; current XML totals in
  `verification-summary.json`. No agent main/test/config/fixture edits after final
  clean start; docs/reports only. Node tracked/staged diff remains clean.
- Cached Node origin/production independently rechecked:
  `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`; not verified deployed SHA. Existing
  source payload/decision fixtures are unchanged, not a running server comparison.

## Problem and end-to-end correction

The payment sweep performed blocking PhonePe/Paytm HTTP on Spring's shared
@Scheduled infrastructure. With call timer workers enabled, slow status requests
could delay unrelated scheduling. Its 240-second lock could also expire while a
50-row batch was still running. Startup only declared general cron ownership;
it had no concern-specific reviewed/readiness gate. A lost lease or shutdown
could be swallowed as an ordinary per-row error and continue to later work.

The user top-up/API/provider flow is unchanged. Only the background path changes:
pending order -> dedicated Java cron worker -> reviewed ownership/configuration
-> source-name Redis lease -> original candidate retry CAS -> provider poll/proof
-> financial CAS transaction -> existing Meta claim/send. Other crons, Socket.IO,
consultation timers, receipts/invoices and HTTP response contracts are unchanged.

## Files and behavior

- `PaymentReconciliationWorker`: owns a single-thread Spring task scheduler with
  source-compatible configurable five-minute cron, Asia/Kolkata. No @Scheduled or
  @EnableScheduling, no shared scheduler or unbounded async submission. Local
  single-flight skips overlap; a bounded/redacted failed sweep cannot suppress
  later cron triggers. Independent daemon heartbeat executor, guarded startup,
  cancellation and bounded shutdown. Warns if active work is not drained.
- `CronScheduler`: no payment dependency or trigger remains. Recharge-offer job
  and its original lock/cadence are retained and tested. Payment lock tests moved
  to the owned worker/lease tests, not removed to hide a failure.
- `PaymentReconciliationSafetyGuard`: reconciliation + cron + migration writes,
  exact Java cron/concern owners, review approval and BOTH configured status
  adapters required. No resources start before these checks. Configuration
  readiness performs NO provider request and is not proof credentials work.
- `PaymentReconciliationLease`: exact `cron:lock:pending-meta-purchase-worker`,
  fresh token, default source TTL3600s, bounded override 30..3600. Independent
  heartbeat every TTL/3, original-token release. Local monotonic validity starts
  BEFORE Redis IO and reserves up to one second margin. Delayed acquire/renew,
  missing/replaced/persistent key, interruption, stop or Redis/heartbeat error
  permanently closes admission for this sweep. A later run needs a NEW lease.
- `RedisLock` / `RedisLockImpl`: additive compare-token + positive-PTTL + EXPIRE
  Lua renewal; it cannot recreate an absent key or extend a successor/persistent
  key. Existing SET NX EX and compare-delete APIs for other jobs are unchanged.
- `ReconciliationExecution`, `PaymentReconciliationService`: admission around
  query, per-row claim, each PSP/fallback response, failure/confirm and Meta steps.
  Stop exceptions escape catch/continue and catch/return. Ordinary row failures
  still continue like Node; lease loss does not consume another row.
- `ReconciliationStore`, `MongoReconciliationStore`,
  `VerifiedPaymentConfirmationService`: managed confirmation retains its execution
  admission through the SECOND provider lookup and checks it before entering the
  financial transaction. Original financial snapshot and transaction CAS remain
  authoritative. Old no-admission overloads remain source-test/internal seams;
  the only scheduled production caller uses the managed overload, verified by
  current main-source call search and tests.
- PhonePe/Paytm adapters: expose configuration-only status readiness; Paytm status
  does not require initiate/callback configuration. No extra HTTP at startup.
- application.yml / `.env.example` / QA runner: blank dedicated owner, review flag
  default false, source TTL default3600. QA forces the new review flag OFF too.

## Safety boundaries — do not overstate the lease

This is single-Redis cooperative admission, NOT a global financial lock or a new
Redlock deployment. A Redis failover/process pause or gap between a check and a
Mongo write can still allow overlap. Atomic financial/idempotency checks remain
necessary. Java configuration does NOT stop Node's old unfenced worker. Explicit
exclusive owner review and actual Node drain/handoff are mandatory.

Already-issued provider calls and Mongo transactions cannot be recalled by losing
a lease. A known lost/closed lease blocks subsequent steps, not past IO. Unknown
Meta outcomes retain the source claim-before-send marker; never reset it or replay
money just because an analytics send was interrupted. Exactly-once Meta delivery
and automatic exhausted-retry/late-success repair are NOT implemented by this pass.

Gateway HTTP currently has 10s connect / 30s request timeouts; Redis has 2s connect/
operation timeout in application.yml. Worker shutdown waits up to 20s plus bounded
heartbeat shutdown, so it may return while a request has not finished. Such a
worker is NOT drained; do not transfer ownership based only on a completed shutdown
callback/flag. Reconcile outcomes and confirm termination/lock state first. Crashed
workers may retain the source one-hour lease until TTL expiry; don't blindly DEL it.

No Mongo schema, index, balance, ledger, Redis billing TTL or customer API change is
introduced here. Lease key is a cron key, never waitlist._id/threadId/call clocks.

## Activation and rollback — not performed

Existing payment-reconciliation/cron/global-write switches remain false. New
`PAYMENT_RECONCILIATION_REVIEW_APPROVED=false`,
`VEDICMEET_OWNERSHIP_PAYMENT_RECONCILIATION=` and
`PAYMENT_RECONCILIATION_LEASE_SECONDS=3600` flow through application.yml / @Value.
General `VEDICMEET_OWNERSHIP_CRON=java` is also required when activating. Defaults
are not permission to enable anything. Config is immutable for a running bean;
changing an external env value alone does not revoke an existing execution.

Before activation: real TEST Redis scripts/restarts and Mongo rollback/concurrency;
real provider timeouts/credentials/status fixtures; unique order index; Node/Java
cron owner handoff, batch duration and budget-exhaustion/late-success alerts; call
timer latency under simultaneous polling and 100-user load/soak; human review and
canary/drain. No provider or secret-injection path was validated here.

Rollback: stop new sweep routing/ownership, close admission, wait for and reconcile
in-flight provider/financial/Meta results, confirm the old owner is stopped/drained,
then coordinate the next owner. Do not delete a foreign lease, reset retry counts,
clear Meta markers, automatically reopen failed orders or recredit/refund blindly.

## Reproduce locally

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-reconciliation-runtime-final-20261116 `
  -LogFile audit-20261112/maven-reconciliation-runtime-local-rerun.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-reconciliation-runtime-final-20261116 `
  -LogFile audit-20261112/maven-reconciliation-runtime-datastore-rerun.log
```

Use Java root and existing isolated Maven cache. Runner supplies fake process-only
settings/closed-loopback DB ports and keeps execution OFF; no actual .env import.
Datastore mode requires LOCAL Docker and synthetic Testcontainers. Missing Docker
is setup failure, not passing integration proof. Never point this at shared data.

## Still open across the full objective

Actual Node/Java/provider/mobile/DB contract and recovery proof, Redis failover and
real lease scripts, wider cron/runtime parity, ambiguous legacy gateways, retry-
exhaustion/late-success operations, durable Meta recovery, remaining route/features
and full load/canary/cutover gates. The 100% functional-parity goal remains active.
Next concrete API targets are the active cached mobile bank/PAN request-history
and order-follow-up callers. Source refs/alias/helper caveats are recorded in
next-surface-review-20261113.md; do not port debug/destructive endpoints blindly.

Design reference checked for this pass: [Redis distributed locking documentation](https://redis.io/docs/latest/develop/clients/patterns/distributed-locks/).
It supports token-bound extension/release and states validity/failover limitations;
it does not certify this deployment. VedicMeet behavior comes from cached source.
