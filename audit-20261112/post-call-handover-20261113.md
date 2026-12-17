# Post-call reward and delivery parity — 13 November 2026

This is an implementation handover, not production approval. Use the latest
`verification-summary.json` and `AUDIT_REPORT.md` for executed counts and logs.
No Node source, live data/provider, gateway, credentials or execution flag was changed.

## Final observed verification

- CLEAN full build: **7,805 passed**, zero failures/errors/skips, **255 suites**;
  329 additional local checks above the preceding completion-delivery pass.
- Final log: `maven-post-call-verified-v3-20261113.log`; the earlier 7,797 and
  7,802 builds preceded the last inbox/isolation refinements.
- Real datastore profile: **68 methods compiled**, then Docker setup failed before
  ANY method ran: zero executed methods, one setup error. Evidence:
  `maven-post-call-datastore-v2-20261113.log`, canonical `verification-summary.json`.
- Node/Java running-server comparison, TEST-provider delivery and load/soak:
  **NOT_RUN**. No human/release approval is claimed. Full migration remains
  **NOT_CERTIFIED / NO-GO**.

## Source and end-to-end path

Authoritative comparison: cached local `Repos/new-app-server` Git object
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1` (`origin/production`), NOT a verified
deployed SHA. The older KT/notes and Java's previous tests are not authoritative
when they contradict this source.

Mobile call end/admin end/timeout/carrier completion -> bound Java settlement ->
completed waitlist plus required post-call receipt/outbox in the money transaction
-> outbox worker -> original-settlement/worker validation -> reward transaction
-> checkpointed wallet/coupon notifications -> analytics/chat summary -> completion.
Redis cleanup, leave events and next-call delivery remain the independent
original-completion pipeline from the preceding pass. The post-call worker does
not recalculate or replay the original consultation debit/consultant earning.

## Confirmed discrepancies

- Current Node `business-logics.js:atCallEndSendNotificationAndSendCoins` ignores
  `bookType` and `sessionType`: it credits `floor(callDuration / 60)` and writes a
  `wallet_add` ledger row for EVERY successful call completion, including a zero
  row at zero completed minutes. Java incorrectly retained historical fixed five/
  ten-coin rewards and excluded other session types.
- `tools/generate-post-call-fixtures.cjs` executes that actual pinned method with
  synthetic wallet/ledger/notification dependencies. It generated 252 cases
  (session/booking variants and second/minute boundaries), plus five actual pure
  notification templates. The old Java formula failed 131 of those 252 cases.
  The outdated four hand-written expectations were corrected because of this
  source evidence, not to hide an implementation failure.
- The previous reward helper checked only job ID + RUNNING, then wrote money
  before an unchecked completion-step update. It had no worker-token/Java-owner/
  original-attempt/settlement receipt check, and could report a reward even when
  its required money claim was missing. Missing user updates were not checked.
- Notification helpers ignored false transport results, checkpointed by job ID
  without worker token, and could use mutable waitlist coupon/thread data. Java
  also omitted coupon emoji/time-symbol content and incorrectly added a wallet
  push `type` where Node's Firebase helper defaults to the empty string.
- End-to-end inbox review found a further contract failure: raw `CALL_POST:...`
  string history IDs cannot be parsed by the existing Java `NotificationService`
  mark-read method (`new ObjectId(notificationId)`) or Node's ObjectId schema.
  Three command regressions first failed for ID type, recipient and job namespace.

## Financial and job protocol

`PostCallEvidence` canonicalizes all consumed snapshot fields (parties, room,
attempt, source completion/terminal receipt, quote time, amounts, actual debit,
duration, session/booking/coupon/thread data) plus policy version
`NODE_735a12d_POST_CALL_V1`. Dates are copied, numbers must be finite, duration/debit
nonnegative. A deterministic `CALL_POST:<sha256>` identity is stored on the
completed waitlist and in its outbox payload. This digest is NOT a credential or
authentication signature: authority comes from the matching committed Mongo row.
It prevents a changed queued payload being interpreted as the endorsed snapshot.

The original financial transaction must write `session_info.postCallId` and
`postCallPending:true` and enqueue the corresponding job. A missing parent receipt
write or required outbox insert aborts that transaction. The former unbound
`enqueuePostCallWork` entry point refuses execution.

Reward application is a separate transaction:

1. Write-fence the original job ID/Java owner/RUNNING worker token.
2. Check both queued and stored canonical snapshots against the completed row's
   Java owner, attempt, parties, original settlement receipt, post-call ID,
   end timestamp and financial duration. Write-fence that parent too.
3. CAS the reward step and `work.verifiedReward` under the same worker claim.
4. Require the recipient update to match exactly one user; write the source
   wallet-add ledger (session ID, duration in minutes, role/type/transfer fields).
5. Commit all reward/ledger/marker writes together. Ledger/user/claim failure
   propagates; a retry of an existing verified marker never moves money again.

A completed reward marker must have the matching recorded amount. Final delivery
also requires that committed marker/amount. The separately approved ONE atomic
scheduled cancellation refund remains unchanged; this does not authorize any
refund reversal or retroactive correction of previous balances.

### Legacy, altered or superseded work

Old room-only jobs and changed/missing receipt or recipient authority are NOT
automatically upgraded, re-credited, reversed or acknowledged as delivered. The
fenced worker records a review-required failure. Operators must reconcile the
original wallet/ledger/settlement first. A transient downstream/DB failure stays
retryable beyond eight attempts; successful money and submitted-device checkpoints
are retained. Stale-token failure handling cannot update a newer worker's lease.

## External effects and compatibility

- Per-device checkpoints use a SHA-256 token fingerprint, never the FCM token.
  Failed/disabled sends are not marked delivered. History upserts use deterministic
  ObjectIds in receipt-fenced transactions, preventing duplicate rows after retry
  while preserving inbox mark-read compatibility. The ObjectId is an opaque stable
  hash; notification event time remains `createdAt`, not decoded ID bits.
  Receiver/role and notice-key namespace must match the original job/participants.
  A verified committed reward is required before truthful wallet history is saved.
  History is persisted independently BEFORE transport attempts, so one invalid FCM
  token cannot suppress the inbox row. A post-history/pre-checkpoint crash still
  upserts the same row. This does not claim exactly-once provider delivery.
- Known provider failures are isolated per device and across analytics/chat work:
  one bad consultant token cannot suppress the user's independent wallet history,
  other-device pushes or chat summary. Successful steps checkpoint; failed sends
  remain pending and the job is not acknowledged complete. Authority/lease/database
  failures are NOT treated as optional provider failures and stop work immediately.
- Wallet/coupon messages, spaces, data and source emoji match the pinned templates.
  Wallet Firebase `type` is absent/empty; coupons explicitly use `user`. Only the
  first of each coupon pair is saved to history, as in Node. A positive reward is
  notified for every session type; zero reward still has its source ledger row but
  does not produce an added-coins notification.
- First/second consultation count is selected on the first post-call delivery
  attempt and checkpointed, so retry does not repeatedly re-select eligibility.
  This is NOT an exact reconstruction of Node's original timing under queue backlog.
  Original receipt/coupon/thread/financial end data stay fixed. Analytics uses the
  source phone identity and event classification; chat summary uses the original
  end, not retry time, and a failed/unconfirmed response stays pending.
- Unconfigured analytics or missing identity is an incomplete delivery, not a
  successful silent skip. It can leave the job pending, but never reruns the
  already-committed settlement or reward. Provider readiness is a release gate.
- No mobile request/header or HTTP-200 logical-failure convention changes. New
  internal post-call fields are filtered from the live-event full-row payload.
  Full running-server/read-surface contract comparisons remain required.

External delivery remains at-least-once: a crash after provider submission but
before checkpoint may repeat a push/analytics/chat request. It is not proof of
mobile receipt or exactly-once provider execution. Independent completion/post-call
jobs may interleave; identical Node notification order/latency is not promised.

## File-by-file review

All Java paths are under `src/main/java/com/vedicmeet/appserver`.

| File | Change |
|---|---|
| `call/PostCallEvidence.java` | Canonical policy/quote/receipt-bound identity and review-required errors |
| `call/CallPostCallStore.java` | Stored job and parent authority, worker/parent WRITE fences, atomic reward marker, notification history and finish |
| `call/CallPostCallMoneyService.java` | Actual Node formula, conditional matched-user update and source ledger in one reward transaction |
| `call/MongoRedisCallCompletionStore.java` | Required post-call parent receipt and bound outbox in original settlement; reject old unbound helper |
| `call/CallPostProcessingService.java` | Fenced canonical data, per-device retry checkpoints, fixed coupon selection, real delivery failure handling |
| `call/PostCallNotificationTemplates.java` | Source wallet/coupon content and Firebase type defaults |
| `call/CallIntegrationOutboxService.java` | Return the exact current claimed row for validation |
| `call/CallIntegrationOutboxWorker.java` | Post-call token-fenced ACK/retry, review-required failures, no eight-attempt abandonment for transient post-call work |
| `call/CallCompletionEffectsService.java` | Filter new internal post-call metadata from the live-event payload |
| `tools/generate-post-call-fixtures.cjs` and fixture | Actual pinned Node reward/template oracle, not a rewritten expected formula |

New tests cover payload/policy tampering, owner/attempt/party/receipt/time changes,
stale leases, missing/invalid reward receipts, required producer write failure,
zero/duplicate/lost money claims, missing users/ledger failures, template parity,
false push/chat results, per-device retry, original coupon data and worker routing.
Four added datastore tests target actual reward idempotency, ledger-fault rollback,
stale-worker refusal and concurrent duplicate execution. Compiling them is not
executing Mongo transactions; see the final audit outcome.

The inbox follow-up adds actual existing `NotificationService.markRead` composition
coverage with command mocks, plus a fifth datastore case that writes the same notice
twice and marks its ObjectId read through the actual service against real Mongo.
The first identity regressions are in `maven-post-call-notice-red-20261113.log`.
Other notification writers and already-existing legacy string-ID history are not
silently bulk-migrated by this scoped correction; they remain part of the wider
notification/read-surface parity audit.

An additional isolation regression (`maven-post-call-isolation-red-20261113.log`)
first failed because the initial sequential false-push handling blocked the user's
wallet history and independent summary work. The corrected implementation collects
only known transport failures while continuing separately fenced provider steps;
it still propagates money/receipt/lease/history-DB failures. Tests retain the
no-false-checkpoint assertions and now also require independent work to progress.

## Run / rollback / remaining gates

From this Java project, with fake process-scoped settings and no `.env` import:

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-post-call-20261113 `
  -LogFile audit-20261112/maven-post-call-verified-v3-20261113.log
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-post-call-20261113 `
  -LogFile audit-20261112/maven-post-call-datastore-v2-20261113.log
```

Keep execution defaults OFF. Before enabling these jobs, stop/drain older Java
workers: they do not understand or enforce this receipt protocol and must NOT
share the queue during a mixed-version rollout. A new guard cannot constrain an
old worker that ignores it. Do not downgrade over new pending jobs or delete
receipts/ledgers to clear errors. Reconcile legacy jobs explicitly; never blindly
replay them with the new reward formula. Sticky Node/Java call ownership remains
mandatory too. No production cutover, rollback or live money operation occurred.

Remaining full-goal work includes failed-job operator workflows, full opening/
unknown-commit/acceptance/carrier/runtime recovery, availability epochs, TTL/model/
index parity, wider mobile/admin/payment/media verification, actual Node/Java
HTTP/socket comparison, real datastores/providers and production-like load/soak.
Local oracles/modelled tests do not establish complete functional parity.
