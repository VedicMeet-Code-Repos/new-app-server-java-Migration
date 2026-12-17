# Razorpay receipt delivery handover — 16 November 2026

Status: implemented and clean-tested locally; full migration NOT_CERTIFIED / NO-GO.
Receipt-pass evidence is retained below. Subsequent reconciliation changes have a
newer 9,506-test baseline in payment-reconciliation-handover-20261116.md.
All execution defaults remain OFF. No production system/provider or secret file
was used. This pass does not change the approved one-atomic-refund cancellation
rule or the existing terminal FAILED payment-attempt behavior.

## Verified evidence

- FINAL CLEAN BUILD SUCCESS: **9,445 passed, 0 failures/errors/skips, 307 suites**.
  486 main and 309 default-test source files compiled; 2m57s, completed
  16-Nov-2026 10:43:28 IST. Log: `maven-receipts-contract-verified-20261116.log`.
- Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-receipts-contract-20261116`.
  `verification-summary.json` totals the actual XML reports, not an expected count.
- Real Mongo replica-set/Redis profile: **135 @Test methods compiled; zero methods
  executed**. Docker startup failed, **1 setup error, 0 skips**. Evidence:
  `maven-receipts-contract-datastore-20261116.log`. Not real rollback/concurrency/Lua
  success. Do not substitute mocked tests for this failed verification gate.
- Six actual isolated Node payload/HTML cases and twenty number-to-words cases,
  cached source **735a12d3fe1001453d4e97cc58448fa77a7cd2f1**. This is not a running
  Node HTTP/provider comparison or verification of the deployed SHA.
- Static discovery refreshed: 706 Java mappings / 785 Node route declarations,
  415 immutable sources, consultation presence 69/69. Not a completion percentage.
- Earlier 9,438 / 9,441 / 9,443 runs precede final scheduler, number-reservation,
  recipient/version-fence changes. Only the final clean 9,445 result verifies all
  current executable code. No main/test/config/fixture edited during/after that run;
  only docs/evidence changed afterward until the separately documented reconciliation
  pass. Node tracked/staged diff is
  clean; no git state, deployment, routing or real payment was changed.

## What was missing and what Node actually does

The verified Razorpay credit path returned only a partial payload. It did not
durably preserve source receipt formatting, numbering, email/analytics delivery
or recovery when the process/provider failed after wallet credit.

Cached `utils/classes/transaction.js::confirmPaymentWithWebhook` and
`rest-apis/modules/transaction.js::/confirm/webhook` perform the source-specific
receipt and WALLET_RECHARGE event. Generic mobile/internal/PhonePe/Paytm confirm
does NOT send that receipt. `/webhook/razorpay/confirm` only verifies/acknowledges.
Source invoice PDF/S3 generation is **commented out**, overriding older KT notes.

Source tax/HTML quirks were retained, not endorsed: paidAmount is the tax base;
Delhi in state OR address chooses 9+9 taxes, otherwise IGST18; HTML columns check
STATE only. HTML total displays PAID_AMOUNT but analytics amount uses TOTAL_AMOUNT
(for example synthetic paid 100 -> total 118). The statutory text/typos and decimal-
truncating English words remain source compatible. Finance must approve before use.
Mongoose Number behavior is normalized for receipt display; payment-init string
anti-tamper behavior is NOT changed. UTC date/year requires deployed-timezone review.

Node allocates VM-INV + two-digit year + (count of ALL wallet ledger rows + 1).
That is not safe under concurrency, deletions or failed sends. Java intentionally
requires reviewed atomic numbering rather than porting that race.

## End-to-end flow

User top-up screen -> init/create -> Razorpay SDK/provider -> signed captured
webhook -> current provider/financial proof -> winning money transaction -> wallet,
original credit ledger, recharge/coupon effects AND immutable private receipt ->
commit -> separately owned delivery worker -> approved invoice number -> render ->
transactional SENDING reservation -> SMTP/CleverTap -> acknowledged checkpoint.

No new mobile/socket/push, PDF, S3 or second wallet operation is introduced here.
HTTP success still returns the existing `{status:true}` wrapper, not private work,
recipient contacts or new invoice fields. Late-failure/order policy is unchanged.

## Code changed, file by file

- `PaymentReceiptPayloads`: pure source body, numeric/date/words/tax behavior,
  actual cached HTML templates; single-pass HTML escaping. Nested private objects
  cannot be dumped into customer text. Two `payment/receipt-*.html` resources are
  generated from cached source, not a redesigned statutory invoice.
- `PaymentReceiptPlan`: deeply copied immutable channel-specific server authority;
  redacted toString, never a request/response DTO.
- `PaymentReceiptStore`: mandatory outer money TX for stage; one immutable work
  identity per original transaction/credit ledger; snapshot and target hashes;
  independent channel lease/retry/review/checkpoint state. Number allocation and
  dispatch reservations use real Mongo transactions, not external IO inside money.
- `PaymentReceiptDelivery`: dedicated TLS SMTP with bounded connect/read/write
  timeouts, original subject `Vedic meet invoice`, HTML only. CleverTap uses a
  reviewed trusted HTTPS upload host and requires application-level success,
  exactly one processed event and no unprocessed events. HTTP200 alone is not ACK.
- `PaymentReceiptWorker`: independent single-thread executor after startup guard,
  bounded poll interval/batch, graceful shutdown; polling failures do not suppress
  all subsequent runs. Slow delivery cannot occupy Spring's shared call scheduler.
- `PaymentReceiptSafetyGuard`: worker/channel + global-write + Java owner + review
  + generation/readiness gates. Defaults false, no provider connection on startup.
- `PaymentWebhookService`, `WalletGateway`, `MongoWalletGateway`: stage only after
  the actual winning credit ledger exists, inside the same money transaction.
  Staging failure rolls back credit; no losing-CAS/generic/failed-event receipt.
- `AppConstants`, application.yml, `.env.example`, QA runner: two new private
  collections, blank dedicated transport settings and four false receipt flags.
- Four new local test classes, existing webhook/fake gateway fixtures and thirteen
  new datastore-profile methods; fixture generator + source corpus as below.

## Numbering, transactions and concurrency

`java_payment_receipts` holds private immutable work, final payload and two channel
states. `java_payment_receipt_counters` holds the global approved BSON-long serial
document (`invoice-serial-v1`) plus persistent `NUMBER:<invoice>` primary-key
reservations. They are NOT shared customer-facing collections. Review provisioning,
claim/recovery indexes, retention and access control; no production DDL was run.

There is **no automatic counter seed/upsert or annual reset**. Before activation an
operator must reconcile/import historic issued numbers, approve an exclusive writer
and provide a reviewed generation/seed. Never copy a synthetic test counter value.
Each Java-issued number is reserved once in the same allocation transaction;
accidental reuse/reset is quarantined, not silently skipped or renumbered. This
protects known Java numbers, NOT historic Node numbers absent from the review/import.
Both delivery channels and retries reuse the persisted invoice number/payload.

Before SENDING, transactional writes fence current payment, original ledger,
recipient contact/account status, approved counter and specific number reservation.
Hash/lease/channel/owner/generation/serial mismatches do not authorize transport.
Only existing `__v` metadata is bumped in legacy rows; no private receipt response
key, money/date change or schema type migration. Mixed Node optimistic-array/version
writers must still be tested. No lock can unsend a message after dispatch commits;
account/contact changes after that boundary are an explicit operations boundary.

Missing recipients are NO_RECIPIENT, not another email fallback. Before dispatch,
transient faults retry; changed authority needs review. After SENDING, unknown
SMTP/HTTP acknowledgment, worker death or checkpoint loss becomes REVIEW_REQUIRED.
SENDING is never reclaimed as runnable. A header is correlation, not SMTP dedupe.
**Exactly-once email/analytics is not promised.** Only reviewed evidence may authorize
an ambiguous replay. No side-effect failure refunds/recredits money.

## Gates, real dependencies and rollback

Worker/mail/CleverTap/review switches all false. Enable requires migration writes,
explicit Java receipt owner, reviewed expected counter generation and at least one
ready channel. Source settings flow through application.yml / @Value from deployment
injection; actual SMTP/CleverTap credentials, secret injection and delivery are NOT
verified here. Receipt SMTP is separate from authentication-reset SMTP.

Before activation: real TEST replica-set rollback/parallel-write and Redis suite;
TEST SMTP/CleverTap delivery/rejection/timeout/unknown-ACK checks; source/server/mobile
contract and version-writer comparison; finance/legal/numbering/import approval;
private-data privacy/retention, stuck/review alerts and an owned reconciliation queue;
clock/receipt restart, 100-user load/soak and a rehearsed canary/drain procedure.

Rollback is **not** deleting work, resending unknown mail, blindly refunding or
simply toggling a flag. Stop new ownership/routing, drain/reconcile pending/sending/
review work and money/number authority, then disable/handoff. Never return numbering
to Node count+1 without approved reconciliation. Keep invoice reservations and
dedupe/financial evidence while delayed sends/replays/audit obligations remain.
No blanket TTL or production data deletion is authorized.

## Reproduce safely

Run from the Java project with the existing isolated Maven installation/cache.
Runner creates process-only fake values, closed-loopback Mongo/Redis addresses and
forces execution OFF; it does not import actual .env. Never connect it to shared
data or a production provider. Do not run fixture generation during a Maven build.

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-receipts-contract-20261116 `
  -LogFile audit-20261112/maven-receipts-local-rerun.log

# Local Docker required; setup failure is not passing integration evidence.
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-receipts-contract-20261116 `
  -LogFile audit-20261112/maven-receipts-datastore-rerun.log

# Isolated cached Node method/model/template execution with synthetic inputs only.
node tools/generate-payment-receipt-fixtures.cjs
```

Generator needs isolated number-to-words 1.2.4 and Mongoose 8.9.3 packages; its
explicit resolution paths are inside `vedicmeet-build`, not a Node app bootstrap.
It writes one synthetic test corpus and two source-derived template resources.
Local disabled-service startup remains documented in the recharge handover and
`compose.audit.yml`; it was NOT demonstrated here without Docker.

## Still genuinely open

Full reconciliation provider selection/failure/late-success handling; pending
failed-attempt business decision; complete remaining feature/runtime migration;
actual TEST Node/provider/mobile/datastore/load comparisons; operations and
reviewed canary/cutover. No production approval or complete parity is claimed.

References checked during this pass: [CleverTap Upload Events API](https://developer.clevertap.com/docs/upload-events-api)
for application acknowledgment; [number-to-words source](https://github.com/marlun78/number-to-words)
for pinned dependency comparison. Cached application source governs VedicMeet behavior.
