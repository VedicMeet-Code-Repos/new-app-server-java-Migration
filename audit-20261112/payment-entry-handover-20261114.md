# Provider-bound payment confirmation — 14 November 2026

Status: implementation increment, NOT production approval or full migration completion.
Source of truth: cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1;
not verified as the currently deployed SHA. Legacy code and git state were not changed.

## What was wrong

The mobile confirmation path could claim an INITIATED payment using a caller's
orderId/paymentId without asking its provider whether the correct amount was paid.
PhonePe/Paytm callbacks and reconciliation performed only coarse status checks.
They lacked the amount/currency binding and immutable-row authority already added
to the internal-worker adapter. An atomic claim prevents double credit; it does
NOT establish that a payment actually happened.

Reconciliation also updated FAILED by _id alone, allowing a delayed failure to
overwrite a concurrent completion. Its analytics claim did not require a completed
transaction. Both driver filters are now state guarded.

## Flow and changes by responsibility

Mobile PaymentScreen/SDK -> /v2/v1/payment/confirm -> authenticated actor -> unique
stored transaction -> provider proof -> unchanged shared transactional
INITIATED-to-COMPLETED CAS -> wallet + ledger + recharge rewards.

- `MobilePaymentController` now calls `VerifiedPaymentConfirmationService.mobile`.
  The actor ID comes from authentication, never the submitted userId. HTTP200
  success/error envelopes and required orderId/paymentId remain unchanged.
- `GatewayService` supplies an explicit callback gateway. `MongoGatewayStore`
  delegates to the verified facade; its old two-argument fallback fails closed.
  Existing event/checksum/coarse status verification remains an earlier boundary.
  This currently performs a second status request; that cost is explicit, not a
  claim that the first boolean is financial proof.
- `MongoReconciliationStore` uses the same verified facade and payer binding.
  Failure writes only match INITIATED; analytics claims only match COMPLETED/paid.
- `PaymentProviderVerifier` holds the shared PhonePe/Paytm financial validation
  extracted from `InternalPaymentService`. The latter still disallows Razorpay.
  All present paymentMethod/gateway/paymentGateway selectors must agree. Unknown
  or inconsistent historical selectors fail closed rather than guessing.
- `RazorpayPaymentStatusClient` is a read-only authenticated fetch, behind a new
  independently disabled flag. It requires captured status plus boolean, exact
  payment/order IDs, exact minor-unit amount, INR, and no present nonzero/invalid
  amount_refunded before a new credit can proceed. It does not capture or refund.
- `PaymentConfirmationSnapshot` also binds paymentGateway. Provider HTTP runs
  outside the Mongo transaction; financial fields captured before IO must still
  match inside the verified claim. No read -> decide -> unguarded wallet update.
- `PaymentConfirmService` adds a transactional verified overload preserving the
  mobile eventQueuedFired flag. Workers/callbacks/reconciliation keep false.
  Existing terminal no-credit behavior is retained; success is not a new credit.

No payment, wallet or consultation documents were modified by this investigation.
No Mongo index was created on the shared collection. The approved scheduled-session
single atomic refund is unchanged and is distinct from this recharge work.

## Deliberate security changes and prerequisites

Legacy Node's insecure direct confirmation is NOT behavior worth reproducing.
Clients keep their response format, but unproven/underpaid/contradictory requests
now receive a soft failure. Already completed/paid and other terminal states keep
their source no-credit response without further provider calls. A caller's
PhonePe/Paytm paymentId remains a reference; money authority is the independently
checked merchant order, not that reference.

Every affected Java path requires an already reviewed full unique ascending
orderId index, not a partial/sparse/compound substitute. No automatic production
DDL is attempted. Audit historical duplicates and selector fields in TEST before
activation; do not loosen proof checks to get an old row through.

`RAZORPAY_STATUS_ENABLED=false`, `RAZORPAY_STATUS_BASE_URL=` blank; merchant keys
are injected through the same existing RAZORPAY_LIVE_KEY/RAZORPAY_LIVE_SECRET
names as the order adapter. `.env.example` contains blank placeholders only.
Global writes, PhonePe/Paytm and all other money/call execution defaults stay OFF.
The isolated QA runner also forces the new flag off and does not load real .env.
The old RAZORPAY_KEY_ID/SECRET example names do not silently alias these live-key
variable names; deployment must use the documented actual injection names.

## Evidence and how to rerun

Initial focused run: 201 tests passed, no failures/errors/skips, BUILD SUCCESS in
`maven-payment-entry-focused-20261114.log`. Later refund/flag assertions are only
covered by the subsequent full clean run, not retroactively by that first result.

Final clean build: **9,177 passed, 0 failures/errors/skips, 295 suites**,
BUILD SUCCESS in `maven-payment-entry-clean-20261114.log` (3m20s). This includes
98 additional default-suite cases over the prior 9,079 baseline. No source/test/
fixture was changed after the final clean run began; subsequent changes are docs.

The separate real-datastore profile compiled its **104-method** class, then
failed Docker bootstrap **before any method executed**: **1 setup error, 0 skips**.
Log: `maven-payment-entry-datastore-20261114.log`. The regenerated
`verification-summary.json` records both results. This is not successful
Mongo/Redis integration coverage. No real provider or production request ran.
Static discovery remains 704 Java mappings / 785 cached Node declarations over
415 immutable source files; these are not behavioral coverage percentages.

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-payment-entry-20261114 `
  -LogFile audit-20261112/maven-payment-entry-clean-20261114.log
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-payment-entry-20261114 `
  -LogFile audit-20261112/maven-payment-entry-datastore-20261114.log
```

Added tests cover provider amount/type/status/order/gateway conflicts, missing
configuration, malformed/failed transport, refunded captures, wrong actor,
snapshot mutation during IO, source envelopes and disabled gates, all production
facade wiring, state-guarded Mongo filters, and 30 simultaneous synthetic entries
with one credit/reward winner. Existing internal-worker and source comparisons
remain in the suite. The simultaneous test is a synthetic CAS, NOT a Mongo
transaction, multi-host load test or provider sandbox result.

The datastore profile additionally includes real-facade single-ledger/analytics
and underpayment rollback checks, on top of the earlier transaction/concurrency
tests. If Docker setup fails before methods, NONE count as executed coverage.

## What this does NOT complete

- The separate signed Razorpay webhook service still needs captured-amount /
  immutable-order binding and invoice/email side-effect validation. Raw signature
  checks alone do not certify that implementation. The alternate legacy
  /api/webhook/razorpay/confirm source route only verifies and acknowledges, rather
  than calling the same credit method; inspect it before inventing alias behavior.
- Reconciliation's old query selects paymentGateway and falls back across
  providers, while some rows use paymentMethod. This older selection/failure
  policy still requires a complete source/row audit. A guarded FAILED write fixes
  the completed-order race, not provider-selection correctness or late-success
  recovery. Failed terminal rows are not automatically reopened or credited.
- Gateway create-order parity, source GST/coins anti-tamper quirks, invoice PDF/
  mail delivery and post-credit integrations require their own review.
- Running Node/Java/mobile contracts, actual Mongo/Redis rollback and conflicts,
  provider sandbox timeouts/retries, Node-worker authentication, 100-user soak,
  canary and single-owner cutover remain separate gates. No broad parity claim.

## Deployment / rollback for senior review

Before enabling any one channel: audit historical rows/indexes in TEST, inject
TEST-only merchant settings, demonstrate underpayment rejection and duplicate
mobile/callback/worker races, force ledger/reward failures, then reconcile orders,
balances and signed ledger totals. Approve one writer implementation per order.
Provider outages must retry/reconcile, never manufacture a successful payment.

Rollback: stop new Java dispatch and disable its gates, drain/resolve in-flight or
unknown-commit work, reconcile financial records, then return ownership to Node.
Disabling a flag cannot undo a committed credit and must never trigger a second
Node credit. Do not delete payment history, wallet ledgers, indexes or backups.

Documentation uses the repository evidence/handover workflow. Questions a reviewer
must be able to answer from this file: which paths changed, what proves payment,
what prevents a stale-row claim, which tests actually ran, and what remains off.
No independent fresh-reader or human financial sign-off was performed.
