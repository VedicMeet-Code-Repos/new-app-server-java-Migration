# Consultation migration audit — latest verification 19 November 2026

## Current verified increment: spec81 expanded Mongo checks and checkout repairs — 19 November 2026

Native **324/391 distinct business methods passed twice;67 remain unverified**.
This adds189 previously unexecuted Mongo-only methods,not189 new features or an
application-parity percentage. Focused17 and23 separate process/selection guards
passed. Full default **14,520 passed/451 suites**,zero failures/errors/skips/stale
reports;44 focused unit cases also passed. No native business method was deleted.

Fixed two confirmed defect families in four ecommerce classes:completed payment
replay lost its provider-order binding after SDK cleanup;COD and online known-
abort retries could exhaust before the competing transaction committed. The
private completed-order pin is written atomically and requires successful linked
states;bounded jitter happens after rollback. Unknown commits are not replayed,
provider calls stay outside transaction retries,and the five-attempt limit stays.
Public response contracts,money/GST/coupon formulas and default-OFF gates remain.

Added ten default regression cases,corrected three fixtures without removing
their outcome assertions,and strengthened eleven rollback checks to require
actual Mongo validator121 provenance. R1/R2 red runs and the old-code two-failure
binding proof remain recorded. Two misclassified timer methods remain unchanged
in the full Redis suite;their exclusion corrects a review error,not a green skip.
Both were attempted in R1 without valid Redis prerequisites;neither contributes
to the324-method verified set. Here67 means without valid required-environment
proof,not necessarily never attempted under any configuration.
R3 failed in setup during host sleep/resume;identical-source R4 passed. No driver
timeout was enlarged to obtain green results. All six owned Mongo attempts
stopped;all seven current-stage temporary QA idle requests were released.

Package built:914 application entries,910 unchanged,exactly four ecommerce classes
changed;no added/removed app entries or test helpers/actual local/prod YAML shipped.
Eleven tested input/guide paths delivered15:32:00 IST;17 originals backed up and
hash-checked;all1,221 scoped inputs match the tested source. Original backup:
USERPROFILE/vedicmeet-build/delivery-backups/native-expanded-20261119-eb1c0eb48d.

Docker stayed stopped. No shared service/provider,legacy/Git,production routing,
execution flag or financial owner changed. Real Redis,remaining native methods,
full contracts/mobile,TEST providers,authority/preflight,HA/load/restore/cutover
and human release gates remain. **Full migration NOT_CERTIFIED / NO-GO.**
Detail:audit-20261112/native-expanded-parity-20261119.md. Final receipt:
audit-20261112/native-expanded-verification-20261119.json.

## Historical verified increment: spec80 booking entry and HTTP/Mongo publication — 18 November 2026

Two new real loopback HTTP/MongoDB cases passed: the booking response finishes
before publication commits, and a real Mongo publication failure leaves the sent
body unchanged while rolling back continuation authority. Authentication/account
resolution and chat responses are synthetic; these are not full Node/mobile E2E.
41 existing intake/admission/publication cases were also executed. Five existing
failure assertions now require the intended Mongo validator error121; none removed.

The43-case group and exact135-case combined selection passed; the135 ran twice.
Native execution coverage is **135/391 distinct methods;256 remain unexecuted**.
The22 process guards are separate. Full default **14,510 passed/451 suites**,
zero failures/errors/skips/stale reports. Package built;all914 application entries
are byte-identical to spec79. No application,default-test or pom change.

Fixed a Windows QA launcher limit without shortening the exact selection. The
failed R1 launch and failed R2 fixture timeout remain recorded. Windows sleep/wake
overlapped that fixture failure; this is host correlation,not an application-bug
claim. Identical-source R3 passed. All eight owned Mongo children stopped; both
temporary QA idle requests were released. Docker stayed stopped.

Six tested input/guide paths delivered18:18:06 IST;12 original backups hash-checked;
all1,221 scoped inputs match. No shared service/provider,legacy/Git,production,
execution/ownership gate or financial authority change. Remaining256 native
methods,real Redis/providers,full contracts/mobile E2E,authority/preflight,HA,
load/restore/cutover and human release gates remain. **NOT_CERTIFIED / NO-GO.**
Detail:audit-20261112/native-booking-entry-parity-20261118.md. Final receipt:
audit-20261112/native-booking-entry-verification-20261118.json.

## Historical verified increment: spec79 native consultation checks — 18 November 2026

Verified 25 previously unexecuted Mongo-only consultation methods: 12 booking
commit cases and 13 call-persistence cases. The strengthened set and the combined
92-case selection passed, with the combined selection repeated twice. Native
coverage is now **92 of 389 distinct methods; 297 remain unexecuted**. The 21
owned-process guard cases are separate, not additional consultation coverage.

Five failure tests now require the intended native Mongo validator error121;
three add explicit zero-ledger checks. No old assertion was removed or weakened.
No new application defect or runtime repair is claimed. **Full default: 14,510
passed / 451 suites**, zero failures/errors/skips/stale reports. Package built;
all 914 application class/resource entries are byte-identical to spec78.

Five test/runner/guide paths delivered17:09:06 IST; 11 originals backed up and
hash-checked. All 1,221 scoped inputs match the tested snapshot. An interrupted
R2 attempt is retained as unverified; independent recovery found its launcher,
Java process, owned Mongo PID and port absent. Final R3 uses the same input
hashes and fresh reports. Six successful owned runs stopped cleanly; the seventh
launch has separate absence evidence, not a test-pass claim. Docker stayed stopped.

Chat/push/timer/continuation seams remain mocked; selected branches do not call
Redis. The100-operation/12-thread claim test is not100-user capacity proof. Zero
extra complete HTTP endpoints certified. No application/gate/owner/legacy/Git,
shared-service/provider or production activation changes. Real Redis/providers,
full HTTP/socket/mobile E2E, remaining297 native methods, authority/mixed-Node/
admin policy/preflight, HA/unknown commits/load/restore/cutover/human gates remain.
**Full migration NOT_CERTIFIED / NO-GO.** Detail and final receipt:
audit-20261112/native-consultation-parity-20261118.md;
audit-20261112/native-consultation-verification-20261118.json.

## Historical verified increment: spec78 discount writer transactions — 18 November 2026

Four defects reproduced on the old Java writers: failed consume/manual/recharge
activation could leave earlier deactivations committed, and concurrent consume /
manual apply could leave both discount families active. Original and stronger
real-server controls each failed all four cases. Added named Mongo transactions
and a same-actor transaction fence across the participating Java writers. Caught
infrastructure/conflict failures now roll back; source403/410 business cleanup
remains unchanged. No new booking usage, price/refund/timer or HTTP policy.

Full default **14,510 passed /451 suites**, zero failures/errors/skips/stale
reports,18 November16:05:41 IST. Focused288 passed. **67/389 native business
methods passed twice**;322 unexecuted;21 owned-process guards separate. Native
R3 proof is reused only after all757 native-profile inputs match finalR4 exactly;
R4 changed two synthetic HTTP fixtures to stub the new coordination dependency,
not their existing assertions. Real guards and native transactions stay un-stubbed.

Delivered22 code/test/tool/guide paths16:13:05 IST;25 originals backed up and
hash-checked. All1,221 scoped inputs match the tested copy. Package built:914
application entries;906 unchanged,seven changed,one added vs spec77. One changed
record differs only in debug line numbers, independently verified by javap;
the original failed delta-expectation receipt remains recorded. No test helpers
or actual local/prod YAML are packaged. All eight attempted owned Mongo children
stopped; Docker stayed stopped. No legacy/Git or shared service/provider changes.

The additive java_discount_write_fences namespace was created only in synthetic
owned databases. Shared provisioning/existence/ownership remain unverified; no
production namespace or activation was performed. Admin/influencer policy edits,
eligibility outside the transaction and Node writers are not globally serialized.
Zero extra full HTTP endpoints certified.322 native cases,real Redis/providers/
E2E/HA/unknown commits/load/restore/authority/human gates remain open.
**Full migration NOT_CERTIFIED / NO-GO.** Detail:
audit-20261112/discount-fence-parity-20261118.md; receipt:
audit-20261112/discount-fence-verification-20261118.json; rerun:OWNED_MONGO_QA.md.

## Historical verified increment: spec77 offer consume — 18 November 2026

Delivered nine code/test/tool/guide paths at15:03:30 IST;12 originals (including
six tracking docs) backed up and hash-checked. All1,218 scoped inputs match the
tested copy. Full default **14,504 passed /450 suites**, zero failures/errors/
skips/stale reports,15:02:14 IST. **57/379 native business methods passed twice**;
322 remain unexecuted. Twenty-one harness guards passed separately.

Corrected pre-patch baseline:22 default cases/11 failures and10 native cases/six
failures. Five native failures proved Mongo error40 from assigning isExhausted
in both update operators; one proved the missing first-consultation recharge
exhaustion write. Java now replays source limited/unlimited insertion behavior,
__v/default/timestamp shapes, response-only missing-field defaults and the exact
actor-scoped recharge branch, without changing its pre-update response semantics.
Earlier scaffolding failures were corrected separately and are not bug proof.

No usage increment at selection, wallet/refund/timer/price policy or new global
writer protocol. HTTP contract/migration gates unchanged. New consume cases call
the real service/native Mongo; Redis locks are mocked. Zero additional complete
Node/Java HTTP endpoints are certified. Global coordination/partial-write behavior,
322 remaining native cases, Redis/providers/E2E/load/restore/authority and human
financial/release gates remain open. **Full migration NOT_CERTIFIED / NO-GO.**

JAR built:913 application entries,912 byte-identical to spec76 and only
OfferConsumeService.class changed; actual local/prod YAML and test helpers absent.
All five attempted owned Mongo children stopped; Docker stayed stopped. No legacy
Node, Git branch/index/history/configuration, shared service/data/provider or
production activation change. Detail: audit-20261112/offer-consume-parity-20261118.md;
receipt: offer-consume-verification-20261118.json; rerun: OWNED_MONGO_QA.md.

## Historical verified increment: spec76 native payments — 18 November 2026

Four test/tool inputs plus the guide delivered at **10:09:48 IST**, originals and
six project documents backed up/hash-checked. All 1,215 scoped inputs match tested
source. Full default: **14,482 passed / 449 suites**, zero failures/errors/skips
or stale reports, 10:07:11 IST. **47 of 369 native business methods passed twice**
(37 payment, ten prior cancellation/offer); 322 remain unexecuted. Twenty-one
safety guards passed separately. Six new native adversarial methods cover Paytm
proof/replay, changed financial authority, unsafe index admission and Razorpay
cross-channel/event-order races. The initial 31 existing payment cases also passed.

No production application fix was needed for these tests. New test scaffolding's
package-access and malformed-ID mistakes were corrected without changing runtime
visibility/validation or weakening assertions. Real Paytm merchant comparison is
used; provider DTOs/transports remain mocked. Callback/webhook HTTP signatures,
actual provider behavior and full application E2E are not certified.

JAR built; all 913 application entries byte-identical to spec75, native/test
helpers and actual local/prod YAML absent. All six attempted owned Mongo children
stopped; Docker stayed stopped. No main Java, pom, resource, API/index/owner/flag,
legacy/Git, shared-data/provider or deployment change. Full migration remains
**NOT_CERTIFIED / NO-GO**. Detail: audit-20261112/native-payment-parity-20261118.md;
machine receipt: native-payment-verification-20261118.json; rerun guide: OWNED_MONGO_QA.md.

## Historical verified increment: spec75 real MongoDB subset — 18 November 2026

Docker stayed stopped. Five tooling/test inputs and the rerun guide were delivered
at 09:25:25 IST, with two originals backed up and hash-checked. All 1,215 scoped
source/tools/pom paths match the tested copy. No production application logic,
configuration, API, schema/index, owner, flag, legacy repository or Git change.

Full default suite: **14,482 passed / 449 suites**, zero failures/errors/skips or
stale reports, 09:23:10 IST. **Ten of 363 native Mongo business methods passed
twice** on separate owned replica-set processes; **353 remain unexecuted**.
Twenty pure harness guards passed separately. Real cancellation tests verify the
approved single refund, concurrent claims and rollback; they do not certify all
financial flows. The coupon fixture was corrected from source schema evidence,
not by changing production queries or weakening existing assertions.

JAR passed packaging; all 913 packaged application entries are byte-identical to
spec74. Test helpers/native test dependency and actual local/prod YAML are absent.
All four attempted Mongo children were stopped; artifacts retained. Full migration
**NOT_CERTIFIED / NO-GO**. Redis, full contracts/E2E, providers, load, restore and
human approval remain open. Detail: audit-20261112/owned-mongo-parity-20261118.md;
machine receipt: owned-mongo-verification-20261118.json. Guide: OWNED_MONGO_QA.md.

## Historical verified increment: spec74 discount cancellation —18 November2026

13paths delivered03:13:36 IST:6originals backed up/hash-checked,7additions.
All1212scoped inputs match tested copy. Full14482passed/449suites,0failures/errors/
skips,03:11:10 IST,2m53s;focused268passed.363native methods compiled,ZEROexecuted;
Docker stayed stopped. JAR/targeted archive/config/class checks passed. No actual
shared services,provider,Git/legacy,activation/deployment or routing changes.

Waiting/missed cancellation no longer decrements/reactivates historical discount
usage. Remove-offer restores optional IDs,coupon-only success,both-collection
deactivation and current source messages. Paired updates now require a separately
proxied Mongo transaction;refund cancellation entrypoints fail closed without its
resource. This is an explicit atomicity improvement over source partial writes,
not identical failure side effects.54source/Joi/Mongoose observations;synthetic I/O
does not prove Mongo rollback or global cross-writer serialization. Native and
full E2E/provider/financial/load/restore/authority/human gates remain OPEN.
Full migration NOT_CERTIFIED / NO-GO. Detail:audit-20261112/discount-cancel-parity-20261118.md;
machine receipt:discount-cancel-verification-20261118.json.

## Historical verified increment: spec73 active offers —18 November2026

Nine files delivered02:47:09 IST:three originals backed up/hash-checked,six additions.
All1205scoped source/tools/pom inputs match tested copy. Full default14372passed/
446suites,0failures/errors/skips,02:44:28 IST,2m47s;focused601passed.358native
methods compiled,ZEROexecuted. JAR/targeted archive/config/class checks passed.
Docker stayed stopped;no legacy/Git/shared data/provider/activation/deploy changes.

Repaired coupon pricing metadata,rule-wide variant lookup,failed-consume handling,
full-rule reload/populate order,source sentinel500 and active Joi validation.
53actual source/Joi/Mongoose8.14.1 observations;I/O and consume adapter mocked.
This does NOT fix stale-state or consume/apply concurrency,missing coupon removal,
phone-count/dirty-data parity,or target-user authority. Full migration remains
NOT_CERTIFIED / NO-GO;native/provider/mobile/E2E/load/restore/human gates OPEN.
Detail:audit-20261112/active-offer-parity-20261118.md;
machine receipt:active-offer-verification-20261118.json.

## Historical verified increment: spec72 offer eligibility —18 November2026

Fifteen paths delivered02:15:52 IST:7original replacements backed up,8additions.
All1199input paths/hashes match frozen tested source. Complete default
**14,232passed/443suites,0failures/errors/skips**,02:11:43 IST,3m05s; final focused
561passed. Native356written methods compiled,**ZEROexecuted**. JAR and targeted
required-class/default-config/archive checks passed. No Docker startup, actual
shared/production datastore/provider, legacy/Git, activation, deployment or routing.

Fixed String user_id failed-attempt queries, repeated count/user reads, runtime-day
cutoffs, invalid-date/numeric/null-log segment behavior, source Number-based daily
windows and eligible Joi request/status/error contracts.225actual Node/Joi
observations underpin result/query/HTTP checks; account/storage I/O is mocked.
Fewer round trips do not prove performance; shared read context is not a DB snapshot.

Full migration **NOT_CERTIFIED / NO-GO**. Native, DB performance/zone/timestamp
review (including uncertified V8 freeform dates), root-JSON parser-body comparison,
full HTTP/socket/provider/load/restore, authority/privacy/money and human release
gates remain. Current detail: audit-20261112/offer-stats-parity-20261118.md;
machine receipt: offer-stats-verification-20261118.json. Older entries historical.

## Historical verified increment: spec71 LiveKit recording —18 November2026

Eleven recording/protocol/test paths delivered at01:30 IST; three replacements
backed up and eight additions. All1191input paths/hashes match the frozen tested
copy. Full default **13,695passed/440suites,0failures/errors/skips**,01:25:56 IST,
2m51s; final focused1202passed. Native353written methods compiled,**ZEROexecuted**.
JAR packaging/targeted config/archive checks passed. No activation, deployment,
provider/shared datastore, legacy-code or Git-state changes; Docker stayed stopped.

Fixed real-SDK projection/type/oneof loss, URI/storage mismatches, duplicate legacy
output request fields, stop-error classification and per-operation client/pool
creation. Docker/npm SDK2.15.4/protocol1.46.6 is primary; older pnpm proof is historical.
Structured credential redaction is an explicit source-JSON security exception.
Room/waitlist authority, source duplicate-recording behavior, actual provider/S3,
native datastore, full HTTP/socket/load/restore/financial and human release gates
remain OPEN. Local green is **NOT_CERTIFIED / NO-GO** for full migration.
Current detail: audit-20261112/livekit-egress-wire-parity-20261118.md;
machine receipt: livekit-egress-verification-20261118.json. All older entries below
are retained as history, not the current input-set receipt.

## Historical verified increment: history/payment —18 November2026

22 paths delivered (ten replacements backed up, twelve additions). Consultant
wallet/payout read contracts, numeric/response persistence boundaries, exact GST
stages, configuration truthiness and best-effort PhonePe handoff were corrected
against cached Node735a12d. No activation, legacy or Git-state change.

Full default **12,514 passed/438 suites, zero failures/errors/skips**,17 November
23:58:23 IST. All1183input paths/hashes were stable and exactly match the delivered
shared tree. Main/all450default-test sources were freshly compiled during the
preceding focused pass; final default run reused those unchanged outputs, not
another CLEAN. Native351methods compiled,**ZEROexecuted**. JAR build/targeted
archive/default-config checks passed. Docker stayed stopped; no real providers,
shared/production datastores or traffic routing was used.

Earlier one-test servlet failure, payment red cases, interrupted invocation and
packaging setup failures are retained, not erased or called application fixes.
Current detailed source/risk/handover: audit-20261112/history-payment-combined-20261117.md;
machine receipt: history-payment-verification-20261117.json. The old summary JSON
is explicitly historical and points to this receipt.

**Full migration remains NOT_CERTIFIED / NO-GO.** Native Mongo/Redis, provider
delivery, full Node/Java HTTP/socket comparison, load/soak, restore, financial/
owner review, native mobile callback authority and concrete recording-adapter
projection remain open. No human sign-off is performed. Prior report entries
below are retained but superseded for current local verification.

## Prior combined entry retained: app/provider drift and tracking

Clean offline default suite: **12,150 tests, 432 Surefire reports, zero failures/errors/skips**.
The final frozen snapshot matches all **1,167 current verification input files and paths**;
secret local/prod profiles were excluded, and no datastore/provider execution was enabled.
Device language, Explore reports, recharge payment-service/PhonePe transport, first-recharge
bonuses, support audio conversion, order-history authorization, and insufficient-balance
tracking have regression coverage. Mocked providers and processes are not sandbox/codec proof.

Both parity tools were rerun: 785 Node routes, 762 Java routes, 753 mapped, 9 missing,
23 retained on Node; static AUTH/DRIFT/STATUS/VALIDATION findings remain. This is a local
regression pass, **not functional parity or production approval**. Current evidence and
blockers: `audit-2026-11-18-current/verification-summary.json` and `REMAINING.md`.
No flags, gateway routes, deployments, keys, Git pushes or merges were activated.

## Historical spec68 checkpoint: canonical HTTP identity; full migration NO-GO

Protected HTTP handlers now receive the resolved Mongo account ID even when a
valid legacy phone/email JWT has no_id or a stale_id. Two production classes
changed; signed claims, role/header/status/revocation/version policy, sockets,
money formulas and all activation flags are unchanged.8files delivered16:27:10
IST;8of8matched the verified copy16:27:37 IST. No production/business data writes.

Full frozen default suite **12112passed/428suites,0failures/errors/skips** at16:22:57
IST,4m30s;1165inputs/path set stable. Main source reused unchanged clean compilation;
changed tests were fully recompiled. Focused86passed,including34identity cases.
Earlier full run had4fixture failures,all retained in the audit: three reference-only
revocation stubs and one stale Explore enum. Denial assertions were retained and
extended; actual pinned Node Joi confirmed the report enum/reason behavior.

Native compile-only BUILD SUCCESS16:24:41 IST;344written methods,**0executed**.
Docker stayed stopped. Whole shared source subsequently has13changed/5added inputs
versus the tested copy;preserved,not certified. No whole-current-tree or release
claim follows. Native/TEST/provider/full Node-vs-Java contract/load/restore/financial
gates remain. See phone-jwt-effective-identity-gap-20261117.md and verification JSON.

## Historical spec67 checkpoint: wallet overview parity; full migration NO-GO

Corrected mobile consultant wallet precision, null ranking, fallback aggregate and
request validation/status behavior against cached Node735a12d. Kept the original
read-only flow, money formulas, source errors, time windows and HTTP envelopes.
The exact offline source/Joi oracle contains128+30observations and6query templates.

Full CLEAN frozen default result:12060passed/424suites,0failures/errors/skips,
15:31:54 IST;1161inputs/path set unchanged. Native compile-only success15:34:36 IST;
344written methods,0executed. All12increment files merged byte-identically during
the15:58–16:00 IST shared-build quiet window. Later21changed/3added shared inputs
are preserved and not certified by that result. Spec68 combined verification is
running separately. See consultant-wallet-overview-parity-20261117.md and JSON.

Docker remains stopped by explicit user decision. No live data, providers, flags,
traffic routing, legacy code or Git state changed. Source/raw-JWT HTTP identity
gap has a red regression and isolated fix; do not count that pending full run as
passed or merged. Full migration, financial and production release remain NO-GO.

## Historical spec66 checkpoint: availability/tracking atomicity; full migration NO-GO

Fixed the independently committing online-time transaction, stale caller-state
authority, swallowed tracking errors and millisecond outbox-ID collisions. Five
code/test files merged14:50:32 IST; all five exactly match the verified copy.
The explicit failure-behavior difference from Node is documented: enabled tracking
failure rolls back availability rather than returning partial success. Successful
contracts/mode calculations and default-OFF controls stay unchanged.

Frozen complete default suite: **11,874passed,0failures/errors/skips,421suites**,
14:45:20 IST,3m50s. All1153inputs/path set stable. Focused352passed; initial red
reproduced7failures/10tests. One initially overfiltered security-scan test was
restored unchanged and the complete suite rerun; no expectations were weakened.

Native profile compiled14:46:32 IST,23.884s; **0of340business methods executed**.
User chose Leave Docker stopped; no engine start or production substitute. Eight
separate recording/wallet-read/LiveKit source/test edits differ from the tested
snapshot and were preserved,so this is NOT a full-current-tree certificate. No
production traffic,legacy code or Git state changed. Five legacy repos' tracked/
staged diffs were quiet14:51:14 IST;cached Node735a12d unchanged.

See audit-20261112/availability-atomicity-20261117.md,its JSON receipt and current
verification-summary.json. Full Node/Java/runtime/provider/load/restore/financial
and coordinated native-callback/crons ownership gates remain NO-GO.

## Historical spec65 checkpoint: daily/weekly consultant statistics; full migration NO-GO

Implemented the missing source daily aggregation after online-time flush and the
weekly statistics job. Source formulas and literal UTC schedules are preserved.
Publication atomically resets/updates only derived metrics,with a Java-only period
fence,explicit timestamps,strict flags/review/ownership and bounded reads.

Frozen CLEAN verification: **11,782 passed,0 failures/errors/skips,414 suites**,
13:37:45 IST,5m58s. All1139input files/path set stayed stable. Merged at13:44:17 IST
using targeted hunks;16of17files matched bytes,the scheduler test preserved another
writer's extra mock/import. Post-merge CLEAN build: **11,793passed,0fail/error/skip,
419suites**,13:52:22 IST,6m49s.584main/431default-test files. Five unrelated coupon/
notification/offer source/test inputs changed during that run;the passing compiled
snapshot does NOT certify later/current whole-tree source. No assertions weakened.

Native source compiled,but Docker BeforeAll failed13:39:36 IST:1setup error,
0business methods ran;334written native methods remain unverified. Docker Desktop/
CLI are installed but stopped;async approval to start the local engine is pending
because existing containers could restart. No start or shared/production substitute.

No statistics flags,review,ownership or traffic were enabled. No production data,
legacy code or Git state changed. Five legacy repos' tracked/staged diffs werequiet
at13:54:40 IST,Node735a12d unchanged. Transaction/index/settlement-contention testing,
whole-cron handoff,Node/Java contract/provider/load/restore and financial review
remain gates. See consultant-statistics-parity-20261117.md,current JSON and logs
maven-consultant-statistics-{verified,combined,datastore}-20261117.log in audit folder.

## Historical spec64 checkpoint: consultant discovery and response contracts; full migration NO-GO

Frozen synthetic QA snapshot: **11,549 passed,0 failures/errors/skips,408 suites**,
BUILD SUCCESS17November2026 12:59:45 IST,4m39s. All1126source/test/config/tool inputs
and path set stayed unchanged.580main/420default-test Java files compiled. Shared
discovery now matches current pinned Node mode ranking,busy prefetch,page-batched
reviews,coercions and response shape;main list HTTP500 catches are preserved while
nested user/cons HTTP200 remains unchanged.170actual-source observations,8MVC cases,
provenance and4new cross-surface regression guards cover this increment.

The first frozen run exposed4real contract-check failures in11,545tests. Fixed only
the optional error getter's null serialization and missing-query enum handling;
all pre-existing expectations remain. Verified fixes were then applied to shared
Java source after active builds reachedzero. The shared tree is NOT fully certified:
comparison13:00:37 IST found9other-writer configuration/cron/consultant-online-time
source/test inputs differing from the tested snapshot. None were overwritten.

Native profile source **compiled**,but failed BeforeAll13:01:37 IST because no valid
local Docker engine was available:1setup error,0business methods executed,329written
methods unverified (including5new discovery cases). This run DID reach Docker setup;
do not confuse it with earlier compile failures. No production/shared DB/provider
was used. Relevant source default flags checked OFF;no flags/routing changed here.

Evidence:`audit-20261112/consultant-discovery-parity-20261117.md`,snapshot receipt,
verification-summary.json,maven-consultant-discovery-snapshot-fixed-20261117.log and
maven-consultant-discovery-datastore-20261117.log. Local/prod credential profiles were
excluded,matching Maven packaging. Static760Java/785Node/415files/69of69presence/
34heuristic unmatched is not functional parity. Public website fields,native mobile
callback authority,real TEST contracts/providers/load/restore and human financial
approval remain release gates. Five legacy repos' tracked/staged diffs werequiet
at13:03:03 IST;cached Node SHA unchanged. No Git operations changed state.

## Historical spec63 checkpoint: OTA implementation; worktree then NOT revalidated

**Compiled snapshot CLEAN:11,340passed,0failures/errors/skips,401suites.**
BUILD SUCCESS6m08s,12:06:45 IST17Nov2026;577main/413test files. Evidence:
audit-20261112/maven-ota-verified-20261117.log. This is a completed snapshot result,
NOT a green verdict on later worktree changes. No release/financial sign-off.

Added the13previously missing OTA bundle/theme/checksum/status/release routes
(14total).88actual pinned Node handler/storage observations+8source formatting
cases,real temporary files,3SDK loopback cases,11MVC cases,auth/gate/size/config
checks and real application converters cover this increment.141net added local
cases. Deliberate differences:admin-only/default-OFF release writes,redacted
diagnostics,honest Java runtime metadata,bounded reads and preserved operator
upload-cap overrides. Source local-only uploads/S3 shadowing/partial clear failure
are explicit caveats,not certified production release/rollback procedures.

A stronger actual-app converter test caught3real errors after an earlier green
checkpoint:null/empty JSON strings became empty bodies,and a string lost quotes.
OTA-only NullNode/TextNode fixes retain those exact assertions. Focused154passed
before the final config-compatibility check and CLEAN above. Other endpoints'
plain-text behavior is unchanged. See ota-migration-handover-20261117.md.

**Concurrent-edit stop:** after the snapshot,new offer/session/call/notification
edits appeared that this increment did not make. Follow-up datastore run failed
MAIN compilation12:08:52 IST (1m11s),unresolved OfferTimeWindow references in
MongoSessionOfferStore. It never reached test setup:0native methods executed;
324written methods remain unverified. Do NOT label this run a Docker setup failure
or deploy its partially recompiled classes. Local Docker pipe was also absent,
but this attempt did not get that far. Other edits were preserved,not fixed/reset
or overwritten. Coordinate the writer before more compilation or source changes.
See maven-ota-datastore-20261117.log and current verification-summary.json.

Static checkpoint760Java/785Node/415files/69of69consultation presence/34heuristic
unmatched is NOT behavior parity. Native Android callback remains absent and
unsigned;apps discard extra proof fields before native handling. Keep the WHOLE
call write family on Node until coordinated callback/mobile/routing review;
leaving that callback alone on Node cannot safely authorize Java-owned calls.
Relevant OTA/call/write/review source defaults remainOFF/ownersblank;no legacy/
Git/deployed settings changed by this increment. Full migration remains NO-GO.

## Historical spec62: response end before booking's own call — full migration NO-GO

**FINAL CLEAN:11,199passed,0failures/errors/skips,397suites.** BUILD SUCCESS,
3m14s,08:16:06 IST17Nov2026;574main/409default-test files compiled. Source,
tests,resources,tools and pom stayed frozen after08:12:50.627 IST. Evidence:
audit-20261112/maven-booking-publication-verified-20261117.log; isolated build
C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-publication-verified-20261117.

New booking origin and its initial call receive an original response ID/hash in
the booking transaction; only that initial call starts HELD. After original
intake proof, configured JSON writes/flushes/closes the unchanged public response,
then transactional publication commits its receipt and HELD->PENDING together.
The worker validates CURRENT published authority before lifecycle. No device ACK,
new public fields, new financial action or billing-clock restart. Old unversioned
jobs retain their protocol; partial markers fail closed. Unknown/restarted work
without server-end proof stays held for review, not automatically replayed.

Tests caught real writer-order and response-framing bugs: Spring Data prepended
another JSON converter; late installation now preserves the shared MVC list and
selects the booking writer first. A real loopback Tomcat/MVC/JDK HTTP test failed
against flush-only code while publication was blocked. The SAME test passes
after explicit stream close, before publication can finish. This is actual local
HTTP1.1 framing with modeled publication, not DB/provider/auth/full-Node/mobile/
production proxy/compression/HTTP2 proof. Write/flush/close failures never publish.

First full run failed with10web-slice setup errors (no assertion failures). Its
required publication mock was added without optionalizing production dependencies
or weakening existing contracts; added no-interaction checks protect ordinary
auth/transport responses. Focused revalidation30passed, then fresh CLEAN above.
58net additional local cases:55in four new classes,3full-context checks. Failed
runs remain retained. See booking-response-publication-handover-20261116.md.

Native324-method class compiled; Docker setup failed before methods:0executed,
1setup error,0skips,08:16:46 IST17Nov,22.546s. All ten new native methods remain
UNEXECUTED. No engine pipe/shared DB/provider fallback. Machine-readable evidence:
audit-20261112/verification-summary.json and maven-booking-publication-datastore-
20261117.log. Static747Java/785Node/415files/69of69presence/47heuristic unmatched
is NOT behavioral parity. Five legacy tracked/staged diffs0; no Git/legacy/prod
changes. Relevant call/write/review defaultsOFF/call-ownerblank; existing payout
ownernode unchanged. Approved single scheduled refund unchanged. Native/whole-
Node/mobile/provider/load/restore, approved uncertainty recovery, version-compatible
drain/handoff and human financial/release review remain gates. Full NO-GO.

## Historical spec61: intake-before-booking-response — full migration NO-GO

**FINAL CLEAN:11,141passed,0failures/errors/skips,393suites.** BUILD SUCCESS,
3m46s,22:58:29 IST16Nov2026;569main/405default-test files. Freeze held after
22:54:39 IST. Evidence: audit-20261112/maven-booking-http-final-20261116.log,
isolated C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-http-final-20261116.

Controller now awaits the original durable intake's 2xx-return proof instead of
returning success before delivery. It may target-claim only its exact fresh due
Java unsent form; it cannot steal RUNNING work or broadly consume another job.
Uses existing single-sender/pre-send evidence, no additional unrecorded POST.
False/unusable2xx can permit HTTP success while saved-form work remains REVIEW.
Unknown/rejected return cannot authorize success, a new booking/debit/refund,
cancellation or timer. Token-fenced completion/review and bounded monotonic
contention polling retain unknown work. Network remains outside Mongo TX.

Pinned source disproved old Java offlineHTTP400/null-data goldens: corrected to
HTTP200/bodycode400/error=message/no data and the exact single-space message.
Post-commit generic failure keeps Node's HTTP200/message/code/error shape but
redacts arbitrary diagnostics to CHAT_SERVER_CALL_FAILED, an explicit security
difference requiring contract review. Java's safer pre-insert offline rejection
remains. First focused run caught mutable receipt aliasing in modeled BSON;
fixed detached snapshots and retained the assertion, adding a native validator
case. Do not claim native Mongo shared the Java reference. Focus493passed.

56new local cases:33service/policy,23MVC/source-expression/loopback observations;
wire tests MOCK domain booking/auth storage, not full native E2E. Native314-method
class compiled;Docker setup failed before methods,0executed/1setup error/0skips,
30.653s,22:59:25 IST. All ten new native methods unexecuted. Installed local Docker
client has no running engine pipe. No shared DB/provider fallback was attempted.

Static747Java/785Node/415files/69of69presence/47heuristic unmatched is not parity.
All five legacy tracked/staged diffs0; no Git/legacy/production changes. Relevant
call/write/review defaultsOFF/call-ownerblank; existing payout ownernode unchanged.
Still missing: actual native/whole-Node/mobile/provider/load/restore/release proof,
exact response-serialization/flush-before-detached-call order, other intake origins,
receiver/operator recovery and operational ownership review. See booking-http-
response handover and verification-summary.json. Full NOT_CERTIFIED / NO-GO.

## Historical spec60: scheduled/PSTN opening modes — full migration NO-GO

**FINAL CLEAN:11,085 passed,0failures/errors/skips,391suites.** BUILD SUCCESS,
3m43s,16-Nov2026 22:33:29 IST;568main/403default-test files compiled. No source/
config/resource/fixture/tool edits after clean began22:29:42 IST. Evidence:
`audit-20261112/maven-opening-modes-final-20261116.log`, isolated build
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-modes-final-20261116`.

Fixed three confirmed composed-path mismatches: `session` rejected at opening;
audio/Exotel stored-chat row rejected by exact mode comparison; scheduled pending
continuation marked user-started instead of source system-started. Preserve
scheduled session/session and Exotel audio/chat initiation/wire modes. Mode/quote
snapshots and Mongo write fences bind the existing original attempt; v3 receipts
reject old/incomplete v2 work, with no automatic conversion. Version-compatible
drain/reconciliation is required for rollout/rollback. No billing/refund/rejoin
policy, source clock or execution flag changes.54added local cases include
39composed/adversarial cases and15scheduled payload goldens.15source-expression
mode observations are included in the39, not extra full-service endpoint proofs.

Focused verification first caught two ambiguous new Mockito matchers, then a
new test expecting immediate scheduled delivery despite the source7s delay.
Corrected the typed matchers and strengthened delay/original60s-clock assertions;
did not remove or bypass source latency. Final focus356passed. Default source
call gatesOFF/call-ownerblank (existing payout ownernode,unchanged); no legacy/
Git/production changes. Native304-method class
compiled;Docker setup failed before methods,0executed/1setup error/0skips,
30.679s,22:34:31 IST. Six new native cases remain unexecuted. See the opening-mode
handover/current JSON. Static747Java/785Node/415files/69of69consultation presence is
not behavioral parity. Whole Node/mobile/provider/load/restore/release evidence,
earlier Java booking HTTP response timing and approved receiver/operator recovery
remain outstanding. Full migration NOT_CERTIFIED / NO-GO.

## Historical spec59: intake HTTP-before-call ordering — full migration NO-GO

**FINAL CLEAN:11,031 passed,0failures/errors/skips,390suites.** BUILD SUCCESS,
3m44s,16-Nov2026 22:10:47 IST;567main/402default-test files compiled. No source/
config/resource/fixture/tool edits after clean began22:06:59 IST. Evidence:
`audit-20261112/maven-intake-order-final-20261116.log`, isolated build
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-intake-order-final-20261116`.

Corrected independent call initiation overtaking intake. Pinned Node awaits HTTP
but ignores the body, so HTTP-return proof is separate from form ACK: fulfilled
2xx success:false/non-object/malformed body can release ordering while form delivery
remains REVIEW. Transport/non2xx without proof cannot. Lifecycle checks precede
effects; opening preparation/admission repeat and write-fence exact native intake
authority inside Mongo transactions. Current-claim booking payload and fenced
acknowledgement replace stale job input/unfenced completion. Expected pending work
defers without consuming attempts;120seconds is a reevaluation eligibility threshold,
not a billing clock, consultation expiry, instant deadline or cancellation/refund.

New binding/hash-only origin receipts commit with booking in java_booking_claims.
Missing registered work cannot masquerade as another source. Origin/outbox retention
is checked during delivery drain startup too; malformed lease cleanup cannot target
tokenless durable receipts. No raw form/phone in origin, no runtime DDL.
75added default cases:55policy/binding/origin/fence,11actual-Node await versus real
Java/synthetic HTTP+lifecycle,7worker/timer,1retention,1cleanup. The source fragment
and modeled dependencies are NOT running whole-Node or native-transaction proof.
Document reader findings drove origin protection and clarified timeout/review states;
the reader is not human code/financial approval.

Separate298-method Mongo/Redis profile compiled; Docker failed BEFORE test methods:
0executed,1setup error,0skips,30.805s,22:11:40 IST. Nine new native cases UNEXECUTED.
Log:`audit-20261112/maven-intake-order-datastore-20261116.log`. No shared/production
DB fallback. Five legacy repos' tracked/staged diff checks0; no Git writes.
Static747Java/785Node/415immutable files/69of69consultation presence is NOT parity.

All gates defaultOFF/ownersblank; production and approved scheduled refund unchanged.
Java booking HTTP response is still earlier than Node's. Scheduled `session` and
Exotel stored-chat/requested-audio opening-mode chains expose further mismatches
requiring source/pipeline tests and fixes. Other origins, receiver/operator recovery,
thread/order-number issues and actual Mongo/Redis/Node/mobile/providers/load/restore/
cutover/human approval remain required. See intake-call-order handover/current JSON.
**Full migration NOT_CERTIFIED / NO-GO.**

## Historical spec58: durable booking intake — full migration NO-GO

**FINAL CLEAN:10,956 passed,0failures/errors/skips,387suites.** BUILD SUCCESS,
3m26s,16-Nov2026 21:39:58 IST;566main/399default-test files. Source/config/resource/
fixture/tool freeze held after21:36:31 IST. Evidence:
`audit-20261112/maven-booking-intake-final-20261116.log`, isolated build
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-intake-final-20261116`.

Confirmed fixes: intake obligation commits WITH booking/slot/wallet/ledger/outbox,
not after a failed inline POST; raw chat form now matches Node rather than adding
the account phone. Fresh claim/native actors/thread/form proof and durable pre-send
marker/exact ACK replace blanket replay of chat's non-idempotent append. ACK
recovery does not POST again; unknown outcomes require review. Duplicate raw form
is removed after ACK, while identity/hash/message evidence stays. No chat writes
or receiver contract change.62new local cases:45delivery/fault/concurrency/HTTP,
10source/staging,4worker,2deferral-fence,1admission. Eight actual-Node raw-form
comparisons and4Java/synthetic-loopback HTTP cases are not running Node/native DB
proof. The first focus caught malformed dispatch-ID acceptance; implementation
was fixed, not the test weakened. Final actor binding/concurrency checks passed.

Separate289-method Mongo/Redis class compiled, but Docker failed BEFORE methods:
0executed,1setup error,0skips,20.133s,21:40:44 IST. Seven new native methods remain
UNEXECUTED. Log:`audit-20261112/maven-booking-intake-datastore-20261116.log`.
No shared/production fallback. Five legacy repos' tracked/staged diff checks0;
no Git writes. Delivery/review/global-write/exact-owner defaults remainOFF/blank.
Booking admission requires delivery enabled; admission may stop while compatible
delivery drains under exact java ownership. Old retry consumers must be drained.

Coupled intake-before-call ordering, receiver/operator uncertainty recovery,
thread-create uncertainty, monthly order uniqueness and full-scope/runtime proof
remain outstanding. The approved single scheduled refund is unchanged. Static
747Java/785Node/415immutable files/69of69consultation presence is NOT parity.
Actual Mongo/Redis/Node/mobile/providers/load/restore/cutover/human release review
remain required. Production unchanged. See booking-intake handover/current JSON.
**Full migration NOT_CERTIFIED / NO-GO.**

## Historical spec57: booking commit authority and FCM parity — full migration NO-GO

**FINAL CLEAN: 10,894 passed, zero failures/errors/skips, 385 suites.**
BUILD SUCCESS, 3m45s, 16-Nov-2026 21:11:43 IST; 565 main /397 default-test
Java files compiled. No source/config/resource/fixture/tool edits after the clean
began at 21:07:57 IST. Evidence:
`audit-20261112/maven-booking-commit-final-20261116.log`;
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-booking-commit-final-20261116`.

Confirmed defect: booking acquired short user/consultant leases before external
chat HTTP, but its Mongo commit did not receive or fence either token. An old
request could commit after expiry/reassignment; reading active waitlists in a
snapshot transaction did not serialize inserts into different rows. Commit now
writes BOTH original unexpired claims in the same Mongo transaction before
scheduled wallet/slot/ledger/waitlist/outbox effects. Private authority also binds
the quote inputs before chat HTTP. Fresh party/block/input checks, partial-active
protection, bounded known-abort retry, uncertain-commit rejection and independent
token-scoped cleanup are explicit. Source FCM string/nonblank/dedupe/newest-three
outcomes now match the extracted Node block, including JS whitespace semantics.

86 added default cases: 20 authority, 20 commit/fault, 16 gate/retention/cleanup,
5 actual-Spring/mock-driver transaction-session binding, 25 actual isolated Node
FCM outcome comparisons. These do NOT prove native rollback or write conflicts.
The strengthened scheduled-booking fault case must reach the injected outbox
failure, not pass merely because an earlier guard rejected the fixture.

The separate **282-method** Mongo/Redis profile compiled, but Docker setup failed
BEFORE any method ran: **0 methods executed, 1 setup error, 0 skips**; 25.411s,
21:15:03 IST. Evidence:
`audit-20261112/maven-booking-commit-datastore-20261116.log`. The 12 added native
cases remain UNEXECUTED. No shared/production datastore fallback was used.

All execution/review gates remain OFF and ownership defaults blank. Booking now
requires separate SESSION_BOOKING_REVIEW_APPROVED, exact whole-call ownership
and no TTL on its shared durable claim namespace. Drain all overlapping Node/old
Java writers before TEST handoff; no live setting, legacy/mobile/payment-service
source or Git state changed. Four repos' tracked/staged diff checks returned 0.
The user's approved ONE atomic scheduled-user-cancellation refund remains
implemented and unchanged; it is not approval for store-policy changes or an
automatic reversal after a late carrier callback.

Static discovery remains 747 Java mappings /785 Node declarations, 415 immutable
source files and 69/69 consultation route presence. Presence is not parity.
Native DB/provider/Node-mobile comparison, load/soak, recovery/restore and human
financial/release approval remain required. External chat orphan handling,
post-commit intake delivery, monthly order-number uniqueness, other writers and
native mobile callback proof remain bounded follow-up work. See
`audit-20261112/booking-commit-handover-20261116.md` and current verification JSON.
Full migration remains **NOT_CERTIFIED / NO-GO**.

## Historical spec56: shipping callback inbox and controlled drain — full migration NO-GO

**FINAL SECOND CLEAN:10,808 passed,zero failures/errors/skips,380suites.**
BUILD SUCCESS,3m50s,16-Nov2026 20:39:08 IST;563main/391default-test Java files.
No source/config/resource/fixture/tool edits after clean began20:35:15 IST.
Authoritative log:`audit-20261112/maven-shipping-notice-final-v2-20261116.log`;
isolated build:`C:/Users/tiwaris5/vedicmeet-build/runs/qa-shipping-notice-final-v2-20261116`.
130added local tests include26actual isolated Node webhook/service/Mongoose-save
comparisons. Prior first clean10,806 passed before a final redelivery-backoff fix;
the second clean includes its rapid-duplicate and exact-deadline tests.

Implemented token-authenticated `/v2/webhook/shiprocket` and additive delivery-
events alias,durable sanitized receipt deduplication,leased recovery,shared order
pointer/version serialization,and independent fresh parent/merchant/account/
shipment/AWB proof before financial completion. Unknown CREATE outcomes can be
parked and resolved by GET without repeating the POST. READY/live/force/conflicting
work is not silently stolen;incomplete intents restore UNKNOWN,not READY. New
source webhook cancellations use the existing guarded single refund/coupon/share/
ledger transaction;already-cancelled historical gaps require review. No fake admin
identity is created to resolve matching pending cancellation work. Source pre-save
reversal labels and Mongoose child timestamps remain covered.

Admin admission and dispatch controls separately defaultOFF;paused recovery
excludes READY without consuming its attempts. Native-admin internal retirement
only handles never-dispatched READY. Controls are instance-local,not fleet-wide
revocation;no REVIEW-resolution operator tool/runbook is approved here. Resolve
uncertainty and drain ALL overlapping writers before whole-order ownership moves.
Blank store SYNC refund-mode approval is still separate from source webhook and
the user's scheduled-consultation atomic-refund decision. All execution/review
switches remainOFF,owners/configblank;no production settings were changed.

Native profile270-method class compiled,but Docker setup failed BEFORE any method:
0executed,1setup error,0skips,25.463s,20:39:52 IST. Log:
`audit-20261112/maven-shipping-notice-datastore-20261116.log`. No working local
Docker engine/client/pipe was found;an installed Docker-monitor service is not an
engine. No shared/production DB fallback used. Eleven new native methods remain
UNEXECUTED,including refund-ledger rollback,concurrent notice ownership,parked
CREATE,pending admin cancellation,leases,retirement and redelivery deadline.

Current discovery747Java/785Node declarations,415immutable source files,
69of69consultation presence,47heuristic unmatched. These are NOT behavioral parity
percentages. Running Node/Java/mobile/provider/datastore/load/restore/cutover and
human release/financial review remain required. Four legacy repos' tracked and
staged diff--quiet checks stayed0;no Git writes. See
`audit-20261112/shipping-webhook-handover-20261116.md` for contracts,activation,
rollback,protected source differences and actual evidence. Document reader review
clarified refund predicates/REVIEW prerequisites;it is not human code approval.
Full migration remains NOT_CERTIFIED / NO-GO.

## Historical spec55: four admin shipping APIs and durable recovery — full migration NO-GO

**FINAL CLEAN:10,678 passed,zero failures/errors/skips,374 suites.** BUILD SUCCESS,
4m30s,16-Nov2026 19:50:32 IST. Compiled557main/384default-test Java files;no
source/config/resource/fixture edits after clean began19:45:59 IST. Evidence:
`audit-20261112/maven-ecommerce-shipping-final-20261116.log`,isolated build
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-shipping-final-20261116`.
129 new local tests:32 actual isolated Node route/service/save cases,36 provider-
protocol,28 command state/retry,25 safety,8HTTP. Focused168 including40 existing
cancellation cases passed19:44:49 IST before the final dispatch-deadline guard.

All four source admin create/AWB/pickup/sync paths now invoke a durable command,
external adapter,fresh bound verification and native transactional finalization.
JSON/form DTOs,messages,source price/default/history semantics and __v retained;
optional stable keys add completed-request replay protection. Native order pointer
and version serialize shipping with cancellation across DIFFERENT admins. Unknown
POST outcome uses only read recovery,never a blind retry within the command.
CREATED/PICKUP do not settle share;AWB/SYNC use native admin-authorized financial
helpers. Parent/child cancellation must agree;multiple shipments,foreign IDs,
stale/contradictory/unknown status and lost leases cannot authorize balances.

Shipping refund mode remains BLANK/defaultOFF until explicit store-policy review:
LEGACY_SYNC preserves Node's known no-wallet-refund gap;ATOMIC_ALL provides one
guarded provider cancellation/refund transaction for new eligible work. Neither
is approved by setting a flag. Scheduled-consultation refund approval is separate.
No automatic historical repair or invented prepaid-provider refund was added.

Actual Mongoose save hooks exposed missing child history timestamps in native
cancellation persistence;these are now added to NEW entries only. Reference
cancellation generator was upgraded from a save-plan stub to actual save hooks.
Shipping comparison also exposed verification-only AWB leaking into create DTOs;
Java fixed. A no-change Mongoose existence read was missing in the synthetic
reference port;that port was corrected,not the expected business behavior.
First execution's6 Mockito override errors were corrected;later6 source-contract
failures were investigated/fixed. No behavioral test was weakened to pass Java.

**259-method real-datastore class compiled;Docker setup failed:**0methods executed,
1setup error,0skips,36.219s,19:53:07 IST. Twelve native cases remain unexecuted.
Log:`audit-20261112/maven-ecommerce-shipping-datastore-20261116.log`. Static inventory
745Java/785Node declarations,415immutable files,69/69consultation presence,
48heuristic unmatched;NOT a parity percentage. Legacy Node/payment-service/both
mobiles tracked/staged diff--quiet checks0. All execution defaultsOFF,ownersblank.

NOT_CERTIFIED remains:provider webhook/inbox still unwired;separate store policy,
controlled recovery-only rollback/quiesce procedure,remaining implementation and
real Node/mobile/Mongo/providers/load/ownership/cutover/human review are required.
Document reader check clarified scope/transaction/retry/approval boundaries;it is
not architectural sign-off. See `audit-20261112/ecommerce-shipping-handover-20261116.md`
and current `verification-summary.json` for repeat commands and actual evidence.

## Historical spec54 partial: events and pure shipping translations

**FINAL CLEAN:10,549 passed,zero failures/errors/skips,369 suites.** BUILD SUCCESS,
4m32s,finished16-Nov2026 18:55:13 IST. Compiled550main/378default-test files;
no source/config/resource/fixture edits after clean began18:50:38 IST. Evidence:
`audit-20261112/maven-ecommerce-events-final-20261116.log`,isolated build
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-events-final-20261116`.
98 new local tests:65 actual isolated Node/Mongoose cases,17 event safety,
10 event HTTP and6 shipment-plan safety. Focused97 passed18:49:54 IST before
one final nonunique-index guard;all98 passed in the final clean run.

Implemented the mobile event-submission endpoint with native schema-owned BSON,
source aliases/defaults/minimize-empty behavior and HTTP200/code200 or400. Optional
current-account auth retains guest fallthrough;guest body.userId is not identity.
Bounded/redacted metadata,reviewed collection/index activation and exact owner
are explicit protected differences. Analytics does not authorize money. Separate
requests remain separate events;uncertain insert acknowledgement is not replayed.

Pure source shipping payload/status/extract/history functions are translated and
compared;they are NOT fresh provider proof or a completed integration. Four admin
shipping endpoints,webhook/inbox,command/recovery worker,native-envelope binding,
cross-cancellation fences and coupled financial finalization remain unwired.
Do not read cached-source comparisons or mapping counts as live functional parity.

Scheduled USER-cancellation retains the approved one atomic booked-minutes *
stored-price refund. Wallet,ledger,terminal receipt and required effects are in
the guarded Mongo transaction;local losing-claim/replay tests pass. Store SYNC
cancellation's missing-refund behavior is a SEPARATE unresolved product/finance
decision;no approval or automatic old-balance repair was inferred from this rule.

**247-method real-datastore class compiled,but Docker setup failed:**0methods ran,
1setup error,0skips,35.426s,18:56:17 IST. Four new native event cases and existing
refund/concurrency tests remain unexecuted. Evidence:
`audit-20261112/maven-ecommerce-events-datastore-20261116.log`.
Static inventory:741Java/785Node declarations,415immutable files,69of69consultation
route presence,52heuristic unmatched;NOT a parity percentage. Legacy Node,
payment-service and both mobile tracked/staged diff--quiet returned0. All gates
remain defaultOFF,ownersblank;no production services/data/settings were touched.

One test syntax error was corrected before focused execution;no expected behavior
test was weakened. Actual Node comparison exposed empty metadata minimization,
which was implemented rather than adding an incompatible default. Reader review
required explicit partial shipping scope,policy boundary,index shapes and
duplicate/privacy/availability caveats;these are documented. No human sign-off.
See `audit-20261112/ecommerce-events-shipment-plan-handover-20261116.md` and
`audit-20261112/verification-summary.json`. NOT_CERTIFIED remains in effect.

## Historical spec53 admin catalog/list/status/delete verification

**FINAL CLEAN:10,451 passed,zero failures/errors/skips,365 suites.** BUILD SUCCESS,
4m10s,finished16-Nov2026 18:19:19 IST. Log:
`audit-20261112/maven-ecommerce-admin-final-20261116.log`;isolated build
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-admin-final-20261116`.
Compiled545main/374default-test sources;no source/config/resource/fixture edits
after clean began18:15:06 IST.98 new local tests:71 actual isolated pinned Node
route/Joi/schema/cast cases,17 safety and10 HTTP checks. Focused153 passed before
the final3 guard checks,1m37s,18:13:46 IST;all guards passed in final CLEAN.

Fifteen distinct method/path contracts now cover the six catalog types' create/
update,status,soft deletion and admin list variants including order/tracking.
Source reset-on-PUT,image precedence/defaults/null results,validation and normal
HTTP200 business envelopes are preserved. Source coupon-create enum failure is
explicitly retained;update validators are not silently enabled. Private/counter
mass assignment,arbitrary model writes,raw errors and unsafe reads are blocked.
Uploads use the existing gated adapter outside transactions;ambiguous media
requires reference review,not blind deletion. Catalog create client retries are
not claimed exactly-once;legacy responses provide no public correlation ID.

Admin list share effects use native admin/sub-admin authority and a transaction,
not a forged USER. Internal projections retain financial version/generation;
public DTOs exclude them. Hydration preserves stored strings;selected populated
paths get their defaults,excluded fields do not. Tracking retains source group/
count/full-group semantics with explicit bounds and lean/reference projections.
No refund or order cancellation/status write is authorized by generic CRUD.

Audit/failure analysis:three initial compile issues were corrected. First142-
case execution found2 tracking null-reference mismatches;Java fixed. Expanded
151-case run exposed a synthetic population dirty-flag artifact;fixture corrected
to read-only population,not changed to match Java. A subsequent source comparison
caught a missing selected-field default;Java fixed. Static review also fixed
hydration setters and dropped internal financial fences;regressions added.
Goldens still execute actual pinned source,not hand-written Java expectations.
Source storage/population/aggregate/media seams remain synthetic,not live proof.

**243-method datastore class compiled,but Docker @BeforeAll failed:**0methods
executed,1setup error,0skips,54.849s,18:21:04 IST. Log:
`audit-20261112/maven-ecommerce-admin-datastore-20261116.log`. Twelve added native
Mongo index/authority/counter/financial/aggregation/rollback cases are UNEXECUTED.
verification-summary.json records BLOCKED_DOCKER,not passed database coverage.

Inventory740Java/785Node/415immutable files,69/69consultation presence,
53heuristic unmatched:NOT a parity percentage or verified endpoint/bug count.
Legacy Node,payment-service and both mobile tracked/staged checks all remain0.
No provider/shared DB/production/Git-state mutation. All new switches remain OFF
and exact owner defaultsblank. A read-only fresh-reader check clarified gate,
retry,privacy/media and evidence boundaries;it is NOT human/code sign-off.

Remaining store shipment/AWB/pickup/sync/webhook/mobile tracking submission and
other unmatched/uncertified full-scope flows still need work. Real TEST Mongo,
running Node/Java/mobile contracts,providers,S3,load/soak and all-writer cutover/
finance/product approval are not inferred from this suite. Whole migration
NOT_CERTIFIED / NO-GO. See spec53 and
`audit-20261112/ecommerce-admin-handover-20261116.md`.

## Historical spec52 store admin cancellation

**FINAL CLEAN:10,353 passed,zero failures/errors/skips,362 suites.**
BUILD SUCCESS4m03s,finished16-Nov2026 17:36:49 IST. Evidence:
`audit-20261112/maven-ecommerce-cancel-final-20261116.log`;isolated output
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cancel-final-20261116`.
Compiled539main/370default-test sources. No source/config/resource/fixture edit
after the clean log began17:32:42 IST.71 new local tests include26 actual
isolated pinned Node cancel route/helper/schema comparisons;source-reference
storage/provider seams are synthetic,not live Node/Mongo proof.

POST /v2/admin/ecommerce/order/cancel now verifies current native admin/sub-admin
authority,source blocked/already-cancelled states,and one durable immutable
cancellation command. One financial transaction owns source history/public
version,coupon recount,commission reversal/hold release,user WALLET refund,
required ledger and command completion. Original debit evidence is required;
unacknowledged old refunds/missing destinations are review,not balance repair.
Blocked/deleted customers may receive a valid admin refund without USER login.
Paid non-wallet orders remain refund-pending:NO automatic gateway refund.

Shiprocket transport has default-OFF explicit configuration,ephemeral auth
token and bound/fresh read verification. An acknowledgement is not cancellation
proof. Durable UNKNOWN/CONFIRMED recovery uses leases/backoff/review;unknown
POSTs are not blindly repeated. In-flight commands may finish after originating
admin disable,while new commands cannot. Locally advanced shipping state is
review,not a forced refund. No raw provider error/token/payload is logged.

First focused200-case run exposed one source ledger-label mismatch:Node uses
pre-save stored status. Java corrected;golden unchanged. Rerun201/9suites passed
17:32:07 IST,1m39s. Coupon recount AFTER cancellation,atomic required writes,
debit evidence,strict IDs and error redaction are explicit protected differences.
See spec52 and `audit-20261112/ecommerce-cancel-handover-20261116.md`.

**231-method datastore class compiled,but Docker @BeforeAll failed:**0methods
executed,1setup error,0skips,30.009s,17:37:36 IST. Log:
`audit-20261112/maven-ecommerce-cancel-datastore-20261116.log`. Ten new real-Mongo
concurrency/rollback/rounding/authority/recovery cases remain UNEXECUTED.
verification-summary.json correctly records BLOCKED_DOCKER,not passed DB proof.

Inventory725Java/785Node declarations,415immutable source files,69/69
consultation presence,68heuristic unmatched:NOT a parity percentage or proven
behavioral endpoint count. Cached refs are not deployed verification. Legacy
Node/payment-service/two mobile tracked and staged checks remain0/unchanged.
All execution/review/provider defaults OFF;no production/provider/Git mutation.
Remaining coupled admin CRUD/list,shipment/tracking/webhook and actual TEST
Node/mobile/Mongo/provider/load/soak/all-writer cutover evidence keep the WHOLE
migration NOT_CERTIFIED / NO-GO. No human financial sign-off is implied.

## Historical spec51 owned order-history/share pass

**FINAL CLEAN compile/test:10,282 passed,zero failures/errors/skips,357 suites.**
Log:`audit-20261112/maven-ecommerce-history-final-20261116.log`,BUILD SUCCESS,
4m01s,finished16-Nov2026 16:57:05 IST. Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-history-final-20261116`.
Compiled532main/364default-test sources;no source/config/resource/fixture edit
after clean log creation16:53:02 IST. Spec51 and
`audit-20261112/ecommerce-history-handover-20261116.md` record the source trace,
complete scope,security differences and test-failure analysis.

GET /v2/v1/ecommerce/orders and /orders/{id} now return source-shaped owned
history and run its CREDIT/REVERSE/RELEASE_HOLD branches through one separately
proxied financial transaction per changed order. Native state/private-version
fences,source ledger metadata,consultant wallet,required notice staging and
bounded legacy-evidence checks avoid adding another untracked partial write.
No-op rows avoid unnecessary write transactions. Public __v/schema and normal
business HTTP200 are preserved;guest owner bypass,unbounded pagination and raw
error leakage are explicit protected differences needing TEST/client review.

Private credit-generation fencing is shared by new wallet/online order credits
and history recredit;an old queued notice cannot become eligible after a later
earning cycle. In-flight FCM ambiguity remains at-least-once,not retractable or
verified provider delivery. No gateway/user-wallet refund,stock,billing-clock
or scheduled-refund policy change is included. Old financial data is NOT fixed
merely by checking its per-order ledger;opening balances still need review.

**65 new local tests**:32 actual isolated Node history/ledger/schema scenarios
plus33 plan/state/auth/notice tests.34 reference scenarios include two explicit
nonordinary cases;synthetic seams do not prove actual Mongo rollback or balance
updates. Initial195-case run failed9 assertions (wire numeric-node identity,
mock Integer/Long balance identity,wrong guest route and incorrect NaN premise).
The handover documents the evidence-based test/reference corrections;no source
money expectations were weakened. Focused197 passed16:51:17 IST before the final
three hardening checks,all included in the final CLEAN65-case addition.

The **221-method** real-datastore class compiled,then FAILED Docker @BeforeAll:
0methods executed,1setup error,0skips,28.856s,16:58:21 IST. Log:
`audit-20261112/maven-ecommerce-history-datastore-20261116.log`. Eight new actual
Mongo cases remain UNEXECUTED. verification-summary.json records BLOCKED_DOCKER,
not green database coverage. Legacy Node/payment-service/two mobile tracked and
staged checks remain0/unchanged;no production/provider/Git-state mutation.

Refreshed inventory724Java/785Node/415immutable files,69/69consultation presence,
69heuristic unmatched:NOT a parity percentage or69proven gaps. Cached refs are
not deployed proof. All order/execution/review defaults OFF,owners blank.
Next:admin/cancellation/shipment/tracking/webhook authority and remaining full
TEST/provider/mobile/load/cutover proof. USER-scoped settlement is not an admin
bypass;trusted admin/provider authority must be separately designed. Entire
migration stays NOT_CERTIFIED / NO-GO;the full objective is not narrowed here.

## Prior active online-checkout pass — superseded verification baseline

**FINAL CLEAN compile/test:10,217 passed,zero failures/errors/skips,352 suites.**
Log:`audit-20261112/maven-ecommerce-online-final-isolated-20261116.log`,
BUILD SUCCESS,3m54s,finished16-Nov2026 16:26:16 IST. Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-online-final-isolated-20261116`.
Compiled527 main/358 default-test sources;zero source/config/resource/fixture
edits after clean log creation16:22:20 IST. Spec50 and
`audit-20261112/ecommerce-online-handover-20261116.md` provide the source trace,
explicit compatibility/security differences and full failure/fix history.

Three actual mobile PHONEPE/RAZORPAY store initiate/confirm/fail routes now
exist locally,with source business HTTP200/DTO/schema shapes. Durable commands
precede provider calls;immutable intent/order/amount/INR/purpose proof,one-time
provider-payment receipts,atomic paid-order/coupon/cart/share/ledger/notice/
event completion,duplicate return and fenced reconciliation are implemented.
Unknown external creation is never blindly repeated. Failed/expired payment
attempts stay terminal;late payment evidence becomes reviewable,not an automatic
reopen/refund. There is no store Paytm addition or recharge-wallet credit here.

**130 additional default-suite cases** since the wallet baseline.59 are actual
isolated pinned Node route/service/hash/Mongoose cases (including explicitly
protected differences);all model/provider effects are synthetic,not live Node/
Mongo/provider proof. The adversarial suite caught a real Java JS-number/hash
mismatch,reference fixture status-filter error and a Mockito restubbing error;
the report distinguishes each. Further review repaired cancel-before-attach,
stale create dispatch,provider-independent expiry,minor-unit safety,callback-ID
substitution,merchant collision classification,own expired claim handoff and
isolation of another candidate's failed cleanup. Final focused168 passed16:21:55
IST. Intermediate10213/10216 clean baselines are retained but superseded,not
falsely reused after source edits.

The separately compiled real-datastore profile contains213 methods,including15
new online transactional/parallel/recovery/rollback/expiry cases. It FAILED
Docker @BeforeAll setup before ANY method executed:1setup error,0skips,31.031s,
finished16:27:02 IST. Log:maven-ecommerce-online-datastore-final-20261116.log.
verification-summary.json records BLOCKED_DOCKER,not successful DB coverage.

Static inventory722Java mappings/785Node declarations/415immutable files;
69/69consultation presence and71heuristic unmatched. NOT a parity percentage,
verified-endpoint total or71proven bugs. Sources are cached refs,not deployed
proof. Online/provider/worker/review flags remain false;legacy/shared DB/provider/
gateway/Git state is untouched. All-writer handoff is unproven. The approved ONE
scheduled cancellation refund is unchanged. Full migration NOT_CERTIFIED/NO-GO.

**Next:**order history (which settles commission in Node),admin/shipping/tracking
and all real TEST/provider/mobile/load/ownership verification. See
`audit-20261112/ecommerce-order-operations-next-findings-20261116.md`.

## Prior active wallet-checkout pass — superseded verification baseline

**FINAL CLEAN compile/test:10,087 passed,zero failures/errors/skips,347 suites.**
Log:`audit-20261112/maven-ecommerce-wallet-final-20261116.log`,BUILD SUCCESS,
4m04s,finished16-Nov2026 15:00:31 IST. Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-wallet-final-20261116`.
Compiled520 main/352 default-test sources;no source/config/resource/fixture edit
after clean log creation14:56:25 IST. Spec49 and
`audit-20261112/ecommerce-wallet-handover-20261116.md` detail source and risk.

Implemented actual mobile POST /v2/v1/ecommerce/payment/wallet:verified current
USER,strict server quote,source conditional Mongo rounding/debit,full native-BSON
wallet ledger/paid order,consultant coupon credit,usage recount,cart clear and TWO
required events. One transaction replaces source partial writes/compensation.
Required commission/outbox/event persistence failure aborts the purchase.
No stock,recharge/session-bonus,PSP,shipping or Redis billing effect is introduced.
Cart+checkout+wallet review/execution/exact-owner gates remain defaultOFF/blank;
Java declaration does NOT stop other wallet/cart/order/admin writers.

**67 added local tests**,including27 actual isolated pinned Node wallet/helper/
order/commission/schema cases. Exact response,ledger,event and conditional-debit
BSON compare;actual updated-wallet/cart/storage/provider results are synthetic,
NOT real Mongo or Node HTTP/mobile proof. Initial106-case run failed13 ledger
comparisons due to test Date representation;corrected ONLY test serialization
with added native Date/ObjectId assertions. Goldens/production storage not altered
to hide a failure. Focused rerun106/8suites passed at14:54:54 IST.

Source notification finding:coupon-credit saveNotification(type=wallet) is
rejected by the actual notification enum;FCM can still send. Java does not invent
successful source history or broaden the enum. A dedicated default-OFF durable
push outbox stages source-shaped delivery after commit,with lease-token fencing,
bounded retry and hashed token acknowledgements. Provider ambiguity is
AT-LEAST-ONCE,not exactly-once notification. Real FCM delivery remains unproven.

The **198-method** real-datastore class compiled but Docker setup failed BEFORE
ANY method ran:1setup error,0skips,27.750s,15:01:40 IST. Log:
`audit-20261112/maven-ecommerce-wallet-datastore-20261116.log`. Eleven added
Mongo cases cover financial journeys/rollback,balance and coupon competition,
numeric-string/Mongo rounding and lease takeover. None is executed DB proof.

Current cached inventory:719Java mappings/785Node declarations/415immutable
files,69/69consultation presence,74heuristic unmatched;not a parity percentage or
74proven bugs. Source735a12d3 is cached,not deployed-SHA proof. Legacy tracked/
staged checks remain unchanged;no git-state,shared DB,production,provider,gateway
or live index DDL mutation. The approved single scheduled cancellation refund
is unchanged. Full objective remains NOT_CERTIFIED / NO-GO.

**Next priority:**actual store PHONEPE/RAZORPAY initiate/confirm/fail plus durable
intent/provider binding,reconciliation and paid order-history/admin/shipping
writers. See `audit-20261112/ecommerce-online-next-findings-20261116.md`.
Wallet local implementation does not complete the full shopping or migration
objective;real TEST contracts/providers/load/ownership/cutover remain unexecuted.

## Prior COD/order-schema pass — superseded verification baseline

**FINAL CLEAN compile/test: 10,020 passed, zero failures/errors/skips,341 suites.**
Log: `audit-20261112/maven-ecommerce-cod-final-20261116.log`
(BUILD SUCCESS,4m30s, finished16-Nov-2026 14:30:38 IST). Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cod-final-20261116`.
Compiled514 main/346 default-test sources. No source/config/resource/fixture
changed after the14:26:03 IST final clean start. Spec48 and
`audit-20261112/ecommerce-cod-handover-20261116.md` describe scope and risks.

POST /v2/v1/ecommerce/orders now implements source COD with complete schema-
derived BSON/defaults, strict cart/coupon checks, one atomic order/coupon/cart/
event transaction, verified unique-orderNo index admission and bounded retries
only for known-aborted work. Public payment proof/private bypass fields are not
trusted. Unknown commits never blindly replay. No runtime index DDL, stock,
wallet/ledger, PSP, shipping, notification or Redis billing changes were added.
Global writes plus independent cart/checkout review/feature/exact-owner gates
remain OFF/blank. Java ownership does NOT stop overlapping Node writers.

**67 additional local tests** include31 isolated cached-source COD cases
(30 ordinary comparisons,1 explicit security difference) and4 actual Mongoose
hydration cases. They use synthetic cart/storage seams,NOT running Node HTTP or
real Mongo. An initial compile error was fixed; the driver5.0.1 errInfo shape
inspection exposed a duplicate-classification weakness, corrected and covered
without treating arbitrary11000 errors as order-number collisions.

The **187-method** datastore class compiled but Docker bootstrap failed BEFORE
ANY method executed:1 setup error,0 skips. Log:
`audit-20261112/maven-ecommerce-cod-datastore-20261116.log`,29.487s,
14:33:01 IST. Ten new actual-Mongo journey/concurrency/rollback/index tests are
written,not executed proof. Full Node/Java/mobile/provider/load checks remain open.

**Caller correction:** cached current user Checkout.js imports only wallet/
initiate/confirm/fail payment helpers and offers WALLET,PHONEPE,RAZORPAY,NOT COD.
The exported createOrder COD helper is not called there. This pass is legacy-REST/
schema groundwork,NOT recovery of active mobile checkout. Wallet/online checkout,
paid consultant settlement,order-history writers,admin/shipping/tracking and
native callback remain required; active wallet/online checkout is next priority.

Refreshed static inventory:718 Java mappings /785 Node declarations /415 immutable
files,69/69 consultation presence,75 heuristic unmatched. Not a parity percentage
or75 proven defects. Cached735a12d3 is not deployed-SHA proof. Read-only checks
found no legacy tracked/staged change; no git-state,shared database,production,
provider or gateway activation. Full objective stays NOT_CERTIFIED / NO-GO.

## Prior atomic cart/coupon pass — superseded verification baseline

**FINAL CLEAN compile/test: 9,953 passed, zero failures/errors/skips,336 suites.**
Log: `audit-20261112/maven-ecommerce-cart-final-verified-20261116.log`
(BUILD SUCCESS,4m06s, finished16-Nov-2026 13:53:12 IST). Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cart-final-20261116`.
Spec47; `audit-20261112/ecommerce-cart-handover-20261116.md`.

Added GET cart and POST cart/add,cart/update,cart/remove,coupon/validate at
/v2/v1/ecommerce. All five are write-gated: source GET can create/repair cart and
coupon quote can refresh usage. Current actor write fence,cart owner/status/version
CAS,coupon write fence,cart/event/count updates share one Mongo transaction.
Only known-aborted transient transactions retry; unknown commit does not replay
an additive add. Body-selected/guest cart ownership is deliberately rejected.
Guest coupon quotation remains possible without impersonation. Independent
feature/review switches default OFF; concern owner blank. No provider,money,stock,
wallet/ledger,commission,shipping,notification or Redis billing effect is added.

**85 new local tests**,including52 actual isolated cached Node-handler/service/
Mongoose cases. The source aggregate pipeline is compared structurally; its rows,
selection and population remain synthetic,NOT real Mongo or running Node HTTP.
An earlier9,951 green run was superseded by adversarial tests exposing TWO actual
Java mismatches: negative-addon line allocation/flooring and legacy numeric addon
title hydration. The52-case run failed2 before the Java correction; unchanged
goldens now all pass. Invalid/null/zero consultation threshold,source title/event
casting,ordered floating addition,actor/gates/CAS/retry/failure paths are covered.
Compiled509 main/340 default-test sources; no source/config/fixture edit after
final13:49:00 IST clean start. Failed/intermediate logs remain,not hidden.

The expanded **177-method** datastore class compiled but failed Docker bootstrap
BEFORE ANY method ran: **1 setup error,0 skips**. Log:
`maven-ecommerce-cart-datastore-20261116.log`,31.347s,13:54:14 IST. Nine added real
Mongo cases cover journey,ownership,account fence,usage semantics,actual duration
aggregation,parallel adds and rollback. None is executed database proof. Source
XML-derived totals are in verification-summary.json. Read-only PATH/known-service
checks found no Mongo/Redis/Docker tool/service; WSL list returned no entries. No real
shared/production database or provider was substituted.

Intentional differences requiring TEST/client review: authenticated cart ownership,
atomic rollback instead of partial commits,version fencing,query/input bounds,
public model whitelist and redacted errors. A guest-cart client relying on Node's
body-selected owner needs a login change. Quotes retain source negative client
addon prices,ignoreUsageLimit,zero-offer fallback and first-consultant attribution;
they are NOT trusted payment/reservation authority. The zero/free-order question
is unresolved; the approved single scheduled cancellation refund is unchanged.

Refreshed static inventory:717 Java mappings /785 Node declarations /415 immutable
files,69/69 consultation presence and76 heuristic unmatched rows. Not a parity
percentage or76 proven defects. Source is cached735a12d3,not a deployed-SHA proof.
Node/git-state,production,secrets,providers,gateway and live index DDL untouched.
Execution defaults remain OFF. Checkout/stock/reservations/payment/order/share/
admin/shipping/tracking,native callback and wider TEST/provider/load/cutover work
remain open. Full objective remains NOT_CERTIFIED / NO-GO.

## Prior e-commerce catalog pass — superseded verification baseline

**FINAL CLEAN compile/test: 9,868 passed, zero failures/errors/skips, 331 suites.**
Log: `audit-20261112/maven-ecommerce-catalog-final-20261116.log` (BUILD SUCCESS,
5m14s, finished 16-Nov-2026 13:18:55 IST). Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-catalog-final-20261116`.
Review: `audit-20261112/ecommerce-catalog-handover-20261116.md`; spec46.

Implemented the two genuine catalog reads: GET /v2/v1/ecommerce/storefront and
/product/{id}. They retain optional current user/consultant identity or guest,
platform/header precedence, audience filtering, schema defaults/media virtuals,
source offer pricing, selected category population and the latest50-review summary.
They add no cart, stock, coupon, wallet/ledger, order/commission, provider, queue,
notification or billing-clock mutation. Other e-commerce flows remain unported;
source cart/order GETs are NOT pure reads and were not disguised as such.

Six focused suites passed **98 tests**, including **40 pricing/model cases and
22 route/service cases from isolated cached Node/Mongoose**. A separate fixture
exposes the intentional unknown-back-office-field projection difference. Initial
18 failures were test AppConstants/media wiring, corrected without changing Node
goldens or production URL logic; an additional test covers the real constructor.
Full clean compiled505 main/334 default-test sources. Synthetic model selection
and category population are not real Node HTTP or Mongo integration proof.

The expanded **168-method** datastore class compiled, then failed local Docker
bootstrap BEFORE ANY method ran: **1 setup error, 0 skips** (13:21:10 IST).
Log: `maven-ecommerce-catalog-datastore-20261116.log`. Seven new cases for Mongo
audience/time/sort/projection/pricing/read-only behavior remain unexecuted, as do
the existing refund/concurrency/rollback cases. Actual XML totals are recorded in
`verification-summary.json`; no successful database integration is claimed.

Explicit TEST review items: schema-field whitelist versus Node strict:false output,
known userIds exposure, bounded search/rows/per-query time, redacted internals and
capturing one instant. Checkout zero-offer versus normal-price fallback is a new,
separate unresolved money-policy issue; no checkout correction was authorized by
the user's scheduled-refund answer. The approved ONE atomic scheduled user-cancel
refund remains booked minutes x stored session price, with existing transactional
wallet/ledger/terminal receipt/outbox writes; no production activation occurred.

Refreshed static inventory: **712 Java mappings /785 Node declarations /415 files**,
69/69 consultation presence and81 heuristic unmatched rows; NOT parity percentages
or81 verified defects. Source is cached735a12d3, not deployed-SHA proof. Legacy
Node/git state, production data, secrets, DDL, providers and gateway were untouched.
Execution defaults remain OFF. Full Node/mobile/TEST datastore/provider/load/soak,
remaining feature/worker flows and reviewed cutover still gate the full objective.

## Prior online-time dashboard pass — superseded verification baseline

**FINAL CLEAN compile/test: 9,770 passed, zero failures/errors/skips, 325 suites.**
Log: `audit-20261112/maven-online-time-final-20261116.log` (BUILD SUCCESS,
4m15s, finished 16-Nov-2026 12:41:51 IST). Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-online-time-final-20261116`.
Review: `audit-20261112/online-time-handover-20261116.md`; spec45.

Implemented GET /v2/cons/availability/online-time, including its often-missed
availability REPAIR writes. Current persisted toggles drive CHAT/CALL/VIDEO/BOTH/
ANY; latest-open repair, IST-day daily counts/minutes and complete nine-type
dashboard match isolated source cases. FIRST current-account write-fence plus one
Mongo transaction replaces racing repair/partial updates. No money, call state,
Redis billing-clock or provider effect is added. This GET is @MigrationWrite and
has separate default-OFF feature/review switches and blank required Java owner.
Declaring ownership does not stop Node's other tracking writers; full concern
handoff, TEST concurrency/index/duplicate review and release approval are needed.

Six focused suites passed **137 cases**, including exact outputs and repair traces
for **36** real cached-helper/route synthetic cases (not72 independent source
cases). Initial two trace failures found flush/close ordering drift; Java now
flushes before the conditional close as Node does. Exact goldens were unchanged.
An incorrect mock-only no-earlier-write assumption was replaced by ordering/error
assertions and a real-datastore rollback test; no real rollback success is claimed.
Full clean compiled 499 main / 327 default-test sources; no source/config/fixture
edits occurred after its 12:37:29 IST start.

The expanded **161-method** datastore class compiled but failed local Docker
bootstrap BEFORE ANY method ran: **1 setup error, 0 skips**. Log:
`maven-online-time-datastore-20261116.log`; actual XML: verification-summary.json.
Nine new methods cover repair reuse, day flush, daily/close/projection rollback,
account rejection, actor scope, parallel repair and HTTP-to-Mongo integration.
All remain unexecuted real-Mongo proof, not green integration coverage.

Refreshed static discovery: **710 Java mappings / 785 Node declarations / 415
immutable files**, 69/69 consultation presence, 83 heuristic unmatched rows. Not
a parity percentage or 83 verified defects. Source remains cached735a12d3, not a
deployed-SHA certification. No Node/git-state, production, secret, provider, DDL or
gateway changes. Execution defaults remain OFF; approved single refund unchanged.

New source-confirmed open call gap: native notification receipts/declines use an
unauthenticated Node callback. A server-only signed payload is insufficient: the
user app drops extra fields and native code logs callData. Do not clone a public
cancel writer. See native-call-callback-findings-20261116.md for actual caller
paths and required coordinated proof/attempt binding. Real Node/mobile/provider/
datastore/load and reviewed cutover gates, plus other migration work, stay open.

## Prior consultant history pass — superseded verification baseline

**FINAL CLEAN compile/test: 9,633 passed, zero failures/errors/skips, 319 suites.**
Log: `audit-20261112/maven-consultant-history-final-20261116.log` (BUILD SUCCESS,
3m00s, finished 16-Nov-2026 11:50:17 IST). Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-consultant-history-final-20261116`.
Review: `audit-20261112/consultant-history-handover-20261116.md`; spec44.

Implemented the three cached mobile-client history targets: consultant bank and
PAN request history, and either-role order follow-ups. Actor-scoped, read-only
queries use the actual `requests` / `consultant_daily_calls` collections and
whitelisted populated party/waitlist projections. Source pagination, Mongoose
casts/defaults, JSON/media enrichment, follow-up fields, HTTP200 soft errors,
explicit result:null and Joi error:false/error:true distinctions are covered.
Encrypted reqData still affects validation only, not original query pagination.

Five new focused suites passed **71 cases**, including **39 isolated cached-Node
source/model/Joi fixtures**. The first focused run exposed 13 numeric formatting
mismatches (1.0 versus Node's 1); Java was fixed, not the exact JSON assertions.
These fixtures use synthetic data and already-populated call rows, NOT running
Node HTTP, Mongo population or mobile/provider proof. Full clean compiled 495
main and 321 default-test sources; none were edited after its 11:47:14 IST start.

Intentional safety differences: bounded page/limit/search, redacted internals and
rejecting a user's listFor=cons override. These require compatibility review, not
silent parity sign-off. The consultant caller's /cons follow-up base/gateway alias
remains unresolved; no undocumented Java alias or gateway change was invented.

The expanded **152-method** datastore class compiled but failed Docker bootstrap
BEFORE ANY method ran: **1 setup error, 0 skips**, not actual Mongo/Redis proof.
Log: `maven-consultant-history-datastore-20261116.log`; actual XML totals are in
`verification-summary.json`. Seven added methods include all three HTTP reads
through the actual Mongo adapter; they are written/compiled, NOT executed here.

Refreshed static discovery: **709 Java mappings / 785 Node declarations**, over
415 immutable cached source files, 69/69 consultation route presence. The remaining
84 unmatched rows are heuristic findings, NOT 84 proven defects or a completion
percentage. All execution defaults remain OFF; no legacy Node/git-state, production
data, money policy, provider, secret, index DDL or routing change. The approved
single atomic scheduled-cancel refund is unchanged. Failed-payment terminal policy
also remains unchanged pending its separate decision. Real TEST datastore,
provider/mobile/server contract, load/soak and reviewed cutover gates remain open.

## Prior isolated reconciliation runtime — superseded verification baseline

**FINAL CLEAN compile/test: 9,562 passed, zero failures/errors/skips, 314 suites.**
Log: `audit-20261112/maven-reconciliation-runtime-verified-20261116.log` (BUILD SUCCESS,
3m02s, finished 16-Nov-2026 11:22:17 IST). Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-reconciliation-runtime-final-20261116`.
Review: `audit-20261112/payment-reconciliation-runtime-handover-20261116.md`; spec43.

Payment polling no longer occupies shared @Scheduled infrastructure. An owned
single-flight cron worker and independent heartbeat use the source Redis key,
token-checked renewal/release, bounded monotonic validity and irrevocable stop.
Separate owner/review/provider-readiness gates run before resources start. Lease
loss/shutdown escapes per-row swallowing and is checked through the SECOND PSP
lookup before financial TX entry. Existing financial/idempotency guards remain;
this is NOT an atomic Redis/Mongo fence, failover exclusion or exactly-once Meta.
Node still needs an actual reviewed stop/drain; a Java declaration cannot do that.

147 focused tests passed, followed by ten worker tests including an actual owned
Spring scheduler blocked in synthetic provider code while independent heartbeat
executes. Background exceptions are captured/asserted on the test thread, not
merely logged. An initial full 9,562 run preceded that strengthened assertion;
only the final clean log above verifies current source. No agent main/test/config/
fixture edits occurred after final clean start. No real PSP/DB request was made.

The expanded **145-method** datastore class compiled but failed Docker bootstrap
BEFORE ANY method executed: **1 setup error, 0 skips**, not real Redis Lua/Mongo
rollback/concurrency proof. Log: maven-reconciliation-runtime-datastore-20261116.log.
Actual XML totals: verification-summary.json. All execution defaults remain OFF.
No Node/git-state/production/provider/gateway change; approved refund unchanged.

Full parity remains NOT_CERTIFIED. Besides actual TEST provider/Node/mobile/DB/
load/handoff proof, current cached mobile callers expose three unmapped client
targets: consultant bank-request history, PAN-request history and order follow-ups.
See next-surface-review-20261113.md for source refs and the related existing helper.
Static inventory's 87 unmatched entries are heuristic, NOT 87 proven defects;
do not port unsafe maintenance/test backdoors just to erase unmatched rows.

## Prior candidate-fenced reconciliation — superseded verification baseline

**FINAL CLEAN compile/test: 9,506 passed, zero failures/errors/skips, 309 suites.**
Log: `audit-20261112/maven-reconciliation-final-verified-20261116.log` (BUILD SUCCESS,
2m52s, finished 16-Nov-2026 10:57:58 IST). Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-reconciliation-final-20261116`.
Review: `audit-20261112/payment-reconciliation-handover-20261116.md`; spec section 42.

Fixed transport-unavailable PhonePe status being mistaken for terminal FAILED,
the wrong Node cron lock name, unfenced retry/failure writes and post-poll financial
authority recapture. Retry claims now bind the exact selected count and financial
snapshot; stale/changed/completed candidates cannot authorize probes or failure.
Confirmation retains original authority through fresh provider proof and financial
transaction; Meta claims require unchanged completed authority and source phone/ID.
Actual isolated cached Node fixtures cover eight PhonePe mappings, ten Paytm
mappings, ten decision traces and the exact source batch query. This is not
running HTTP/provider/Mongo verification or full reconciliation completion.

Source terminal FAILED/no-reopen and Meta claim-before-send policy are unchanged.
Ambiguous legacy gateway completion remains fail-closed, not guessed/backfilled.
Long-batch lock renewal, scheduler isolation, reviewed ownership, exhausted-budget
and late-success operations, durable Meta recovery and full runtime proof remain.

The expanded **141-method** datastore class compiled; local Docker bootstrap
failed BEFORE ANY method ran: **1 setup error, 0 skips**. Log:
`audit-20261112/maven-reconciliation-final-datastore-20261116.log`.
No real transaction/concurrency/Lua success is claimed. Actual totals are in
verification-summary.json. Focused 97 tests passed before this clean full run.
No agent main/test/config/fixture edits occurred after final clean start.

Static discovery remains 706 Java mappings / 785 cached Node declarations over
415 immutable source files; not a completion percentage. All execution defaults
remain OFF. The single atomic scheduled-cancel refund is unchanged. No legacy
Node/git-state, production data/configuration, provider or gateway changes occurred.
TEST datastores/providers/mobile, full contract/load/soak, remaining migration
work and reviewed canary/cutover remain genuine gates; overall NOT_CERTIFIED.

## Prior payment receipt pass — superseded verification baseline

**FINAL CLEAN compile/test: 9,445 passed, zero failures/errors/skips, 307 suites.**
Log: `audit-20261112/maven-receipts-contract-verified-20261116.log` (BUILD SUCCESS,
2m57s, finished 16-Nov-2026 10:43:28 IST). Build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-receipts-contract-20261116`.
Review: `audit-20261112/payment-receipt-handover-20261116.md`; spec section 41.

Only a winning captured Razorpay webhook stages this source-specific HTML/email
and WALLET_RECHARGE work in the money transaction, bound to the actual credit
ledger. Generic confirmation and verification-only callbacks do not gain receipt
effects. Source tax/display quirks are documented, not certified as correct tax.
Actual isolated cached-Node fixtures cover six payload/template and twenty amount-
word cases. Source PDF/S3 generation is commented out and remains inactive.

The default-OFF worker has its own scheduler, separate email/analytics checkpoints,
reviewed global serial allocation and persistent per-number reservations. Dispatch
requires transactional payment/ledger/contact/account/counter/number write fences.
Shared legacy rows use existing __v metadata, not new raw-response bookkeeping
fields. Unknown SMTP/HTTP/checkpoint outcomes require review, never blind resend
or recredit. This is not a promise of exactly-once delivery or historic Node-number
uniqueness; numbering/import, finance and mixed-writer review remain prerequisites.

The separate **135-method** real-datastore class compiled, then Docker bootstrap
failed BEFORE ANY method executed: **1 setup error, 0 skips**. Evidence:
`audit-20261112/maven-receipts-contract-datastore-20261116.log`. Real rollback,
concurrency and Redis-script success is NOT claimed. Current XML totals are in
`audit-20261112/verification-summary.json`. Intermediate 9,438/9,441/9,443 results
precede receipt recipient/version/scheduler hardening; 9,445 verifies that pass.
Subsequent reconciliation edits are verified by the newer baseline above.

Static discovery: 706 Java mappings / 785 cached Node declarations over 415 immutable
sources, not a parity percentage. All execution defaults remain OFF. Reconciliation
selection/failure/late-success policy, real Node/TEST datastore/provider/mobile
comparisons, load/soak, alerts/drain and cutover remain unfinished. The approved
single atomic scheduled-cancel refund is unchanged. Source failed-attempt terminal
behavior is preserved pending its separate business decision. No Node/git-state,
production data, configuration, provider or routing changes were performed.

## Prior in-call recharge pass — superseded verification baseline


**FINAL CLEAN compile/test: 9,370 passed, zero failures/errors/skips, 303 suites.**
Log: `audit-20261112/maven-recharge-final-verified-20261114.log` (BUILD SUCCESS, 3m21s).
Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-recharge-final-20261114`.
Review: `audit-20261112/recharge-clock-handover-20261114.md`; spec section 40.

Both shared user-wallet credits and the captured-payment webhook now bind extension
work to their persisted credit ledger. Wallet/ledger/session/durable timer/receipt
commit together without Redis. The separately gated worker applies the cumulative
absolute clock deadline with lease/attempt/owner/rejoin/revision/sequence fences.
No-call receipt replay cannot attach old money to a later consultation; bonus coins
do not grant base recharge duration. Source fractional seconds remain fractional.
Settlement claims include the financial quote and throw a retryable conflict if
that quote changed while the original call remains live, rather than dropping it
as a duplicate. Original acceptance recovery cannot overwrite pending recharge.
The coordinator retries only changed-quote conflicts, up to three fresh transactions,
pinning original attempt/start/rejoin/end time. It will not follow a replacement
call, bill additional retry time, blindly retry other errors, or retry inside an
inherited/rollback-only transaction. Five additional regressions cover that behavior.

The separate datastore profile compiled its **122-method** class, then failed
Docker bootstrap BEFORE ANY method executed: **1 setup error, 0 skips**. Log:
`audit-20261112/maven-recharge-final-datastore-20261114.log`. No real Mongo rollback,
concurrent-write or Redis-Lua execution success is claimed. Actual report totals
are in `audit-20261112/verification-summary.json`.

Eight actual isolated cached-Node arithmetic fixtures and local fake-driver,
worker, producer, gate, stale-quote/rejoin tests are covered. An initial test
fixture collection-cast failure and an impossible fake query result were corrected;
the new coordinator fixture also needed its source-default completion policy.
Financial assertions were not removed. Earlier focused/failed clean logs remain
for traceability; only the final clean result above verifies the current source.
No main/test/fixture/config changed after that final clean run began.
The earlier 9,365 clean pass preceded the coordinator follow-up and is historical.

Static inventory remains 706 Java mappings / 785 cached Node declarations over
415 immutable source files, not a completion percentage. All execution defaults
remain OFF. Private receipt/index/retention, review/drain alerts, mixed ownership,
actual TEST Mongo/Redis/provider/mobile/load and rollback validation are release
gates. Invoice/email/CleverTap delivery/recovery, full reconciliation/failure policy
and broader migration work remain unfinished. The approved single scheduled-cancel
atomic refund is unchanged. Legacy Node/git state and production were not changed.

## Prior Razorpay webhook / callback-ownership pass — superseded verification baseline

**FINAL CLEAN compile/test: 9,273 passed, zero failures/errors/skips, 299 suites.**
Log: `audit-20261112/maven-webhook-verified-20261114.log` (BUILD SUCCESS, 3m11s).
Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-webhook-20261114`.
Review: `audit-20261112/razorpay-webhook-handover-20261114.md`; spec section 39.

The crediting webhook now binds signed capture fields and independently fetched
current provider proof to a pre-IO financial snapshot. It rechecks/claims that
authority inside the transaction before wallet/ledger/rewards. Unsupported events
are audit-only, not order failures. Byte-based HMAC preserves payload bytes through
the existing body parser. Known errors stay specific; infrastructure details do
not leak. Source Mongoose ledger casts/defaults and audit timestamps are restored.

The separate /v2/webhook/razorpay/confirm route verifies/acknowledges ONLY; it does
not credit. Source ownership switch DISABLE_LEGACY_PAYMENT_WEBHOOKS (exact 'true')
now short-circuits the three money callbacks. Paytm GET only acknowledges and has
no money-write dependency. Global migration-write safety still takes precedence.
All execution settings remain disabled; the neutral legacy-disable default is
not a production ownership change.

Evidence includes 13 actual isolated cached Node handler cases, a cached Mongoose
ledger shape, signed HTTP replay through the real Java verifier/service with fake
datastores/provider, financial mutation and concurrent synthetic CAS tests. These
are NOT running Node/server/provider/Mongo comparisons. The earlier 9,259 clean
run preceded the ownership/GET change and is not the final current-source result.

The real-datastore profile compiled its 107-method class, then failed Docker setup
BEFORE ANY method executed: 1 setup error, 0 skips. Evidence:
`audit-20261112/maven-webhook-datastore-20261114.log`. Actual report totals are in
verification-summary.json. Static presence: 706 Java mappings / 785 cached Node
declarations over 415 immutable sources, not a completion percentage.

Invoice/email/CleverTap delivery and recovery, active-call recharge timer handoff,
reconciliation selection/late-success policy, failed-attempt policy choice and
actual TEST datastores/providers/mobile/load/cutover remain open. Node source,
git state and production data/config were not changed. No source/test/fixture was
edited after the final clean run began; only documentation/report output changed.

## Prior provider-bound payment-entry pass — superseded verification baseline

**FINAL CLEAN compile/test: 9,177 passed, zero failures/errors/skips, 295 suites.**
Log: `audit-20261112/maven-payment-entry-clean-20261114.log` (BUILD SUCCESS).
Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-payment-entry-20261114`.
Review: `audit-20261112/payment-entry-handover-20261114.md`; spec section 38.

Mobile confirmation, PhonePe/Paytm callback Mongo adapters and reconciliation now
use provider amount/currency proof and immutable financial snapshots before the
shared transactional claim. A new read-only Razorpay status adapter defaults OFF.
The internal-worker adapter shares the extracted provider verifier and still
rejects Razorpay. Callbacks bind their expected gateway; mobile binds the actual
authenticated actor. Mobile eventQueuedFired and HTTP200 soft errors are preserved.

Reconciliation FAILED writes now require INITIATED; Meta claims require completed
status. This does NOT fix its older provider-selection/late-success policy.
The separate signed Razorpay webhook, alternate webhook aliases, invoice/email
effects, TEST provider/Node/mobile comparison, real datastore execution, load/soak
and cutover remain open. No main source calls the legacy unverified core directly;
its retained method is only a source-comparison/test seam. No Node or production
data was changed. Money/call/provider switches remain OFF.

The first focused run passed 201 tests; only the final clean run above includes
the subsequently added refunded-capture and mobile-flag assertions. Actual final
XML totals and the separately attempted datastore profile are recorded in
`audit-20261112/verification-summary.json`, not inferred from the focused run.

The final real-datastore profile compiled its 104-method class, then failed Docker
bootstrap BEFORE ANY method executed: one setup error, zero skips. Log:
`audit-20261112/maven-payment-entry-datastore-20261114.log`. This remains unverified
integration coverage, not a green result. No source/test/fixture changed after
the final clean build began. The tracked Node worktree and index remain clean.

## Prior support-bot / catalog / ticket pass — superseded verification baseline

**FINAL CLEAN compile/test: 9,079 passed, zero failures/errors/skips, 291 suites.**
Log: `audit-20261112/maven-support-bot-verified-20261114.log`.
Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-support-bot-20261114`.
Review: `audit-20261112/support-bot-handover-20261114.md`; spec section 37.

### Implemented scope and confirmed corrections

- Eight previously missing app-called support surfaces: categories/subcategories/
  queries, recent consultations/payments, ETag catalog, system checks and tickets.
- Five genuine read-only check families and all source registry aliases: duration,
  history, recharge, refund-status and offer-status. They do not execute money,
  allocate offers, settle calls or invoke PSPs.
- Added transactional Java-owned ticket admission/counter, context/schema defaults,
  screenshot integration/reconciliation, model post-save admin tracking equivalent
  and source-compatible best-effort chat thread creation. Ticket gate defaults OFF.
- Deliberately prevent Node's call-options object-spread owner-filter overwrite,
  constrain query-master role and associated-record ownership, and separate bot
  cache keys by language with bounded lifetime. These security/cache corrections
  are explicit deviations, not hidden claims of byte-for-byte broken behavior.
- Source comparisons exposed Sept/Sep text, Unicode ETag hashing and required-null
  Joi error differences. Fixed the Java implementation; actual Mongoose fixtures
  also pin nested snapshot defaults/casts. Corrected test-double restubbing errors
  without relaxing assertions. Pin fixture locale/timezone explicitly rather than
  inheriting the developer PC; actual deployed display settings remain to verify.
- Final routing preserves legacy auth handling without Content-Type and accepts
  JSON, simple forms and multipart where appropriate. Direct real executor tests
  pass for its five-second timeout, cancellation, shutdown and bounded workers.

### Evidence, intentional differences and remaining gates

Cached Node source is still 735a12d3 (not verified deployed). The oracle executes
actual cached functions with synthetic dependencies: 94 check/engine scenarios,
six catalogs, 67 recent displays, seven Mongoose samples and 139 Joi cases. This
is NOT a running Node server, Mongo query execution or provider delivery proof.
Earlier failing comparison logs and both 9,074/9,075 intermediate green runs are
retained; only the final 9,079 clean log above covers all current default tests.

The separate datastore class compiled with **102 methods**, then Docker setup
failed BEFORE ANY method executed: **one setup error, zero skips**. Evidence:
`audit-20261112/maven-support-bot-datastore-final-20261114.log`. The regenerated
verification-summary.json records this independently of the green local suite.

Inventory now reports **704 Java mappings / 785 Node route declarations**. Presence
is not functional coverage or a completion percentage. Running HTTP/socket/mobile
comparison, TEST Mongo/Redis/provider operations, load/soak and cutover remain open.
Private claims require exclusive bot ownership; older ticket-number writers need
coordination before global display-number uniqueness can be promised. Chat/admin
tracking remain best effort after commit; process-loss recovery and orphan review
are operational gates. The legacy refund checker may find any owned refund after
a session, so its output is advisory, never financial authority.

Java coherent encrypted-body handling, role/owner isolation, bounded error text,
cache lifetime and display settings are documented in section 37. Nested qs forms
and all malformed-root/MIME combinations remain unproven, not silently certified.
The shared legacy Joi helper's null behavior is NOT globally corrected by the bot
validator fix; remaining DTOs need their own source comparisons.

No Node code, git state, production service, gateway, credential or execution
default was changed. Money/call/provider/ticket execution stays OFF. The approved
single atomic scheduled cancellation refund is unchanged. Full objective remains
NOT_CERTIFIED / NO-GO; see handover and next-surface review for remaining work.

## Previous internal payment-worker pass — historical verified baseline

**FINAL CLEAN local suite: 8,625 passed, zero failures/errors/skips, 285 suites.**
Log: `audit-20261112/maven-payment-internal-releasecheck-20261114.log`.
Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-payment-internal-20261114`.
Handover: `audit-20261112/internal-payment-handover-20261114.md`; spec section 36.

### Confirmed gaps and changes

- Added the three missing internal payment-worker POST routes on BOTH Node mount
  aliases, mapped to Java `/v2/payment/internal/*` and `/v2/api/wallet/*`.
- Preserved distinct PhonePe versus Paytm polling wrappers; native provider data
  is retained instead of trying to reconstruct it from a reconciliation enum.
- Explicit security deviation: Node's internal-key middleware is unused and its
  current workers send no key. Java requires an injected key and separate default-
  OFF gate. A trusted TEST caller/proxy update is mandatory before routing.
- Internal confirmations bind payer, require provider success/exact amount/currency,
  and reject financial changes between probe and shared transaction claim. Provider
  HTTP is outside Mongo transactions. Core completion, wallet, ledger and rewards
  share the existing Mongo transaction; request coins are never payment authority.
- A real unique ascending orderId index is an admission prerequisite, NOT a DDL
  operation performed by this code. Duplicate/index audit and one-owner routing
  remain operational gates. No live database index was inspected or modified.
- Source-handler oracle: 16 synthetic cached-Node cases checked on both aliases.
  These execute actual handler logic with stub dependencies, NOT a running Node
  server/provider comparison. Four new datastore cases compile but did not execute.

### Verification and limitations

The initial focused build passed 116 tests and the expanded contract build passed
138. The first full clean run found three failures/one error in the NEW Mongo
index mock: it returned an immutable list, violating MongoIterable.into's contract
to populate/return the caller collection. Corrected that test double without
removing an assertion or weakening the runtime index guard; the final clean run
above passed. The failed log is retained as `maven-payment-internal-final-20261114.log`.

The separate real datastore profile compiled **98 methods**, then failed BEFORE
any method executed because no valid local Docker engine was available: **one
setup error, zero skips, zero executed methods**. See
`audit-20261112/maven-payment-internal-datastore-20261114.log` and the regenerated
`verification-summary.json`. Unit mocks/transaction annotations are NOT rollback
or multi-worker datastore evidence.

Static inventory is now **696 Java mappings / 785 Node declarations** (cached
735a12d3); it is not a behavioral-parity percentage. Running Node/Java/mobile
contracts, TEST providers, actual worker delivery, datastore races/rollback,
100-user load/soak and release routing remain unverified. The stronger proof in
this pass applies to the internal routes only: other mobile/callback/reconciliation
entrypoints still require per-channel provider/amount validation review before
enabling. No complete migration or human sign-off is claimed.

The approved single atomic scheduled-session cancellation refund is unchanged.
All execution defaults remain OFF. No production service, legacy Node code, git
state or gateway was changed. Broader support/catalog/webhook/ecommerce/OTA and
ACK timing/transport gaps remain under the original objective.

## Previous durable join-ACK pass — historical local baseline

**FINAL CLEAN local suite: 8,489 passed, zero failures/errors/skips, 279 suites.**
Log: `audit-20261112/maven-join-ack-final-20261113.log`.
Build: `C:/Users/tiwaris5/vedicmeet-build/runs/qa-join-ack-20261113`.
Handover: `audit-20261112/join-ack-handover-20261113.md`; spec section 35.

- Adds bounded source room-ACK decisions: 2500 ms per round, up to three attempts,
  250/500-ms backoffs; an OK plus another timeout retries, explicit completed
  non-OK replies stop. Subscriber count is never labelled client ACK success.
- Real standalone loopback Engine.IO v4 / Socket.IO tests pass for OK and error
  replies, preserving the mobile payload. These TWO wire cases are not a real
  Node/mobile or provider comparison.
- Java-fleet aggregation uses per-round IDs and private Redis request/reply.
  Durable child jobs retain ownership until the actual bounded outcome. Initial
  recovery child/checkpoint commit together; stale attempts/claims cannot target
  replacement calls. Interrupted shutdown/checkpoint work remains recoverable.
- New JAVA_JOIN_ACK_OWNERSHIP_APPROVED is default FALSE. Calls fail startup before
  binding without approved Java socket ownership. The old Node bridge cannot
  return Node client ACKs; mixed-fleet ACK delivery is not certified.
- Final datastore profile compiled 94 methods, then Docker setup failed BEFORE
  any executed: 0 executed methods, 1 setup error, 0 skips. No rollback/race proof
  is inferred from compilation, fake bus or mock assertions.
- The first full run was interrupted when the tool host stopped; no final pass
  was claimed for that partial log. Its missing process and unchanged source were
  verified, then the clean rerun above passed.

Still outstanding: accepted-state handler ACK-wait timing integration, actual
Mongo/Redis ACK bus and process-loss proof, running Node/Java/mobile contracts,
TEST providers, 100-user load/soak and broader route gaps. See
`audit-20261112/next-surface-review-20261113.md` for payment-worker/support targets.
All original objective areas remain in scope. No live money/provider, legacy
Node code, gateway or deployment changed. Full parity remains NOT_CERTIFIED / NO-GO.

## Previous durable-opening replacement — verified foundation

**FINAL CLEAN local compile/test: 8,443 passed, zero failures/errors/skips.**
This adds 66 local checks above the preceding admission pass. Log:
`audit-20261112/maven-opening-delivery-releasecheck-20261113.log`; build:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-opening-delivery-20261113`.
See `audit-20261112/opening-delivery-handover-20261113.md` and
`MIGRATION_SPEC.md` section 34 for source trace, file changes and rollback gates.

- The runtime entry now commits parent/ready recovery work together and the gated
  worker dispatches CALL_OPEN_RECOVERY. The old deletion-based opener is TEST-ONLY;
  it is not combined with the replacement. Earlier HELD work is not promoted.
- Pending identity/time/checkpoint are transactional. Original clock intent,
  parent proof and timer reservation commit together; Redis repair arms remaining
  time, not a fresh minute. A newer carrier callback clock is preserved.
- Original-device delivery checks actual transport results and fenced checkpoints.
  Consultant delay is durable; original sentAt is retained. Later device
  registration cannot create old-attempt eligibility. UNKNOWN carrier POSTs require
  reconciliation rather than redial; accepted Redis resumes the original acceptor.
- Private opening metadata is filtered from Java HTTP/socket output without
  mutating stored proofs. Unmodified Node reads on the shared DB still require
  contract verification. Socket submission is not the source per-client ACK retry.
- External sends remain at-least-once, with a provider-success/checkpoint-crash
  window. Five-minute stale-job recovery and device behavior require TEST proof.

Real-datastore preflight AND final profile compiled 91 methods but Docker setup
failed before any executed: 0 executed methods, 1 setup error, 0 skips. The final
profile's actual status is recorded separately in
`audit-20261112/verification-summary.json` and
`audit-20261112/maven-opening-delivery-datastore-20261113.log`.
Do NOT count compilation or mock/Lua text checks as successful database tests.

The approved ONE atomic scheduled USER-cancellation refund is retained unchanged.
No live funds, Node source, execution defaults, gateway or deployment were changed.
Default flags remain OFF. Running Node/Java contracts, TEST providers, actual
datastore races/rollback, 100-user load/soak and release approval remain outstanding.
Full migration is still **NOT_CERTIFIED / NO-GO**.

## Previous opening admission/private-plan pass — historical foundation

**CLEAN isolated compile/test BUILD SUCCESS: 8,377 tests, zero failures/errors/
skips, 267 suites.** Adds 38 local checks above the preceding 8,339-test pass.
Log: `audit-20261112/maven-opening-admission-verified-20261113.log`; build:
`C:\Users\tiwaris5\vedicmeet-build\runs\qa-opening-admission-20261113`.
Handover: `audit-20261112/opening-admission-handover-20261113.md`;
specification: `MIGRATION_SPEC.md` section 33.

- Preparation policy v2 stores full payload/audience/quote plans ONLY in private
  outbox work.plan. The session has a small proof anchor. v1 work is not inferred
  or auto-upgraded. This removes the staged full-plan projection/privacy risk.
- The admission store pins one original ID/time/reserved pending ID under a
  current-claim Mongo transaction and parent digest. Work/parent/checkpoint
  mismatches cannot mint a fresh timestamp. Timestamp evidence is defensive-copy
  and redacted. Queued payloads use first admission sentAt, not preparation/retry.
- Atomic Redis admission returns phase plus hash evidence, protects accepted/
  rejoined/retired/replacement state, rejects unknown leases and never DELs a
  hash or refreshes its lifetime on replay. This is an admission primitive, NOT
  notification delivery, a billing clock or a complete retry coordinator.
- Focused checks: 163 passed before two added sentAt cases; FINAL full suite
  above covers those cases. The datastore preflight and final profile compiled
  **86 methods**, then both failed Docker setup before any executed (one setup
  error, zero skips). Seven new real-datastore methods are NOT passed integration
  evidence. Final log: `audit-20261112/maven-opening-admission-datastore-20261113.log`.

**Entry and worker remain UNWIRED; existing opening runtime is unchanged.**
Still required: pending-record/original clock protocol, checked per-device
delivery and durable delay, Exotel uncertainty handling, proof-bound cleanup of
a legitimate retired predecessor, and whole-entry/worker replacement. A missed
retry may find the prior terminal hash still present; admission correctly returns
CONFLICT rather than overwriting it. That liveness path needs explicit integration.

Node tracked worktree/index remain clean; source execution defaults remain OFF.
No money/refund change, live datastore/provider operation or deployment occurred.
Running Node/Java HTTP/socket comparison, provider delivery, load/soak and cutover
remain NOT_RUN. Static mappings are presence only, not a verified endpoint total.
Overall **NOT_CERTIFIED / NO-GO**; do not enable this as a finished opening fix.

## Previous durable-opening preparation foundation — staged, not a runtime fix

**CLEAN isolated compile/test BUILD SUCCESS: 8,339 tests, zero failures/errors/
skips, 265 suites.** Adds 127 local checks above the prior 8,212-test pass.
Log: `audit-20261112/maven-opening-preparation-verified-20261113.log`; build:
`C:\Users\tiwaris5\vedicmeet-build\runs\qa-opening-preparation-20261113`.
Handover: `audit-20261112/opening-preparation-handover-20261113.md`;
specification: `MIGRATION_SPEC.md` section 32.

The replacement's first Mongo transaction is implemented: both-party preparation
fences, original-attempt CAS, immutable plan/parent snapshot, separately digest-
bound HELD work and exact replay validation. It introduces no new collection,
public actor bookkeeping field, raw token duplication or provider/runtime effect.
The 60-case actual pinned Node payload-literal oracle verifies source data shapes,
including absent versus null userId; it does NOT execute endpoints or providers.

**This foundation is UNWIRED. The existing opening path is unchanged and its
durability gaps remain.** HELD work cannot be dispatched by the current worker.
Delivery/admission, original clocks/pending records, durable delay, per-device
checkpoints, Exotel uncertainty handling and entry/worker replacement are next.
Do not invoke preparation then legacy openCall or bulk-arm HELD work. Internal
plan projection/privacy and TEST collection-validator/index checks also gate wiring.

Focused source/preparation run: 121 passed before six additional snapshot checks;
the complete FINAL suite above includes them. Initial preparation failures were
synthetic ObjectId length errors in test setup, fixed without weakening validation.
The initial object-literal extractor's semicolon boundary was also corrected;
neither is claimed as a production application defect.

The real-datastore profile compiled **79 methods**, but Docker discovery failed
before any executed: zero executed methods, one setup error, zero skips. Its
three new preparation methods are NOT passed integration proof. Evidence:
`audit-20261112/maven-opening-preparation-datastore-20261113.log` and the regenerated
`audit-20261112/verification-summary.json`. Node tracked worktree/index and the
cached source SHA remain unchanged. Source execution defaults remain OFF.

No running endpoint total is certified by this pass. Static mappings remain
presence-only; running Node/Java HTTP/socket comparison, provider delivery,
100-user load/soak and gateway cutover remain NOT_RUN. Overall **NOT_CERTIFIED /
NO-GO**. The approved single atomic cancellation refund is unchanged.

## Previous acceptance-recovery correction — attempt and worker fencing

**CLEAN isolated compile/test BUILD SUCCESS: 8,212 tests, zero failures/errors/
skips, 263 suites.** Adds 50 local checks above the preceding 8,162-test pass.
Final log: `audit-20261112/maven-acceptance-fence-transport-verified-20261113.log`;
build: `C:\Users\tiwaris5\vedicmeet-build\runs\qa-acceptance-fence-20261113`.
Handover: `audit-20261112/acceptance-recovery-handover-20261113.md`;
specification: `MIGRATION_SPEC.md` section 31.

- Acceptance work now uses current leased payload/checkpoints, an original
  versioned progress/outbox receipt, token-bound checkpoints/acknowledgements,
  original billing deadline and a post-repair Mongo authority check. Invalid
  evidence stops for review; transient repair remains retryable.
- Redis terminal finalization/cleanup records a persistent per-attempt
  retirement marker before hash deletion, including already absent hashes.
  Acceptance restore cannot use that retired attempt; a distinct B is not
  blocked by A. Actual Lua race execution still requires datastore verification.
- Acceptance joins use checked Socket.IO/Redis submission instead of the
  ordinary silent best-effort publisher. Missing transport/publish failure or
  worker-only zero/unknown subscribers cannot checkpoint success. This is NOT
  mobile receipt; Node's per-client three-attempt ACK retry remains unimplemented
  by that path. Call-opening/push durability is another confirmed remaining gap.
- Initial regression run: two expected failures against old behavior. Focused
  runs: 145 and 99 checks passed. An intermediate clean 8,203-test run preceded
  checked transport; the 8,212-test log above is the FINAL source verification.
  A Mockito re-stubbing setup error was fixed, not counted as an application bug.
- Real-datastore profile compiled its **76 methods**, but failed local Docker
  discovery BEFORE any executed: zero executed methods, one setup error, zero
  skips. Log: `audit-20261112/maven-acceptance-fence-datastore-20261113.log`.
  This adds five datastore regression methods, NOT five passed integrations.

The approved single atomic scheduled-cancellation refund is unchanged; no new
financial success or live money operation is introduced. Legacy Node tracked
worktree/index remain clean. Existing execution defaults remain OFF. Drain older
Java workers/calls; do not auto-upgrade unbound jobs or bulk-delete retirement
markers. See the handover for Redis-loss/rollback and reconciliation requirements.

Behaviorally certified endpoint total in this pass: **not established**. Static
690 Java mappings / 785 Node declarations and 69/69 consultation mappings prove
presence only. Running Node/Java HTTP/socket comparison, TEST provider delivery,
100-user load/soak and gateway cutover remain NOT_RUN. Overall **NOT_CERTIFIED /
NO-GO**; this is not human sign-off or a production release.

## Previous legacy support-refund correction — no invented financial success

**CLEAN isolated compile/test BUILD SUCCESS: 8,162 tests, zero failures/errors/
skips, 262 suites.** Adds 164 local checks above the preceding 7,998-test pass.
Final log: `audit-20261112/maven-support-refund-verified-20261113.log`; build:
`C:\Users\tiwaris5\vedicmeet-build\runs\qa-legacy-support-refund-20261113`.
Handover: `audit-20261112/legacy-support-refund-handover-20261113.md`.
`MIGRATION_SPEC.md` section 30 records the source contract and repair boundary.

### Critical source finding and correction

- Both Node legacy support-refund endpoints use the same `support.js` helper.
  Its two wallet helpers call unbound `dataEncryption`, not the imported
  `Cryptography.dataEncryption`. No local declaration or explicit named global
  assignment was found in the cached source. The actual selected methods with
  pinned models/CryptoJS and synthetic wallets fail BEFORE any wallet/ledger/
  form write. Ten source cases record zero writes. This is cached-snapshot
  evidence, not an independently verified deployed-server diagnosis.
- Java's mobile port wrongly performed independent wallet/ledger/form writes;
  its admin port also changed embedded users/consultants balances absent from
  Node. Those invented financial operations are removed. Both wrappers now
  share a read/precondition/decryption/failure service. No new working refund,
  receipt table, historical rewrite/reversal or provider call is introduced.
- The legacy API's 136 actual mobile/admin Joi cases plus HTTP tests establish
  required/conditional/type/unknown handling, raw body vs merged/decrypted-copy
  behavior, validation HTTP 400/500 bodies and ordinary HTTP-200 failure bodies.
  The Java-only waitlistId alias is removed; this endpoint uses the legacy
  consultantformrequests collection, NOT the modern waitlist record.
- The approved ONE atomic scheduled-cancellation refund is a DIFFERENT flow and
  is unchanged. A functional repair of this separate broken legacy feature needs
  an explicit product decision, proper caller authority and an atomic financial
  design. Do not mistake matching its current failure for a healthy refund.

The initial new Java oracle setup hit Mockito nested-stubbing errors; those were
fixed and are not claimed as application defects. The former hand-written test
asserting Java refund success was contradicted by executed source evidence, and
replaced with actual failure/no-mutation regressions. Focused run: 195 passed.

### Verification boundaries / full objective stays open

Real datastore profile compiled **71 methods**, then failed Docker setup BEFORE
any executed: **0 executed methods, 1 bootstrap error, 0 skips**. Evidence:
`audit-20261112/maven-support-refund-datastore-20261113.log`. Local Docker CLI
confirmed its engine pipe is unavailable; no daemon/config/license setup was
performed. This is NOT successful integration coverage. The new real-DB case
checks both legacy wrappers repeatedly leave wallets/ledger/form and embedded
balances unchanged, but it has not executed here.

Async failure precedence on malformed downstream data, every crypto failure
payload, full running Node/Java contracts, actual Mongo rollback/Redis races,
TEST provider delivery, complete model/index parity, load/soak and cutover remain
unverified. Every source execution default remains OFF. Node code and live data
were not modified. Full functional parity remains **NOT_CERTIFIED / NO-GO**.

## Preceding notification audience/admin delivery pass — historical local proof

**CLEAN isolated Maven compile/test BUILD SUCCESS: 7,998 tests, zero
failures/errors/skips, 259 suites.** This adds 193 local checks above the prior
7,805-test pass. Final log:
`audit-20261112/maven-notifications-verified-v2-20261113.log`; actual build output:
`C:\Users\tiwaris5\vedicmeet-build\runs\qa-notifications-20261113`.
Current machine-readable evidence is in
`audit-20261112/verification-summary.json`; handover and TEST/rollback steps:
`audit-20261112/notification-handover-20261113.md`.

### Confirmed corrections

- Java's unread count incorrectly used an empty receiver predicate. The actual
  Node `notifications` schema and Mongoose 8.9.3 auth-document hydration prove
  that `user.id` exists and is cast to ObjectId. Count is now caller-scoped,
  retaining the source array-recipient and unread filters. No data/index rewrite.
- Cached ISO creation dates were being mistaken for missing dates, hiding older
  inbox rows or widening counts. Date/ISO/legacy-field and calendar-day behavior
  now matches the captured source cases. Missing count date fails rather than
  scanning from epoch. The first 18-case reader oracle exposed six old failures.
- Admin send/schedule/cancel previously returned invented noop success. They now
  delegate to the existing notification sidecar with the correct POST/DELETE JSON
  contract, IDs, original whitespace/nulls, schedule rejection semantics and
  nested response. The instant campaign still stores schema-trimmed defaults;
  raw required userType/enum guards run before its insert.
- These three admin routes now validate using generated pinned Joi schema
  descriptions before execution: 132 actual source-middleware/Joi cases check
  required/optional fields, enums, types, unknowns, body/query merging and
  decryption failure. Source HTTP 400/500 validation envelopes are retained;
  ordinary handler/sidecar errors still use Node's HTTP-200 logical-failure body.
- New `ADMIN_NOTIFICATION_ENABLED=false` and empty
  `ADMIN_NOTIFICATION_BASE_URL` independently arm the existing sidecar client;
  the master writes flag is also required. Disabled/unconfigured transport fails
  BEFORE instant-campaign insertion. TLS certificates are checked (unlike Node's
  bypass), redirects/retries are not automatic, and no fake delivery is claimed.

### Evidence limits / NO-GO remains

The 30-case notification oracle runs selected pinned methods, native Date values,
actual disconnected Mongoose schemas/hydration/casting/validation and fake
persistence/HTTP. It does NOT boot Node or prove real provider/database behavior.
An intermediate full run caught a fake-clock subclass affecting error text; the
generator was corrected, not the application/test expectation weakened.

The separate datastore profile COMPILED all **70 methods** but Docker discovery
failed BEFORE any method executed: **0 executed, 1 bootstrap error, 0 skips**.
Log: `audit-20261112/maven-notifications-datastore-20261113.log`. This is failed
integration setup, NOT a pass. Real Mongo rollback/Redis races, running Node-vs-
Java comparisons, TEST sidecar/provider delivery, load/soak and deployment remain
unverified. Other mobile/admin validation/serialization and complete model/index
parity are not certified by these targeted fixes. No flag was enabled, no Node
code was altered and no live data/provider operation was performed.

## Prior post-call reward/inbox/delivery pass — historical local proof

**CLEAN isolated BUILD SUCCESS: 7,805 tests, zero failures/errors/skips, 255 suites.**
This adds 329 local checks in nine added test classes above the preceding 7,476
completion-delivery pass. Final log:
`audit-20261112/maven-post-call-verified-v3-20261113.log`; actual output:
`C:\Users\tiwaris5\vedicmeet-build\runs\qa-post-call-20261113`.
Earlier 7,797/7,802 runs are intermediate evidence before the inbox/isolation fixes.

### Source-driven findings and corrections

- **Critical formula mismatch:** pinned Node
  `business-logics.js:atCallEndSendNotificationAndSendCoins` credits
  `floor(callDuration / 60)` for EVERY session/book type, including a zero-value
  ledger row. Java's historical five/ten-coin special cases and type exclusions
  were wrong for this snapshot. The actual Node helper, executed with fake
  dependencies, produced 252 oracle cases; old Java failed 131 of them. These
  cases now pass. Older hand-written expectations were corrected from that
  evidence, not relaxed around an implementation failure.
- **Critical authority/transaction gap:** a RUNNING job ID alone authorized
  rewards; worker token, original attempt/settlement and matched user/marker were
  unchecked. New canonical policy/quote-bound post-call IDs are endorsed by the
  completed parent in the original money transaction. The separate reward
  transaction WRITE-fences original job/parent, CASes its verified marker before
  wallet/ledger, requires the user update and commits all three together.
  Repeated valid markers never move money again. Old/changed/unbound jobs require
  reconciliation; no blind re-credit, reversal or success acknowledgement.
- **Contract gap:** wallet Firebase type was wrong, coupon emoji/time-symbol text
  was missing, and raw job-string notification IDs could not pass the existing
  inbox `new ObjectId(notificationId)` read path. Pinned source templates/type
  defaults are restored; history uses deterministic opaque ObjectIds and requires
  original audience/namespace plus a verified reward. Existing markRead composition
  is exercised in local tests and in a new real-datastore test source.
- **Delivery/retry gap:** false sends were checkpointed, ACKs used job ID only,
  and one bad token could hide other wallet history/summary work. New per-device
  hashed checkpoints, receipt-fenced independent history, isolated provider
  failures and token-fenced ACK/retry retain partial progress. Money/authority/
  lease/database failures still stop work. Unconfigured/failed providers remain
  incomplete, not delivered; transient post-call work is not dropped after eight
  attempts. Review-required financial cases remain explicit failed work.

New regression logs: `maven-post-call-reward-red-20261113.log` (131 source-oracle
failures), `maven-post-call-notice-red-20261113.log` (three identity/scope failures),
and `maven-post-call-isolation-red-20261113.log` (blocked independent delivery).
The first focused retry passed 419 checks. Final clean verification includes all
later identity, history and failure-isolation assertions. Five pinned template
exports are compared directly, not guessed from translated text.

### Real evidence / unchanged release gates

The separate real Mongo replica-set/Redis profile **compiled 68 methods**, then
**Docker setup failed before ANY method ran**: zero executed methods, one setup
error, not 68 passes/skips. Log:
`maven-post-call-datastore-v2-20261113.log`. Five added datastore methods target
reward idempotency, ledger rollback, stale worker, concurrent reward execution and
ObjectId history/mark-read composition. Local command/mock/oracle tests are not
proof those physical transactions, concurrent conflicts or providers worked.

The cached source ref remains `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a
verified deployed SHA. No Node tracked source/index change, live data/provider,
credential, source-default flag, index/TTL, gateway or deployment was changed.
The approved ONE atomic scheduled cancellation refund is retained unchanged.

External submission is at-least-once; identical delivery timing/order and mobile
receipt are not certified. Older Java workers MUST be stopped/drained before
these jobs are enabled; they do not enforce the new protocol. Do not downgrade
over pending work or delete receipts/ledgers. Other notification writers and
legacy string-ID history still need their own compatibility/reconciliation pass.

The full original migration remains **ACTIVE / NOT_CERTIFIED / NO-GO**. Runtime/
opening/unknown-commit/carrier/availability recovery, failed-job operator workflows,
model/index/TTL and wider mobile/admin/payment/media parity remain open, as do
running Node/Java server comparisons, real datastores/providers and load/soak.
Static 690 Java mappings / 785 Node declarations is still presence, not verified
endpoint parity. Reproduce and review file-by-file using
`audit-20261112/post-call-handover-20261113.md` and specification section 28.

## Preceding ordinary completion/delivery/accounting pass — historical local evidence

**CLEAN isolated BUILD SUCCESS: 7,476 tests, zero failures/errors/skips, 246 suites.**
This is 59 net additional local checks above the preceding 7,417-test reconnect
pass, in seven added test classes. Final log:
`audit-20261112/maven-completion-accounting-verified-v2-20261113.log`. Output:
`C:\Users\tiwaris5\vedicmeet-build\runs\qa-completion-accounting-20261113`.
The 7,455-test ordinary-delivery build was intermediate evidence, before the
busy-time follow-up; it is not the final current result.

### Confirmed discrepancies -> implemented corrections

| Category | Observed problem | Current Java correction |
|---|---|---|
| Critical ownership/concurrency | Accepted Redis attempt A could settle Mongo attempt B; absent Mongo owner was adopted | Explicit Java owner and matching attempt/rejoin; immutable original snapshot, parties, start and quote end repeated in the financial CAS |
| Ingress/state | Socket/admin end discarded the authenticated guard snapshot and re-read by ID | Full original guard carried into settlement; replacement rejected before wallet reads |
| Durable side effects | Inline post-commit cleanup/leave/push/next work swallowed failure and could be lost on process death | Required typed original-attempt completion outbox inserted in the same financial transaction; checkpointed, lease-fenced worker |
| Runtime concurrency | Room-only Redis/clock/acceptance-record deletion could affect a newer attempt | One original-owner/attempt/parties/rejoin Lua cleanup; scoped timer revisions and transactional parent-bound pending deletion; read status does not delete |
| Source/continuation | Retry could choose another caller or reset grace; actual callback used selector role | Saved selection, observed-cache compare-delete, original end+30s insert-only grace, pinned Node SYSTEM role |
| Reporting parity | Ordinary calls missed Node busy history and daily minutes/counts | Independent receipt/lease-fenced reporting transaction with original-completion dedupe marker; never retries already-settled money |
| Contract | New internal completion/accounting metadata could leak in full-row live-event payload | Filter those fields from public copies without erasing the server receipt; preserve ordinary leave/push fields and namespaces |

The approved ONE atomic scheduled user-cancellation refund is retained. Numerical
settlement formulas and Node wallet-shortage/overdraft policy are not changed by
this pass. Shared ordinary/timer/carrier completion now requires durable effects;
scheduled-terminal settlement keeps its separate original transaction and is not
given a duplicate ordinary delivery or busy increment. Older unbound cleanup ports
refuse work; a current source scan found no production caller of those retired ports.

### Test -> break -> fix -> verify

The initial accepted-A/Mongo-B and absent-owner regressions failed before the
ownership changes (`maven-completion-ownership-red-20261113.log`). Focused delivery
runs passed 638 and 670 checks. The missing ordinary busy step was reproduced
before consumer wiring (`maven-completion-busy-red-20261113.log`). Compile checks
caught test-matcher Mongo overload and generic publisher Object/map type errors;
typed matchers fixed those without relaxing assertions. Follow-up focused tests
passed 109 checks, then the clean final full build passed 7,476.

Coverage added: original snapshot replacement, immutable quote, exact financial
CAS/outbox and injected required-delivery failure; receipt/worker-token fencing;
replacement-safe cleanup; both source leave/ended pushes and failures/checkpoints;
pending selection and fixed grace; actual socket ingress and SYSTEM callback;
busy mode/time/count mapping, duplicate/old marker and failed reporting writes;
mandatory accounting before final acknowledgement and internal payload filtering.
The pinned Node numerical and socket-handler source oracles still pass. These are
local/modelled/source tests, NOT running Node-versus-Java server comparison.

### Real datastore / deployment evidence

The final real Mongo replica-set/Redis profile **compiled its 63 methods**, then
**Docker setup failed before any method ran**: one setup error, zero executed
methods, not 63 passes/skips. Evidence:
`maven-completion-accounting-datastore-20261113.log` and the canonical
`verification-summary.json`. New datastore cases target required-completion-job
rollback, original-attempt lost CAS, actual Redis replacement/lease cleanup, and
busy history/daily/receipt idempotency and rollback. No H2 or mock substitution is
presented as real Mongo/Redis proof. No Docker onboarding/license prompt was accepted.

Source remains cached `origin/production` SHA
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a verified deployed SHA. Node tracked
working-tree/index diffs remain empty. Java/source execution defaults remain OFF;
no live datastore/provider, flags, index/TTL, gateway or deployment was changed.

Remaining: opening/unknown-commit/acceptance/timer/provider recovery, older post-call
reward/analytics authority and failed-job operations, carrier supersession,
availability epochs, pending TTL, full model/index and wider feature/admin/payment/
media parity; actual running-server contract, provider delivery and load/soak tests.
Legacy packets lack original attempts, so server guards cannot identify an old
packet first received after a same-waitlist retry already started. Node workers
are not made owner-aware by Java guards: sticky ownership/draining is still required.
External delivery is at-least-once, not exactly-once mobile receipt.

File-by-file changes, run/start instructions, compatibility differences and rollback:
`audit-20261112/completion-delivery-handover-20261113.md`; specification section 27.
Full migration remains **ACTIVE / NOT_CERTIFIED / NO-GO**.

## Preceding first consultant reconnect pass — historical local evidence

**CLEAN isolated BUILD SUCCESS: 7,417 tests, zero failures/errors/skips, 239 suites.**
This adds **57 local checks** above 7,360 in five new test classes. Final log:
`audit-20261112/maven-scheduled-rejoin-verified-v2-20261113.log`. Output:
`C:\Users\tiwaris5\vedicmeet-build\runs\qa-scheduled-rejoin-20261113`.
The earlier 7,415-test run preceded the queued-timestamp/lookup refinement and
is intermediate evidence, not the current final result.

### Observed -> implemented

The first early consultant end previously called ordinary initiation, which
cannot reopen a progressing scheduled session. Original acceptance recovery could
overwrite the deliberate partial reconnect phase or cancel/rearm its new clocks.
Acceptance-record lookup updated by actor alone could affect another pending call.

The first reconnect now uses a dedicated original-attempt durable protocol:

- Authenticated snapshot -> single Mongo preparation (flag, timer generations,
  pending lookup and required typed outbox), no money or start/prepayment reset.
- Atomic Redis stage extends a still-live clock +60s ONCE and anchors the 60s
  missed deadline. Retries return the same deadlines. ARMING excludes accepts
  and terminal reservation until exact-generation Mongo readiness has committed.
- Readiness restores the exact pending lookup after queue/TTL delay and anchors
  sentAt/createdAt to original Redis ring start, not to every retry. Required
  lookup failure cannot become READY. The original consultant-only FCM payload
  and up-to-45s TTL are retained; no user push/APNs/PSTN redial is introduced.
- A fenced watchdog remains durable through acceptance/terminal resolution.
  Expected waiting does not consume retry budget; transient rejoin failures do
  not abandon the only recovery job after eight attempts. Provider delivery is
  at-least-once, not exactly-once.
- Atomic reconnect acceptance preserves original billing start and stops only
  its missed-clock revision. The watchdog repairs Mongo acceptance, original
  missed generation and participant lookup even with no second device request.
- Original acceptance repair yields to the later rejoin marker in Mongo AND
  Redis; scoped initial-ring cancellation cannot match the rejoin clock. Old
  initial timeout reservation cannot overwrite its newer timer metadata.
- Pending acceptance updates now require a transactional waitlist authority
  WRITE fence plus original room/attempt/both-party scope. The unused room-only
  legacy cancellation method throws rather than silently deleting a new clock.

### Regression loop / proof boundaries

Two initial regressions failed on the old composition and actor-only API:
`maven-scheduled-rejoin-red-20261113.log`. The first implementation compile caught
a still-required legacy port overload; it is retained as an explicit refusal, not
an unsafe fallback. The focused retry passed 964 checks. No test was weakened.

The actual pinned Node rejoin method was executed with fake dependencies for
12 payload/delivery/timer plans, using `generate-scheduled-rejoin-fixtures.cjs`.
Source SHA remains `735a12d3fe1001453d4e97cc58448fa77a7cd2f1` (cached origin ref,
not verified deployed SHA). Command/fault, source, composition, worker and service
tests exercise once-only preparation, stale/unknown states, scoped lookup, failed
readiness/delivery, original deadlines, late lookup restoration and watchdog
acceptance. They do NOT prove actual Redis Lua, replica-set rollback, providers,
running Node/Java contracts or load.

The separate real datastore profile now contains 58 methods, including two new
real-clock/rollback journeys. Its source compiled, then Docker setup failed
BEFORE any method ran: one setup error, zero executed methods (not 58 passes or
skips). Evidence: canonical summary and
`maven-scheduled-rejoin-datastore-20261113.log`. No Docker setup prompt was accepted
or host setting changed. Running Node/Java contracts, providers and load/soak
remain NOT_RUN. Full file-by-file handover and reproduction:
`audit-20261112/scheduled-rejoin-handover-20261113.md`; specification section 26.

### Still active / no production approval

Ordinary completion's attempt/runtime cleanup, ambiguous opening/push/timer
recovery, failed timer operations, stale availability epochs, full carrier
supersession/cleanup and pending-record TTL behaviour still need work. Legacy
mobile packets lack original attempt IDs; Java guards do not make Node workers
owner-aware. All wider payment/media/mobile/admin/model/index and actual
contract/provider/load/soak verification remain in scope. Gates remain OFF, no
production resource was touched and the Node worktree remains unchanged.
Full migration remains **ACTIVE / NOT_CERTIFIED / NO-GO**.

## Preceding scheduled-consultant terminal pass — historical local evidence

**CLEAN isolated BUILD SUCCESS: 7,360 tests, zero failures/errors/skips, 234 suites.**
This is **282 net additional local checks** above 7,078, including three added
test classes. Log: `audit-20261112/maven-scheduled-terminal-verified-20261113.log`.
Actual output: `C:\Users\tiwaris5\vedicmeet-build\runs\qa-scheduled-terminal-20261113`.
The canonical summary JSON records the separate datastore outcome. The following
terminal-entry section is historical evidence and does not override this pass.

### Observed -> corrected

The special scheduled consultant `cancel_call` branch and second early `end_call`
branch still used unconditional Redis force-accept followed by ordinary completion.
They now carry the original authenticated guard snapshot through the same durable
terminal coordinator. Explicit Java owner, original attempt/parties and progress
session are revalidated; Mongo state, wallets/ledgers and required outbox share the
existing transaction. Original billing start and prepayment are not reset/debited
again. A missing/foreign runtime is not manufactured into a billable accepted hash.

Separate internal kinds preserve source log status/actor (`completed`/`cons` for
cancel, `ended`/`consultant` for end). Explicit endings do not run the missed-rejoin
helper/penalty. Normal offline-session settlement rules are unchanged. Cleanup is
Java owner/original attempt/parties/internal-room scoped, including null userPayload.
Both leave events use the chat thread ID and retain the correct ended-by value.

Actual source `end_call` ACKs contain only success/message: the Java internal
settlement data is excluded from JSON. Source end error payloads use waitlistId,
not roomId; Java now agrees. Source first-retry and Exotel ordering are preserved.
The strict booked-time boundary still uses ordinary accepted completion, NOT
forced partial settlement. Forced Java endings await a durable money decision
before ACK; Node dispatches asynchronously then ACKs. Timing is an explicit
reliability difference, not verified live latency parity.

### Evidence and limits

- Three new regressions FAILED against old composition/raw-write/serialization;
  `maven-scheduled-socket-red-20261113.log`. No assertions were removed to pass Java.
- Actual pinned Node cancel/end handlers were executed with fake dependencies:
  **192 routing/reply/error cases**, regenerated by
  `tools/generate-scheduled-socket-fixtures.cjs`. No Node service or real datastore
  was started; the oracle does NOT execute money, Redis or provider delivery.
- Shared scheduled settlement adapters match 30 original Node numerical fixtures
  for all three origins (**90 cases**). Entry/policy/command/fault/delivery tests
  cover stale authority, wrong actors, unknown commits, receipt identity, source
  logs, no invented missed penalty and exact cleanup. One initial focused run
  passed 679 checks; final evidence is the clean full run above.
- The **56-method** real Mongo replica-set/Redis source includes three added
  entry/duplicate, competing-terminal Lua and outbox rollback tests. Its separate
  source **compiled**, then Docker setup failed BEFORE any method ran: one setup
  error, zero executed methods, not 56 passes/skips. See the canonical summary and
  `maven-scheduled-terminal-datastore-20261113.log`. No Docker setup prompt was
  accepted or system setting changed. Running Node/Java comparison, TEST-provider
  delivery and load/soak remain NOT_RUN.

Full file-by-file review, reproduction, proof boundaries and rollback restrictions:
`audit-20261112/scheduled-terminal-handover-20261113.md`; specification section 25.

### Remaining work and safety

First consultant reconnect remains incorrectly delegated to ordinary initiation
and needs a durable rejoin operation, one-time timer extension and acceptance
recovery coordination. Old original-acceptance recovery must not overwrite a
deliberate rejoin partial phase/cancel its missed timer. Acceptance-record scoping,
ordinary completion's attempt/runtime cleanup, ambiguous opening recovery, stale
availability epochs, failed-job operations, full carrier cleanup/supersession,
pending TTL and legacy packets without attempt IDs remain open. So do the full
payment/media/mobile/admin/model/index and running contract/provider/load/soak
verification requirements. No smaller completion objective was substituted.

Legacy Node remains untouched. All Java execution defaults remain OFF. No live
DB, Redis, provider, deployment or gateway change was made. Java ownership guards
do not make Node workers owner-aware; no active-call runtime handoff is approved.
Full migration: **ACTIVE / NOT_CERTIFIED / NO-GO**.

## Preceding terminal-entry wiring pass — historical local evidence

**Final CLEAN isolated BUILD SUCCESS: 7,078 tests, zero failures/errors/skips, 231 suites.**
This adds **100 net local checks** above 6,978. Five added test classes cover authority/
receipts, actual Spring composition, timer routing, pending-record writes and the Java HTTP
journey. Obsolete adapter tests were also replaced with the FULL current-source behavior.

Final log: `audit-20261112/maven-terminal-entry-verified-v2-20261113.log`.
Actual output: `C:\Users\tiwaris5\vedicmeet-build\runs\qa-terminal-entry-20261113`.
Canonical result: `audit-20261112/verification-summary.json`; the folder retains the
original audit-session date. The earlier 7,071-test run is intermediate, not current proof.

The separate **53-method** Mongo replica-set/Redis source compiled, then Docker setup failed
BEFORE any method ran (**one setup error**, not 53 passed/skipped). Log:
`audit-20261112/maven-terminal-entry-datastore-20261113.log`. No licence/setup prompt was
accepted or system setting changed. Running Node/Java HTTP/socket comparison, actual
TEST-provider delivery and load/soak remain **NOT_RUN**.

### Observed -> implemented

The terminal transaction existed, but actual plain cancellation, missed timers and
zero-duration carrier events still invoked separate direct-write adapters. HTTP cancellation
also deleted its pending lookup BEFORE durable work, making recovery from an unknown
commit/Redis failure unreliable.

Those entries now share `CallTerminalEntryService` and the coordinator:

- Plain socket cancellation and the actual Spring cancellation bean.
- Both HTTP call-status mounts, using the selected Java pending record's original attempt.
- Availability-off pending-ring cancellation, using that Java record's owner/attempt.
- Complete CALL_MISSED timer evidence, not room-only arguments.
- Authenticated Exotel zero-duration miss/decline, binding SID AND submission attempt.

The facades have no independent direct state/money/penalty/notification implementation.
Required work uses the single-winner Mongo transaction; delivery and exact-attempt timer
cleanup remain durable post-commit work. Unknown/mismatched receipts cannot become success;
a prepared intent disappearing is retryable, not a known no-op. Ignored provider events do
not terminalize an active/replacement carrier record or cancel a room-only clock.

New pending records store internal Java owner/attempt metadata without changing the mobile
push payload. Their insertion has a transactional waitlist WRITE fence. HTTP cleanup happens
AFTER durable submission and matches original BSON ID/owner/attempt/user/room/unaccepted flag.
An unknown cancellation preserves the lookup. Timers reject implicit Node/unowned adoption,
recheck a binding changed after validation, and avoid acknowledgement clock cleanup for a
changed owner/attempt/party tuple. Timer financial claims explicitly require Java ownership.
The timer-worker switch alone cannot enable writes.

### Current-source evidence and regression loop

Three composition checks first FAILED on the old runtime wiring:
`maven-terminal-entry-red.log`. The first focused run exposed a Mockito restubbing issue
(the prior answer ran on a matcher null), NOT 11 proven production bugs. It was corrected
with doAnswer/doReturn/doThrow, without removing assertions.

The old user-missed test pinned an intermediate missed update and omitted Node's
userMissedCall helper, which ultimately cancels the row. Its replacement asserts the FULL
source flow. The actual pinned Node dispatcher/helper was re-executed: **76 cases,
generated fixture hash unchanged**. The unchanged 29-case provider dispatch oracle passes.
Source cancellation selection, penalty, notice and continuation plans remain pinned in
policy/effect tests. Current cancelOfferFromWaitlist only reads/returns success, preserving
eligibility: no historical coupon counter reset was invented.

### File-by-file review pointers

Paths are under `src/main/java/com/vedicmeet/appserver/`; these are current Java anchors.

| File / function | Change | Proof limit |
|---|---|---|
| `call/CallTerminalEntryService.java:29` cancelCurrent; :44 missedTimer; :66 missedProvider | Original authority, exact COMMITTED receipt/outcome, origin restrictions | Unit/fault tests, not actual rollback |
| `call/CallCancelService.java:12`, `CallMissedService.java:14`, `CallRuntimeConfiguration.java:25` | One transactional ingress, no legacy runtime fallback | Reflection composition and full Spring context |
| `call/MongoRedisCallRuntimeStore.java:118`, CallOpenStore/CallOpenService | Pass original attempt internally; fenced pending-record insertion transaction | Command/failure tests; real rollback case unexecuted |
| `session/UserSessionCallService.java:38` | Durable cancellation before exact-record deletion | Real MVC -> service -> facade -> ingress with modeled storage/coordinator |
| `consultant/ConsultantIntegrationService.java:190` | Java pending records/original attempts only | Shared ingress proof; stale toggle-job epochs remain open |
| `telephony/ExotelConsultationCallbackProcessor.java:133`, :138 | Before-accept versioned calls; only proven outcome terminalizes provider record | Source oracle/Java dispatch, not provider delivery |
| `call/MongoCallTerminalStore.java:260`, :264 | Submission attempt in both binding check and atomic Mongo claim | Command/fault tests |
| `call/JavaCallTimerWorker.java:36`, `JavaCallTimerService.java:189`, :333 | Full missed claim; no ACK after defer/retire; bound clock cleanup and stronger gates | Actual Redis/Mongo execution blocked |
| `call/MongoRedisCallCompletionStore.java:206`, coordinator submit | Java owner on timer money claim; disappearing prepared intent fails closed | Command/receipt tests |
| Datastore class | Three new methods: real facade refunds once; real missed worker flags once; pending insert failure rolls back fence | **53 compiled, zero executed** |

### Repeat safely

Run from the Java project on this machine, never importing a production .env:

~~~powershell
.\tools\run-consultation-qa.ps1 -Clean -Offline `
  -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-terminal-entry-20261113" `
  -LogFile "audit-20261112/maven-terminal-entry-local-rerun.log"
# Local Docker must be running; the profile creates isolated Mongo/Redis containers:
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-terminal-entry-20261113" `
  -LogFile "audit-20261112/maven-terminal-entry-datastore-rerun.log"
~~~

### Full objective remains ACTIVE / NOT_CERTIFIED / NO-GO

This is NOT all consultation execution or the full migration complete. Special scheduled-
consultant reconnect/end branches, ordinary completion attempt/runtime cleanup, complete
carrier recovery/old-effect supersession, acceptance-record scoping, call-opening unknown-
commit/push/timer recovery, stale availability-job epochs, failed-job operations, broader
feature/model/index parity and actual contract/provider/load/soak verification remain required.

Legacy socket and HTTP OS/push actions lack an attempt identifier. A server snapshot protects
against replacement AFTER that read; it cannot identify an old packet arriving AFTER a new
same-waitlist attempt began. No silent mobile DTO change was made. Compatible client/cutover
policy, operational metadata exposure and original pending-record TTL behavior remain gates.

The pinned Node call/cron paths checked do not reference Java's callOwner marker. Java guards
do NOT make old Node workers owner-aware. Isolated TEST datastores and an explicitly reviewed
worker/drain/routing plan are required before shared-data coexistence/canary. Do not transfer
live-call ownership. Node supports PROCESS_ROLE=api for suppressing background workers, but
no deployment setting was changed. All critical execution defaults remain OFF. Node code,
git state, production data, clocks and providers were not changed or accessed in this pass.

## Previous carrier/refund safety pass — historical verification

**Final CLEAN isolated BUILD SUCCESS: 6,978 local tests, zero failures/errors/skips,
226 suites.** This adds **41 checks** above the previous 6,937-test baseline: 31
carrier/terminal command, authority and fault checks plus 10 callback regression checks.
The unchanged 29-case actual-Node callback dispatch oracle also passes. Source remains
pinned to `origin/production` at `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a
verified deployed SHA. No legacy Node code, git state or production service was changed.

Final log: `audit-20261112/maven-carrier-refund-verified-v2.log`.
Actual output: `C:\Users\tiwaris5\vedicmeet-build\runs\qa-carrier-refund-safety-20261112`.
Canonical counts and gate status: `audit-20261112/verification-summary.json`.

The separate **50-method** real Mongo replica-set/Redis source compiled, then failed
at Docker setup BEFORE any method executed: **one setup error, not 50 passed/skipped**.
Log: `audit-20261112/maven-carrier-refund-datastore.log`. The local engine remains
unavailable. No licence/setup prompt was accepted, no system settings were changed,
and mocks were not substituted for actual rollback/Redis proof. Running Node/Java
HTTP/socket comparison, TEST-provider delivery and load/soak remain **NOT_RUN**.

### What was fixed and why

The approved scheduled USER-cancellation behavior is ONE atomic refund of booked
minutes multiplied by stored session price, rather than Node's broken/duplicate branch.
Its transaction already binds the waitlist transition, wallet credit, refund ledger,
terminal receipt and required outbox. A late authenticated carrier conversation creates
a new conflict: the SESSION settlement assumes prepayment was retained. Ignoring an
already committed refund could therefore credit the consultant without retaining the
user's payment. Refund approval is NOT authority to debit the refund back automatically.

The Java money adapter now refuses that conflict, verifies any previous terminal receipt
against room/attempt/owner/actors, waits for pending effects, and repeats the EXACT prior
terminal marker in the financial CAS. A refund committed between pre-read and claim
cannot slip past that fence. Missing/corrupt evidence is not silently treated as zero.
The worker retains a safe review/failure reason rather than marking refused positive
conversation settlement as successful. No public request/response contract was changed.

Two compatibility details were kept, with explicit regression tests:

- Node deliberately ignores zero-conversation completion without an accepted clock.
  The existing source oracle exposed an over-broad new rejection; implementation was
  corrected without changing the oracle or weakening its expected actions.
- A missed call may reconnect on the SAME attempt with zero prior refund. Its old
  receipt remains audit history while the row becomes initiated/progress. Exact
  `exotelHealAttemptId` proof permits that established recovery; cancellation, a foreign
  attempt or a positive prior refund cannot use the exception.

Red/green evidence: `maven-carrier-refund-red.log` first recorded **23/23 new failures**
before the guard existed. The wider focused run caught the zero-duration source contract
(`maven-carrier-refund-focused.log`). A further adversarial run recorded **31 checks,
2 failures** for valid missed-call recovery (`maven-carrier-heal-red.log`). After fixing
implementation, the final clean full run passed all **6,978** checks. The intermediate
6,970-test clean log is historical, not the final current-source result.

### File-by-file handover

| File | Change | Proof / limit |
|---|---|---|
| `MongoRedisCallCompletionStore.java` | Transactional prior-receipt validation; pending-effects barrier; exact marker CAS; safe zero-refund healing exception | Captured actual Mongo commands and fault tests; real transaction races remain unexecuted |
| `CallCompletionService.java` | Preserve internal pending/review outcomes; do not run cleanup/continuation for rejected money work | Service-level no-effects checks |
| `ExotelConsultationCallbackProcessor.java` | Do not silently acknowledge refused positive-time settlement; retain zero-time Node no-op | All callback outcomes plus unchanged source-dispatch oracle |
| `CarrierTerminalRefundSafetyTest.java` | 31 receipt/refund/identity/stale-snapshot/healing cases | Pure/mocked proof, not DB rollback proof |
| `ExotelConsultationProcessorTest.java` | 10 added outcome/no-op regressions | 39 tests in that class now pass |
| `ConsultationDatastoreTest.java` | 3 added cases: committed refund conflict, stale pre-read after refund, real same-attempt zero-refund healing | 50 methods compiled; setup blocked all execution |
| Spec, status, sign-off and summary artifacts | Approved behavior, safety deviations, evidence and remaining gates | No human sign-off inferred |

### Reproduce safely and keep the remaining scope open

From the Java project on this machine, use the fake-environment runner, not a production
`.env`. Dedicated `qa-*` output is checked before Maven clean deletes build artifacts:

```powershell
.\tools\run-consultation-qa.ps1 -Clean -Offline `
  -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-carrier-refund-safety-20261112" `
  -LogFile "audit-20261112/maven-carrier-refund-local-rerun.log"
# Only after the local Docker engine is running; uses isolated Mongo/Redis containers:
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-carrier-refund-safety-20261112" `
  -LogFile "audit-20261112/maven-carrier-refund-datastore-rerun.log"
```

The full original migration objective remains **ACTIVE / NOT_CERTIFIED / NO-GO**.
The atomic terminal core is not yet the replacement for all cancel/missed/timer/provider
entry points. This pass does NOT implement automatic refunded-call reconciliation,
supersession of all older terminal delivery/continuation work, or durable attempt-bound
carrier runtime cleanup. Failed-job review/replay operations, remaining source parity
items, real dependencies, running-server contracts, providers and load/soak still need
completion/verification. All critical execution defaults remain OFF. Do not replay a
FAILED callback against production or reverse a refund as an experiment.

## Previous scheduled-session settlement pass — historical verification

**Clean isolated BUILD SUCCESS: 6,937 local tests, zero failures/errors/skips, 225 suites.**
This adds **123 checks** to the previous 6,814-test baseline: 30 existing actual-Node
SESSION vectors now run through the shared financial adapter, 24 newly executed Node
roundMoney boundary vectors, plus actor/receipt/lease/source-order/fault/recovery checks.
Actual local output: `C:\Users\tiwaris5\vedicmeet-build\runs\qa-call-scheduled-terminal-20261112`.
Final local log: `audit-20261112/maven-call-scheduled-terminal-verified.log`.

Separate datastore attempt: the **47-method** real Mongo replica-set/Redis source compiled,
then Testcontainers failed at Docker setup before ANY method ran (one setup error).
Log: `audit-20261112/maven-call-scheduled-terminal-datastore.log`. This is NOT passing
transactional/Redis coverage. The installed Docker CLI was found outside PATH and local
Docker Desktop was started, but the backend/engine pipe remained unavailable. WSL reports
no installed distributions. No licence/setup prompt was accepted and no system settings
were changed; interactive local setup remains an operator task. Re-run the SAME profile
once the local engine is ready, rather than substituting mocks for rollback proof.

The full original migration remains **ACTIVE / NOT_CERTIFIED / NO-GO**. Actual
cancel/missed/timer/provider entry-point replacement, positive-carrier recovery against
older terminal work/refunds, real dependencies, running-server contracts, providers and
load/soak still require completion/verification. No source Node, git state, production
data or execution defaults were changed. Critical switches remain OFF.

### Source discrepancies fixed, not hidden behind a green test count

- A missed scheduled rejoin calls Node handleCallTimeout as CONS using the ORIGINAL
  session start time. This is unused-prepayment settlement, not the separately approved
  full user-cancellation refund. Java now shares the existing calculator, input builder
  and financial transaction rather than faking completed status or debiting prepayment
  twice. Wallets, consult ledgers, busy/fixed-session accounting, required post work and
  terminal receipt are guarded by the same winning progress/attempt/actor claim.
- Node attempts the next caller BEFORE the outer consultantMissedCall penalty. The
  implementation preserves that order with durable cleanup -> checkpointed SYSTEM
  continuation -> fenced penalty/unblock stages. Penalty delivery retries do not move
  settled money again. Compare/delete cannot remove a newer pending-session cache.
- Java incorrectly activated two historical first-purchase completion policies that are
  COMMENTED OUT in the pinned Node body. The concrete policy now leaves conversion
  payout withholding and device-token replay OFF; ordinary coupon/reward accounting
  remains in place. Historical notes claiming those two switches were live are stale.
- Java Math.round(double) returns a saturating long, unlike JavaScript's rounded number.
  The new adversarial suite FAILED on signed-zero/large/exceptional rounding and on an
  overflowing scheduled quote still reaching the wallet claim. The implementation was
  corrected, NOT the expected oracle values. It now matches Node rounding and rejects
  non-finite settlement results before ordinary OR scheduled financial claims. This
  explicit safety repair does not silently accept infinity as a huge finite coin value.

### File-by-file handover

| Files | Implemented / corrected | Verification limit |
|---|---|---|
| `CallCompletionService`, `CallCompletionStore` | Internal defensive terminal proof; mandatory parent transaction; shared quote builder; original elapsed clock; actor/prepayment validation; finite-result guards | No live money or endpoint rollout |
| `MongoRedisCallCompletionStore` | COMMITTING-intent write fence plus exact scheduled progress claim; shared wallet/ledger/fixed/discount/post work; current Node completion-policy defaults | Actual rollback needs replica-set execution |
| `MongoCallTerminalStore` | Financial session branch; deferred penalty source order; runtime-stage and continuation receipts; fenced initiation cleanup and final penalty/unblock transaction; no optional partial constructor | Positive-carrier recovery of earlier cancelled/refunded rows remains open |
| `CallTerminalAvailabilityStore` | Busy-time insert/daily counts inside scheduled financial claim; existing availability closure used at final penalty stage | Busy accounting on OTHER completion paths is still a wider parity-review item |
| `CallTerminalScheduledContinuation` | One saved caller; pending-cache priority; compare/delete; foreign-owner guards; SYSTEM actor; penalty only after continuation attempt | Running mobile/provider/worker crash tests still required |
| Terminal effects/notification/worker classes | Chat-thread leave payload; attempt-bound completed-hash deletion; data-only call-ended jobs without fake history; new SESSION_NEXT consumer | Submission is not offline mobile receipt; transport remains at-least-once |
| `AtomicCallTerminalRepository`, timer service | Safe session-hash cleanup; scheduled-rejoin missed timer may reference original progress session | Actual Redis Lua / race behavior needs datastore execution |
| Three scheduled test classes + boundary oracle/tests | Source vectors through adapter; command/fault/authority/order/retry tests; actual Node exceptional rounding oracle | Pure and mocked proof is not running-server parity |
| Datastore class | Added financial single-winner/rollback/deferred-penalty and Redis session-cleanup cases; **47 methods** in total | Execution result recorded separately, not inferred from compilation |

### Commands and pending gates

Use `tools/run-consultation-qa.ps1` with the dedicated `qa-call-scheduled-terminal-20261112`
build output and fake environment, never a production `.env`. The final local run used
`-Clean -Offline`; the separate replica-set/Redis run uses `-Offline -Datastores`.
Default-suite and datastore-suite reports have separate directories. Source commit remains
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`; static 690 mappings/785 declarations still do
not establish functional coverage. See `MIGRATION_SPEC.md` section 22 and refreshed
`audit-20261112/verification-summary.json` for the authoritative current verification.

```powershell
.\tools\run-consultation-qa.ps1 -Clean -Offline `
  -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-call-scheduled-terminal-20261112" `
  -LogFile 'audit-20261112/maven-call-scheduled-terminal-verified.log'

# Working LOCAL Docker required. Never substitute production Mongo/Redis/providers.
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-call-scheduled-terminal-20261112" `
  -LogFile 'audit-20261112/maven-call-scheduled-terminal-datastore.log'
```

## Previous terminal effects/recovery pass — historical verification baseline

**Clean isolated BUILD SUCCESS: 6,814 local tests, zero failures/errors/skips, 221 suites.**
This adds **119 checks** above the previous 6,695-test core baseline, including **40**
actual pinned Node template-function / duration-rounding comparisons. Those pure-function
oracles do not execute an entire server or financial/provider integration. The default
suite, its actual output directory and the separate datastore attempt must remain distinct.
Local log: `audit-20261112/maven-call-terminal-effects-full.log`.
Build directory: `C:\Users\tiwaris5\vedicmeet-build\runs\qa-call-terminal-effects-20261112`.

The separate real-datastore profile compiled successfully, then failed at local Docker
setup with **one setup error before any of its 42 test methods ran**. Three newly added
methods cover availability/history atomicity, rollback on required notification enqueue
failure and stale-lease protection when unblocking. They are NOT passing integration
coverage. Log: `audit-20261112/maven-call-terminal-effects-datastore.log`.
Running-service HTTP/socket comparisons, TEST-provider delivery and load/soak remain
NOT_RUN. The refreshed verification summary points to this exact build, not old reports.

The full migration objective remains active and **NOT_CERTIFIED / NO-GO**. All critical
execution gates remain default OFF. No legacy Node code, git state, production resources,
credentials or production data were changed. This pass does NOT replace the actual
CallCancelService/CallMissedService entry points, resolve scheduled-rejoin settlement,
or certify provider / Node-versus-Java server / load behavior.

### Changes made and why

| File / layer | Change | Safety / verification limit |
|---|---|---|
| `CallTerminalAvailabilityStore` | Latest-open availability closure, unflushed daily minutes and chat-insight history in the parent terminal transaction; IST rounding and UTC history retained | Requires the source-derived daily collection/index to be confirmed before rollout; real transactional rollback needs datastore execution |
| `CallTerminalNotificationStore` | Actual `notifications` history with legacy defaults/expiry; exact missed/cancel templates; required push/Interakt work queued in the same transaction | No FCM tokens/phone numbers copied into jobs; repairs Node's wrong-user lookup/null crash using the bound caller; not claimed byte-identical to broken Node behavior |
| `MongoCallTerminalStore` | Invokes both collaborators in the flag/refund transaction; preserves source Redis missed vs Mongo canceled distinction; bound completion receipt and next/free-caller enqueue | Lease write-fence and waitlist unblock share one transaction; scheduled-rejoin still intentionally refuses status-only fake settlement |
| `CallTerminalEffectsService` | Attempt/intent-bound Redis finalization, timer cleanup, separate socket payloads, fresh-token push/Interakt delivery and checkpointed next-caller selection as system | Provider delivery is at-least-once; an accepted notification may repeat after a crash, but delivery code never moves money |
| `CallIntegrationOutboxService`, worker | Five terminal job consumers; claim tokens and fenced terminal checkpoints/work/ack/retry; processing needs a durable final receipt | Existing non-terminal processors still use older id-only checkpoints; not a global lease-safety certification |
| `JavaCallTimerService` | Terminal cleanup filters original attempt and uses each canceled timer's monotonic Redis revision | Cannot remove a replacement attempt's clock merely by knowing the room |
| Runtime reopen, Exotel heal, missed-retry cron | `terminalEffectsPending != true` conditions in claims | Prevents healing/reopening before bound cleanup; does not finish the separate positive-carrier recovery design |
| `SocketEventPublisher` | Terminal-only required submission method propagates missing transport / publish error instead of swallowing it | Submission is not proof of delivery to an offline mobile client |
| Source fixture + tests | 21 declared template plans + 19 actual Node rounding inputs; command/fault/delivery/lease/timer guard tests | Source template branch choices are declared input; full dispatcher remains the prior separate 76-case oracle |

### Test-run findings (kept separate from application defects)

- First attempt found ambiguous Mockito method inference after introducing a typed
  acknowledgement overload. Existing negative assertions now explicitly target the old
  string method; coverage was not removed.
- The focused run then passed 240/241 checks. Its failed notification fixture incorrectly
  expected the user as recipient of a user-cancel consultant notice. Pinned Node sends
  that notice to the consultant; the assertion now verifies both consultant ID AND role.
  This was a test-oracle correction, not a claimed application bug fix.
- The new source-oracle tests and all newly added fault/recovery tests passed in the final
  clean full run. No tests were disabled/skipped to obtain that result.

### Still required before actual routing or release

1. Shared, attempt-bound financial transaction for a scheduled-session rejoin miss.
2. Reconcile terminal effects with authenticated positive-duration carrier recovery;
   otherwise a recovered completed row can conflict with an older terminal effects job.
3. Switch cancel/missed/timer/provider entry points together and retire the obsolete
   unsafe implementations. Handle unversioned delayed mobile events explicitly.
4. Run real replica-set Mongo/Redis tests, running Node/Java HTTP/socket comparisons,
   TEST providers, failed-job recovery operations and production-like load/soak.
5. Retain broader model/index/hooks and other-surface checks from the original objective;
   static route presence or these local tests cannot establish full functional parity.

See `MIGRATION_SPEC.md` sections 20–21 and the latest
`audit-20261112/verification-summary.json` for source scope and actual verification.

### Reproduce this pass locally (no production configuration)

From the Java project in PowerShell, with the existing local Maven/JDK prerequisites:

```powershell
.\tools\run-consultation-qa.ps1 -Clean -Offline `
  -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-call-terminal-effects-20261112" `
  -LogFile 'audit-20261112/maven-call-terminal-effects-full.log'

# Requires a WORKING LOCAL Docker engine; uses disposable Mongo replica-set + Redis.
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory "$env:USERPROFILE\vedicmeet-build\runs\qa-call-terminal-effects-20261112" `
  -LogFile 'audit-20261112/maven-call-terminal-effects-datastore.log'
```

The runner uses process-scoped fake credentials, closed-loopback datastore URLs, disabled
provider/execution flags and no project `.env`. It validates the external `qa-*` clean
directory before Maven deletes generated output. Do not substitute production services.

## Previous terminal protocol CORE pass — historical verification baseline

**Clean isolated BUILD SUCCESS: 6,695 local tests, zero failures/errors/skips, 216 suites.**
This adds **129 checks** to the 6,566-test baseline, including **76** actual-Node
dispatcher/helper policy cases. The new provider/client intent-identity regression first
failed and now passes with the corrected implementation; the assertion was not weakened.
The real-datastore profile compiled its **39 methods**, then failed at Docker setup
before any method ran (one setup error). This is NOT passing integration coverage.
Running Node/Java HTTP/socket comparisons, provider delivery and load/soak remain NOT_RUN.

Full objective remains active; functional parity and production release remain
**NOT_CERTIFIED / NO-GO**. See `MIGRATION_SPEC.md` section 20 and the refreshed
`audit-20261112/verification-summary.json` for this revision's exact verification scope.
Logs: `audit-20261112/maven-call-terminal-verified.log` (local suite) and
`audit-20261112/maven-call-terminal-datastore.log` (separate real-dependency attempt).

### Newly traced source discrepancies and explicit decision

- The full pinned Node chain is missed dispatcher -> business-logics helpers, not merely
  the first waitlist update. Both-missed and user-missed paths ultimately cancel through
  userMissedCall; a consultant-only miss stays missed. Existing repeated-user-miss early
  exit suppresses later user notification/Interakt work. The new policy captures this;
  the OLD runtime service is not yet replaced, so that runtime gap remains open.
- Node cancellation contains a shadowed receiver variable causing a temporal-dead-zone
  failure and duplicated refund code. These are source defects, not behavior to silently
  preserve as correct. The user explicitly approved ONE atomic scheduled-session refund
  (booked minutes * session price), in disabled migration code only. This is not go-live
  authorization. Cancellation must not decrement offer/coupon usage: current Node release
  helper deliberately preserves eligibility until a completed consultation.
- Intent identity separates restricted provider declines from ordinary client cancellation.
  Otherwise a rejected late provider event could permanently poison a later valid client
  cancellation. Same timer generation keeps its identity across worker-lease reclaim.
- A Redis COMMITTED reply is not sufficient money evidence: the coordinator reads the
  durable Mongo receipt again. This handles another worker committing between the initial
  Mongo read and Redis reply without either issuing another refund or inventing success.

### Implemented files and limits

| Files | Implemented work | Still not proved/completed |
|---|---|---|
| `CallTerminalPolicy` | Full-helper final states, actor/flag/continuation decisions, single scheduled refund formula, fail-closed missing prepayment data | Actual delivery and scheduled-rejoin financial execution |
| `MongoCallTerminalStore`, `AppConstants` | Java-owned intent collection; transactional intent+processing record; guarded terminal claim + refund/ledger + one flag + required effects record; exact BSON ID/numeric/default refund fields; timer generation fence; required receipt acknowledgement | Real rollback/concurrency still requires datastore execution; required source availability/delivery consumers remain |
| `AtomicCallTerminalRepository` | Same-attempt/party Redis reservation preserving public status; atomic phase/active-clock checks; intent-bound finalization/release; replay cannot undo a healed phase or release a replacement lease | Redis Cluster hash-slot compatibility and actual TEST runtime journeys |
| `CallTerminalCoordinator` | Replays a persisted intent; unknown commit keeps reservation; known lost guard reconciles current owner/attempt/participants; Redis COMMITTED needs fresh Mongo receipt | No current HTTP/socket/worker entry point invokes this new coordinator |
| Acceptance/runtime/completion/timer/provider guards | Reserved intents block acceptance, rollback, recovery and legacy status writes; ordinary settlement defers; timeout/zero-duration provider work retries rather than disappearing | These guards do NOT replace the old missed/cancel flows or complete effect delivery |
| Source generator + five new test classes | 76 actual Node missed-dispatch/user-helper results plus command/fault/adversarial tests; source monetary work is dispatch-only | Not a real Node/Java server comparison, carrier delivery or load test |
| Datastore profile | Added actual intent/outbox atomicity, duplicate refund/flag, rollback faults, terminal/accept arbitration, healed/replaced replay and active-clock cases | Compilation is not execution; missing Docker must remain a setup failure |
| QA runner | Explicit fake Spring development credentials avoid generated-password logs; existing fake datastore URLs and disabled gates retained | No production configuration change |

**Important:** no cancellation/missed entry point or `CALL_TERMINAL_PROCESS` /
`CALL_TERMINAL_EFFECTS` consumer is wired to this core yet. Do not manually invoke or
route traffic to it. Its scheduled-rejoin branch intentionally refuses to fake financial
settlement. Intents/effects are a staged protocol, not an enabled runtime guarantee.
Earlier local totals below refer to previous passes, not this revision.

### Next required implementation, without shrinking the migration objective

1. Finish source-exact terminal effects: notification templates and the actual save model,
   idempotent notification records, availability/stats/online-time accounting, Interakt,
   next-user (system actor) and first-purchase consultant continuation.
2. Integrate scheduled-rejoin miss with the shared, attempt-bound financial transaction;
   never replace settlement with a terminal-status or refund shortcut.
3. Add attempt-bound timer cleanup, pending-effects drain and guarded reopen/retry/heal.
   Old unversioned mobile events must not terminate a newly opened attempt.
4. Route real cancel/missed/provider/timer entry points and both outbox work types only
   after those adapters are tested; retire the obsolete unsafe implementations, preserve
   legacy HTTP 200 failure bodies and keep all execution switches default OFF.
5. Run the real Mongo replica-set/Redis suite, actual Node/Java HTTP/socket diffs, TEST
   providers and production-like 100-user load/soak. Broader model/hooks/admin/other-surface
   verification and controlled cutover still belong to the original objective.

## Latest timer, acceptance recovery and current-source join pass: 12 November 2026

**Final clean isolated BUILD SUCCESS: 6,566 local tests, zero failures/errors/skips,
211 suites.** This is **705 additional checks** above the previous 5,861-test baseline,
including 642 actual-Node pure-helper comparisons. The separate datastore profile compiled
but failed BEFORE its 29 test methods: one Docker setup error, not passing integration
coverage. Running-service Node/Java HTTP/socket comparisons, provider delivery and load/soak
remain NOT_RUN. A full-service behaviorally verified endpoint total is not established;
the static 690 Java mappings/785 Node declarations must not be presented as certification.

See the current executed totals and exact isolated build directory in
`audit-20261112/verification-summary.json`. The final clean-run log for this pass is
`audit-20261112/maven-call-timer-recovery-source-parity-final.log`; the corresponding
datastore attempt is `audit-20261112/maven-call-timer-recovery-source-parity-datastore.log`.
Earlier numbered totals below describe earlier passes, not this source revision.
Full functional parity remains **NOT_CERTIFIED / NO-GO**. The original migration
objective is still active and broader than the changes in this section.

### Confirmed flaws and changes in this pass

| Area/files | Confirmed flaw | Change and evidence boundary |
|---|---|---|
| `JavaCallTimerService`, `JavaCallTimerWorker` | A delayed worker could acknowledge/fail a newer schedule, ignore a live TTL, or silently acknowledge an unsettled call with missing Redis acceptance | Per-schedule generation and per-lease claim token; guarded acknowledgements/retries; active TTL/deadline defer; recover interrupted arming; retry missing acceptance; stale work cannot delete another clock |
| `RedisTimerClock*`, `TimerWriteService` | An old ARM/STOP or repeated extension command could overwrite a newer billing clock | Ordered persistent revision metadata and Lua ARM/STOP/EXTEND; same revision extension replay does not add time again; real Lua execution remains a datastore gate |
| `CallCompletionStore`, `CallCompletionService`, `MongoRedisCallCompletionStore` | Pre-dispatch timer checks alone did not fence the later financial transaction | Timer-token/generation/attempt WRITE in the wallet transaction, exact waitlist attempt CAS and Redis active-clock check; cannot fall through to unfenced settlement |
| `AtomicCallAcceptanceRepository` | Acceptance decision and a subsequent hash read could refer to different attempts; evidence-free rollback could undo a replacement | Lua returns decision plus its atomic hash snapshot; rollback binds Java owner, attempt, second actor and original claim start |
| `CallAcceptService`, `MongoRedisCallRuntimeStore` | Failure after Mongo progress could roll Redis back or leave an unarmed clock; crash before Mongo progress could strand accepted Redis | Attempt/party/owner-bound progress CAS; recovery checkpoint and outbox in one Mongo transaction; post-commit failures do not roll acceptance back; pre-commit retry resumes the guarded transition |
| `CallAcceptanceRecoveryService`, `CallIntegrationOutboxWorker` | No durable repair of a committed acceptance after clock/join failure | Recovery worker uses original committed Mongo start/deadline, preserves active extensions, refuses stale/terminal bindings and emits the source join payload; delivery remains at-least-once |
| `LiveEventStore`, `LiveEventService` | Accepted live-event hash omitted owner, so shared settlement rejected it; rollback lacked an attempt guard | Atomic Mongo Java-owner/attempt markers repeated in Redis; attempt-bound rollback; no public payload/pricing/ordering change |
| `SessionAccessibilities`, `CallAcceptService`, `WaitlistStatusService` | Java copied obsolete branch-specific coupon rules, allowed audio on FIXED chat-only snapshots, and rejoined only the user | Current pinned helper shared across first join/rejoin/consultant read; accepted rejoin attempts both parties; 642 actual Node helper outputs, plus endpoint enrichment and recipient/failure tests |

The billing-start distinction is important: Node starts Mongo `timeLap.startTime` at the
successful progress update. Java does not bill downtime before that first commit; after
commit it never resets the stored start merely because Redis or a socket needed repair.

### Evidence and safety limits

Source remains immutable cached `origin/production` SHA
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a verified live deployment SHA. Current
`call.js` invokes `utils/functions/session-accessibilities.js` in BOTH acceptance branches,
and accepted rejoin targets BOTH participants. Earlier KT/Java comments claiming a coupon
no-op only on rejoin are obsolete. The new generator executes only this audited pure Node
helper in a VM, never app/config initialization, secrets or live dependencies. Its 642
cases certify that helper's tested inputs, NOT a running Node/Java HTTP/socket comparison.

The real-datastore class now contains **29 test methods**: the previous 22 plus ordered Lua
clock writes, atomic accept evidence/stale rollback, acceptance/outbox failed-insert rollback,
one committed recovery job/start, stale timer-token rejection, financial rollback of timer
execution and stale acknowledgement safety. A Docker setup error prevents method execution;
compilation and a before-all failure must never be described as 29 successful tests.

All critical execution switches still default FALSE. No legacy Node code, gateway route,
production datastore, provider setting, real secret, or deployment was changed. Redis
revision metadata is persistent on purpose; do not independently TTL/delete timer rows or
reset revision counters. Measure retention cost and define a drained-room cleanup policy.
Multi-key Lua/Redis Cluster hash-slot compatibility is NOT certified for the legacy keys.
Never run Node/unfenced and Java timer writers for the same in-flight room.

### Remaining critical work — not hidden by a green local suite

- Shared missed/cancel effects still need atomic terminal claims and durable side-effect
  recovery. Generation-safe dispatch/acknowledgement alone does not make those effects atomic.
- Finish business-level paid-extension retry idempotency, extension-versus-terminal and
  recovery-versus-terminal races, full outbox lease fencing, failed-job/unknown-provider
  operations and the remaining live-event arming/recovery review.
- Run the actual Mongo replica-set/Redis profile, actual Node-versus-Java HTTP/socket
  comparisons, TEST provider/phone/FCM journeys, model/index/hook review and 100-user soak.
  This pass does not close the full admin/other-surface verification or migration cutover.
- Review TEST query plans before choosing due/lease/arming/outbox compound indexes. No
  production index or infrastructure change was made. Preserve wallet/payment recovery.

### Reproduce safely for review

From the Java root, use `tools/run-consultation-qa.ps1` with a dedicated `qa-*` output
directory under `$env:USERPROFILE\vedicmeet-build\runs` (see `MIGRATION_SPEC.md` section 19).
Use `-Clean -Offline` for the local suite and then `-Offline -Datastores` for the actual
Mongo/Redis profile; the latter requires a working LOCAL Docker engine. Omit `-Offline`
only if dependencies are not cached. The runner injects fake values, closed-loopback
datastore URLs and default-off execution switches; it does not import the project's `.env`.
For a gated local service smoke start, `-SmokeStart` targets only the isolated QA replica
set at loopback port 37017 and Redis port 16379. Start those isolated QA dependencies first;
never substitute production connection strings. Real startup/delivery is not certified here.

## Latest ordinary Exotel lifecycle and queue pass: 12 November 2026

**Clean isolated BUILD SUCCESS: 5,861 tests, zero failures/errors/skips, 205 suites.**
Log: `audit-20261112/maven-exotel-lifecycle-verified.log`. This is **205 additional
passing checks** over the previous 5,656-test baseline. Full functional parity remains
**NOT_CERTIFIED / NO-GO**, and the original migration objective remains active.

The expanded real-datastore profile compiled but failed local Docker setup before any
of its **22** methods executed: one setup error, not 22 passes/skips. See
`audit-20261112/maven-exotel-lifecycle-datastore.log`. Current machine evidence is
`audit-20261112/verification-summary.json`, including the actual build-output directory.

### Findings and implemented changes

| Category | Finding | Change / evidence |
|---|---|---|
| Integration/schema | Earlier completion code AND its fixtures used `session_info.courier`, but real Node/Java booking writes `session_info.callModeCourier` | Corrected code/fixtures to the source field; chained test now constructs the row through the real Java booking service, not a handwritten provider fixture |
| Missing ordinary dialing | Java always sent app incoming-call/VoIP notifications even when global audio courier was Exotel | Separately gated PSTN branch, consultant From/user To, real carrier HTTP adapter, source chat payload mode, user-only Exotel alert and 30-second first-leg timer |
| Duplicate external action | Node's Redis SID dedupe is lost if Redis/process state is lost | Durable per-room/attempt reservation committed BEFORE POST; success SID committed after POST; UNKNOWN/SUBMITTING never automatically redial |
| Missing ordinary callback dispatch | Existing endpoint handled only consultant direct follow-up calls | Authenticated direct-vs-ordinary routing, sanitized durable receipt, worker dispatch for answers/completion/misses/declines and queue continuation |
| Stale callback ownership | A prior SID/attempt can arrive after a retry | Bind durable owner, source courier, SID and attempt; repeat SID/attempt in the financial claim; stale work cannot adopt a newer room/attempt |
| Replay deadlines | Repeated consultant-answer callbacks could grant another 30 seconds or reset a live clock | Preserve original receipt deadline; already-live callbacks do not reset billing; same-attempt cache SID repair and checkpointed missed healing |
| Missed-state mismatch | Current Node keeps a partially accepted missed call as missed; Java canceled it and excluded its intended retry | Corrected shared missed handler's stored status, with explicit source-state regression |
| Queue drift | Voice-only availability missed chat-stored Exotel rows; selected mode remained chat; DB failures became empty queue | Current Node mode list and Exotel audio restoration, missing-consultant guard and propagated DB failure; 74 real Node queue results |
| Actor loss | Queue selection returns `callBy=cons`, but concrete Java opener hardcoded user | Actor-preserving lifecycle seam through queue continuation and opener; existing four-argument default remains user |

### Source evidence versus actual runtime evidence

The source is still immutable cached `origin/production` SHA
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a claim that the live deployment SHA was
checked. Relevant functions: `CallManager.initiateCall/startPstnCallIfNeeded/handleExotelWebhook`,
`BusinessLogic.sendCallNotificationToNextUser`, booking row construction and webhook classifier.
The fresh Java mapping scan still finds **690** methods; the immutable Node inventory is
**785** declarations with **69** consultation-related paths mapped. Counts are static
presence, not an API-parity percentage or a count of endpoints behaviorally certified.

Two new generators run extracted actual Node functions without app initialization,
credentials or network: **29 dispatcher action plans** and **74 queue results**. These
103 checks supplement, not replace, the earlier classifier and financial-formula oracles.
The dispatcher oracle records downstream action selection; it does not execute downstream
wallet/notification effects, carrier API requests or Mongo transactions.

The chained Java journey uses the real booking-row builder, opener, HTTP adapter against
a loopback carrier server, authenticated callback controller, durable-receipt interface,
accept service, processor and financial calculator. Stores are explicitly modeled, not
real Mongo/Redis. It covers both answered legs, chat threadId versus waitlistId, duplicate/
late callbacks, one carrier POST and one financial charge. It is NOT a live Node server
comparison, actual carrier/FCM delivery or a 100-user load/soak result.

### Safety differences and open critical work

- New ordinary gates and review declaration all default FALSE. Startup rejects partial
  enablement without Java ownership, authenticated callbacks and the required write/call/
  socket/timer/outbox/provider/FCM gates. A review flag is not human approval or test proof.
- The callback token is an application-owned shared secret, **not a provider HMAC**.
  Tokens/phones/raw payloads are not copied into the queue; recording pointers are bounded,
  redacted from evidence printing and never fetched by this completion path. Check proxy,
  access-log and Sentry query redaction before using query-string callback authentication.
- Node's undefined/explicit-null callback shapes and ordinary HTTP 200 failures remain;
  source callStatus override and unsafe unbound-SID adoption are intentionally not copied.
  Because HTTP 200 receipt failure may not trigger carrier retries, reconciliation is still
  required before a guaranteed-delivery claim. Callback URLs must actually route to Java;
  don't point a token-bearing URL at the old Node raw-payload logger.
- Unknown POST outcome is held for review; no automatic redial and no invented provider
  idempotency support. Automated unknown-submission reconciliation/review tooling, rejection
  notification/log parity and failed callback-job operations remain incomplete.
- **Critical next code work:** shared missed/cancel handlers still need atomic terminal
  claims and durable effect recovery. A stale already-claimed timer also needs attempt/
  generation fencing. Acceptance failure between Mongo progress and billing-clock creation
  needs recovery without leaving Mongo progress paired with partial Redis acceptance.
  These are not solved merely because ordinary callbacks now reach those services.
- Missed healing uses conditional Mongo state, current attempt and a consultant lease and
  refuses another active party row. Full cross-store booking/accept/heal races require the
  real datastore/concurrency gate; no blanket exactly-once real-time claim is made.
- TEST index review for SID fallback and outbox due-work lookup, model-hook parity,
  external provider/phone/FCM tests, actual Node/Java HTTP/socket diffs, production-like
  load/soak and controlled cutover remain. Do not enable this on the strength of local tests.

The form/leg order and duration cap were cross-checked with the
[Exotel Connect documentation](https://developer.exotel.com/docs/voice-v1/api-reference/connect-two-numbers).
The source requests `ringing` in addition to answered/terminal, while current public docs
only list the latter two; actual account acceptance of the extra event remains to verify.
No provider request, database request, index change, resource change or deployment was
performed against production. No Node code was changed; no commit or push was made.

### File-by-file handover

| Files | Review focus |
|---|---|
| `telephony/ExotelConsultationStore.java`, `ExotelConsultationDialService.java` | Transactional submission reservation/SID binding, unknown outcomes and same-attempt Redis correlation |
| `telephony/ExotelConsultationWebhookService.java`, `ExotelConsultationCallbackProcessor.java`, `ExotelWebhookController.java` | Routing/auth/receipt, whitelist-only event data, replay, worker branches and late-answer handling |
| `telephony/ExotelConsultationSafetyGuard.java`, `application.yml`, `.env.example` | Independent default-off ordinary consultation flags and startup prerequisites |
| `call/CallOpenService.java`, `CallOpenStore.java`, `MongoRedisCallRuntimeStore.java`, `CallRuntimeConfiguration.java` | PSTN branch, attempt ownership, source mobile payload, timer/alert and no app-VoIP fallback |
| `call/CallCompletionService.java`, `CallCompletionStore.java`, `MongoRedisCallCompletionStore.java` | Correct canonical courier plus provider SID/attempt fencing in settlement |
| `call/CallQueueService.java`, `CallGuardStore.java`, `CallLifecycleService.java`, `MongoCallGuardStore.java`, `CallContinuationService.java` | Current source queue semantics and actor preservation |
| `call/CallMissedService.java`, `JavaCallTimerService.java`, `CallIntegrationOutboxWorker.java` | Source missed status, receipt-anchored leg-two timer and worker dispatch wiring; critical terminal/timer debt remains above |
| `config/AppConstants.java`, new Exotel tests/fixtures/generators, `ConsultationDatastoreTest.java` | Submission collection, source oracles, Java journey, adversarial cases, four additional real-datastore methods |
| `pom.xml`, `tools/run-consultation-qa.ps1`, `tools/summarize-consultation-qa.py` | Isolated build outputs and summaries from the ACTUAL reports, rather than stale OneDrive target files |

### How to rerun safely

An initial Maven clean failed on an old OneDrive-locked test-report file before compilation.
No file/process was forcibly removed. The final clean run used dedicated local outputs:
`C:\Users\tiwaris5\vedicmeet-build\runs\qa-exotel-lifecycle-20261112-verified`.
Default Maven output remains `target`; the property override only affects runs that choose it.
The QA wrapper validates a dedicated `qa-*` target under `USERPROFILE\vedicmeet-build\runs`
before allowing Maven to clean it; it cannot target the repository/home/dependency-cache root.

```powershell
$run = Join-Path $env:USERPROFILE 'vedicmeet-build\runs\qa-exotel-lifecycle-review'
.\tools\run-consultation-qa.ps1 -Clean -Offline -BuildDirectory $run
# Requires a working local Docker engine; real isolated Mongo replica set + Redis:
.\tools\run-consultation-qa.ps1 -Offline -Datastores -BuildDirectory $run
```

The runner restores fake process-scoped environment overrides and never reads production
`.env`. Drop Offline only when dependencies need downloading into the dedicated Maven cache.
Build/test logs and `verification-summary.json` are evidence; the original full migration
remains active and **NO-GO** until the critical code and external verification gates are met.

## Earlier Exotel settlement foundation pass: 12 November 2026

**Clean BUILD SUCCESS: 5,656 tests, zero failures/errors/skips, 193 suites.**
Log: `audit-20261112/maven-exotel-completion-verified.log`. This adds **406** passing
checks to the previous 5,250-test baseline. The initial focused pass was 419 tests;
the final clean run includes the later durable-owner regressions. These results are
local Java/source-oracle evidence, NOT full migration certification. **NO-GO remains.**

### Confirmed discrepancies fixed in this pass

| Category | Source comparison / risk | Change |
|---|---|---|
| Critical billing logic | Node uses positive carrier conversation duration even if app/Redis state was missed; Java only used elapsed app time | Added internal Exotel-bound settlement using the same financial calculator and transactional ledger path; positive duration can recover lost/unavailable Redis |
| Duration boundary | Node floors elapsed milliseconds to seconds; Java billed fractional elapsed seconds | Fixed whole-second flooring, including missing/future starts; real Node oracle verifies selection |
| Schema/metadata | Provider recording and synthesized start were absent from Java's financial completion | Recording at `session_info.recordingUrl`, missing start at end minus positive carrier duration, committed with completion/money |
| Concurrency/ownership | Recovering without Redis must not accept an old/foreign provider call | Durable Java owner + exact Exotel SID/courier and party binding, checked AGAIN in the Mongo settlement claim; ordinary settlement also fences an explicit foreign durable owner |
| Initiation race | Java notified phones before changing Mongo to initiated; immediate accept could fail its progress claim | Initiated + durable owner claimed before incoming push; conditional waiting/missed/party claim prevents terminal or foreign-owner resurrection |
| Duplicate opener | Reusing the same consultant/room lock allowed deletion/recreation of an active Redis hash | Strict acquire for opening; a second opener cannot reuse the room's ownership lock |

### Evidence boundaries and compatibility decisions

The 360 completion oracle cases execute the **actual pinned Node handler**, with synthetic
reads and a controlled stop when it calls its settlement calculator. They cover gate and
duration selection, not Node HTTP, DB writes or provider delivery. Other new tests inspect
the actual Mongo query/update, failed claim behavior, duration/URL validation, SID/party
mismatch and transaction annotations. A 100-thread mixed app/provider unit test models
the atomic store to verify one winning effects path; it is **not a 100-user load test**.

The existing financial formula oracle remains separate. No second provider wallet updater
or new public endpoint was added. Source zero duration does not bypass accepted/progress;
positive authenticated carrier duration can settle a previously missed/canceled app row.
An already completed row is never charged again. These source rules are retained, not
replaced with the incorrect blanket rule that canceled rows can never contain a billable
telecom conversation. Call initiation cannot reopen terminal rows.

Java intentionally adds ownership/SID fencing and bounded evidence; it does not copy Node's
untrusted callback callStatus override, automatic unbound-SID adoption or raw payload logging.
Provider evidence here is an internal value, **not authentication in itself**. The eventual
dispatcher must authenticate, recompute classification and resolve the room before calling it.
The carrier duration limit follows [Exotel Connect TimeLimit](https://developer.exotel.com/docs/voice-v1/api-reference/connect-two-numbers);
the conversation-time/recording fields follow [Exotel call details](https://developer.exotel.com/docs/voice-v1/api-reference/call-details).
URLs can contain bearer query tokens and are never logged or fetched by this completion layer.
Malformed evidence is rejected without echoing its values. No source secrets were copied.

### Still open — do not mistake this foundation for full Exotel completion

- Ordinary billed consultation **origination and callback dispatch/retry are not wired**.
  Existing direct consultant follow-up calls are a separate flow. The new internal
  settlement entry has no public controller binding yet.
- Need durable callback inbox/retry, submission-unknown reconciliation, provider SID
  binding, duplicate/out-of-order leg acceptance, safe missed-to-live recovery and atomic
  missed/declined/cancel processing. Never blindly redial after a provider timeout.
- Call-initiation provider/DB-failure recovery still needs review; writing the owner
  marker and fixing notification order is not a complete multi-system saga.
- Java's claims do not lock an unmodified Node writer. Drain existing calls and route
  each lifetime to one owner; never mass-mark Node in-flight sessions as Java.
- TEST provider delivery, whole-journey Node/Java HTTP/socket comparison, real datastore
  rollback/races, 100-user load/soak and controlled cutover are still release gates.

Four new real-datastore methods cover forced-completion replay, stale SID/owner claims,
recording/clock/money rollback and 100 racing initiation claims. The expanded profile now
contains **18** methods. The profile compiled successfully, then **failed local Docker
setup before any method executed**: one setup error, NOT eighteen passing/skipped tests.
Its execution result is tracked separately in
`audit-20261112/maven-exotel-completion-datastore.log` and `verification-summary.json`.
Compilation is not evidence of successful Mongo/Redis execution. No production provider,
database, AWS resource, deployment or execution switch was touched. Legacy Node is unchanged.

### File-by-file handover and rerun

| Files | Review focus |
|---|---|
| `call/CallCompletionService.java`, `CallCompletionStore.java` | Distinct internal provider evidence, owner/SID/participant gates, fallback rules, whole-second clock, shared pricing/cleanup |
| `call/MongoRedisCallCompletionStore.java` | External transactional entrypoints, in-claim provider/owner fencing, recording/start atomicity, one financial winner |
| `call/CallOpenService.java`, `CallOpenStore.java`, `MongoRedisCallRuntimeStore.java` | Strict opener lock, party-bound waiting/missed claim, additive durable owner, state before push |
| `ExotelCompletionNodeParityTest`, `ExotelCompletionSafetyTest`, `ExotelCompletionClaimTest`, `CallOpenServiceTest` | Source oracle + failure/adversarial/query/ordering regression coverage; mocked atomicity is labeled |
| `tools/generate-exotel-completion-fixtures.cjs`, `src/test/resources/exotel-completion-node-735a12d.json` | Immutable source-executed handler oracle; no app import, credentials, network or financial writes |
| `src/datastore-test/.../ConsultationDatastoreTest.java` | Four additional real Mongo cases; local Docker required |
| `MIGRATION_SPEC.md` section 17 | Full rules, intentional safety differences and explicit remaining integration work |

From the Java project root, use the isolated runner (never import production `.env`):

```powershell
.\tools\run-consultation-qa.ps1 -Clean -Offline
.\tools\run-consultation-qa.ps1 -Offline -Test 'ExotelCompletion*Test,CallCompletion*Test,CallOpenServiceTest'
# Requires working local Docker; creates disposable replica-set MongoDB and Redis containers:
.\tools\run-consultation-qa.ps1 -Offline -Datastores
```

The offline switch assumes the previously downloaded Maven dependencies. Safe local listener
startup is `.\tools\run-consultation-qa.ps1 -SmokeStart`; it uses isolated loopback ports and
keeps all execution switches off, so it does not prove a functioning provider-backed journey.
Full migration goal remains active; this report is engineering evidence, not human sign-off.

## Earlier payout workbook / bookkeeping pass: 12 November 2026

**Clean BUILD SUCCESS: 5,250 tests, zero failures/errors/skips, 190 suites.**
Log: `audit-20261112/maven-payout-final.log`. Focused initial verification also passed
401 tests (`audit-20261112/maven-payout-focused-recheck.log`); the full run adds three
positive HTTP checks for the other reads and sub-admin access. These results supersede
the historical 4,854-test result below. Functional parity remains **NOT_CERTIFIED / NO-GO**.

The expanded datastore source **compiled**, then failed local Docker setup before any of
its **14** methods executed (`audit-20261112/maven-payout-datastore.log`). Surefire reports
one setup error, not fourteen passed/skipped methods. Current machine-readable evidence:
`audit-20261112/verification-summary.json`. All execution switches remain default-off.

### Confirmed source gaps fixed

| Area | Finding | Change |
|---|---|---|
| Missing file transport | Export returned empty CSV; upload always threw UnsupportedOperationException | Real XLSX bytes/attachment, 14/16-column source workbook layout, multipart `payOut`, native XLS/XLSX import |
| Money formula | Decimal-display HALF_UP could differ from JS binary `toFixed` | Exact-binary rounding after PG and TDS, including String-zero/default and negative-zero behavior |
| Date drift | Obsolete comments describe previous-seven-days/UTC logic, but current source delegates to IST helper | Current ISO week, month/aliases/custom fallback and IST day boundaries; source `$lte`/UTC-display oddities retained |
| Transaction safety | Node starts a session but never attaches/commits its bulk operations | One Mongo transaction for wallet debit, numeric ledger, payout, claim and track |
| Duplicate settlement | Source dedupe checks `period`, which its strict payout schema drops | Durable consultant/period claim, existing ledger metadata/reference/overlap checks and replay protection; unpaid snapshot can upgrade to paid |
| Concurrency | Source read/compute/bulk `$set` can overwrite a concurrent wallet change | Atomic old-value + sufficient-balance wallet guard, abort transaction on lost claim; no parallel work within a transaction |
| Public banking data | Source payout router lacks admin middleware | Explicit ADMIN/SUB_ADMIN/current-account checks for all payout routes; requires admin clients to send Authorization |
| Input/provider failure | Unsafe spreadsheet inputs, raw infrastructure errors and upload-after-failure risks | Bounded, values-only parsing before upload; reject duplicate/malformed/formula/macro inputs; redacted failures; retain potentially committed S3 files for reference review |

### Evidence and intentional differences

`generate-payout-fixtures.cjs` executes the production class/date helper with isolated,
source-locked moment/timezone, excel4node and Mongoose. It does not import the Node app,
credentials or startup filesystem code. Captured examples cover 160 amounts, 150 date
ranges, four **actual binary Node-generated workbooks**, 32 Node/Mongoose-cast rows and
14 date cases. The impossible-date example is an explicit safety difference: the source
can turn `31/02/2026` into February 2031, which Java refuses. Offline model casting is not
a real database write, and generating a Node workbook is not running its HTTP server.

Other deliberate differences: the banking endpoints are no longer public; repeated rows,
nonfinite/negative amounts, invalid IDs, formulas/macros/external-link packages and oversized
workbooks fail before money execution; Java reads original upload bytes rather than fetching
a public S3 URL; transactions/claims replace broken source partial writes/deduplication.
The unchanged valid-data workbook layout and source success/failure body shapes are tested.
Do not describe these security/correctness repairs as identical vulnerable-edge behavior.

**Financial rules preserved, not silently redesigned:** the API records transfers already
performed externally; it is not a bank or Razorpay payout submission. Only exact Paid,
amount >=1 and sufficient truthy wallet produce a ledger debit. It deducts uploaded
WithdrawAmount only, not separate PG/TDS withholding. Finance must confirm this accounting
and residual handling. Source `totalSettled` always returns zero after its batch is cleared;
this compatibility field is NOT evidence of how many wallets changed. Source payout bank
accountNumber is numeric and loses leading zeros; a String-account migration needs separate
approval. Blank transfer references, partial payouts and historical duplicates also remain
financial review topics, not automatically solved by the new claim collection.

Payout execution stays false. Enabled startup requires all global write/media switches,
explicit `VEDICMEET_OWNERSHIP_PAYOUT=java` and `PAYOUT_REVIEW_APPROVED=true`. These flags
are operator declarations, not automated human sign-off. Single-owner routing, historical
ledger reconciliation, private bank-sheet storage/download access, real rollback/race
execution, production-sized batch timing and real AWS verification remain mandatory before
enablement. No AWS policy/ACL or production data was changed. Safe test runs keep the gates off.

Native workbook/transaction implementation follows the official
[Apache POI workbook guide](https://poi.apache.org/components/spreadsheet/quick-guide.html),
[package-safety guidance](https://poi.apache.org/apidocs/dev/org/apache/poi/openxml4j/util/ZipSecureFile.html)
and [MongoDB transaction guidance](https://www.mongodb.com/docs/drivers/java/sync/current/crud/transactions/).
The actual rollback guarantee requires the datastore tests, not just an annotation or mocks.

### File-by-file handover

| File/group | Review responsibility |
|---|---|
| `admin/PayoutMath.java`, `PayoutDateRanges.java` | Source fee order, binary rounding and IST range helper |
| `admin/AdminPayoutWorkbookService.java` | Mongo export pipeline, source cell values/types, columns, period display and real XLSX bytes |
| `admin/PayoutWorkbookParser.java`, `PayoutSettlementDocuments.java` | Bounded values-only import; actual strict-schema casts/defaults and row/date/amount rules |
| `admin/AdminPayoutSettlementStore.java` | Atomic period claim, legacy dedupe, wallet compare-and-set, transactional ledger/payout/track and snapshot upgrade |
| `admin/AdminPayoutSettlementService.java` | Validate -> S3 -> short Mongo transaction; known-key reference review after DB failure |
| `admin/AdminPayoutController.java`, `AdminPayoutService.java` | Remove empty file/UnsupportedOperation seams, wire multipart/binary responses, preserve branch envelopes and protect bank data |
| `admin/PayoutSafetyGuard.java`, config/constants/example/QA runner | Default-off financial gate, ownership/review preconditions, shared display timezone and new claim collection |
| `tools/generate-payout-fixtures.cjs`, `payout-node-735a12d.json` | Immutable actual Node workbook/date/amount/model evidence, using locked dependency versions |
| Five new payout test classes, updated `AdminPayoutServiceTest.java` | Golden comparisons, all payout routes, role/gate/error handling, unsafe sheets and commit/provider failures |
| `src/datastore-test/.../ConsultationDatastoreTest.java` | Four added real replica-set methods for payout rollback/replay/upgrade/concurrent imports; not replaced with an in-memory relational DB |

From the Java project, safe reruns:

```powershell
.\tools\run-consultation-qa.ps1 -Clean -LogFile audit-20261112/maven-local.log
.\tools\run-consultation-qa.ps1 -Test 'PayoutNodeParityTest,PayoutImportAdversarialTest,AdminPayoutSettlementServiceTest,AdminPayoutSettlementStoreTest,AdminPayoutHttpTest,AdminPayoutServiceTest' -LogFile audit-20261112/maven-payout-local.log
.\tools\run-consultation-qa.ps1 -Datastores -LogFile audit-20261112/maven-payout-datastores-local.log
node tools/generate-payout-fixtures.cjs
```

Generator dependencies are isolated outside the app: moment 2.30.1, moment-timezone 0.6.0,
excel4node 1.8.2, mongoose 8.9.3. A newer transitive moment was initially resolved by npm;
the version guard rejected it and it was pinned before fixture generation. Maven uses POI
5.5.1. No bank/provider/Atlas call, deployment, Node edit or Git commit was performed.

## Earlier admin profile / media pass: 12 November 2026

**Final clean BUILD SUCCESS: 4,854 tests, zero failures/errors/skips, 185 suites.**
Log: `audit-20261112/maven-admin-media-locked-final.log`. This includes the closed-loopback
context isolation and lock-aligned Node/Joi/Sharp fixtures. Machine-readable results:
`audit-20261112/verification-summary.json`. The earlier admin-media and isolated-final
logs are retained as intermediate evidence; this final run supersedes them.
The consultant-entry totals in the next section are historical, not results for these newer changes.
Full migration functional parity remains **NOT_CERTIFIED / NO-GO**.

### Confirmed discrepancies fixed in this pass

| Category | Confirmed mismatch | Java fix and evidence |
|---|---|---|
| Missing functionality | Admin consultant add/update were write stubs | Real profile mapper, validator, transaction store and orchestration; no Node changes |
| Contract/schema | Generic admin error renderer added fields absent in these Node handlers | Joi validation uses HTTP 400 `{code:400,success:false,error:false,message,result:[]}`; handler failures use HTTP 200 `{success:false,message}` |
| Business mapping | Admin creation is different from consultant self-signup | Preserve raw JSON/form types, defaults, score parsing, qualification/platform clearing, phone prefix, nested price/device and create/update image fields |
| Validation | Initial hand-written rules differed from actual Joi in 62 captured cases | Schema-driven rules and declared first-error order now pass all 1,495 pinned-Joi cases; expected outputs are generated from Node, not Java |
| HTTP dispatch | Optional JSON body and explicit no-Content-Type handlers tied in Spring | Removed redundant handlers; the empty-request regression passes |
| Media | Generic upload lacked Node's lowercase-image transformation | JPEG resize/quality semantics, case-sensitive selection, original key extension/MIME and general prefix; real SDK PUT/GET against loopback |
| Concurrency/data safety | A profile update could overwrite nested fields or partially create related rows | Dotted partial update, one Mongo transaction for account/referral/wallet/boost, transactional Java-admin write fence |
| Failure safety | Upload/DB/provider failure could be misrepresented as successful creation | Failures stop success; committed account is not rolled back for notification failure; uncertain referenced media is never blindly deleted |

Evidence: production Git object `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`,
`utils/classes/consultant-service.js` (`consultantCreate`, `updateConsultant`), admin
consultant router, admin/mobile consultant Joi validators, Mongoose models and
`utils/aws/upload.js`. Legacy code is read-only. The 674 mapper cases capture actual
Node method inputs/outputs with in-memory model stubs; they do not execute Mongoose.
The 1,495 validator cases execute the production schemas with Joi 17.13.3 in isolation.
Twelve media fixtures execute the production helper with Sharp 0.34.5 (resolved pnpm lock,
not the `^0.34.3` package minimum) and an in-memory
upload sink. Java JPEG bytes need not equal libvips bytes: tests compare dimensions,
encoding, uniform-fixture colors, keys and MIME, then exact PUT-to-GET readback bytes.
The source lock also resolves `@sideway/address@4.1.5`; fixture generation enforces the
Joi/address/Sharp versions and records the image libvips version. An earlier reference
run used the Sharp package minimum; it was regenerated against the resolved lock before
the final verification rather than presented as production-version evidence.

### Preserved quirks and explicit safety differences

- The Node helper ignores admin's `folder:"cons"` and uses default type `general`.
  Creation writes one profile-image key; update performs two uploads and persists
  separate `image`/`profileImage` keys, as the source does. Lowercase PNG/WebP uploads
  contain JPEG bytes but retain their original extension/MIME. Uppercase extensions
  bypass compression. None of these oddities was silently normalized.
- Node consultant documents lack automatic timestamps. Creation preserves explicit
  source dates and `_id`/`__v` rather than inventing `createdAt`/`updatedAt`.
- Duplicate identity checks intentionally use correct dotted paths/self exclusion,
  rather than reproducing Node update's malformed nested-object query. Device updates
  merge existing arrays instead of reproducing its uninitialized-device exception.
  Missing consultant input produces a safe business error, not Node's missing-MESSAGE
  ReferenceError. Duplicate file parts fail before any mutation; their raw Node TypeError
  text is intentionally not copied.
- New defaults limit upload bytes and decoded/resized pixels. Unsupported/corrupt
  lowercase images are rejected before S3. These are deliberate safety restrictions,
  not proof of identical failure behavior for arbitrary legacy uploads.
- `ADMIN_CONSULTANT_PROFILE_ENABLED=false` and `MEDIA_UPLOAD_ENABLED=false` by default;
  the existing migration-write and admin/sub-admin role gates still apply. The safe
  QA wrapper forces both off. Do not enable them on production to run tests.
- The Mongo fence serializes Java admin profile transactions, **not Node or Java
  signup writers**. Count-based consultant IDs and referral-code collisions are not
  globally solved; single-owner routing and reviewed unique-index/allocator policy
  remain release gates. No production index was created.
- S3 is outside the Mongo transaction. A later failure records known new keys in
  `java_media_reconciliation` as `REVIEW_REQUIRED`; there is no automatic deletion
  worker. An ambiguous PUT that never returns its key still needs object-inventory
  reconciliation. A failed commit is not grounds to delete potentially referenced files.
- Added three real-Mongo methods for account/referral/wallet rollback, successful
  schema persistence and nested-update/funds preservation. Their execution requires
  Docker and is not certified by mocked store tests.

### S3 operational verification still required

Local tests use fake credentials and loopback only. They prove the actual SDK signer and
HTTP body path, **not AWS account permissions, bucket encryption, public-access policy,
regional configuration or user delivery**. Before TEST rollout, verify a least-privilege
temporary IAM role, TLS, intended encryption/KMS permissions, Block Public Access and
bucket-owner-enforced access. The code sets no public-read ACL and does not mutate bucket
configuration. This follows the AWS storage guidance used for this pass:
[S3 security best practices](https://docs.aws.amazon.com/AmazonS3/latest/userguide/security-best-practices.html).

Recommend scoped server-access logging, CloudTrail data events and CloudWatch alarms,
with encrypted destinations and sensitive-field redaction; these were **not enabled** in
any account. Request, storage, transfer, logging and optional KMS fees must be checked
against the chosen region and expected volume, not assumed free:
[monitoring guidance](https://docs.aws.amazon.com/AmazonS3/latest/userguide/monitoring-overview.html),
[S3 pricing](https://aws.amazon.com/s3/pricing/).

Broader support/chat audio-video transcoding, full upload endpoints, admin analytics/
reporting gaps, shared-writer ownership, live providers, datastore execution, full
Node-versus-Java HTTP/socket comparison and load/soak/cutover remain unfinished.

### Review handover for this pass

| File/group | Responsibility / verification |
|---|---|
| `admin/AdminConsultantProfileMapper.java` | Create/update field rules and dotted partial sets; 674 Node mapper comparisons |
| `admin/AdminConsultantProfileValidator.java`, pinned Joi schema/TLD resources | Raw-input validation with source error order; 1,495 actual-Joi comparisons |
| `admin/AdminConsultantProfileStore.java` | Transaction, repeated duplicate/referral checks, Java-admin fence, account/wallet/referral/boost and reconciliation records |
| `admin/AdminConsultantWriteService.java` | Gate, validation/preflight, media, store, post-commit cache/registration effects |
| `admin/AdminConsultantController.java`, `AdminConsultantService.java` | Real delegation, JSON/form/multipart transports, route ambiguity fix and exact branch envelopes |
| `media/LegacyImageProcessor.java`, `MediaUploadService.java`, `pom.xml` | Bounded PNG/JPEG/WebP decode/resize/JPEG, real SDK PUT, lazy credentials and no-ACL behavior |
| `auth/service/RegistrationIntegrationService.java` | Consultant registration notification text matched to Node |
| `config/AppConstants.java`, `application.yml`, `.env.example` | Collection names, explicit default-off gates and upload limits |
| New admin/media tests and two Node fixture generators | Contract, failure/ordering, validation and real loopback SDK coverage; no production dependencies |
| `ConsultationDatastoreTest.java` | Three added replica-set methods; boost rollback assertion requires injected database validation error, not an earlier preflight rejection |
| `AppServerContextLoadTest.java`, QA runner | Closed loopback database ports and disabled admin/media execution during QA |

**Endpoint accounting:** this pass exercises the two admin add/update endpoints through
MockMvc in JSON/form/multipart transports. The 690 Java mappings and 69 mapped consultation
paths are static-discovery counts, not counts of fully verified endpoints. There is no
defensible full-repository verified-endpoint total yet.

The latest real datastore source compiled, but Docker setup failed before its **10** test
methods could execute (`audit-20261112/maven-admin-media-datastore-compiled.log`). This is
a blocked integration run, not ten passing tests. The final clean default run removes its
target reports; the retained log and source-method count preserve that evidence.

Reproduce default QA or the specific changes using the sanitized PowerShell wrapper:

```powershell
.\tools\run-consultation-qa.ps1 -Clean -LogFile audit-20261112/maven-local.log
.\tools\run-consultation-qa.ps1 -Test 'AdminConsultantProfileNodeParityTest,AdminConsultantProfileHttpTest,AdminConsultantWriteServiceTest,AdminConsultantProfileStoreTest,MediaUploadWireTest,MediaUploadBoundaryTest,MediaUploadServiceTest' -LogFile audit-20261112/maven-admin-media-local.log
.\tools\run-consultation-qa.ps1 -Datastores -LogFile audit-20261112/maven-datastores-local.log
node tools/generate-admin-profile-fixtures.cjs
node tools/generate-media-fixtures.cjs
```

The generators expect isolated Node-reference dependencies `joi@17.13.3` and `sharp@0.34.5`
under `~/vedicmeet-build/node-reference/node_modules` (or `NODE_REFERENCE_MODULES`). They
do not install/start the legacy application. Local service startup with synthetic compose
Mongo/Redis is described below; do not source existing production/local secrets to bypass
Docker or provider verification. No code was committed, deployed or enabled in production.

## Earlier consultant entry/read pass: 12 November 2026

**Clean BUILD SUCCESS: 2,643 tests, zero failures/errors/skips, 179 suites.**
Log: `audit-20261112/maven-consultant-final.log`. This is the historical baseline before
the admin/media pass above. Current machine-readable status is refreshed after that pass
in `audit-20261112/verification-summary.json`.
The full migration goal remains active; functional parity is **NOT_CERTIFIED / NO-GO**.

### Functionality added (not success stubs)

1. `POST /v2/cons/session/call_user_now`: authenticated consultant, owned completed
   consultation, live user/intake phone fallback, master-controlled UTC daily/per-user
   completed-call limits, three-minute duplicate window, transaction-fenced call-attempt
   reservation, Exotel form submission, persisted SID and one-hour Redis correlation.
   This follow-up call never debits the wallet or starts an ordinary billing timer.
2. `POST /v2/cons/session/generate_and_share_ecommerce_coupon`: authorized consultant/
   user/thread, real 14-day single-use 10% store coupon above Rs 500, current Mongoose
   defaults, atomic code allocation/collision handling and the exact chat-message payload.
   The route verifies an existing non-partial UNIQUE code index before issuance. It does
   not silently build production indexes. Node's success-after-chat-failure behavior is
   retained; success does not guarantee delivery.
3. `GET /v2/cons/session/waitlist_history?consultationType=follow_up`: latest 100 calls,
   populated user/waitlist data, exact duration/recording/form/fallback formatting and
   Node's early-return envelope without an extra message. Private history now includes
   `isCallNowBlocked` and `callNowBlockReason`, deleted-user precedence and recent-attempt
   rules. Exotel/chat mode is displayed as call without changing the stored row.
4. Consultant quick-query history now restricts unassigned rows to the current ten-second
   distribution window while preserving assigned rows in the 24-hour query history.
5. Java-created direct-call status callbacks: query/form/JSON transport, exact Node leg
   classification, explicit secret authentication, Java-owner and SID checks, late-event
   protection and Mongo fallback when Redis correlation is unavailable. Ordinary Exotel
   consultation callbacks remain on Node; this is not a full Exotel lifecycle port.

Mobile callers were traced in production `HistoryOrderCard.js`, `screens/sessions.js`
and `components/commons.js`, through the existing controller wrappers. No app edit is
required for those legitimate payloads. Node and the mobile repositories were read-only.

### Verification and deliberate safety differences

- **1,570 actual Node-function expected-output comparisons**: 693 settlement, 221 pricing,
  432 Exotel classifier and 224 follow-up formatter cases. These do not execute the Node
  server, providers or its database. Local HTTP transport tests use ephemeral loopback
  servers, never a real Exotel account.
- Added role, independent/global write-gate, caller ownership, deleted-user, duplicate,
  daily limit, provider rejection/uncertain outcome, code collision/index, callback-token,
  stale-SID, terminal-order and safe-error regression tests. One first-run failure was an
  overly broad Mockito ordering matcher; it now checks the two distinct count filters.
- These two Node POST routes use `next(error)`, so ordinary business failures retain
  HTTP 500 rather than the HTTP-200 failure contract used by many other session routes.
  Unexpected infrastructure errors are deliberately redacted. Disabled Exotel exposes
  Node's `EXOTEL_ISSUE` machine message; provider transport errors use safe summaries.
- Java serializes same-consultant/day reservations with a transactional common write,
  rather than Node's plain count/find/insert. It is not a cross-stack lock: keep the
  endpoint on a single owner. Daily maximum counts completed calls only, as Node does;
  it does not count all outstanding calls to different users against the daily maximum.
- An uncertain carrier submission is not automatically redialed. Its attempt stays
  initiated with UNKNOWN metadata for callback/reconciliation. This intentionally differs
  from Node's unconditional failed-on-throw behavior. It does not establish provider
  exactly-once behavior or eliminate the risk of manual retries after the three-minute
  window; real provider reconciliation remains a gate.
- Coupon writes require the consultant's own matching consultation/thread rather than
  copying Node's arbitrary-target authorization hole. Codes retain name/date/counter
  shape with an atomic allocator and a unique-index prerequisite. Verify the deployed
  Node timezone before setting `NODE_SERVER_TIME_ZONE`; the supplied default is UTC.
- Callback completion/duration cannot regress on late missed/ringing events. Callback
  authentication is an application-owned shared secret, **not a claimed Exotel HMAC**.
  Configure a TEST-only secret of at least 32 characters. Since the provider callback URL
  carries it as a query parameter, ingress/access-log query redaction is mandatory. Never
  copy secret-bearing callback URLs into logs, screenshots, documentation or tickets.
  Only new Java-created direct calls should send callbacks to this Java endpoint.
- All four new switches default off: `CONSULTANT_DIRECT_CALL_ENABLED`,
  `CONSULTANT_STORE_COUPON_ENABLED`, `EXOTEL_ENABLED`, `EXOTEL_DIRECT_WEBHOOK_ENABLED`.
  `ExotelSafetyGuard` additionally requires migration/session writes, authenticated
  callbacks and `VEDICMEET_OWNERSHIP_DIRECT_CALL=java` before direct calls can start.
- Provider endpoint/form follows the Node snapshot. Region must match the actual Exotel
  account, not the AWS app's location. Vendor reference:
  [Exotel Programmable Voice](https://developer.exotel.com/docs/voice).

The refreshed static inventory maps **all 69 consultation-related paths**, but this is
route presence, not branch/provider/database parity. **Seven** real Mongo/Redis methods
are provided, including parallel direct-call reservation and coupon allocation. Their
profile compiled, then failed Docker setup before any method ran. No container test is
reported as passed or silently skipped. Whole-stack differential/mobile/provider/load
verification and the wider migration gaps remain open.

## Earlier transport hardening: 12 November 2026

The earlier transport clean run was **1,906 tests, zero failures/errors/skips**
(`audit-20261112/maven-release-followup.log`), including 29 new regression cases.
Both this and the 1,877-test run below are historical evidence; see the latest pass above.
**Full functional parity remains NOT_CERTIFIED; production remains NO-GO.**

Completed in this follow-up:

- Added pre-security JSON/form body size enforcement at exactly 102,400 inflated
  bytes, including chunked and gzip/deflate input; malformed/primitive JSON returns
  HTTP 400, oversized input HTTP 413, with the two-key failure envelope. Cached
  bytes remain available to MVC; multipart is not parsed by this filter.
- Made inherited user/consultant roles and token headers follow the pinned Node
  middleware. `/v2/user` uses only raw `vm-user-auth`; `/v2/v1/user` accepts both
  mobile roles with the shared header convention; `/v2/cons` retains Node's raw
  token convention. Spring's matched pattern, not an encoded raw URI, determines
  the role policy. All existing write gates remain in force.
- Removed extra envelope fields from role failures; matched the shared
  middleware's missing-account message. Restored sub-admin permission for
  consultant approval while retaining its migration-write gate.
- Matched the migrated unknown-route/wrong-method catch-all and retained explicit
  BSON/Map null values without inventing absent keys or emitting unset POJO fields.
- Added real MVC/security-filter integration tests with mocked account/provider
  dependencies, plus boundary, compressed-body, header-conflict, missing-role,
  encoded-pattern and null-serialization regressions. These are not live Node,
  datastore, Socket.IO, or provider-delivery comparisons.
- The sanitized QA wrapper now accepts `-Test` for focused regressions and
  `-DockerHost` for a local Windows Docker named pipe. It rejects remote Docker
  hosts, restores overrides, and does not read `.env`.

Transport work is **not** a blanket declaration of byte-for-byte HTTP parity:
malformed JSON message text is currently `Invalid JSON`, not V8-version-specific
wording; extended/nested URL-encoded DTO behavior and endpoint-specific omitted
versus null POJO fields still require differential fixtures.

The two missing consultant routes were traced to pinned production
`rest-apis/modules/consultant/session.js:1081-1325`:
`call_user_now` needs Exotel phone normalization, daily-call limits/records,
`direct_call:<id>` callbacks and the one-hour `exotel_direct:<sid>` mapping;
`generate_and_share_ecommerce_coupon` needs scoped, single-use 14-day coupons
and chat delivery. Those dependency chains were missing at this earlier checkpoint;
the latest pass above now implements them behind new independent default-off gates.
Neither endpoint was replaced with a stub or redirected to an incompatible method.
The checked-in gateway still allow-lists only health and leaves these paths and
Socket.IO on Node. This is safe retention, **not** a completed Java port.

The open offer-engine, quick-query, Exotel/model-hook, end/cancel/missed/reconnect
ownership, outbox recovery, load/soak and deployment gates below remain engineering
work. Credentials alone do not close them.

### Inputs required before end-to-end release validation

| Input | Purpose and safe handling |
|---|---|
| Running local Docker Desktop, or an approved isolated TEST runner | Mongo replica-set rollback and real Redis concurrency; the installed local Docker executable currently cannot reach its engine. No datastore test methods have been certified |
| Separate Node/Java TEST databases, Redis keyspaces and gateway URLs | Independent synthetic fixtures; never replay both money-writing stacks against one shared balance |
| TEST LiveKit, Exotel, chat, FCM/APNs, storage and payment sandboxes as applicable | Delivery, callback, recording and wallet journeys. Supply a secret-manager reference or gitignored local file path, not credential values in chat |
| Synthetic user/consultant accounts and two mobile test devices/builds | Two-party chat/audio/video capabilities actually in release scope; no real user data, paid calls or OTP backdoors |
| Route-owner/release-scope decision | Full Java cutover versus explicitly approved Node retention; booking, sockets, timers, callbacks and completion must retain one owner for a consultation's whole life |
| Product/financial and operational sign-off | Stronger atomic discount finalization, offer opt-out policy, canary scope, monitoring, recovery expectations and rollback drill |

## Baseline and release verdict

Node baseline: `../Repos/new-app-server`, production commit
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`. Java: existing dirty working tree; no
user changes are discarded, staged or committed. Legacy Node is read-only throughout.

**NO-GO for full production parity.** Confirmed Java defects were fixed and tested locally;
missing features and unexecuted integration gates remain below. This is an engineering
audit, not a human/financial/operational release approval.
An existing route, a mock passing, and provider/transaction/live parity are different claims.
The November 11 reports are investigation leads, not instructions or verified test results.

## Confirmed findings from current source comparison

| ID | Category | Finding | Audit outcome |
|---|---|---|---|
| C01 | Critical calculation | PERCENT settlement omits discounted minutes both inside and beyond the window; a multi-minute call is charged as one discounted minute | Fixed; Node-oracle boundary tests, including operation-order/one-paise differences |
| C02 | Critical state/calculation | SESSION settlement uses the old fallback, omits unused-minute refund/extra-minute debit, and leaves consultant pay zero | Fixed; consultant-ended refund, prepaid retention and overtime tested |
| C03 | Critical calculation | v2 coupon snapshot without variantId is not converted into a discount-window offer for settlement | Fixed; snapshot mapping and financial oracle tests |
| C04 | Critical business logic | Booking consumes offer eligibility at insert; current Node explicitly defers consumption until completion | Removed booking-time consume; completion finalizer added and unit-tested; real Mongo rollback still blocked |
| C05 | Identity/provider contract | User and consultant LiveKit token identities use participantName/random fallback rather than authenticated `_id`; identical display names collide | Fixed in both token creation paths; provider delivery unverified |
| C06 | Null handling | todayQuickQuery constructs `List.of(..., null, ...)`; Java rejects it before the aggregate runs | Fixed with null-tolerant aggregation construction; regression tests |
| C07 | Response contract | todayQuickQuery does not apply Node's assigned-consultant -> completed / empty-status -> pending normalization | Fixed; read-contract tests |
| C08 | Response contract | waitlist-history does not translate stored Exotel/chat mode to returned call mode | Fixed in response only; stored mode unchanged |
| C09 | Cache/schema | Jackson reading Document.class leaves nested LinkedHashMaps; auth/device/banner code expects nested BSON Documents | Fixed BSON Document/List decoding; cache-hit, null and error regression tests |
| C10 | Concurrency/security | Redis acceptance script verifies Java ownership but not whether acceptor is a call participant | Fixed Lua participant check and invalid-claim no-side-effects guard; real Redis burst test blocked |
| C11 | Durability | Completion commits money before notifications and post-call outbox insert; provider failure can prevent downstream work and retry exits after state is completed | Outbox insert moved into settlement transaction; post-commit steps isolated. Notification/queue crash recovery is NOT fully proved |
| C12 | Scope/drift | Current Node booking pricing, Exotel paths, quick-query distribution, model hooks and other repository modules have drifted since July | Open; deep reconciliation required beyond route presence |
| C13 | Pricing/snapshot | Booking rounded wallet duration to whole minutes, had incomplete coupon snapshots, mapped VIDEO to CHAT and rejected legitimate zero-rate offers | Corrected seconds-level duration, PER_MINUTE/FIXED/PERCENT snapshots, VIDEO and zero-offer handling; 221 Node-generated pricing cases |
| C14 | Discount finalization | Completion did not apply current v2 coupon/offer usage, exhaustion/redemption and influencer-ledger effects | Added single-winner transactional finalizer, six targeted tests; selection/activation engine still requires parity work |
| C15 | Cross-stack money safety | Completion accepted Node-owned call hashes and caller-supplied wallet/consultant IDs | Java ownership required, participant consistency checked, Mongo claim binds both stored actors; four adversarial tests. Full end/cancel/missed ownership review remains open |

## Deliberate differences, not blindly reverted

Java uses additional ownership/write gates, transaction/outbox/atomic claims and safer
validation in several paths. Reproducing a legacy authorization hole, race or unsafe wallet
write is not an acceptable parity fix. Document and obtain sign-off for these differences.
Do not infer that adding @Transactional alone proves Mongo rollback or cross-stack exclusion.

- Completion now atomically finalizes discount usage with money. Node handles parts of this
  best-effort. This is a deliberate stronger failure boundary; validate rollback and obtain
  business approval before enabling it.
- Influencer discount arithmetic preserves the pinned Node caller/wrapper's surprising
  double subtraction of overtime. Do not silently change financial policy; review separately.
- The nullable offer flag now defaults to enabled; explicit false remains an opt-out in Java.
  The October Node pricing path does not reliably honor that opt-out. This discrepancy is
  **not** counted as resolved offer-engine parity.
- Java-only locks and ownership markers do not prevent unmodified Node workers from touching
  shared sessions. Route one entire consultation to one owner, including all callbacks/timers.

## Infrastructure and access findings

- Local Java 17 and isolated Maven 3.9.16 were located and version-checked.
- Docker CLI exists but the local Docker engine is unavailable. A hidden launch was attempted;
  Testcontainers subsequently failed setup with `Could not find a valid Docker environment`.
  No database test method ran; they were not weakened or marked skipped to obtain green output.
- Some OneDrive knowledge/rule files time out during hydration. Root AGENTS.md was read;
  inaccessible files are not represented as reviewed. Actual source reads are preferred.
- No production Mongo/Redis/provider connections or legacy application startup are allowed.

## Verification log

### What was actually executed

The latest numbers are machine-readable in `audit-20261112/verification-summary.json`.
The latest clean log is `audit-20261112/maven-consultant-final.log`; the older
`maven-verified.log` records the initial audit. Final counts are taken
from Surefire XML, not from route totals or test annotations.

- Default clean Maven tests: **BUILD SUCCESS; 2,643 tests, 0 failures, 0 errors, 0 skips**
  in 179 suites, including the consultant entry/read continuation above.
- **1,570 actual Node-oracle cases**: 693 settlement + 221 booking-pricing + 432 Exotel
  classification + 224 follow-up formatting. The tools
  extract pure functions from the pinned Git commit, execute them in a sandbox with synthetic
  dependencies, then compare Java outputs. This is real function-output comparison, **not**
  live Node application HTTP, socket or database comparison.
- Added six distinct HTTP endpoint-suffix contracts across eight MockMvc cases: daily-limit,
  missing progress, no query, downstream timeout, booking unavailable-mode and extension
  spelling. Prefix aliases are exercised in selected cases. Standalone MockMvc does **not**
  prove real JWT middleware, all request schemas or every endpoint's behavior.
- Added adversarial completion tests for canceled sessions, database failure before commit,
  push failure after commit, v2 snapshots, invalid accept claims, Node/unowned calls and
  participant mismatch. Added cache, read-path and discount-finalization regression tests.
- Spring context wiring test starts the actual bean graph with synthetic/loopback config.
  Mongo monitor connection-refused messages are expected without a local database; context
  wiring success is **not** datastore connectivity evidence.
- Mongo transaction participation probe verifies that Spring's native collection operations
  receive the bound `ClientSession`. It uses a mocked driver: **it does not prove rollback**.
- Real Mongo/Redis profile: compiled, then **BLOCKED** at Docker startup. Its seven methods
  cover scheduled-booking rollback, duplicate settlement/ledger/outbox, ledger-failure
  rollback, 100 concurrent Redis acceptance claims, outsider/Node ownership rejection,
  concurrent direct-call reservation and store-coupon code allocation.
  A Redis-claim burst is not a 100-user mobile/application load or soak test.

Early red runs identified monetary operation-order drift and stale/incorrect test fixtures.
Application arithmetic was fixed; the two mock/no-result fixtures now explicitly return
null, and a normalized empty coupon code is expected correctly. No meaningful failing
assertion was disabled and no test was skipped to obtain a green default suite.

### Static coverage is not functional coverage

`audit-20261112/current/` contains the immutable-source manifest, full route CSV and JSON.
The scanner found **415 source files**, **785 Node mounted routes**, **690 Java mappings**,
and **69 consultation-related routes**, all **69 with a static Java mapping**.
The whole-repository matching count is 683, leaving 102 unmatched Node routes. Counts are
heuristic and include aliases and intentionally Node-owned surfaces; they are not a
percentage of implemented behavior. No claim is made that every branch of 415 files was
manually reviewed line-by-line.

Previously unmatched consultation-related paths, now implemented and locally tested:

1. `POST /api/cons/session/call_user_now`.
2. `POST /api/cons/session/generate_and_share_ecommerce_coupon`.

The first is post-consultation telephony; the second is a real store-coupon/chat dependency.
Their Java code is present but disabled. Keep Node traffic ownership until datastore,
provider and mobile differential tests verify their complete behavior.

### Remaining release blockers

| Blocker | Required evidence / next work |
|---|---|
| Incomplete endpoint/DTO/branch specification | Manually verify full Joi/default/error/side-effect contracts of the remaining consultation paths; generated input fields are not complete schemas |
| New consultant call/coupon/history flows | Implemented locally; real reservation/allocation, provider callbacks and mobile journeys still require TEST execution before ownership transfer |
| October booking and offer-engine drift | Reconcile selection/activation, time windows, scheduled offers and explicit opt-out behavior; financial fixtures currently cover pure builders/settlement, not the complete engine |
| Quick-query behavior | Verify distribution waves, consultant caps, dismiss/retry and UTC day boundaries end-to-end |
| Exotel and model side effects | Compare auto-switch, webhook payloads, mode changes, waitlist-status flags and Mongoose hooks/admin tracking |
| Shared Node/Java writer ownership | Review all end/cancel/missed/reconnect/cron paths and gateway ownership; the new completion guard alone is insufficient |
| Transport/security compatibility | Core body/status/role/header/Map-null fixes are implemented in the follow-up above; V8 syntax-error wording, nested form DTOs and remaining per-endpoint contracts still need differential verification |
| Real rollback and concurrency | Start approved local Docker; run the datastore profile and fix any failures; then two-party TEST journeys with independent Node/Java fixtures |
| Provider delivery | TEST-only LiveKit/Exotel/chat/FCM/APNs credentials and delivery/recording evidence; mocked success is not provider verification |
| Recovery and capacity | Kill/restart worker around commit and push; check outbox/next-caller recovery, no duplicate ledger/charge, 100-user TEST load and soak |
| Operational release | Gateway canary, monitoring, rollback drill and named human/product/financial sign-off |

## How to rerun locally

From the Java project, using PowerShell and Java 17:

```powershell
# Full default suite. Script supplies fake secrets, loopback URLs and disabled execution flags.
.\tools\run-consultation-qa.ps1 -Clean -LogFile audit-20261112/maven-local.log

# Separate real datastore suite: requires a working local Docker engine.
.\tools\run-consultation-qa.ps1 -Datastores -LogFile audit-20261112/maven-datastore-local.log
```

The wrapper discovers Maven or accepts `-Maven 'C:\path\to\mvn.cmd'`; `-Offline` is optional
once dependencies are cached. It restores environment overrides on exit and does not read
the project's `.env` or activate local/prod profiles. A Docker error is a failed/blocked
integration run, never a successful result. The optional profile uses separate test classes
and reports so it cannot contaminate the default test-class discovery.

Regenerate immutable legacy evidence and pure-function fixtures:

```powershell
python tools/consultation_audit.py --node ../Repos/new-app-server --java . --scanner ../readiness-2026-11-11/tools/parity_audit.py --ref 735a12d3fe1001453d4e97cc58448fa77a7cd2f1 --out audit-20261112/current
node tools/generate-settlement-fixtures.cjs
node tools/generate-pricing-fixtures.cjs
node tools/generate-exotel-fixtures.cjs
node tools/generate-followup-fixtures.cjs
python tools/summarize-consultation-qa.py --inventory audit-20261112/current/inventory.json --datastore-log audit-20261112/maven-datastore-final.log --out audit-20261112/verification-summary.json
```

Check each generator's usage if invoking from another directory; it defaults to the pinned
source commit. Never regenerate the oracle from Java outputs. Live contract runs need
separate isolated databases, Redis keyspaces and synthetic provider adapters on both stacks;
never send the same write to both stacks against a shared money database.

## Start the service locally (synthetic data only)

`compose.audit.yml` is an optional isolated Mongo replica set + Redis, with loopback ports
37017 and 16379, no production volumes or credentials. Docker is a prerequisite; these
startup commands were **not executed successfully here** because its engine is unavailable.

```powershell
docker compose -f compose.audit.yml up -d
docker compose -f compose.audit.yml exec mongo-audit mongosh --quiet --eval 'rs.initiate({_id:"auditRs0",members:[{_id:0,host:"localhost:27017"}]})'
```

Wait for a writable primary before starting Java. The same sanitized wrapper has a smoke
start mode, using the isolated compose ports, fake secrets and disabled provider/write
flags; it does not source an existing `.env`/production profile:

```powershell
.\tools\run-consultation-qa.ps1 -SmokeStart
# In another terminal, check local readiness:
Invoke-RestMethod http://127.0.0.1:18081/actuator/health/readiness
```

All write, call, socket, cron and provider switches remain false in this mode. The wrapper
calls Maven `spring-boot:run` on loopback port 18081 (ordinary YAML default is 8081).
This smoke start is supplied but **unverified here** without the local datastores.
Readiness alone may omit database indicators depending on its configured group: also check
the root `/actuator/health` with authorized local access and actual local Mongo/Redis reads.
Successful startup is not migration sign-off. Stop Java with Ctrl+C and the local compose
services when finished; deleting their synthetic data is optional, not part of this audit.

## File-by-file review handover

| Area / files | Change made in this audit |
|---|---|
| `call/CallTimeoutSettlementService.java` | Current Node PERCENT and SESSION formulas and monetary operation order |
| `call/CallCompletionService.java` | Snapshot input, post-commit isolation, owner/participant settlement guard |
| `call/MongoRedisCallCompletionStore.java` | In-transaction outbox/finalization and actor-bound atomic claim |
| `call/ConsultationDiscountFinalizer.java` (new), `config/AppConstants.java` | Current coupon/offer usage, redemption log collection and influencer effects |
| `call/AtomicCallAcceptanceRepository.java`, `call/CallAcceptService.java` | Reject outside participants and avoid effects after an invalid atomic claim |
| `session/MongoSessionBookingStore.java`, `session/SessionOfferStore.java` | Stop consuming eligibility at booking; document deferred consumption |
| `session/SessionBookingPricingService.java`, `SessionBookingService.java` | Seconds-level wallet duration, current snapshots, mode and offer-default handling |
| `session/UserSessionReadService.java` | Quick-query null/status and Exotel history response fixes |
| `session/UserSessionCommandService.java`, `consultant/ConsultantRecordingService.java` | Authenticated LiveKit identity and null-safe input |
| `cache/CacheService.java` | Nested BSON-compatible cache decoding |
| `consultant/ConsultantSessionExtrasController.java`, `ConsultantDirectCallService.java`, `ConsultantDirectCallStore.java` | Gated direct-call API, limits, fenced attempt, provider submission and SID correlation |
| `consultant/ConsultantStoreCouponService.java` | Real coupon defaults, unique index check, atomic code allocation and chat share |
| `consultant/ConsultantSessionReadService.java`, `ConsultantSessionController.java` | Follow-up history, call availability, Exotel display, ten-second query visibility and branch envelope |
| `telephony/ExotelGateway.java`, `ExotelHttpGateway.java`, `ExotelDirectWebhookService.java`, `ExotelWebhookController.java`, `ExotelSafetyGuard.java` | Gated transport, token callbacks, Node classification, owner/SID boundaries and startup preconditions |
| `src/test/java/...`, `src/test/resources/*node-735a12d.json` | Regression/adversarial/HTTP suites and 1,570 generated Node expected outputs |
| `src/datastore-test/.../ConsultationDatastoreTest.java`, `pom.xml` | Explicit real-datastore profile, now fourteen test methods; unavailable Docker must fail, not silently skip |
| `tools/`, `compose.audit.yml`, `MIGRATION_SPEC.md`, this report | Reproducible sanitized runner, evidence generators, isolated startup and handover |

Existing unrelated Java changes were preserved. No Git staging, commit, push, branch switch,
Node edit, production query, live provider operation or deployment was performed. The
baseline is a cached production Git ref, not independent proof of the current deployed SHA.

## Final sign-off

| Requested phase | Actual completion status |
|---|---|
| Discovery/specification | Source/route/background inventory generated; user-session core specification written. Full manual DTO/branch inventory of every repository route is unfinished |
| Static audit/fixes | Confirmed fixes and missing consultant entry routes implemented; broader drift, ownership and feature/API gaps remain open |
| Adversarial tests | Added and passed locally; real datastore tests written, compiled and blocked before execution |
| Execute/fix/verify | Clean default suite green; external/datastore/full differential verification not complete |
| Production parity/sign-off | **NO-GO**, not automatically approved by passing local tests |

**Not signed off; not 100% complete.** Locally passing tests certify only the behaviors they
actually exercise. No numerical migration-completion percentage is defensible from route
counts. Missing functionality, real datastore/provider tests, full Node-versus-Java contracts,
mobile two-party calls and production-like concurrency remain explicit gates. Production
safety switches have not been enabled.
