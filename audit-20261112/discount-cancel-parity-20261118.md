# Discount cancellation audit — 18 November 2026 (spec74)

Status: **13 verified files delivered; all1212 scoped inputs match tested copy**.
Full migration remains **NOT_CERTIFIED / NO-GO**. This increment does not claim
that every offer writer is fenced or that native Mongo transactions were tested.

## Observed defects and current source

Cached Node production: `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`.
No fresh fetch or deployed-SHA claim. Read actual offer service/controller/Joi/
Mongoose schemas, Waitlist.removeFromWaitlist and /app user_cancel_session.

1. Java waitlist cancellation still restored system offers: read timesUsed,
   subtract1, reactivate, clear exhaustion. Current Node cancelOfferFromWaitlist
   explicitly performs **no discount mutation**, because usage is finalized only
   at completed consultation. The obsolete Java branch could undo an earlier
   completed consultation's usage when a different waiting entry was cancelled.
2. Java POST /v2/v1/offers/remove required offerRuleId and variantId; current Node
   POST /api/v1/offers/remove makes both optional.
3. Java removal updated only offer states and returned obsolete offer-only messages;
   source also deactivates active coupon states. Coupon-only removal must succeed.
4. Cancellation/refund entry methods could be called directly without their Spring
   transaction proxy. Added fail-closed active-transaction + bound-factory checks.

Mobile path: notification.js cancel button -> /app user_cancel_session ->
AppSocketSessionService -> MongoAppSocketSessionStore -> guarded waitlist claim,
approved scheduled refund/ledger and durable notification/Interakt outbox. Mobile
then refreshes its selected offer through syncOfferStateFromServer. Separately,
removeOffer -> /v1/offers/remove -> OfferConsumeService -> OfferCancellationStore.
No timer/billing, booking selection, refund formula or external transport changed.

## Implementation and compatibility

- Delete the obsolete restoreSystemOffer call and implementation. Waiting/missed
  cancellation no longer reads or writes either discount-state collection.
  A rejected, duplicate or wrong-user claim produces no refund/counter side effects.
- Preserve the approved **one atomic scheduled refund** (minutes × price), existing
  fixed hold-amount refund, claim predicates, cancellation spelling and outbox.
- Remove DTO follows actual Joi17.13.3 object-field order: required nonempty String
  userId; optional nonempty String offerRuleId/variantId; any device_info/device_id;
  unknown fields rejected. No trimming or early invented ObjectId400.
- Offer removal's optional IDs restrict only user_offer_states. All active
  user_coupon_states for that user are deactivated. Usage/exhaustion untouched.
  HTTP404 only if BOTH modified counts are zero; otherwise200. Exact current
  offer/coupon messages and data:null retained. User/consultant roles unchanged.
- Cancellation is delegated to a separately proxied repository using
  @Transactional(mongoTransactionManager). No swallowed infrastructure exception,
  detached work, provider I/O or automatic retry after uncertain commit.
  Context-free compatibility constructors cannot execute removal without the
  required cancellation repository. Runtime Spring uses the fully wired constructor.

**Intentional safety differences, not identical-source side effects:** Node runs
two independent updates with Promise.all. A malformed optional offer ID can still
deactivate coupons; first-write failure may coexist with the second update. Java
casts every ID before either update, then performs the pair in one transaction.
On native failure/unknown commit it propagates an error; it does not blindly replay.
Supported plain-string cast-error envelopes match captured Mongoose behavior.

The boundary guard checks thread transaction status and a factory-bound resource;
unit tests deliberately bind a synthetic resource. Those assertions are **not**
proof of an actual Mongo session/rollback. Real runtime binding is supplied by the
Spring Mongo transaction manager; five native tests are written for that behavior.
Pair rollback atomicity is also **not** global linearizability with existing
consume/apply/completion/recharge writers, which do not share one discount fence.

All existing execution/owner/provider flags remain OFF/blank. No new flag or index,
no routing/deployment/cloud/Git change, and no shared/production datastore access.
This endpoint remains @MigrationWrite, not a safe read-shadow endpoint.

## File inventory and baseline

Isolated copy: `C:/Users/tiwaris5/vedicmeet-build/snapshots/discount-cancel-parity-20261118`.
Java baseline is a file manifest, not an invented clean Git revision:1205paths,
SHA256 `907A9FD804F1B3D098907CF881590584450898374B18F85EE24B822DA2590B67`.
Baseline: `C:/Users/tiwaris5/vedicmeet-build/runs/discount-cancel-base-before-20261118.json`.
Frozen candidate manifest: same runs directory, `discount-cancel-full-before-20261118.json`.

Thirteen paths (M=replace, A=add), relative to Java project:

```text
M src/main/java/com/vedicmeet/appserver/realtime/MongoAppSocketSessionStore.java
M src/main/java/com/vedicmeet/appserver/offer/OfferConsumeService.java
M src/main/java/com/vedicmeet/appserver/offer/OfferController.java
M src/test/java/com/vedicmeet/appserver/offer/OfferConsumeServiceTest.java
M src/test/java/com/vedicmeet/appserver/realtime/MongoAppSocketSessionStoreWaitlistTrackingTest.java
M src/datastore-test/java/com/vedicmeet/appserver/consultation/ConsultationDatastoreTest.java
A src/main/java/com/vedicmeet/appserver/offer/OfferCancellationStore.java
A src/main/java/com/vedicmeet/appserver/offer/OfferRemovalInput.java
A src/test/java/com/vedicmeet/appserver/offer/DiscountCancellationRegressionTest.java
A src/test/java/com/vedicmeet/appserver/offer/DiscountRemovalNodeParityTest.java
A src/test/java/com/vedicmeet/appserver/offer/DiscountRemovalHttpTest.java
A src/test/resources/discount-cancel-node-735a12d.json
A tools/generate-discount-cancel-fixtures.cjs
```

## Verification evidence and limits

- Before changes: **4 tests /4 assertion failures**, zero errors/skips, 02:58:03 IST,
  1m16s; `maven-discount-cancel-red-20261118.log`.
- Final focused: **268 passed**, zero failures/errors/skips, 03:07:24 IST,26.432s;
  `maven-discount-cancel-focused2-20261118.log`. The initial broader run failed5
  checks because the extracted Node no-op helper lacked its ObjectId import in
  the harness. Restored that source binding; no business assertions removed.
- **54 actual cached-source observations**:45 HTTP,4 service,5 release-helper cases.
  Uses actual Joi17.13.3 and Mongoose8.14.1 casting/timestamps with synthetic driver
  update methods. Java HTTP tests use real JWT/filter/roles/MVC/Jackson/controller
  and repository code, but synthetic account/storage/transaction-resource I/O.
- Three new default classes:110 tests (4 regression,58 source/guard checks,
  48 HTTP/auth/gate checks). Native additions5: paired cancellation, second-write
  rollback, unchanged historical usage, single-refund race, outbox-failure rollback.
- Fixture regeneration reproduced all **1212** source/tools/pom paths:
  `F348B15D17EDE2D28BD0A40355E94F3B2E76F3535A0D918A0310EE5E2BDB46C1`.
  Actual local/prod profiles excluded; no root.env or Git state copied. Frozen
  source/test/config/resource/tool inputs will not change during verification.

Full default suite: **14,482 passed /449 suites**, zero failures/errors/skips and
zero stale XML reports, **03:11:10 IST**,2m53s.599main/461default-test source files
were freshly compiled during focused checks; full run reused unchanged outputs,
**not a second CLEAN rebuild**. Native363written methods: **compiled, ZERO
executed**,03:12:10 IST,19.444s. No Surefire/container/native-service attempt.
Package: **BUILD SUCCESS**,03:12:47 IST,15.195s.1243archive entries;five required
production classes and exact tested application.yml present. Targeted checks
found no actual local/prod/.env/.p8/test-fixture/Testcontainers artifacts. This is
not an every-byte secret scan. JAR was not started/deployed. SHA256:
`1311473217D946B630E91F1F8FE7C23FF7BB6220CF19B16DD8C048C95D06B829`.

Delivered13files at **03:13:36 IST**:six originals backed up/hash-checked,seven
additions. Whole1212input set matches the tested candidate. Backup:
`C:/Users/tiwaris5/vedicmeet-build/delivery-backups/discount-cancel-20261118`.
Delivery receipt: `C:/Users/tiwaris5/vedicmeet-build/runs/discount-cancel-delivery-20261118.json`.
Full-process receipt in that runs directory: `discount-cancel-full-process-20261118.json`.
Machine summary beside this report: `discount-cancel-verification-20261118.json`.
Docker remains stopped; no shared Atlas/Redis/provider substitute is permitted.

A fresh reader understood the safety/verification boundaries and requested clearer
shared-vs-frozen reproduction wording; updated those instructions and avoided a
blanket removal-parity claim. This is document comprehension only, not independent
source review, test execution or human release approval.

## Remaining risks and next actions

- Execute the five native tests and full native suite only with an explicitly
  approved isolated local Mongo replica set/Redis stack. Compilation is not proof.
- Stale active-state deactivation, consume/apply lease loss and cross-writer
  serialization still need coordinated fencing/native races. This repairs the
  covered cached-source removal contracts, not all removal/runtime parity or the
  entire discount subsystem. Historical records are not repaired.
- Caller-supplied userId authority, missing/null/array JSON root/parser bodies,
  exotic cast-error formatting/dirty-data shapes and deployed Node runtime need
  separate review. Reference runtime26.13.1 is not source Docker Node20 execution.
- Full mobile/Socket.IO-to-Mongo/provider/financial/load/soak/restore and human
  release sign-off remain open. No permission to activate any gate follows here.

## Reproduction and rollback

PowerShell (fresh qa-* output directory, never workspace/home/cache root):

Run the shared-checkout command below **only after delivery** and compare its
input manifest to the frozen receipt first. It certifies only the files actually
present when you run it, not an arbitrary later edited checkout. To rerun the
original candidate instead, use the isolated copy path above for Set-Location;
keep a NEW qa-* output/log so the original evidence is not overwritten.

```powershell
Set-Location -LiteralPath 'C:/Users/tiwaris5/OneDrive - Reed Elsevier Group ICO Reed Elsevier Inc/CLAUDE Projects/Vedicmeet/new-app-server-java'
& ./tools/run-consultation-qa.ps1 -Offline `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-discount-cancel-review" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/discount-cancel-review.log" `
  -Test 'Discount*Test,OfferConsumeServiceTest,MongoAppSocketSessionStoreWaitlistTrackingTest,AppSocketSessionServiceTest,ActiveOffer*Test'
```

Omit Test for full default tests. Omit Offline once if public Maven dependencies
need downloading. Ordinary Java tests use the checked-in fixture; Node/npm is
needed only to regenerate it using the pinned isolated public references. Never
import production.env or start Docker for these default checks.

For rollback after this delivery, restore only the six backed-up originals and retire only
the seven listed additions if rollback is approved. Keep gates OFF; do not reset
Git, overwrite unrelated changes or attempt historical money/usage repairs.
Backup and receipt locations are recorded above; no live data/state was mutated.
