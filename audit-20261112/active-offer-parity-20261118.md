# Active-offer migration audit — 18 November 2026 (spec73)

Status: **nine verified files delivered; all1205 scoped inputs match tested copy**.
Full application migration remains **NOT_CERTIFIED / NO-GO**. This is one bounded
increment in the existing migration, not a full-service sign-off.

## Source and user journey

Read-only cached Node `origin/production`:
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`. No fresh fetch or deployed-SHA claim.
User mobile cached production `a70b65fdb6ed8dd92293e4b95bc3da6326443c9b`:
`src/screens/splash.js`, `src/hooks/useOfferEngine.js`, `src/utils/syncOfferState.js`,
`src/services/offer.service.js`; the same refresh is called after call/book/cancel.

Flow: mobile refresh -> `POST /api/v1/offers/active` -> offer controller ->
`offer-consume.service.js/getActiveOffer` -> users/waitlists and offer/coupon
states -> offer_rules/offer_variants/v2_coupons -> selected Redux offer/coupon.
Java equivalent: **POST /v2/v1/offers/active**. One existing route rechecked;
no new endpoint declarations. No timer/notification/wallet/provider changes.

Important: this POST is **not read-only**. Existing source may deactivate stale
state and call consumeOffer. Java retains role protection plus @MigrationWrite;
default global writes remain OFF. Source accepts request userId, not a silently
substituted principal. Account/target authorization is still a release-review gate.

## Confirmed discrepancies repaired and delivered

| Finding | Corrected behavior | Evidence boundary |
|---|---|---|
| Four manual-coupon fields dropped | pricingType/PER_MINUTE fallback, fixedPrice, applicableModes/[] fallback, duration | Exact source aggregate shape; native test written, not run |
| Active variant lookup used state.variantId | Join **offer.variants**, then filter active variants | Exact source aggregate shape; native test written, not run |
| Failed consume ignored | false/missing success aborts; do not report BEST after conflict/expiry/failure | Actual source function and controller; consume adapter mocked |
| Projected best offer returned instead of full rule | Reload full rule, preserve full fields and populate active variants | Actual source + pinned Mongoose population with synthetic query results |
| Rule population order lost | Original ref order, duplicates and dangling-ref omission preserved | Deliberately shuffled synthetic variant result order |
| Internal errors exposed instead of source sentinel | Source HTTP500 envelope with error OFFER_CONSUME_ERROR, including nested consume409/410 | Real Java JWT/filter/role/MVC/Jackson/controller/service; I/O mocked |
| Active object-field validation too loose | Source appliedCouponSchema fields: required nonempty String userId, any device fields, unknown-key rejection; invalid ObjectId reaches500 | Actual source Joi/controller observations for object bodies |

Preserved source quirks: active manual coupon takes priority; a raced already-active
state skips consume but still reloads the full rule; if that rule disappears,
fallback is **original eligibleOffers[0]**, not filtered offersInWindow[0]. The
duplicate-$and validity-filter bug is not silently changed. Source-specific HTTP
500 on activation failure is retained, not replaced by the nested409/410 status.

## Files and scope

Candidate source:
`C:/Users/tiwaris5/vedicmeet-build/snapshots/active-offer-parity-20261118`.

Three replacements: OfferConsumeService (response/reload/error behavior and a
Clock seam for active selection only), OfferController (active DTO validation),
ConsultationDatastoreTest (two native methods). Six additions: OfferActiveInput,
ActiveOfferRegressionTest, ActiveOfferNodeParityTest, ActiveOfferHttpTest,
active-offer-node-735a12d.json, generate-active-offer-fixtures.cjs.

Exact paths relative to the Java project (M = replacement, A = addition):

```text
M src/main/java/com/vedicmeet/appserver/offer/OfferConsumeService.java
M src/main/java/com/vedicmeet/appserver/offer/OfferController.java
M src/datastore-test/java/com/vedicmeet/appserver/consultation/ConsultationDatastoreTest.java
A src/main/java/com/vedicmeet/appserver/offer/OfferActiveInput.java
A src/test/java/com/vedicmeet/appserver/offer/ActiveOfferRegressionTest.java
A src/test/java/com/vedicmeet/appserver/offer/ActiveOfferNodeParityTest.java
A src/test/java/com/vedicmeet/appserver/offer/ActiveOfferHttpTest.java
A src/test/resources/active-offer-node-735a12d.json
A tools/generate-active-offer-fixtures.cjs
```

Java baseline is a **file-manifest snapshot**, not an invented clean Git revision:
1199 paths/hash `2F3EF3E92BA76D117C041066AFBBD65908A7EB2532BBF96C090C78A48B67B1C8`.
Baseline receipt: `C:/Users/tiwaris5/vedicmeet-build/runs/active-offer-base-before-20261118.json`.
Frozen candidate receipt: the same directory, `active-offer-full-before-20261118.json`.

No existing consume/apply/cancel state writer was rewritten; no new writer,
lease, counter, transaction, index, activation path or provider call was introduced.
Do **not** wire this side-effecting method into booking. Spec57 deliberately
keeps booking price selection side-effect-free and finalizes usage at completion.

## Verification and reproducibility

- Before application changes: **5 tests, 5 assertion failures, zero errors/skips**,
  02:32:35 IST; `maven-active-offer-red-20261118.log`.
- Five regression tests passed after the application patch. The first broader run
  failed45/599 assertions because the new harness mixed two fixture encoders and
  one numeric assertion distinguished Long5 from Integer5. Fixed the harness
  representation, not business assertions; kept all scenario/result/query checks.
- Final focused: **601 passed**, zero failures/errors/skips, 02:41:13 IST,
  57.100s; `maven-active-offer-focused3-20261118.log`.
- **53 actual cached-source observations**: extracted unchanged getActiveOffer and
  throwError, actual source controller/Joi17.13.3 and rule schema. Segments,
  consume and storage are synthetic adapters. Actual Mongoose population uses
  **8.14.1**, matching source npm-lock version and integrity. Dockerfile uses npm ci;
  the older8.9.3 reference was replaced before the final freeze. Reference Node
  runtime26.13.1 is **not** a deployed-runtime claim (Dockerfile selects Node20).
- Three new default test classes contain **140 tests** (5 regression,110 source
  output/query/codec checks,25 HTTP/security/gate checks). These are not140
  provider/native/end-to-end journeys. Full-suite result is reported below.
- Fixture regeneration reproduced all **1205** scoped source/tools/pom paths:
  `907A9FD804F1B3D098907CF881590584450898374B18F85EE24B822DA2590B67`.
  Actual local/prod profiles excluded; no root.env/Git state copied. No source,
  config, resource or tool edits after the final full-suite freeze.

Full default run: **14,372 passed / 446 suites**, zero failures/errors/skips and
zero stale XML reports, **02:44:28 IST**, 2m47s. Launcher completed02:44:30.
597 main /458 default-test source files were freshly compiled in focused checks;
full execution reused their unchanged outputs, **not a second CLEAN rebuild**.
Native profile: **358 written methods compiled, ZERO executed**, 02:45:37 IST,
18.705s. The two additions exercise coupon projection/defaults and rule-variant
lookup; compiling them is not executing Mongo aggregation. No container attempt.
Package: **BUILD SUCCESS**, 02:46:14 IST,15.807s. JAR has1241entries, the three
required production classes, exact tested application.yml and no targeted actual
local/prod/.env/.p8/test-fixture/Testcontainers artifacts. This is a targeted
archive check, not a scan of every byte for secrets. JAR was not started/deployed.
SHA256: `AF1F8E9BBAF86B5CCCC1E01185101670A905600B667017413292511407BF1840`.

Shared delivery: **nine files**, three replacements and six additions, delivered
**02:47:09 IST**. All1205 input paths/hashes matched the tested source; each of
the three original backups was hash-verified against the1199-path baseline.
Backup: `C:/Users/tiwaris5/vedicmeet-build/delivery-backups/active-offer-20261118`.
Delivery receipt: `C:/Users/tiwaris5/vedicmeet-build/runs/active-offer-delivery-20261118.json`.
Full/default process receipt: the same runs directory, `active-offer-full-process-20261118.json`.
Machine summary beside this report: `active-offer-verification-20261118.json`.
Legacy code/Git state, flags/owners, infrastructure/routing and production unchanged.
Docker stayed stopped; no shared datastore/provider substituted for native tests.

Documentation reader check: a fresh reader correctly identified the evidence
limits and remaining mutation risks. Added exact paths, baseline fingerprints and
reproduction/rollback details in response. This was document comprehension only,
**not** independent source review, testing or human release sign-off.

## Still open — do not certify these from this increment

1. Stale active-state _id-only updates remain source-shaped but unsafe against
   concurrent state replacement/rule changes. Requires coordinated atomic/fenced
   mutation design, native concurrency/rollback tests and whole-discount ownership.
2. Existing consume/apply paths still need lease-loss/atomic multi-document
   hardening. The mocked consume result proves caller behavior, not lock/wallet
   correctness. Existing remove route misses the source coupon cancellation;
   preserve this as a confirmed remaining gap, not a passing parity claim.
3. Active phone-count casting/null/missing-phone behavior, other mutation DTOs,
   unexpected dirty variant-reference shapes and source runtime behavior need
   separate parity/data review. Missing/null/array root bodies and Express parser
   error-envelope equivalence are not certified by the object-body HTTP corpus.
   No schema/data mutation or index rollout here.
4. Native Mongo execution, real Node-vs-Java HTTP/database flows, mobile, providers,
   production-runtime alignment, broad authorization/privacy, financial invariants,
   load/soak, backup/restore and human rollout approval remain required.

## Run and rollback

Local focused checks (PowerShell, repository root):

```powershell
Set-Location -LiteralPath 'C:/Users/tiwaris5/OneDrive - Reed Elsevier Group ICO Reed Elsevier Inc/CLAUDE Projects/Vedicmeet/new-app-server-java'
& ./tools/run-consultation-qa.ps1 -Offline `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-active-offer-review" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/active-offer-review.log" `
  -Test 'ActiveOffer*Test,OfferConsumeServiceTest,OfferSegmentNodeParityTest'
```

Use a dedicated qa-* output directory, never a workspace/cache/home root. Omit
Test for full default tests; omit Offline once if public Maven dependencies need
downloading. The runner injects synthetic secrets and closed loopback endpoints;
never import production.env. No Node/npm reference setup is needed for ordinary
Java tests; the checked-in golden fixture is used. Regeneration requires the
pinned isolated public reference libraries described above and cached Node ref.
Native tests must wait for an explicitly approved isolated local Docker engine;
do not substitute shared Atlas/Redis. No production startup/deployment authorized.

Rollback this increment: keep write/owner/provider flags OFF; restore only the
three original files from the recorded delivery backup and retire only the six
listed additions after review. Do not reset Git, overwrite other changes or
perform blind data repairs. No live data/state/schema rollback is needed because
this work never activated the candidate or touched shared/production data.
