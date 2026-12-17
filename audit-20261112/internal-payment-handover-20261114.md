# Internal payment-worker migration handover — 14 November 2026

## Outcome and evidence boundary

Missing worker routes are now implemented locally, with both legacy mount aliases,
and remain disabled. This is one concrete migration increment, NOT full migration
completion, human sign-off, provider certification or production readiness.

Source of truth inspected: cached Node production `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`;
worker caller snapshot `985e6edfa961ca2125a5e6ff5d95cf2c2e41d0ce`. Deployed revisions
were not verified. No Node file, production connection, gateway or git state changed.
The previously approved single atomic scheduled-session cancellation refund is unchanged.

## What was missing / why it mattered

PhonePe/Paytm workers POST to `/api/payment/internal/check-phonepe-status`,
`check-paytm-status` and `confirm-payment`. Node also mounts `/api/api/wallet/*`.
Only mobile `/v1/payment/*` had Java adapters. A redirected worker would therefore
miss its actual endpoint even if the mobile recharge controller existed.

The status contracts differ: PhonePe returns success=false for pending/failed
payments but keeps `data.state`; Paytm returns success=true when the lookup succeeds,
even for a pending/failed payment. Workers inspect those nested fields. A single
reconciliation enum would lose the data they need and can change retry behavior.

Node defines an internal-key middleware but never attaches it. Its workers send
no internal key and disable TLS certificate verification. Neither weakness is
copied. This caller change is explicit, not hidden as claimed exact parity.

## File-by-file changes

| File(s) | Responsibility |
|---|---|
| `payment/InternalPaymentController.java` | Three POST routes under `/v2/payment/internal` and `/v2/api/wallet`; source envelopes/statuses; bounded DTO values; service-key and local gate |
| `payment/InternalPaymentService.java` | Distinct polling wrappers; binds stored payer; independent provider success/order/amount/currency checks; never trusts request coins or payment proof |
| `payment/InternalPaymentOrderReader.java` | Read-only unique-index prerequisite and bounded two-row order lookup; no automatic DDL |
| `payment/ProviderPaymentStatus.java`, `PhonePeGatewayClient.java`, `PaytmGatewayClient.java` | Preserve native status data while keeping existing enum callers compatible; provider calls still independently OFF |
| `payment/PaymentConfirmationSnapshot.java` | Immutable server-created financial authority; missing versus null fields distinguished; exact ID/payer/amount/reward filter |
| `payment/PaymentConfirmService.java`, `PaymentConfirmStore.java` | New verified entry joins the existing Mongo transaction and atomic completion, wallet, ledger and coupon path; ordinary entry remains available |
| `application.yml`, `.env.example`, QA runner | New default-OFF flag and blank production key; fake process-scoped test key only |
| Six new payment test classes and `DualPrefixRoutingTest` | HTTP aliases, errors/gates, provider adapters, payer/amount tampering, CAS and synthetic concurrency |
| `tools/generate-internal-payment-fixtures.cjs` and fixture JSON | Execute only cached Node handler block with synthetic services; 16 source-handler cases, checked on both aliases |
| `ConsultationDatastoreTest` | Four additional real-replica-set cases: competing paths, ledger rollback, reward rollback and changed financial authority |

## Compatibility retained

- Existing route suffixes, nested status bodies and normal success messages.
- Missing required fields use source HTTP400. Provider status wrappers use HTTP200.
- Confirmation uses stored `coins`, not request values. `paymentId` defaults to orderId.
- Worker `eventQueuedFired=true` is still ignored by this route, as in Node.
- Completed/paid retries are success without re-credit. Other non-INITIATED states
  remain a success/no-credit source quirk; this path never reopens them.
- Global disabled migration writes retain their existing HTTP200 soft error.
- No consultation rate, GST, overdraft, refund or bonus policy changed here.

## Explicit security/caller differences and TEST prerequisites

1. Keep `PAYMENT_INTERNAL_API_ENABLED=false`, migration writes and provider flags OFF.
2. Audit duplicates in the TEST `transactions` collection. A schema owner must
   approve/test an appropriate unique `orderId` index. The API refuses confirmation
   without an existing full ascending unique index; sparse/partial/compound indexes
   are insufficient here. No production schema is edited by the implementation.
3. Supply a new secret through the deployment secret-injection path; never copy
   Node's fallback. A trusted worker/proxy must add `x-internal-api-key` (or the
   legacy intended `internal-api-key` header). Conflicting headers are rejected.
   Do not print keys, provider credentials, request bodies or customer payment data.
4. Missing/local-disabled config is HTTP503; wrong/missing key HTTP401. Invalid types,
   blank/oversized IDs and malformed JSON are HTTP400. Unexpected exceptions become
   a generic HTTP500 rather than leaking internal/provider messages.
5. The INITIATED path rechecks provider success and exact paid amount: PhonePe
   returns paisa; Paytm uses decimal INR. Native PhonePe orderId differs from the
   merchant order ID and must not be compared as if they were the same ID.
6. Provider HTTP finishes BEFORE the Mongo transaction. Fresh financial validation
   plus a financial CAS binds the shared completion write. Ledger/reward failure
   must roll back status and wallet together. The real profile must prove this.
7. Prove a single owner for all confirmation channels. A Java transaction cannot
   repair legacy Node's nontransactional half-completed side effects. Do not deploy
   mixed ownership merely because a synthetic cross-channel CAS test passes.
8. Existing provider-specific normalizers, optional status fields and the actual
   worker retry/TLS behavior require a real TEST Node/Java comparison. The handler
   oracle uses stub services, not the external payment service or live gateways.
9. This stronger provider/amount/snapshot proof is attached to the NEW internal
   worker path only. The existing mobile `/confirm` facade still delegates to the
   ordinary confirmation core after its order-owner check. Do not infer that this
   pass certifies mobile/callback/reconciliation channels; review and enforce
   per-channel provider proof and one-owner recovery before enabling any of them.
   Current source evidence is `MobilePaymentController.confirm`; execution remains
   gated OFF. A green core test does not prove a payment was made.

## Verification

- Focused implementation build: **116 passed**, zero failures/errors/skips.
  `maven-payment-internal-focused-20261114.log`.
- Expanded contract build: **138 passed**, zero failures/errors/skips; includes
  the 16 cached-Node fixtures on both aliases. This run precedes the last unique-
  index admission hardening, which is included in the final clean run below.
  `maven-payment-internal-contract-20261114.log`.
- First full clean run executed 8,625 tests and found three failures/one error in
  the NEW index-reader test double. It returned an immutable List rather than
  populating/returning the collection supplied to MongoIterable.into. Corrected
  the mock to the actual driver contract; no assertion or production guard was
  removed. Preserve the failed evidence: `maven-payment-internal-final-20261114.log`.
- Final clean rerun: **8,625 passed, zero failures/errors/skips, 285 suites**;
  `maven-payment-internal-releasecheck-20261114.log`, BUILD SUCCESS.
- Real Mongo/Redis profile: **98 methods compiled, ZERO executed**; Docker setup
  failed before test methods (one setup error, zero skips). See
  `maven-payment-internal-datastore-20261114.log`. Not inferred from mocks or annotations.
- Static inventory: **696 Java mappings / 785 Node declarations**, heuristic only;
  these are not counts of fully verified equivalent endpoints.

Safe rerun from Java root (synthetic settings; never import real .env):

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-payment-internal-20261114 `
  -LogFile audit-20261112/maven-payment-internal-releasecheck-20261114.log
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-payment-internal-20261114 `
  -LogFile audit-20261112/maven-payment-internal-datastore-20261114.log
```

## Deployment and rollback

No rollout was performed or authorized by this report. First use isolated TEST
Mongo replica set/Redis and gateway sandboxes; verify pending->success, failed,
timeouts, wrong amount/payer, callback-vs-worker duplication and transaction abort.
Measure retries and reconcile transaction status against signed wallet ledger.
Keep original Node routes unchanged until an explicit reviewed ownership handoff.

Rollback means stop new dispatch, drain/reconcile already accepted confirmations,
then route to the previous owner. Disabling a flag cannot undo a credit/provider
operation and must not trigger a second credit in Node. Never drop wallet/payment
records, bypass backups, or delete a uniqueness constraint as a shortcut.

Still open across the overall objective: actual datastore/provider/worker proof,
running Node/Java/mobile parity, accepted-state ACK-wait integration, remaining
support/catalog/webhook/ecommerce/OTA surface and 100-user load/soak and cutover.
