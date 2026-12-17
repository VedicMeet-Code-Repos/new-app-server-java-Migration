# Offer eligibility and user-segment read parity

18 November 2026. Source specification was written before implementation. Fixes
and the full default suite pass in offer-stats-parity-20261118-0140. Packaging and
guarded shared delivery are complete; no native execution or production/provider
validation is claimed. Full migration remains NOT_CERTIFIED / NO-GO.

## Current status and scope

Implemented: source batched waitlist statistics/shared read context; String failure
IDs versus ObjectId topup IDs; runtime-local date cutoffs; exact segment thresholds/
order/partial-error/coercion behavior; source daily-window parsing; eligible DTO
validation and error envelopes. API route/roles and all write/owner gates unchanged.

Final focused561passed,0failures/errors/skips,02:07:42 IST,1m34s. Actual reference:
225synthetic observations of Node stats/segment/engine/controller and Joi17.13.3;
function outputs, query types/reuse, real JWT/filter/role/MVC/Jackson responses.
Account/Mongo I/O is mocked; no real database or provider delivery is proved.
The focused test total is not an observation count or a user-load measurement.

Final candidate1199src/tools/pom paths:
2F3EF3E92BA76D117C041066AFBBD65908A7EB2532BBF96C090C78A48B67B1C8.
Regenerating the reference fixtures left that entire hash/path set identical.
Full default **14,232passed /443suites,0failures/errors/skips**,02:11:43 IST,3m05s;
no test selector or stale report. All1199input paths/hashes match before/after.
Main596and all455default-test sources were freshly compiled in preceding focused
runs; final default reused unchanged outputs, not another CLEAN rebuild.
Native profile compiled **356written methods, ZEROexecuted**,02:12:57 IST,22.862s.
Three new native tests cover String-ID/device/phone facet results, read-only topup/
segment behavior and actual Mongo offer joins/daily-window filtering. Their
assertions remain unexecuted. Docker stays stopped by explicit user choice.

JAR built02:13:50 IST,15.074s;1,240entries. All seven production offer classes are
present, packaged application.yml matches tested source, and targeted filename
checks found no actual local/prod profiles,.env,APNs keys, test classes/fixtures
or Testcontainers library. This is not a bytewise archive secret scan. JAR SHA256:
DE4D55131F10B86E50084A8F022A1223E98CB4EE9B8FE6A49FFC15F7614F23BC.

Delivered02:15:52.222 IST:15paths,7replacements backed up and8additions. All1199
shared inputs matched tested source at02:15:52.032. No unrelated, legacy or Git
changes, flags, owners or routing were overwritten/activated. Machine receipt:
`offer-stats-verification-20261118.json`. This is local evidence, not release approval.

## Source and end-to-end path

Cached Node origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1 and user-app
a70b65fdb6ed8dd92293e4b95bc3da6326443c9b, both rechecked locally, not a fresh fetch
or deployed-SHA assertion. User app useOfferEngine -> services/offer.service.js
POST /api/v1/offers/eligible -> generic user/consultant authorization -> offer
controller -> offer-engine.service.js -> user-segment.service.js -> users,
waitlists, wallet_transactions, offer_rules / variants / user_offer_states.
Eligible results inform consultant mode cards and booking offers. The segment
helper is also called from offer consumption/active-offer selection. No socket,
Redis billing clock, queue, notification or provider call belongs to these reads.

Java route is POST /v2/v1/offers/eligible, with the existing authorized roles and
body validation. It remains read-only, not @MigrationWrite. Existing mutation
routes retain their gates; neither client identity policy nor write logic changes.
Success remains HTTP200 {success:true,message,data,count}; controller validation
and service failures retain their current source-specific400/500 envelopes.

## Historical discovery: discrepancies reproduced and fixed

- Current Java counts failed waitlists using user_id:ObjectId. Current Node
  getWaitlistConsultationStats uses user_id:userObj._id.toString(), matching the
  String identifier in waitlist documents. MULTIPLE_FAILED_24H can be omitted.
- Java retains seven sequential waitlist counts, repeats the user lookup in the
  eligible flow and separately computes its trigger count. Node uses one facet
  aggregation and passes the already-loaded user/stats to segment evaluation.
- Java hardcodes UTC day-start, whereas Node uses process-local setHours(0,0,0,0).
  Target runtime zones need alignment; do not assume deployed timezone.
- Java's invalid-date fallback to epoch and incomplete numeric coercion may alter
  recharge/inactivity/signup boundary segments. Source-generated cases will decide
  which changes are confirmed; do not rewrite business thresholds speculatively.

Confirmed red proof at01:45:20 IST:5regressions,5failures,0errors/skips against
unchanged production classes. In addition to the String-ID omission, invalid
recharge dates incorrectly enabled72-hour segments, null offline-log entries
incorrectly added signup segments, hex-wallet coercion differed and the eligible
flow loaded the user twice. Log:maven-offer-stats-red-20261118.log. First focused
source-function/query run then passed292tests at01:52:59 IST.

The related display/controller audit exposed two additional current-source gaps:
the shared daily-window parser rejected valid Number-based hour spellings and
treated those restricted windows as all-day; eligible DTO validation ignored most
of its source schema. A second red run compared196actual Node observations and
failed56of395tests,0errors/skips,01:57:00 IST. No golden output was rewritten to
match Java. The next focused run passed474tests at02:00:30 IST, before adding more
coercion/precision/order boundaries. At that intermediate checkpoint the complete
suite and shared delivery had not happened; the final receipts above supersede it.

Expanded boundaries first exposed one Joi decimal-normalization mismatch for
the String -.0 at output/query/HTTP levels:543tests,3failures,0errors/skips,
02:03:20 IST. Java had accepted zero where Joi rejects an unsafe spelling. Fixed
the Java normalization from the actual Joi implementation, kept the oracle, added
six sibling zero spellings and reran561focused tests successfully. No changed
assertion, test skip or weaker timeout was used to obtain the pass.

## Eligible DTO and display-window contract

Actual source eligibleSchema (Joi17.13.3, matching npm lock) validates in declaration
order: required nonempty String userId; optional mode CHAT/CALL; optional nonempty
String consultantId; optional safe nonnegative integer consultationCount (decimal
String conversion allowed); optional consultantStatus ONLINE/OFFLINE. device_info
and device_id accept any value. Unknown fields fail only after known-field rules.
Keep the exact400success:false/message payload, including any.only enum errors,
empty/null/type distinctions, integer/minimum/safe-number errors. Context is
validated even though the actual engine ignores mode, consultant, status and the
caller-provided count. Its trigger must use stored stats, never the supplied count.

Whitespace userId is a nonempty Joi String: it reaches source ObjectId validation
and returns500 with the standard safe constructor error, rather than an invented
400 or raw Java exception. Malformed root JSON/array bodies are separately tested
through MVC for400/no-storage; framework parser-body equality against Express is
not certified by those checks. No error policy for other offer mutation routes is
changed here. No cross-user request-ID ownership hardening is silently introduced.

Daily clock windows still use Asia/Kolkata and inclusive start/exclusive end,
including overnight wrapping. Source parses hour/minute via Number then integer/
range checks:10.0,1e1,0xA,0b1010 and ECMAScript whitespace are valid ten-hour forms.
Do not replace this with Java parseInt or silently broaden invalid windows. Truly
invalid/equal endpoints keep the source all-day fallback. This shared helper is
also used by offer consumption; its current-source time-window semantics now
receive independent golden coverage. No consumption counter/state logic changes.

## Implemented scoped specification

Preserve Node's nine stats fields: consultationCount (completed private calls by
phone), consultationCountByDevice (latest device UUID only), total/today/last7d/
last14d/last21d/last30d consultations, and failedIn24h. Use the exact source facet
and conditional fields, date cutoffs and BSON identifier types. Missing aggregate
result/branches/counts follow source zero defaults. A null user returns zero stats
without storage. A missing eligible user returns [] without downstream reads.

Read latest topup for the actual BSON user _id, transactionFor topup, userType user,
numeric transactionType0, newest createdAt first. Node starts this and standalone
stats together; sharing stats in eligible must avoid recomputation, even when all
counts are zero. Do not use a Java background executor merely to parallelize these
small synchronous Mongo reads; no latency/performance equivalence is asserted.

Preserve segment order and exact threshold comparisons: >200 wallet; recharge
>72h and >50% remaining (two aliases); >100 same-day recharge; gap windows;
>=2 failed attempts; descending exclusive inactivity bucket30/21/14/7days;
signup age<=24h/48h. Keep source future-date and nullish/truthy distinctions.
Daily offer-rule time windows remain Asia/Kolkata; waitlist today uses runtime
local day-start. A clock seam may make boundaries deterministic without changing
the public constructor/dependency or importing environment credentials.

getUserSegments retains whole-body best-effort error behavior and ordered partial
segments on a later error. Eligible stats failure propagates to the existing
controller500 contract; segment-only recharge failure remains best effort. Capture
query shapes/types and actual Node function results with synthetic models, not
mock expected outputs invented from the Java implementation.

Shared read context means only reuse of already-read Java objects. It does NOT
create a Mongo transaction/readConcern snapshot or guarantee that user, topup,
stats and rule reads see one database instant. Synchronous Java driver reads do
not reproduce Promise.all latency, although attempted reads/result/error behavior
is covered. No asynchronous executor or cache was added to imply otherwise.

Date scope: native BSON Dates and the covered ISO/numeric/null/invalid/wrapped-log
forms are verified locally. There is no new rawDate field/protocol. Arbitrary
implementation-dependent V8 freeform Date.parse spellings are NOT certified by
this implementation or fixture set. Historical mixed timestamp representations
need TEST data/schema review and additional parity cases before a broader claim.
Invalid supported inputs become NaN comparisons, not epoch0. This limitation is
an open parity gate, not an approved change to client behavior or a statement that
all legacy date formats have been migrated.

Source quirks explicitly retained pending separate review: a falsy/missing phone
omits the phone predicate and counts all completed records; failed statuses spell
cancelled (not canceled); future consultation timestamps satisfy lower-bound-only
windows. No cross-user authorization, manual-coupon, active-offer mutation,
counter, wallet/ledger, index or query-admission policy changes are approved here.

Batching round trips is not proof of faster database execution: Node's first-stage
facet may still scan broadly, especially without a phone. No index/performance,
capacity or100-user claim will be made without real TEST plans/load results.

## Verification workflow performed

1. PRE-CHANGE provenance only: initial shared/copy1191inputs/hash287066A60DA032BF097034BCB0FE4A4523A6911E0DA5F5595A615D9DA823B41D.
   This is not the final tested snapshot. Seven replacements/eight additions yield
   final1199inputs/hash2F3EF3E92BA76D117C041066AFBBD65908A7EB2532BBF96C090C78A48B67B1C8.
2. Both red selections ran and failed before their respective fixes; all failed/
   intermediate/final logs remain. Old countDocuments fixtures were replaced with
   current source facet/context assertions, preserving their meaningful trigger,
   pipeline, no-user and segment checks; full source query goldens independently
   assert IDs, dates and context reuse. No test/assertion skip or weakened deadline.
3. Final focused561 and complete default14232 passed on frozen1199inputs, with no
   selector in the full run and zero stale reports. Native356methods compiled only.
4. JAR packaged after tests with tests skipped only for packaging, then targeted
   required-class/default-config/archive checks passed. No service was started.
5. Delivery checked the untouched1191input target against its pre-change guard,
   copied exactly15allowed paths with7original backups, then compared the entire
   target to the final1199input manifest. No unrelated/legacy/Git/activation changes.

Native execution, actual Mongo query/index performance, HTTP/socket/provider E2E,
100-user load/soak, remaining authority/privacy/money and human release gates stay
open. Compilation or synthetic source/query agreement is not those proofs.

## File-by-file handover and rollback

| Path relative to Java project | Delivered change |
|---|---|
| src/main/java/com/vedicmeet/appserver/offer/OfferWaitlistStats.java | New exact facet and independent zero/result projection |
| src/main/java/com/vedicmeet/appserver/offer/OfferSegmentPolicy.java | New pure ordered segment/coercion/date policy; partial-error behavior |
| src/main/java/com/vedicmeet/appserver/offer/OfferEligibilityInput.java | New source eligibleSchema validation/error order and safe-number normalization |
| src/main/java/com/vedicmeet/appserver/offer/UserSegmentService.java | One stats read, preloaded context, typed IDs, clock seam and read-error handling |
| src/main/java/com/vedicmeet/appserver/offer/OfferEngineService.java | Shared user/stats reuse, source invalid-ID error and injectable runtime clock |
| src/main/java/com/vedicmeet/appserver/offer/OfferTimeWindow.java | Number-based source hour/minute parser; existing fallback/IST/ranges retained |
| src/main/java/com/vedicmeet/appserver/offer/OfferController.java | Eligible-only full validation before service; other mutation handlers unchanged |
| src/test/java/com/vedicmeet/appserver/offer/OfferSegmentRegressionTest.java | Five original red regressions, now passing |
| src/test/java/com/vedicmeet/appserver/offer/OfferSegmentNodeParityTest.java | 453actual-source result/query/type/context checks |
| src/test/java/com/vedicmeet/appserver/offer/OfferEligibilityHttpTest.java | 79JWT/filter/role/MVC/Jackson and source-body tests; mocked account/Mongo |
| src/test/java/com/vedicmeet/appserver/offer/UserSegmentServiceTest.java | Existing four segment checks now feed the source batch result |
| src/test/java/com/vedicmeet/appserver/offer/OfferEngineServiceTest.java | Existing four pipeline/trigger/no-user checks now assert shared context |
| src/test/resources/offer-segment-node-735a12d.json | 225synthetic Node/controller/Joi observations and source hashes |
| tools/generate-offer-segment-fixtures.cjs | Reproducible pinned-source oracle; no bootstrap/datastore/provider |
| src/datastore-test/java/com/vedicmeet/appserver/consultation/ConsultationDatastoreTest.java | Three native offer tests written/compiled, NOT executed |

Original seven files are preserved under
`C:/Users/tiwaris5/vedicmeet-build/delivery-backups/offer-stats-20261118-0215` with
relative paths. No files were deleted or committed. A reviewed rollback restores
only those originals and removes the listed eight additions after checking for
later edits, then reruns default QA. No rollback, database/index change or traffic
cutover was performed.

Final read-only check verified all seven backup hashes against the pre-change
manifest. The documentation reader check resolved the historical/status/read-
context/date-scope ambiguities; it is comprehension review only, not code audit,
native execution or human sign-off.

## Local reproduction and remaining release gates

From the Java project, `./tools/run-consultation-qa.ps1 -Offline` runs default
isolated QA; omit Offline only if public build dependencies are uncached. Select
OfferSegmentRegressionTest,OfferSegmentNodeParityTest,OfferEligibilityHttpTest
with the Test parameter for the new classes. This uses fake/local test settings,
not actual .env/prod profiles. Do not start Docker or pass Datastores/SmokeStart
under this receipt. A packaged JAR does not make API startup usable without an
approved isolated Mongo/Redis environment, and does not authorize production.

Maven uses checked-in reference fixtures; it does not execute Node/npm. Regeneration
uses cached735a12d source and isolated Mongo driver6.12.0/Joi17.13.3 reference
packages under USERPROFILE/vedicmeet-build/node-reference. Source/reference Joi
version and npm-lock integrity entries match. Reference Node26.13.1 is not a
deployed-runtime assertion. No actual credentials/models/bootstrap are imported.

Still open: native Mongo/Redis execution, first-stage facet/index/query performance,
runtime-zone/historical timestamp review (including uncertified V8 freeform dates),
framework root-JSON error-body equality, complete Node/Java HTTP/socket/provider
comparison,100-user load/soak, restore, remaining authority/privacy/money decisions
and human release approval. The existing nine-route/static-finding inventory was
not recomputed by this increment; route counts alone are not parity proof.
