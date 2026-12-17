# Native payment verification — spec76, 18 November 2026

**Verified test/tool increment delivered at10:09:48 IST. Full migration remains
NOT_CERTIFIED / NO-GO.** No production application behavior changed here.

## Results and scope

| Evidence | Result | Boundary |
|---|---|---|
| Complete default suite | 14,482 passed /449 suites; zero failures/errors/skips/stale reports | Mocked storage/providers in default cases are not native integration proof |
| Complete owned Mongo selection | 47 distinct business methods passed twice | 47/369 native methods;322 unexecuted, not94 distinct methods |
| Payment portion | 37 methods:31 existing +6 new adversarial | Service/store/facade calls; not real checkout/callback HTTP |
| Other native portion | Ten cancellation/offer methods reverified | Same prior approved refund/offer behavior |
| Safety guards | 21 cases passed separately | Not additional native business coverage |
| JAR | Built;913 application entries match spec75 byte-for-byte | No production or human release sign-off |
| Delivery | All1,215 scoped inputs match frozen tested source | Not a deployed-SHA assertion |

Final guards finished09:45:07 IST; corrected six-case native run09:46:12.
Complete47 runs finished10:00:50 and10:02:44 (87.77s/86.10s test time).
Default Maven finished10:07:11,4m15s; package10:08:34. Zero failures/errors/skips
in those complete passing runs. The earlier existing31-only run passed09:35:54.

## Source and user journey

Cached read-only Node origin/production:
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`; user app:
`a70b65fdb6ed8dd92293e4b95bc3da6326443c9b`. No fresh fetch or deployed-code claim.
Source paths: `rest-apis/modules/transaction.js` (init/create/confirm/webhook),
`payment-internal.js`, `utils/classes/transaction.js`; user app MyWallet API,
TopUp/PaymentScreen. Current user app also uses the separate payment-service
confirmation entry; this is not proof its live routing reaches Java.

Flow: initiate/create/checkout -> provider callback, mobile confirmation or worker
reconciliation -> unique order lookup/provider-proof seam -> transaction status
claim -> wallet/ledger/rewards -> extension and receipt work. Java native tests
exercise real MongoDB in the service/store/facade portions. HTTP auth, encrypted
body parsing, callback checksums, raw Razorpay signatures, gateway routing, mobile
SDK and actual provider response parsing are NOT executed by this native group.

Preserve source single INITIATED->COMPLETED claim and completed/paid no-credit
replay. Source direct confirmation does not create the webhook-only invoice path;
the race test does not invent an invoice requirement for every winning channel.
Previous Java financial rollback/provider/snapshot/receipt hardening remains an
intentional safety difference from Node's partial-write failure behavior.

## What changed

Four test/tool inputs, plus the guide; five originals backed up/hash-checked:

- `ConsultationDatastoreTest.java`: six adversarial methods and local test helpers;
  existing Razorpay construction factored so the race can share one mocked client.
  Existing31 payment assertions retained.
- `OwnedMongoTestInstance.java`: extend exact reviewed allowlist from10 to47.
- `OwnedMongoTestInstanceTest.java`: updated count plus reflection guard ensuring
  every selected name is an actual native @Test, not setup/teardown.
- `tools/run-owned-mongo-qa.ps1`: payments37/adversarial6 groups; all now47.
- `OWNED_MONGO_QA.md`: group counts, exact-selection lookup, real/mocked boundaries,
  pass-versus-cleanup checklist, shared-index/counter and release restrictions.

No main Java, pom, application resources, response DTOs/routes, production model/
index, clock/provider policy, ownership or execution-flag edits. No application
bug was confirmed by these successful cases; this is stronger verification and
new adversarial coverage, not a claim that all payment defects are absent.

## Payment behavior verified on real MongoDB

Existing31 cover9 confirmation/webhook,13 receipt,6 reconciliation and3 order
cases. They exercise mixed confirmation claims/replays, wallet/ledger/reward-error
rollback, provider-snapshot changes, audit survival, receipt staging/counter/
dispatch rollback, concurrent invoice numbers, stale recipient/worker/counter/
number authority, ambiguous external delivery state, reconciliation retry claims/
query sorting/limit/stale outcomes, and recharge GST/BSON/response distinctions.
The actual coupon-reward collaborator and receipt transports remain mocked.

The six new methods add:

1. Paytm facade mobile/callback/reconciliation replay: one provider-status call,
   one wallet credit and ledger row; analytics flag retained.
2. Paytm failed/wrong result code, wrong order, underpaid amount, wrong currency
   and wrong merchant proof leaves wallet/ledger/status unchanged. Merchant
   comparison uses the real adapter with synthetic configuration, not a stubbed
   approval predicate. Only statusDetails is stubbed; transport is mocked/disabled.
3. Stored coins changed during Paytm lookup cannot be authorized by older proof.
4. Wrong payer/gateway and missing/sparse/partial/non-simple unique order indexes
   reject before provider calls. All index DDL is synthetic-test-only.
5. Both Razorpay mobile and webhook provider seams reach a barrier before racing
   the native claim. Exactly one wallet credit/ledger survives; explicit replay
   does not credit again. A known aborted transaction conflict is a valid loser;
   unknown commit is not treated as a safe retry.
6. Late failure cannot downgrade completed payment; capture cannot reopen failed
   payment. Malformed-ID rejection is checked separately before valid ordering.

These concurrent correctness cases are **not a100-user load test**, Atlas failover
test or guarantee of automatic request retries. Provider status DTOs, rewards and
external delivery remain mocked. Native transactions are real, on single-node
Windows MongoDB8.0.38, not production Atlas/Linux/multi-node failure behavior.

## Scaffolding failures retained and corrected

A new cross-package mock tried to call Paytm's package-private merchant helper.
Compilation failed. The fix uses the real adapter/merchant comparison with a
stubbed status seam, without broadening production visibility or weakening checks.

The first six-case run passed five; the last case used an invalid synthetic ID
with an underscore after the provider prefix. The existing validator rejected it
before terminal-state logic. The corrected test retains malformed-ID rejection
and all intended ordering assertions, using valid IDs for the positive flow.

One all47 attempt ended with a failed receipt and no terminal business report.
Its process absence/cleanup and unchanged source fingerprint were checked before
a fresh nonce rerun. The interruption's external cause is not proven. It is NOT
counted as a pass. The subsequent two complete47 runs have conclusive green
logs/XML/receipts. Failed compile/fixture/interrupted artifacts were not erased.

## Safety, delivery and reproduction

Docker stayed stopped. Reused the prior pinned, vendor-checksum/PGP-verified
portable MongoDB; no new dependency download/installer or OS-security/trust/
firewall/service/PATH change. Each live run used an owned loopback-only process,
fresh nonce directory/replica and synthetic audit_* data, with process/port/hash/
replica checks before writes/drop. All six attempted Mongo children stopped;
no child remains running. Local artifacts retained; no shared data/provider calls.

Backup: `C:/Users/tiwaris5/vedicmeet-build/delivery-backups/native-payments-20261118`.
The five replaced files and six tracking documents were backed up/hash-checked.
Guarded delivery checked shared baseline and frozen candidate first, copied only
reviewed files, then matched all1,215 src/tools/pom paths/hashes. Actual local/prod
YAML is excluded from that manifest and was not read/changed. Documentation is
tracked separately. No legacy or Git-state writes or deployment/routing changes.

Frozen/delivered input digest:
`337ED00373AE620F8487F2200B51EE9225D209658EB507ADAB111D17DF26D52B`.
Baseline digest:
`2DA77F684A512E8F849F684B5130161D687A82BAFB3ED3B0C5B4CB04E0D42B5B`.
JAR SHA256:
`3F6FE750AE950542AB51BE17FDF922918C9DDE92E87CE26376FB8F868276005A`.
All913 packaged application entries match spec75; native/test helpers/dependencies
and actual local/prod YAML are absent. This is targeted archive inspection, not
a general secret scan or external supply-chain/security certification.

Rerun instructions: **OWNED_MONGO_QA.md**. Evidence beside this report:
`native-payment-verification-20261118.json`, exact `native-payment-selected-cases-20261118.json`,
`native-payment-adversarial-cases-20261118.json`, `native-payment-first-existing-cases-20261118.json`,
`native-payment-default-results-20261118.json` and `maven-native-payment-*` logs.
Independent document-reader feedback produced explicit success/cleanup checks and
authoritative method-name lookup; revised guide passed a reader clarity check.
That is not independent code, execution, security or release sign-off.

## Still open under the full migration objective

322 native business methods and the full Mongo+Redis suite; real callback/status/
checksum/signature/SDK/receipt transports; complete Node/Java HTTP/socket/mobile
contract comparisons; Atlas HA/unknown-commit recovery;100-user load/soak and
backup/restore; actual unique-order enforcement and legacy invoice-number handoff;
global discount-writer coordination and authority/privacy/financial/human review.
No production owner/flag activation, canary or cutover. **Full migration NO-GO.**
