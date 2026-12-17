# Opening admission and private plan — 13 November 2026

INTEGRATION IN PROGRESS. These components are not yet called by the opening entry
or worker. HELD work is not automatically promoted. This is NOT an end-to-end
opening recovery fix, mobile/provider delivery proof or production approval.

## Trace and evidence

Cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1.
Legacy runtime/deployed SHA is not independently verified.
Booking -> lifecycle guards -> opening -> waitlist -> Redis hash/pending record ->
FCM/VoIP or Exotel -> missed clock -> acceptance/billing.
Node source payloads remain captured from call.js:705/:717.

Previous preparation work is genuine progress, but its full plan in session_info
could leak through generic waitlist serializers once wired. Its next phase also
needed an original admission time instead of a fresh timestamp on each retry.

## Implemented this pass

- CallOpeningPreparationStore now writes policy call-opening-preparation-v2.
  Full payload/audience/quote plans live ONLY in private outbox work.plan.
  The session holds a small ID/policy/attempt/digest anchor, not device fingerprints
  or notification payloads. v1 HELD records are not silently upgraded.
- CallOpeningEvidence verifies the immutable private work independently, then its
  parent anchor/parties/attempt/quote. Tampered work is review-required, not an
  already-finished/superseded success. Older/replaced calls are never re-ringed.
- CallOpeningAdmissionStore.begin uses the CURRENT worker claim, a Mongo write
  fence and one transaction to pin an admission ID, time and reserved pending ID
  to BOTH parent proof and private work checkpoint. Replays reuse that exact time;
  missing/changed checkpoints are not reconstructed. This needs a Spring proxy.
- CallOpeningAdmissionEvidence defensively copies time, binds operation/parties/
  attempt/plan and redacts toString. Its runtime token also binds admission time.
- AtomicCallOpeningRepository returns phase AND hash evidence from ONE Lua call.
  It never DELs a hash, adopts a foreign/unknown same-room lease, overwrites
  accepted/rejoined/retired/replacement state or refreshes a valid hash's lifetime.
  A new hash/lease/proof expires at the ORIGINAL admission plus four hours.
  Missing keys do not authorize resurrection past the retirement marker.
- CallOpeningPayloads.atAdmission materializes sentAt using FIRST committed
  admission, not queue-preparation time or retry time. It preserves other source
  fields and never mutates the immutable template.

No pending record, missed/duration clock, provider call or notification is created
by these components. The pending ID is reserved only. No money/refund calculation,
legacy Node source, gate default or deployed setting was changed.

## Verification

FINAL clean isolated compile/test: **8,377 passed, zero failures/errors/skips,
267 suites** (38 additional local checks above the preceding 8,339-test pass).
Log: audit-20261112/maven-opening-admission-verified-20261113.log.
Build: C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-admission-20261113.
Focused checks: 163 passed before two added sentAt materialization cases, which
are included in the FINAL full suite. Lua text assertions are command contracts,
NOT actual Redis execution.

Preflight and final real-datastore profiles compiled **86 methods**, then failed
Docker discovery BEFORE any executed (one setup error, zero skips). The seven
new datastore methods are NOT passed integration proof. Final log:
audit-20261112/maven-opening-admission-datastore-20261113.log.
verification-summary.json has been regenerated from actual final reports.
No endpoint total is behaviorally certified by these checks. Node tracked
worktree/index remain clean; existing source execution defaults stay OFF.

Real-datastore cases include admission replay, Mongo rollback, stale worker claim,
runtime partial/accepted preservation, retirement, unknown/foreign leases,
absolute expiry and concurrent admission writers. They require a working local
Docker engine; compilation is not proof they passed. See verification-summary.json
after the final default/profile runs for actual report totals.

## Still required — keep full migration goal open

1. Integrate pending-record and ORIGINAL missed-clock intent/arming/recovery.
   Resolve the legacy short-lived pending-record/60-second ring interaction
   explicitly; do not fake createdAt or refresh deadlines to hide it.
2. Implement per-device FCM/VoIP checkpoints and check actual boolean transport
   results (the old adapter discards them). Keep original still-authorized
   audience, source consultant VoIP conditions, app/PSTN branching and TTLs.
3. Preserve Exotel's carrier-phase timing and callbacks that beat POST return.
   Unknown carrier outcomes must never release ownership for a blind redial.
4. Make consultant delay durable; defer rather than sleep in a worker/JVM task.
5. Re-read Mongo authority after Redis before any delivery. ACCEPTED Redis with
   Mongo still initiated must defer or use proof-bound acceptance recovery;
   it is not permission to re-ring OR blindly acknowledge opening complete.
6. Wire dispatch, token-fenced completion/retry/defer and the opening entry AS ONE
   reviewed replacement. Never chain preparation into the old openCall.
   Never manually promote HELD work or combine old/new opening workers.
7. Verify public projections still preserve contracts for the minimal internal
   anchor, TEST outbox schema/index/retention and Redis persistence/eviction.
8. Execute REAL datastore tests, Node/Java HTTP/socket comparisons, TEST provider
   delivery/recovery and 100-user load/soak. Node's per-client ACK retry remains
   another real-time implementation/verification gap.
9. Integrate legitimate missed retry/predecessor cleanup. A retired prior attempt
   can leave a terminal Redis hash for the SAME waitlist ID. The new admission
   correctly refuses a different attempt instead of deleting it. Require original
   committed terminal/retirement and party/attempt evidence for scoped cleanup;
   never override CONFLICT with room-only DEL or release an unknown same-room
   consultant lease. Then admit the new attempt. This liveness path is NOT done.

The current runtime opening path therefore remains unchanged and its known
durability gap is NOT closed. Existing execution defaults remain OFF. There is
no approved production rollout or automatic migration of older receipts/jobs.

## Reproduce (isolated fake settings only)

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-admission-20261113 `
  -LogFile audit-20261112/maven-opening-admission-verified-20261113.log
# Requires an already working LOCAL Docker engine.
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-admission-20261113 `
  -LogFile audit-20261112/maven-opening-admission-datastore-20261113.log
```
