# Razorpay webhook financial binding and verification-only route

14 November 2026. Implementation increment; full migration still NOT_CERTIFIED.
Source: cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
not a verified deployed SHA. Never treat static route counts as endpoint sign-off.

## Observed -> expected

The existing Java crediting webhook verified a signature but did not bind signed
amount/currency, provider gateway or an independently confirmed current payment to
its stored transaction. Its status claim protected only _id + INITIATED. A stale
or financially inconsistent row could still authorize a wallet credit. Every
non-captured event could mark the order FAILED. The expected rule is one verified
captured payment, one unchanged financial authority, one atomic completion and
one wallet/ledger/reward effect set.

The second Node route, /api/webhook/razorpay/confirm, is NOT the crediting route.
Its entire handler verifies a signature and acknowledges. Java had no matching
literal adapter. Making it call the credit service would invent money behavior.

## End-to-end paths and files changed

Mobile checkout -> Razorpay -> public crediting callback -> raw signature ->
DB audit -> unique transaction -> signed financial fields -> merchant-authenticated
current status -> Mongo transaction -> financial-snapshot CAS -> wallet / ledger /
recharge rewards -> invoice result. No legacy Node, mobile or live config changed.

- `PaymentGatewayController`: HTTP body is now byte[], preserving payload bytes
  through HMAC rather than converting through a Java String first. The old String
  helper is unannotated and used only for source-comparison tests. Known business
  errors preserve specific soft-error messages; unexpected driver/provider errors
  return a bounded generic message, not internal exception text.
- `RazorpaySignatureVerifier`: byte-oriented HMAC and constant-time comparison;
  retained String helpers delegate to it. Missing signature/secret fails closed.
- `PaymentWebhookService`: audit first, event classification, strict payment/order
  identifiers, unique-order and gateway validation, signed field checks plus an
  independent provider lookup, authority captured BEFORE HTTP, and verified
  transaction claims. Rechecks inside the transaction reject changed financial
  rows. Terminal rows do not receive another credit, reward or invoice result.
- `PaymentProviderVerifier`: shares the Razorpay entity validation between signed
  events and current status responses. Exact minor units and INR, captured status
  plus boolean, id/order association and present refund amounts must agree.
- `WalletGateway` / `MongoWalletGateway`: financial-snapshot success/failure CAS
  methods fail closed if unimplemented. Success records source metaEventFired=false
  and timestamps. Old _id-only methods remain only as source-comparison seams;
  the hardened service does not invoke them. No production index/DDL is created.
- `MongoWalletGateway` audit: source schema fields, additive event reference,
  stringified payload, generated metadata/timestamps. Arbitrary payload fields
  cannot replace audit timestamps. The signed input object is not mutated.
- Webhook ledger: restore source Mongoose `planDuration` STRING, isPayout false,
  payoutDate null defaults, timestamps and initial version. Check against a real
  cached Mongoose 8.9.3 fixture, not an inferred Java-only JSON expectation.
- `LegacyPaymentWebhookController`: POST /v2/webhook/razorpay/confirm, signature
  verification ONLY. No wallet, DB, provider, invoice or write-gate dependency.
  Valid compact JSON handler cases compare with the actual cached Node function.
- `PaymentGatewayController` also preserves the source ownership switch. Exactly
  DISABLE_LEGACY_PAYMENT_WEBHOOKS=true short-circuits the three money callbacks
  with Node's success/message-only acknowledgment, before signature/provider/
  audit execution when global writes otherwise allow the request. The new property
  is documented with a neutral false default, not a production ownership change.
  Paytm GET is an independently read-only acknowledgment, even with writes OFF.
- `WebhookResult`: distinguish ignored events from failed/completed financial work.
- `DualPrefixRoutingTest`: require both distinct paths in the real Spring mapping.

## Compatibility and deliberate corrections

The crediting route remains /v2/v1/payment/confirm/webhook with HTTP200 {status:true}
or HTTP200 {code:500,success:false,message,result:{}}. The verification-only route
returns {status:true} or {success:false,message:'Payment verification failed'},
without inventing wallet credit. Existing global migration writes remain OFF.
The current-status adapter introduced previously remains independently OFF.

The application NodeBodyParserFilter still rejects malformed/primitive JSON,
oversized bodies and unsupported encodings before routing/auth, as Express does;
it retains the decoded payload bytes. Tests include that actual filter, not just
a controller-only simulation. Unknown parser wording across runtimes is not a
claim of identical V8/Jackson internals. No stack/driver details are echoed.

Raw-byte verification intentionally does NOT reproduce Node's JSON.stringify HMAC
weakness. Signed payment.authorized/unknown/refund events are audit-only and cannot
poison an INITIATED order. Valid payment.captured/order.paid with captured entity
can credit; contradictory capture/state fields fail. Explicit payment.failed
currently retains the source snapshot-bound INITIATED->FAILED transition. The
question of treating failed attempts as nonterminal has been raised separately;
do not claim approval or silently reopen historical terminal payments.

The existing full unique ascending orderId index prerequisite also applies here.
Its verification happens outside the transaction, not listIndexes inside Mongo TX.
Require real TEST validation of the constraint, historical rows and exclusive
payment ownership. Node writers do not participate in new Java transaction rules.

## Tests and reproducibility

Initial focused pass: 129 tests, no failures/errors/skips, BUILD SUCCESS;
`maven-webhook-focused-20261114.log`. Later parser-aware HTTP recheck: 82 selected
tests green, `maven-webhook-http-recheck-20261114.log`. Only the subsequent final
clean run covers the complete current suite; see verification-summary.json and
the final logs for the authoritative result, not these partial selections.

New tests cover:

- Signed and independent provider amount/currency/id/state/capture/refund fields;
  provider outage, wrong gateway, unknown/ambiguous order, changed financial rows.
- Duplicate/simultaneous captures and mixed mobile-core/webhook requests: one
  synthetic CAS winner, one wallet credit and ledger. No simulated rollback claim.
- Source happy/duplicate/failed cases still assert financial effects with valid
  provider fixtures. No constructor bypasses the new financial checks.
- Original byte whitespace/Unicode HMAC, wrong/absent signatures, disabled money
  writes, malformed/primitive/trailing JSON, size and charset rejection, bounded
  errors, and a signed HTTP request through real verifier/service twice.
- Actual cached verification-only Node handler: eight cases. Actual Mongoose
  ledger schema: one full normalized shape. Synthetic clocks/IDs are independently
  typed/bound then normalized, not asserted as if they were fixed real values.
- Actual datastore profile adds webhook success/duplicate, ledger-error rollback
  with audit preservation, and financial-row change during provider IO.
  Missing Docker is a failed setup; those methods do not count as executed tests.

Optional fixture regeneration runs isolated schemas/handler methods only; it never
boots Node or imports credential-bearing modules. Actual Mongoose 8.9.3 is version
guarded in USERPROFILE/vedicmeet-build/node-reference/node_modules. In addition to
the eight verification-only cases, five actual cached Node ownership/Paytm GET
cases are generated. All fixtures
use fabricated data and a test-only signing key. Maven reads checked-in fixtures.

```powershell
node tools/generate-webhook-schema-fixtures.cjs
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-webhook-20261114 `
  -LogFile audit-20261112/maven-webhook-verified-20261114.log
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-webhook-20261114 `
  -LogFile audit-20261112/maven-webhook-datastore-20261114.log
```

Do not regenerate fixtures or edit Java sources while Maven is running. The runner
never imports real .env and forces all execution/provider flags OFF. TEST merchant
settings must be injected and validated separately before any provider test.

The earlier maven-webhook-clean-20261114.log passed 9,259 tests BEFORE the source
ownership-switch and Paytm GET correction. It is preserved as intermediate
evidence, NOT the final result for the current source. Only the verified log above
and regenerated verification-summary.json establish the latest default-suite result.

Final current-source evidence: **9,273 passed, 0 failures/errors/skips, 299 suites**,
BUILD SUCCESS in maven-webhook-verified-20261114.log (3m11s). This adds 96 default
cases over the previous 9,177 baseline. No source/test/fixture changed after that
clean run began; later changes are documentation/generated audit reports only.

The separate real-datastore class compiled with **107 methods**, then failed
Docker bootstrap before ANY method ran: **1 setup error, 0 skips**. Log:
maven-webhook-datastore-20261114.log. Those methods are not successful coverage.
verification-summary.json records both results. Static inventory now reports
706 Java mappings / 785 cached Node declarations; presence is not behavior parity.

## Still open — do not label these complete

1. Invoice result remains ignored by the controller; there is no exercised invoice
   email delivery/recovery here. The source also allocates an invoice number and
   extra fields, while Java's payload omits some. GST/string coercion, numbering,
   CleverTap and failure recovery need their own full source comparison. Source
   PDF/S3 generation is commented out; do not pretend an upload was verified.
2. Node's wallet credit extends active consultation time. This webhook service
   does not yet reproduce that operation. Existing shared extension code touches
   Redis directly, which is not atomic with a Mongo transaction; simply calling
   it inside this transaction is NOT a safe fix. Implement/test a durable extension
   handoff and ownership before Java owns in-call recharge.
3. A failed attempt can currently terminalize an INITIATED order as in Node. The
   pending policy choice and historical failed-order recovery must be addressed
   without automatic duplicate credits or unreviewed reopening.
4. Preserving HTTP200 soft errors means Razorpay does not automatically retry a
   provider/DB failure based on the JSON body. Exercised reconciliation/durable
   ingestion is a release gate, not solved by returning a green acknowledgment.
5. Reconciliation gateway selection/failure policy, other financial side effects,
   actual Mongo/Redis/provider/Node/mobile testing, 100-user load/soak, canary and
   human financial approval remain open. Full migration remains NO-GO.

## Deploy/rollback for senior review

No activation happened. In TEST: verify historical schema/indexes and single-owner
routing, signed provider events, event reordering/retries, amount/currency mismatch,
provider outage, transaction abort, duplicate mobile/worker/webhook races, ledger
reconciliation, invoice recovery and in-call timer effects. Never test on production.

Rollback stops new Java dispatch, disables gates, drains/inspects unknown commits,
reconciles status/balance/ledger, then restores a reviewed owner. A flag cannot
undo a committed credit, and Node must not credit it again. Never remove financial
history, recovery records, unique constraints or payment backups as cleanup.

Documentation follows the evidence/hand-over workflow: observed defect, source,
change, tests and unproven gates are separated. No independent reader, human
financial sign-off or production approval was obtained in this pass.
