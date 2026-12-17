# Durable call-opening preparation — staged foundation, 13 November 2026

Historical v1 preparation pass. Current v2 stores the full plan privately and
adds admission proof; see opening-admission-handover-20261113.md and section 33.
The original runtime opening/delivery remains unwired to those new components.

This is NOT an end-to-end call-opening fix and is NOT wired to the existing
opening entry or outbox worker. Runtime opening/delivery behavior is unchanged.
The full migration remains NOT_CERTIFIED / NO-GO; all execution defaults stay OFF.

## Source and trace

Cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
not independently verified deployment state:
user/consultant booking -> lifecycle guards -> CallManager.initiateCall ->
waitlist/session record -> Redis room hash/pending initiation ->
FCM/VoIP or Exotel -> missed-call timer.
Payload object literals: utils/classes/call.js:705 and :717.

Current Java: lifecycle guards -> CallOpenService -> MongoRedisCallRuntimeStore.
The old entry still writes/deletes Redis before Mongo claim, persists pending
initiation separately and delays consultant delivery in-process. An already
initiated retry is a lifecycle no-op. Those runtime gaps are still open.

## Implemented foundation

- CallOpeningPreparationStore: a SINGLE Mongo transaction serializes competing
  preparations for BOTH parties; validates original parent/party/mode/courier;
  claims waiting/missed -> initiated with an original Java attempt; records the
  immutable payload/audience plan and digest-bound HELD recovery work.
- Per-party FENCE documents reuse the existing private Java integration-outbox
  collection and its unique _id. No new collection or public user/consultant
  bookkeeping field is introduced. Both FENCE and HELD are unclaimable by the
  current worker's status filter.
- Exact replays preserve attempt, dates, payloads and audience; they require the
  original matching work, not a reconstructed receipt. A missed retry requires
  reconciliation of any prior plan/work, not merely a COMPLETED label.
- CallOpeningPayloads: source-shaped user/consultant data, string autoAccept,
  Exotel audio-as-chat, name/image fallbacks, absent versus explicit-null userId.
  Device audience stores scoped fingerprints only, not duplicate raw tokens.
- tools/generate-call-opening-payload-fixtures.cjs reads two object literals from
  the pinned Git object and evaluates ONLY those expressions with synthetic
  actors/time in a short-lived context. It never boots Node, reads configuration
  or connects to providers/datastores. Sixty generated cases cover both payloads.

There is NO Redis hash/lock, pending-call record, clock, socket, FCM/VoIP or
carrier effect in preparation. Upstream auth/balance/availability/reachability
guards remain mandatory when the replacement is wired. This store is not a new
public authorization boundary or a replacement for those guards.

## Verification

FINAL clean isolated compile/test: **8,339 passed, zero failures/errors/skips,
265 suites** (127 additional local checks above the 8,212-test acceptance pass).
Final log: audit-20261112/maven-opening-preparation-verified-20261113.log.
Build: C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-preparation-20261113.
Focused source/preparation run: 121 passed before six further snapshot cases;
those six are included in the final full suite.

The real-datastore profile compiled all **79 methods**, then failed Docker
discovery before ANY executed (one setup error, zero skips). The three new
preparation methods are NOT passed rollback/concurrency verification. Log:
audit-20261112/maven-opening-preparation-datastore-20261113.log.
verification-summary.json has been regenerated from these actual reports.

The first focused run passed all 63 payload/audience checks,
but the 57 preparation checks failed during test setup: my synthetic ObjectIds
were 26 rather than 24 characters. The fixture IDs were corrected; validation
was NOT relaxed. Those setup errors are not production application defects.
The source extractor initially required a semicolon missing on the first
payload literal; its expression boundary was corrected before fixture capture.

New datastore tests cover transaction commit/replay with no ringing, held-insert
rollback of parent/attempt/fences and competing preparations sharing either
party. They require real local Mongo; a compiled test is not passed concurrency
proof. See the regenerated verification-summary.json for final actual totals.

## Critical next implementation work — do not skip or silently enable

1. Complete delivery/admission processor and original work/lease verification.
   Resolve only original still-authorized devices. Preserve source VoIP/FCM
   rules, source timings and Exotel's existing unknown-outcome/no-redial policy.
2. Store mutable execution fields SEPARATELY from the immutable digest-bound plan
   (e.g. an operation-ID-bound openingExecution record). Never append delivery
   dates/checkpoints to the original plan and invalidate its digest.
3. Add attempt-fenced Redis admission: no unconditional deletion or overwrite of
   accepted/rejoined/retired/replacement attempts. Keep consultant ownership
   fenced and do not release it after an uncertain carrier submission.
4. Create/bind short-lived callInitated only in admission/delivery, not during a
   potentially delayed preparation. Repair record/clock state using the original
   attempt and ring deadline; retries must not refresh a 60-second app ring.
   Preserve distinct carrier-phase timing and callbacks that beat POST return.
5. Make the 7-second consultant delay durable; add per-device delivery checkpoints,
   checked transport results, original deadline and current-parent checks.
6. Implement worker dispatch and token-fenced completion/retry/defer. Only then
   replace the old opening ENTRY AS A UNIT. Do NOT call prepare and then call
   legacy openCall: the legacy method would lose its claim and can delete runtime
   state. No manual bulk HELD -> PENDING activation.
7. Re-run local tests, REAL datastore races/rollback, running Node/Java contracts,
   TEST FCM/VoIP/Exotel recovery and 100-user load/soak. Per-client socket ACK retry
   is also still a separate real-time implementation/verification gap.
8. Before wiring, verify TEST outbox validators/indexes/retention allow the new
   HELD/FENCE records safely. Audit public waitlist/session projections: the full
   plan is internal (including audience fingerprints), and must be moved to
   private work storage or excluded from client API/socket documents. Do not
   silently add internal plan data to mobile contracts. Wire the Spring-proxied
   transaction bean; a manual new/self-invocation is not transaction proof.

The current runtime does not call this preparation store, so no production
opening ownership, wallet/refund logic, clients or provider behavior changed.
Do not declare call-opening durability or full migration complete from this
foundation. Stop/drain older workers before any eventual reviewed TEST cutover.

## Reproduce (isolated fake settings only)

```powershell
node tools/generate-call-opening-payload-fixtures.cjs
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-preparation-20261113 `
  -LogFile audit-20261112/maven-opening-preparation-verified-20261113.log
# Needs an already working LOCAL Docker engine; missing Docker is a failed setup.
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-preparation-20261113 `
  -LogFile audit-20261112/maven-opening-preparation-datastore-20261113.log
```
