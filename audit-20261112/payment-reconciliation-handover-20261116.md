# Pending-payment reconciliation handover — 16 November 2026

Status: bounded reconciliation corrections implemented and clean-tested locally.
Full migration remains NOT_CERTIFIED / NO-GO. Execution switches remain OFF.
This pass does not change the approved single atomic scheduled-cancel refund or
authorize reopening failed payment attempts. No Node, git state or production edit.

## Evidence

- Focused compile/test: **97 passed, 0 failures/errors/skips**, six suites;
  `maven-reconciliation-focused-20261116.log`, BUILD SUCCESS, 1m08s.
- FINAL CLEAN BUILD SUCCESS: **9,506 passed, 0 failures/errors/skips, 309 suites**;
  486 main / 311 default-test source files compiled, 2m52s, completed
  16-Nov-2026 10:57:58 IST. `maven-reconciliation-final-verified-20261116.log`.
  Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-reconciliation-final-20261116`.
- The expanded **141-method** datastore class compiled, then Docker setup failed
  BEFORE ANY method executed: **1 setup error, 0 skips**. No real Mongo rollback,
  parallel-write or Redis-Lua execution success claimed. Evidence:
  `maven-reconciliation-final-datastore-20261116.log`; actual report totals in
  `verification-summary.json`. Local green tests do not replace this runtime gate.
- No agent main/test/config/fixture edits occurred after final clean start. Node
  tracked/staged diffs remain clean. No production/provider/secret/git-state change.
- Static inventory remains 706 Java mappings / 785 Node route declarations over
  415 immutable source files, consultation presence 69/69; not semantic parity.
- Generator executed actual cached production
  `735a12d3fe1001453d4e97cc58448fa77a7cd2f1` worker functions with synthetic model,
  provider, logger and analytics seams: 8 PhonePe mappings, 10 Paytm mappings,
  10 decision/dispatch traces and the actual query/sort/limit. Not a running Node
  server, deployed SHA confirmation, provider request or live database comparison.

## What was wrong

1. PhonePe's status-details adapter can return `available=false` with a FAILED enum
   for an HTTP-level rejection. Reconciliation used only that enum, confusing
   transport/configuration failure with an explicit failed payment and potentially
   writing terminal FAILED. Such unavailable results now become ERROR, not failure.
2. Retry increments were ID-only. A batch fetched earlier could consume a changed
   or completed row's retry budget. Failure and Meta updates had incomplete
   financial binding, and successful confirmation recaptured the candidate after
   the first provider lookup. These now retain original financial authority.
3. Java used a different distributed cron key from cached Node. Both could run
   because they acquired different locks. The literal job name now matches Node.
4. Meta's user identifier added an email fallback that is absent from the source
   worker. It now uses the source phone-or-user-ID selection.

## Source behavior retained

Select INITIATED + meta not fired + numeric retry count <10; PhonePe/Paytm or
blank/missing legacy gateway with non-Razorpay-style order ID; oldest first, 50
maximum. Increment before polling; dispatch known gateway only, unknown legacy
PhonePe then Paytm after inconclusive outcomes. Pending/error remains pending;
explicit failure stays terminal. No automatic reopening, new Razorpay poll or
completed/failed-order scan is added. Source processed count means handled rows,
NOT number of successful wallet credits.

Successful confirmation still performs fresh authenticated provider verification
and the existing transactional credit/reward/recharge CAS. The original candidate
now survives both polls and unique-order lookup. Unknown legacy gateways still
fail closed at financial verification; no guessed gateway backfill is authorized.
Source fallback traces are not proof that all legacy ambiguous rows can be credited.

Node's Meta claim-before-send behavior remains. This is an at-most-once send
attempt marker, NOT guaranteed external delivery; an uncertain/failed send is not
blindly replayed. Disabled publisher does not burn a claim. Lost analytics after
credit, retry-budget exhaustion and late-success review remain operations/design
work, not silently solved by this patch.

## End-to-end and file changes

Same user top-up/create flow -> provider/app/internal confirmation OR five-minute
pending sweep -> atomic selected-candidate retry claim -> provider status ->
pending/error no credit; failure snapshot/count CAS; success candidate-bound fresh
provider proof -> shared Mongo credit/ledger/coupons/recharge transaction -> fresh
Meta flag and financial/status-bound claim -> separate Meta transport. No new HTTP,
mobile DTO, push, Socket.IO, timer mutation or invoice path is introduced.

- `PaymentReconciliationService`: deep-copy selected candidate before IO; stop on
  lost retry-CAS; pass original authority to failure/confirmation/Meta seams;
  Locale.ROOT gateway selection, preserve fallback and source policy.
- `ReconciliationStore`: candidate-bound polling/failure/confirm/Meta contracts.
- `MongoReconciliationStore`: one retry increment with exact observed count and
  full financial/INITIATED/meta/gateway eligibility; failure requires claimed count
  + original financial fields; Meta requires completed + unchanged finances;
  null/unavailable status is ERROR; source phone-or-ID Meta identity.
- `VerifiedPaymentConfirmationService`: candidate overload rejects changed row,
  owner, amount, coins, gateway, currency or ID before fresh provider IO, and passes
  the original snapshot to transactional confirm; does not recapture after polling.
- `CronScheduler`: `pending-meta-purchase-worker` yields the actual Node lock key
  `cron:lock:pending-meta-purchase-worker`. Existing five-minute schedule/gates
  retained. Matching a key is NOT reviewed mixed-runtime ownership or TTL renewal.
- New driver/fixture tests, stronger wiring/confirmation tests, source corpus and
  six real-datastore profile cases. No legacy application execution or edits.

Malformed negative/fractional retry counts and noncanonical IDs are held, not
treated as source-valid candidates. Compare/import such data under review rather
than resetting retries or changing gateway/amounts automatically. Existing missing
retry fields remain excluded by the source query; no silent zero-default backfill.

## Release gates and rollback

Dedicated reconciliation, cron, global writes and provider execution defaults
remain false. No deployment settings, real provider credentials or production
ownership were inspected/changed. Actual TEST datastore/provider/mobile comparison,
unique order index proof, single-owner routing and reviewed batch timing are needed.

Still open: scheduler isolation from call timers; lease renewal and long-batch
ownership; legacy ambiguous gateway handling; alert/review for exhausted retries,
transport outage and late successful provider payments; durable Meta recovery;
full migration contracts, load/soak, human sign-off and canary/cutover. Matching
Node's terminal FAILED is the current policy, not proof that a late PSP success
cannot occur. No refund/recredit or automatic failed-order reopening is introduced.

For rollback: stop new reconciliation ownership, wait for/inspect in-flight polls,
reconcile any completed wallet/ledger/analytics effects, then hand off. Do not
decrement/reset shared retry counts, clear Meta flags or replay money blindly.
The corrected Node lock name also requires a coordinated owner rollout; Node's
older unfenced writes are not made safe by Java's CAS.

## Reproduce (synthetic/local only)

```powershell
node tools/generate-reconciliation-fixtures.cjs
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-reconciliation-final-20261116 `
  -LogFile audit-20261112/maven-reconciliation-local-rerun.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-reconciliation-final-20261116 `
  -LogFile audit-20261112/maven-reconciliation-datastore-rerun.log
```

Run from Java root with the existing isolated Maven cache; runner supplies only
fake process-scoped configuration/closed loopback dependencies and keeps execution
OFF. Datastore profile needs local Docker; failure before methods is not success.
Do not generate/edit source/fixtures during Maven. See the receipt/recharge
handovers for disabled local startup, separate activation and money recovery gates.
