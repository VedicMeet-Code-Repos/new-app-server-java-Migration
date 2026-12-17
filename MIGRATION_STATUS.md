# Migration status

Tracks local implementation and verification against the full migration objective.
`Java_Migration_Month1_Sprint_Plan.md` is a historical planning baseline, not a scope
limit. Intended strangler routing puts Java behind `/v2/*` only after per-endpoint
verification; no gateway deployment or production ownership was changed here.

## Latest spec81 verification — 19 November 2026

Native324/391 distinct business methods passed twice;67 remain unverified. The189
additional methods extend Mongo persistence verification,not complete feature
parity. Focused17,23 separate guards and44 focused unit cases passed. Full default
14,520 passed/451 suites,zero failures/errors/skips/stale reports. Package built:
914 application entries,910 unchanged,only four ecommerce classes changed.

Confirmed completed-payment replay and known-abort retry-contention defects fixed;
ten default regression cases added. Three fixture corrections and eleven stricter
Mongo validator121 checks preserve outcome assertions. The two wrongly selected
Redis timer methods remain unchanged and unverified in the full required suite.
Their invalid-dependency R1 attempts are retained but not counted as proof. Failed
R1/R2 and R3 setup evidence remain recorded;R4 uses unchanged frozen source after
R3. All six owned Mongo children stopped;seven current-stage idle requests released.

Eleven tested paths delivered15:32:00 IST;17 originals backed up/hash-checked;
all1,221 scoped inputs match. Docker remained stopped. No shared resource,legacy/
Git,execution/routing/financial-owner or production activation. Real Redis and67
native methods,full Node/Java/mobile/security contracts,TEST providers,preflight/
authority/HA/load/restore/cutover and human release gates remain. This is a verified
local increment,not approval to move money. **NOT_CERTIFIED / NO-GO.** Receipt:
audit-20261112/native-expanded-verification-20261119.json.

## Historical spec80 verification — 18 November 2026

Native **135/391 distinct methods passed twice;256 unexecuted**. This adds41
previously unexecuted intake/admission/publication cases and two new real HTTP/
MongoDB boundary tests. Focused43 and22 separate process guards also passed.
Five failure assertions strengthened;none removed. Windows exact-selection
launcher repaired;no application/default-test/pom change or new app defect claimed.

Full default **14,510 passed/451 suites**,zero failures/errors/skips/stale reports.
Package built;all914 application entries unchanged from spec79. Six tested paths
delivered18:18:06 IST;12 originals backed up/hash-checked;all1,221 scoped inputs
match. Eight owned Mongo attempts stopped;two failed attempts remain FAILED.
Both temporary QA idle requests released;Docker stayed stopped.

The two HTTP cases use synthetic authentication/chat and certify neither full
Node/Java endpoint parity nor Redis/provider/mobile/100-user behavior. Remaining
256 native cases,real infrastructure/contracts,authority/preflight,HA,load/restore,
canary/cutover and human gates remain. No production/shared-service/legacy/Git or
execution/financial-owner activation. **Full migration NOT_CERTIFIED / NO-GO.**
Receipt:audit-20261112/native-booking-entry-verification-20261118.json.

## Historical spec79 verification — 18 November 2026

25 more existing consultation Mongo methods now executed: booking12+lifecycle13.
The strengthened25 and all92 passed; all92 passed twice. Coverage92/389 distinct
native methods;297 unexecuted;21 process guards separate. Five failure assertions
require actual Mongo validator121 and three add zero-ledger checks; none removed.

Full default14,510 passed/451 suites,zero failures/errors/skips/stale reports.
Package BUILD SUCCESS; all914 application class/resource entries unchanged from
spec78. Five test/runner/guide paths delivered17:09:06 IST;11 originals backed
up/hash-checked;all1,221 scoped inputs match. No application logic/gates changed.

One interrupted attempt is unverified, retained with separate process/port
absence proof. The final fresh round passed; all six passing owned runs stopped
cleanly. Docker stayed stopped. No legacy/Git/shared service/provider/production
changes. No extra full HTTP endpoint or100-user load certification. Real Redis,
providers,full HTTP/socket/mobile E2E,297 native methods,authority/admin/mixed-Node
ownership/preflight,HA/unknown commits/load/restore/cutover and human gates remain.
Full migration **NOT_CERTIFIED / NO-GO**. Receipt:
audit-20261112/native-consultation-verification-20261118.json.

## Historical spec78 verification — 18 November 2026

Per-user discount transaction/fence repair delivered16:13:05 IST:22 code/test/
tool/guide paths,25 originals backed up/hash-checked;all1,221 scoped inputs match.
Full default14,510 passed/451 suites;zero failures/errors/skips/stale reports,
16:05:41 IST. Focused288 passed;package built successfully.67/389 native business
methods passed twice;322 not run;21 owned-process guards separate. All757 native
profile inputs are identical between native-testedR3 and finalR4;only default
test fixture declarations changed, not main code or native assertions.

Both original and stronger real-server controls reproduce four partial-write/
interleaving defects. Named Mongo transactions and a canonical per-user fence
protect the covered Java discount writers. Caught infrastructure/conflict failures
roll back without altering source403/410 business cleanup. No HTTP,booking usage,
refund,price or Redis billing-clock policy change.914 application package entries:
906 unchanged,seven changed,one new;the extra changed record is debug-only.

All eight attempted owned Mongo children stopped;Docker stayed stopped. Additive
namespace created only in synthetic databases;actual shared provisioning/ownership
not verified or authorized. No legacy/Git/shared-service/provider access or
production activation. No extra full HTTP endpoint certification. Admin/policy/
mixed Node writer coordination,authority,322 native cases,real Redis/providers/
full HTTP/socket/mobile E2E,HA/unknown commits/load/restore and human gates remain.
Full migration **NOT_CERTIFIED / NO-GO**. Receipt:
audit-20261112/discount-fence-verification-20261118.json.

## Historical spec77 verification — 18 November 2026

Offer consume source/persistence repair delivered15:03:30 IST: nine input/guide
paths,12 originals backed up/hash-checked, all1,218 scoped inputs match the tested
copy. Full default14,504 passed/450 suites, zero failures/errors/skips/stale
reports,15:02:14 IST.57/379 native business methods passed twice (37 payment,
five cancellation,five prior offer,ten new consume);322 not run.21 guards separate.

Real native failing baseline confirmed conflicting update operators and a missing
first-consultation recharge exhaustion branch. Java now matches the pinned Node
function/ODM defaults and response-versus-storage distinction. Only one application
class changed;912 other JAR entries match spec76. No wallet/refund/timer policy,
new index/collection DDL, production resource/owner/flag or HTTP contract changes.
All five attempted owned processes stopped; Docker stayed stopped. No legacy/Git
metadata, shared services or provider access. Native consume locks remain mocked.

Zero additional full HTTP endpoint certification. Global discount writers and
failure atomicity, account/financial authority,322 native cases/full Redis,
providers/HTTP/socket/mobile E2E,failover/load/restore and human review remain open.
Full migration **NOT_CERTIFIED / NO-GO**. Receipt:
audit-20261112/offer-consume-verification-20261118.json.

## Historical spec76 verification — 18 November 2026

Delivered four test/tool inputs and guide at 10:09:48 IST; originals plus six
tracking documents backed up. All 1,215 scoped inputs match tested source. Full
default 14,482 passed / 449 suites, no failures/errors/skips/stale reports,
10:07:11 IST. Forty-seven of 369 native business methods passed twice: 37 payment
and ten cancellation/offer. Twenty-one guards are separate; 322 native methods
remain unexecuted. Six new adversarial methods passed, as did the existing31
payment cases. Failed compile/fixture/interrupted attempts are retained, not passes.

No main Java/pom/resource, route/schema/index, ownership/flag, legacy/Git or
shared-data/provider changes. JAR's 913 application entries match spec75 exactly.
Docker stayed stopped; all six owned Mongo processes stopped. Provider status and
delivery remain mocked; this is not raw callback/signature, mobile/full HTTP/socket
E2E, Redis, failover, load or restore proof. Global writer/authority/financial/human
release gates remain. Full migration NOT_CERTIFIED / NO-GO. Receipt:
audit-20261112/native-payment-verification-20261118.json.

## Historical spec75 verification — 18 November 2026

Delivered five tooling/test inputs plus OWNED_MONGO_QA.md at 09:25:25 IST; two
originals backed up. All 1,215 scoped inputs match tested source. Default suite:
14,482 passed / 449 suites, zero failures/errors/skips/stale reports, 09:23:10 IST.
Ten of 363 native business methods passed twice on distinct owned MongoDB replica
sets, including concurrent single refunds and transaction rollback. Twenty pure
safety guards passed separately; 353 business datastore methods remain not run.

Docker stayed stopped. No main Java/pom/application-resource/API/schema/index or
execution-owner changes. JAR built; all 913 application entries byte-identical to
spec74 and test helpers absent. Four attempted owned processes stopped cleanly.
Full migration remains NOT_CERTIFIED / NO-GO. Redis/full native, Node/Java HTTP/
socket/mobile contracts, providers, load/soak, restore, global discount-writer
coordination, authority and human financial/release gates remain OPEN. Receipt:
audit-20261112/owned-mongo-verification-20261118.json.

## Historical spec74 verification —18 November2026

Cancellation/discount fixes delivered13paths,6backed-up originals/7additions.
All1212scoped inputs match tested copy. Full14482passed/449suites,zero failures/
errors/skips,03:11:10 IST;focused268passed.363native methods compiled,ZEROexecuted.
JAR/targeted checks passed;Docker stayed stopped. No new endpoint or enabled flag.

Waitlist cancellation preserves finalized usage;remove-offer supports source
optional IDs and active coupons. Two-collection removal and cancellation/refund
entrypoints require the Mongo transaction boundary. Cast-before-write/atomicity
are intentional safety differences from source Promise.all partial failures.
Global writer fencing,authority/parser/dirty-data/native/mobile/socket/provider/
financial/load/restore/human gates stay OPEN. Full migration NOT_CERTIFIED / NO-GO;
no production/shared-service,legacy/Git,routing or deployment changes. Receipt:
audit-20261112/discount-cancel-verification-20261118.json.

## Historical spec73 verification —18 November2026

Active-offer response/reload/error/DTO fixes delivered9paths:3originals backed up,
6additions. Whole1205shared inputs match tested copy. Full14372passed/446suites,
0failures/errors/skips,02:44:28 IST;focused601passed.358native methods compiled,
ZEROexecuted;Docker stayed stopped. JAR/targeted package checks passed. One existing
HTTP route rechecked,no new routes/gates or booking-selection rewiring. Source is
cached735a12d plus actual Joi17.13.3/Mongoose8.14.1,not deployed/live-system proof.

State mutation/lease/CAS hardening,coupon removal,phone-count/dirty reference and
target-user authority review remain OPEN. Existing active endpoint is write-gated,
not read-only. No production/shared services,legacy/Git,flags/owners or deployment
changes. Full migration NOT_CERTIFIED / NO-GO;all native/provider/E2E/load/restore/
financial/human-release gates remain. Receipt:audit-20261112/active-offer-verification-20261118.json.

## Historical spec72 verification —18 November2026

Offer eligibility/statistics/segments/daily-window/DTO fixes delivered15paths:
7replacements backed up,8additions. Whole1199shared verification inputs match
tested copy. Full default14232passed/443suites,0failures/errors/skips,02:11:43 IST;
final focused561passed. Native356written methods compiled,ZEROexecuted. Docker
stays stopped. JAR built/targeted archive/config/class checks passed. Reference is
cached735a12d + actual Joi17.13.3, not deployed-SHA or native-database proof.

No wallet/ledger/counter/state/timer/provider/index logic mutation introduced;
shared daily-window parsing now follows source for all existing callers. Read-only
eligible route/roles stay unchanged, mutations stay write-gated. No flags/owners,
gateway/deploy, legacy or Git state changed. Full migration NOT_CERTIFIED / NO-GO:
native, performance/date/zone (freeform V8 dates uncertified), provider/E2E/load/
restore, remaining authority/privacy/money and human approval stay open.
Receipt: audit-20261112/offer-stats-verification-20261118.json.

## Historical spec71 verification —18 November2026

LiveKit recording SDK/protocol/URL/transport fixes delivered:11paths,3 backed-up
replacements and8additions. All1191shared verification inputs exactly match the
tested copy. Complete default13695passed/440suites,0failures/errors/skips,
01:25:56 IST; final focused1202passed. Native353written methods compiled but
ZEROexecuted; Docker stays stopped. JAR built and targeted archive/config checks
passed. Source Docker/npm lock, not stale pnpm lock, anchors the codec reference.
Structured credential redaction differs explicitly from raw Node SDK JSON.

No flags, owners, gateway, deployment, provider credentials, legacy files or Git
state changed. Native/provider/S3 playback, room/waitlist authority/privacy,
remaining financial/callback decisions, full HTTP/socket comparison,100-user
load/soak, restore and human approval remain open. Full migration NOT_CERTIFIED /
NO-GO. Receipt: audit-20261112/livekit-egress-verification-20261118.json.

## Historical specs69–70 verification —18 November2026

Consultant wallet/payout history, recharge persistence/GST and guarded PhonePe
tracking are delivered: 22 paths, ten replacements backed up, twelve additions.
All 1183 shared verification input files/path set match the tested copy exactly.
Full default 12,514 passed/438 suites, zero failures/errors/skips, 17 November
23:58:23 IST. Fresh preceding main/all-default-test compilation was unchanged
for that run. Native 351 methods compiled, ZERO executed. JAR packaging and
targeted archive/config checks succeeded. No legacy, Git, provider/data, activation
or routing changes. Source is cached Node735a12d, not a deployed-SHA assertion.

Full migration remains NOT_CERTIFIED / NO-GO. Real isolated datastore/provider,
full HTTP/socket parity, native mobile callback authority, recording SDK adapter,
runtime-zone alignment, load/soak, restore and financial/owner review remain open.
Docker was not started. Current receipts and retained failed/interrupted attempts:
audit-20261112/history-payment-combined-20261117.md and its verification JSON.

## Historical spec68 verification —17 November2026

- HTTP canonical-account-ID fix merged16:27:10 IST;8of8delivered files match the
  verified copy. No token-claim/header/role/security-policy/socket/flag change.
- Complete frozen default12112passed/428suites,0failures/errors/skips,16:22:57 IST,
  4m30s;1165inputs/path set stable. Final focused86passed;34new identity cases.
- Three stale reference-only revocation mocks and one obsolete Explore enum
  expectation were corrected from field/source evidence,not by removing denials.
- Native compile-only success16:24:41 IST;344written methods,0executed. Docker
  remains stopped; no shared/production datastore or provider substitute.
- Shared inputs now include13changed/5added files relative to the tested copy.
  Preserved,not certified by this result;full current-tree verification is open.
- No production,financial data,legacy or Git-state changes. Full migration is
  NOT_CERTIFIED / NO-GO. See audit-20261112/phone-jwt-effective-identity-gap-20261117.md.

## Historical spec67 verification —17 November2026

- Consultant mobile wallet overview parity is merged;12of12delivered files match
  the complete frozen verification. No wallet or ledger data was changed.
- Full CLEAN default suite:12060passed/424suites,0failures/errors/skips,15:31:54 IST;
  all1161inputs/path set stable. Actual Node/Joi observations128+30;6query templates.
- Native compile-only success15:34:36 IST;344written methods,0executed. Docker
  stays stopped; no shared/production replacement or provider traffic.
- Shared source subsequently has21changed/3added inputs, preserved rather than
  overwritten. Do not claim that older result verifies the current whole tree.
- Spec68 adds isolated real HTTP/JWT regressions and an effective-account-ID fix;
  initial23cases reproduced12failures, first focused45passed. Expanded full
  combined-source verification is pending; the identity code is not yet merged.
- No activation, production routing or legacy/Git change. Full migration remains
  NOT_CERTIFIED / NO-GO. See audit-20261112/consultant-wallet-overview-parity-20261117.md.

## Historical spec66 verification —17 November2026

- Availability/tracking atomicity fixes merged14:50:32 IST,5of5files identical to
  the tested copy. See availability-atomicity-20261117.md in audit-20261112.
- Complete frozen default suite:11,874passed,0failures/errors/skips,421suites,
  14:45:20 IST;all1153inputs/path set stable. Focused352passed.
- Native compile-only BUILD SUCCESS14:46:32 IST;340written methods,0executed.
  Docker stays stopped by explicit user decision. No shared/production substitute.
- Eight separate recording/wallet-read/LiveKit source/test edits differ from the
  snapshot;preserved,not certified by that frozen result. No post-merge full
  combined-tree pass is claimed. No flags,production routing or legacy/Git changes.
- Node's nonfatal tracking failure intentionally becomes an atomic request failure;
  successful contracts stay unchanged. TEST/owner review is required before use.
- Full migration,financial and production release remain NO-GO.

## Historical spec65 verification —17 November2026

- Missing daily/weekly ranking-statistics implementations are merged, with exact
  source pipelines,atomic publication and default-OFF ownership/review gates.
- Frozen CLEAN snapshot:11,782passed,0failures/errors/skips,414suites at13:37:45 IST;
  all1139inputs stable. Focused suite266passed.
- Post-merge CLEAN compiled snapshot:11,793passed,0failures/errors/skips,419suites
  at13:52:22 IST. Five other-writer source/test files changed during the run, so
  this is not full current-tree certification.
- Native compiled but Docker setup failed:0business methods executed,334unverified.
  Installed Docker Desktop is stopped;startup approval is pending,no engine started.
- No production/traffic/Git/legacy changes. Full migration remains NO-GO.

See audit-20261112/consultant-statistics-parity-20261117.md and verification-summary.json.

## Historical spec64 verification —17 November2026 12:59:45 (isolated snapshot)

- 11,549 tests passed, 0 failures/errors/skips, 408 suites, BUILD SUCCESS in 4m39s. Snapshot
 inputs/path set stable1126files. Discovery source parity and two narrow response/
 query-contract fixes verified;fixes applied to shared Java after builds stopped.
- Current shared tree is NOT fully revalidated: 9 other-writer config/cron/consultant
 online-time source/test inputs differed at13:00:37 IST. Preserved,not overwritten.
- Native source compiled, but Docker BeforeAll failed: 1 setup error, 0 business methods
 executed;329written methods remain unverified. No shared/production dependencies.
- No source execution flags or traffic ownership changed. Full migration NO-GO.
 See audit-20261112/consultant-discovery-parity-20261117.md and verification-summary.json.

## Historical verified snapshot —17 November2026 12:06:45 (NOT current worktree)

| Metric | Count |
|---|---:|
| Clean snapshot tests, including OTA handlers/JSON wire/auth/caps/S3 loopback and previous consultation/payment/admin logic | **11,340 passed**, 0 failures/errors/skips, **401 suites**; later edits NOT covered |
| Static route inventory checkpoint | **760 Java mappings / 785 Node declarations**; presence is NOT behavioral parity |
| Current worktree | **NOT_REVALIDATED**; concurrent offer/session/call edits appeared after the passing snapshot |
| Real Mongo replica-set / Redis tests | **NOT_RUN**; follow-up main compilation failed on OfferTimeWindow in concurrently edited MongoSessionOfferStore before setup. **324 written methods unexecuted**; this attempt did not reach Docker |
| Running Node/Java HTTP/socket comparison | **NOT_RUN in this audit**; full behaviorally verified endpoint total is not established |
| Provider / production-like load and soak | **NOT_RUN** |
| Critical execution source defaults | Remain **OFF**; deployed environment and gateway were not changed or certified |
| Overall functional parity / production readiness | **NOT_CERTIFIED / NO-GO** |

Spec63 adds13OTA routes (14total),with88actual source-handler+8formatting cases,
filesystem/cache effects,SDK loopback,MVC/admin gating and raw JSON framing. A real
app-converter red test caught literal null/string serialization errors;OTA-only
fixes retain original assertions.141net added local cases;CLEAN6m08s,12:06:45 IST,
577main/413test files. Upload limits preserve explicit legacy configuration;
five source-public writes intentionally require ADMIN/reviewed ownership and
default-OFF flags. They are not anonymously compatible or production-certified.
Follow-up native attempt stopped at main compilation12:08:52 IST,1m11s because
uncoordinated worktree edits arrived after tests;those files were not changed by
this increment. No native execution or current-tree green claim. Coordinate the
writer before further builds. See OTA handover/current JSON. Native callback
requires coordinated mobile authorization;whole-call ownership must not split
between Node callback and Java calls. Full NOT_CERTIFIED/NO-GO.

Historical spec62 holds the booking's own initial call until its configured writer
serializes,flushes AND closes the response; then atomically publishes original
receipt+call. Worker verifies current authority; no mobile ACK/public field/
financial/clock changes. Real Tomcat HTTP test caught incomplete chunk framing
with flush alone; full-context test caught a prepended JSON writer bypass.
Production fixes retain those assertions. Web-only transport slice needed its
new service dependency mocked; no contract assertion was weakened, and ordinary
responses must not publish.58net new local cases. Final CLEAN11,199/397suites,
3m14s,08:16:06 IST17Nov;574main/409test files,freeze after08:12:50.627 IST held.
Native324-method class compiled but Docker setup failed08:16:46 IST,22.546s:
0executed/1setup error/0skip;ten new methods unexecuted. Native/fullNode/mobile/
provider/load/restore,uncertain-work recovery and financial/release review remain
gates. DefaultsOFF/call-ownerblank,payout ownernode unchanged; no legacy/Git/prod
changes. See booking-response-publication handover/current JSON. Full NO-GO.

Historical spec61 adds a controller intake-return barrier using exact original job/
origin authority and payload/due/token-fenced foreground claim. No second POST,
booking/debit/refund or timer for uncertain delivery. 2xx/body-false can return
success while form-save remains REVIEW, matching Node's ignored body. Offline
contract corrected from old Java HTTP400/null-data golden to Node HTTP200/body
code400/error=message/no data; generic post-commit diagnostics explicitly redacted.
56new local cases; focus493passed. Final CLEAN11,141/393suites,22:58:29 IST,
3m46s,569main/405test files; freeze held after22:54:39 IST. Native314-method class
compiled,Docker setup failed before methods,0executed/1error/0skip,22:59:25 IST,
30.653s. Ten new methods unexecuted. Static presence is not runtime parity.
Relevant gatesOFF/call-ownerblank,payout ownernode unchanged; no legacy/Git/prod
changes. Exact response-flush-before-call, actual integration/mobile/provider/
load/restore/release and approved uncertain-delivery recovery remain NO-GO gates.
See booking-http-response handover/current JSON.

Historical spec60 fixes scheduled continuation mode=session, audio/Exotel stored-chat
opening, and scheduled system callBy. Transactional mode/quote snapshots and
write fences preserve source wire modes, original attempts/deadlines and the7s
consultant delay. Preparation v3 requires version-compatible drain/reconciliation
across v2/v3 fleets, not automatic receipt conversion.54new local cases; final
CLEAN22:33:29 IST,3m43s,568main/403test files,391suites; freeze held after22:29:42 IST.
Native304-method class compiled;Docker setup failed before methods,0executed/
1setup error/0skips,22:34:31 IST,30.679s. Six new methods remain unexecuted. See
opening-mode handover/current verification JSON. No billing/refund/rejoin policy or
default gate changes. Full integration/mobile/provider/load/restore/release,
earlier booking HTTP timing and receiver/operator recovery remain NO-GO gates.

Historical spec59 preserves intake HTTP-before-initiation for tracked booking origins,
distinguishing fulfilled HTTP from saved-message ACK as Node does. Lifecycle and
opening transactions guard/fence original intake; durable origins detect lost jobs;
worker/timer pending deferrals preserve budget and billing clocks.75new local cases,
including11source-await/real-Java synthetic-HTTP/lifecycle comparisons. Final CLEAN
22:10:47 IST,3m44s,567main/402test files; freeze held after22:06:59 IST.298-method
native class compiled, Docker failed setup22:11:40 IST,30.805s; nine new methods did
not run. All gatesOFF/ownersblank; no legacy/Git/production changes. Earlier Java
HTTP response timing, scheduled/PSTN mode-boundary mismatches, other origins and
actual integration/load/release proof remain open. See intake-call-order handover
and current verification JSON. Approved scheduled refund unchanged; full NO-GO.

Historical spec58 stages raw intake with the booking transaction and uses exact claim/
native binding, durable pre-send marker and ACK instead of inline unrecorded POST
and blanket retry.62new local cases passed, including8actual-Node raw-form and4
real Java/synthetic HTTP cases. Malformed dispatch receipt acceptance was caught
and fixed. Final CLEAN21:39:58 IST,3m26s,566main/399test files; source freeze held
after21:36:31 IST.289-method native class compiled; Docker failed setup21:40:44 IST,
20.133s,0methods executed. Seven new native cases unexecuted. GatesOFF/ownersblank;
no legacy/chat/mobile/payment-service/Git/production changes. Coupled form/call
ordering, uncertain-delivery operator/receiver contract, thread creation and full
real-runtime verification remain gates. Approved scheduled refund unchanged. See
booking-intake handover/current verification JSON. Overall NO-GO.

Historical spec57 fixes booking commit authority across external chat/lease expiry:
both original live claims are written inside the Mongo transaction before native
booking effects. Bound financial inputs, fresh eligibility/block checks, partial
active state, bounded known-abort retry, no uncertain-commit replay, independent
cleanup and actual-Node FCM token outcomes are covered. 86 added local cases;
five use real Spring transaction machinery over mocked driver ports, not native
rollback proof. The 12 added datastore cases compiled but did not run. Final
clean 21:11:43 IST, 3m45s, 565main/397test files; Docker setup failed21:15:03 IST,
25.411s. No source/config/resource/tool edits after21:07:57 IST. Booking adds a
separate default-OFF review gate, exact call ownership and no-TTL claim retention
checks. No legacy/mobile/payment-service/Git/production changes. The approved
single scheduled cancellation refund is unchanged. External chat/intake/order
number/native callback/full-scope review and real release evidence remain gates.
See `audit-20261112/booking-commit-handover-20261116.md` and verification JSON.

Historical spec56 implements shipping callback authentication,inbox/deduplication,
leased recovery and fresh provider proof bound to one native order before atomic
status/history/financial completion. Expired non-force commands can park/resolve
without repeating unknown POSTs. Native-admin retirement and separate instance-
local admission/dispatch controls permit controlled drain,not instant fleet
revocation.130new local tests include26actual Node/Mongoose-save comparisons;
11native methods compiled but were not executed. Duplicate HTTP now obeys worker
backoff. Final second clean20:39:08 IST,3m50s,563main/391test files;native Docker
setup failed20:39:52 IST,25.463s. No source/config/resource/tool edits after clean
began20:35:15 IST. All gatesOFF/ownersblank;source webhook refund authority is
separate from the still-unapproved store SYNC mode and scheduled refund decision.
REVIEW-resolution tooling/procedure and real-runtime/DB/provider/mobile/load/
restore/cutover/human approval remain release gates. See
`audit-20261112/shipping-webhook-handover-20261116.md` and verification-summary.json.

Historical spec55 implements all four admin shipping APIs,durable command/worker,
fresh bound provider proof and transactional financial finalization.129new local
tests include32 actual isolated Node/save-hook cases;12 native cases compiled
but did not run. Source history timestamps and create AWB semantics were fixed
against actual hooks/contracts. Final clean19:50:32 IST,4m30s;Docker setup failure
19:53:07 IST,36.219s. FlagsOFF/ownersblank. Store refund-policy choice remains
unapproved/blank;scheduled refund approval is separate. Webhook/inbox,controlled
recovery-only rollback/quiesce procedure and all real release evidence remain
required. See shipping handover/current verification summary. No production or
legacy Node/payment-service/mobile/Git state was changed.

Historical spec54 was PARTIAL:store event submission exists behind default-OFF gates,
with source schema/minimization and protected identity/privacy bounds. Pure
shipping translations exist,but four shipping endpoints,webhook/inbox,command/
worker,native provider proof and transactional cross-cancellation finalization
remain unwired.98new local tests include65 actual isolated Node cases;four new
native-Mongo cases compiled but did not run. Scheduled atomic refund approval
is retained,not extended to the separate unresolved store SYNC refund trigger.
Final clean18:55:13 IST,4m32s;datastore setup failure18:56:17 IST,35.426s.
See event/shipment-plan handover and current verification-summary;no live owner,
production data,Node/payment-service/mobile source or Git state was changed.

Latest spec53:15 distinct admin catalog/list/status/delete contracts implemented
locally;71 actual isolated Node/Joi/schema/cast cases plus27 safety/HTTP cases
added. Final CLEAN10451/365suites passed,545main/374default-test files,no source
edits after clean started18:15:06 IST;4m10s,18:19:19 IST. Log:
maven-ecommerce-admin-final-20261116.log.243-method DB profile compiled but Docker
setup failed54.849s,18:21:04 IST;12 added native cases unexecuted. Source CRUD,
reset/image/null/validation semantics and enum defect are explicit. Admin order
share effects remain guarded and atomic;internal fences are retained,not exposed.
No generic order mutation/refund,unknown client-create exactly-once claim or
live provider result. All new gates OFF,ownerblank. Current53heuristic unmatched
is not53bugs. See ecommerce-admin-handover-20261116.md/verification-summary.json.
Shipment/webhook/mobile tracking submission and remaining full-scope discovery,
actual TEST Mongo/Node/mobile/provider/load/soak/cutover remain open. NO-GO.

Historical spec52:admin cancellation/source wallet refund,commission reversal and
coupon recount are transactionally wired behind default-OFF gates. Explicit
Shiprocket adapter + durable unknown-outcome recovery never equates POST ack
with cancellation proof or automatically refunds prepaid gateway orders.
71 added cases include26 actual isolated source contracts;focused201 passed.
Final CLEAN log:maven-ecommerce-cancel-final-20261116.log,4m03s,17:36:49 IST;
539main/370default-test files,no edits after final clean started17:32:42 IST.
231-method datastore profile compiled,then Docker setup failed30.009s,17:37:36
IST. All10 new real-DB cases remain unexecuted. Static68unmatched is not68bugs.
See ecommerce-cancel-handover-20261116.md and verification-summary.json under
audit-20261112. Remaining admin CRUD/list and shipment/tracking/webhook ownership
plus real Node/mobile/Mongo/provider/load/soak/cutover remain mandatory. No
production activation,old-balance repair,scheduled-refund change or sign-off.

Historical order-history/share evidence:spec51,
`audit-20261112/maven-ecommerce-history-final-20261116.log` (CLEAN BUILD SUCCESS,
4m01s,16:57:05 IST,532main/364default-test files;no edits during clean) and
ecommerce-history-handover-20261116.md.65 added tests include32 actual isolated
source route/helper/schema scenarios. Two history GETs preserve ordinary full
DTOs and financial branch behaviour;atomic per-order credit/reverse/hold release,
legacy-evidence checks and generation-bound push are locally covered. Noop rows
avoid extra write transactions. Default-OFF feature/review/exact ownership apply
even to GETs. Guest-owner/pagination/redaction differences are explicit.
221-method datastore profile compiled,then Docker failed setup28.856s,16:58:21
IST;all8 new DB methods unexecuted. Static69heuristic unmatched is not69bugs.
Admin/cancellation/shipping/tracking/webhook authority,real Node/mobile/provider/
DB/load/handoff remain open;do not enable partial money ownership. No production
or human sign-off. Full migration NOT_CERTIFIED / NO-GO.

Prior active online-checkout evidence:spec50,
`audit-20261112/maven-ecommerce-online-final-isolated-20261116.log` (CLEAN BUILD
SUCCESS,3m54s,16:26:16 IST;527main/358default-test sources;no edits during run),
`ecommerce-online-handover-20261116.md`.130 additional local cases;59 isolated
actual source/schema/hash/number cases over synthetic model/provider seams,
plus provider/controller/state/security checks.168-case focused run also green.
Three store initiate/confirm/fail routes preserve ordinary source DTO/contracts;
durable pre-provider authority,unknown-create recovery,fresh bound payment proof,
atomic paid-order effects and terminal/manual-review safety are implemented.
No real provider/mobile/DB result is inferred. Additional15 real-DB methods cover
transactions,parallel/cancel/receipt,reservation handoff and foreign expiry
failure isolation;none executed because Docker setup failed16:27:02 IST
(31.031s,1setup error,0skips). Not mocks proof.
All online/provider/worker/review/ownership gates defaultOFF/blank. No real
activation or refund-policy expansion. Inventory71heuristic unmatched,not71bugs.
Order history/admin/shipping/tracking plus all real TEST/provider/load/handoff
remain open;see ecommerce-order-operations-next-findings-20261116.md.

Prior active wallet-checkout evidence:spec49,
`audit-20261112/maven-ecommerce-wallet-final-20261116.log` (CLEAN BUILD SUCCESS,
4m04s,15:00:31 IST;520main/352default-test sources),and
`ecommerce-wallet-handover-20261116.md`.67 added local cases include27 actual
isolated source wallet/schema/commission comparisons. One Mongo transaction
owns guarded debit,user/consultant ledgers,paid order,coupon/cart/events and
post-commit push staging. Source notification type=wallet schema failure is
documented,not silently presented as working history. Dedicated notification
worker independently defaultOFF;all cart/checkout/wallet review/owner gates remain
OFF/blank. Initial harness Date mismatch corrected without changing goldens;
focused106/8suites passed.198-method profile compiled then failed Docker setup
27.750s,15:01:40 IST;eleven new real-DB methods never ran. Current inventory74
heuristic unmatched,not74 proven gaps. No production activation. Actual
PHONEPE/RAZORPAY store initiate/confirm/fail,reconciliation,paid history/admin/
shipping and all real TEST/provider/load/ownership verification remain open;
see ecommerce-online-next-findings-20261116.md. Full migration NO-GO.

Prior COD/order-schema evidence: spec48,
`audit-20261112/maven-ecommerce-cod-final-20261116.log` (CLEAN BUILD SUCCESS,
4m30s,14:30:38 IST;514 main/346 default-test sources),and
`ecommerce-cod-handover-20261116.md`.67 additional local cases include31 isolated
source COD cases and4 actual schema cases; ordinary comparisons and explicit
security differences are distinguished. One atomic order/coupon/cart/event
transaction,required unique-index readiness and selective abort-only retry are
implemented; no wallet/stock/provider or delivery effects. The187-method profile
failed Docker setup29.487s,14:33:01 IST;ten new real-Mongo cases never ran.
All checkout/cart execution/review/ownership gates remain OFF/blank.
Current user Checkout.js does NOT call COD: WALLET,PHONEPE,RAZORPAY are its actual
options. Active wallet/online checkout is the next implementation priority,
followed by paid share/order-history/admin/shipping flows. This COD endpoint is
legacy-REST/schema groundwork,not completed mobile purchases. Current inventory
has75 heuristic unmatched rows,not75 proven gaps or a parity percentage.

Prior cart/coupon evidence: spec47,
`audit-20261112/maven-ecommerce-cart-final-verified-20261116.log` (final CLEAN
BUILD SUCCESS,4m06s,13:53:12 IST),`maven-ecommerce-cart-datastore-20261116.log`
(Docker setup failure,13:54:14 IST),and `ecommerce-cart-handover-20261116.md`.
Five routes implement cart GET/add/update/remove and coupon validate with owner-
scoped transaction/CAS/event/count updates,source GST/platform/pricing/eligibility
and HTTP soft-error contracts.85 added local tests include52 isolated source
cases. Two adversarial failures exposed actual Java allocation/hydration drift;
fixed in Java,not weakened goldens.177 real-datastore methods compiled but never
ran;nine new cases include actual aggregation,parallel adds and rollback.
Guest/body-selected cart owners are rejected; clients depending on that source
weakness need login. All routes require global writes and independent default-OFF
feature/review/exact-owner gates. Node writers must actually drain before handoff.
Quote output is NOT checkout/payment/reservation authority. Cart/coupon local
implementation is no longer missing,but real TEST proof and checkout/stock/
payment/order/share/admin/shipping/tracking work remain. No production activation.

Prior catalog evidence: spec46,
`audit-20261112/maven-ecommerce-catalog-final-20261116.log` (CLEAN BUILD SUCCESS,
5m14s,13:18:55 IST), `maven-ecommerce-catalog-datastore-20261116.log` (Docker setup
failure,13:21:10 IST), and `ecommerce-catalog-handover-20261116.md`. Storefront and
product detail are implemented locally as actual reads. Optional identity/guest,
platform pricing, offer/audience rules, model JSON/media and review summary have
98 passing focused cases, including40 pricing/model and22 route/service synthetic
source cases. Schema-field projection and bounded/error/time safety differences
require review; no real Node/Mongo population/mobile comparison is certified.
Seven added real-datastore tests compiled but never ran. Cart/coupon, checkout,
stock/payment/commission/order settlement, admin/shipping and tracking remain.
Zero-price offer fallback is an unresolved checkout-policy decision, separate
from the approved single atomic scheduled cancellation refund. No money, routing,
execution-default, provider, legacy Node or git-state change occurred.

Prior online-time evidence: spec45,
`audit-20261112/maven-online-time-final-20261116.log` (final CLEAN BUILD SUCCESS,
4m15s, 12:41:51 IST), `maven-online-time-datastore-20261116.log` (Docker bootstrap
failure) and `online-time-handover-20261116.md`. The consultant dashboard now has
full source-shaped calculations AND its repair writes, not a read-only/zero stub.
Six suites passed137 cases; actual cached helper/route over36 synthetic cases
verifies output plus repair traces. Two source-order failures were fixed in Java.
Current-account write fence, one Mongo transaction and independent default-OFF
tracking review/owner gates protect the mutating GET. They do not stop Node or
certify mixed ownership. Nine added real-datastore cases compiled but never ran.
All tracking writers, TEST DB/mobile/contract/index/duplicate and rollout review
remain release gates. New native callback findings require coordinated client
proof; no unsafe unauthenticated cancel route was ported. See its findings note.

Prior history evidence: spec44,
`audit-20261112/maven-consultant-history-final-20261116.log` (final clean BUILD
SUCCESS, 3m00s, 11:50:17 IST), `maven-consultant-history-datastore-20261116.log`
(Docker setup failure) and `consultant-history-handover-20261116.md`. Bank/PAN
request-history and order-follow-up reads now exist with source-compatible local
fixtures, current actor/role checks, explicit null/error wrappers and bounded
owner-scoped Mongo projections. Five new suites passed 71 cases; 39 exercise
isolated source/Joi/Mongoose behavior. First-run decimal JSON failures were fixed
in Java, not hidden. Seven real-datastore methods were added but did not execute.
No Node/mobile server comparison or endpoint activation is claimed. Actor-role,
pagination/search/error safety differences and the consultant's /cons caller alias
still require TEST review. No new flag, writes, DDL, money or gateway changes.

Prior runtime evidence: spec43,
`audit-20261112/maven-reconciliation-runtime-verified-20261116.log` (final clean
BUILD SUCCESS, 3m02s), `maven-reconciliation-runtime-datastore-20261116.log` (Docker
setup failure) and `payment-reconciliation-runtime-handover-20261116.md`. Payment
polling now has an owned scheduler, independent renewable lease heartbeat and
explicit owner/review/configuration gate. Admission survives through the SECOND
provider lookup; observed loss stops the batch. Actual local scheduler concurrency
is tested with synthetic provider/Redis seams, NOT real Redis/PSP proof. Single
Redis admission is not atomic financial fencing or proof Node stopped; TEST
failover/drain/ownership, provider/DB/load and operations gates remain open.

The three history targets are no longer missing literal routes. Their real TEST
query/contract/mobile proof remains open. Current static inventory has 76 unmatched
rows, not 76 proven business defects; remaining e-commerce checkout/orders/OTA, unsafe maintenance
and other aliases require source/caller tracing, not blind implementation. See
next-surface-review-20261113.md. Historical Month-1 exclusions are not a scope limit.

Prior reconciliation evidence: spec section 42,
`audit-20261112/maven-reconciliation-final-verified-20261116.log` (final clean BUILD
SUCCESS, 2m52s), `maven-reconciliation-final-datastore-20261116.log` (Docker setup
failure) and `payment-reconciliation-handover-20261116.md`. Unavailable provider
responses cannot terminalize orders; retry/failure/Meta writes are financial-
candidate fenced and confirmation retains pre-poll authority. Cron key matches
cached Node. Source terminal FAILED and claim-before-send analytics remain, not
guaranteed recovery/delivery. At that pass lock renewal and scheduler isolation
were absent; their local implementation is now recorded in spec43 above. Unknown
legacy gateway resolution, late-success/exhaustion review, actual ownership and
runtime proof remain open. Neither bounded correction is full reconciliation completion.

Prior receipt evidence: spec section 41,
`audit-20261112/maven-receipts-contract-verified-20261116.log` (final clean BUILD
SUCCESS, 2m57s), `maven-receipts-contract-datastore-20261116.log` (Docker setup
failure) and `payment-receipt-handover-20261116.md`. The Razorpay webhook now stages
source-compatible HTML/CleverTap payloads with the winning credit ledger. A
separately gated scheduler uses reviewed serial/number reservations, per-channel
delivery, financial/contact write fences and explicit ambiguous-send review.
No provider delivery, real transaction/concurrency, historic invoice uniqueness,
tax correctness or mixed Node/Java writer compatibility is certified. Activation
requires numbering/finance/transport review and actual TEST proof. All switches OFF.

Prior recharge evidence: spec section 40,
`audit-20261112/maven-recharge-final-verified-20261114.log` (final clean BUILD SUCCESS,
3m21s), `maven-recharge-final-datastore-20261114.log` (Docker setup failure) and
`recharge-clock-handover-20261114.md`. Both credit producers now stage original
ledger-bound work; a default-OFF worker synchronizes an absolute, monotonic clock.
The completion coordinator retries changed quotes without following another call,
moving its original end time forward or replaying inside an inherited transaction.
No real Redis/Mongo concurrency/recovery is certified. Review/index/retention,
mixed-owner handoff and drain/rollback procedures still gate activation.

Prior webhook evidence: spec section 39, `audit-20261112/maven-webhook-verified-20261114.log`
and `razorpay-webhook-handover-20261114.md`. Signed capture/current PSP proof now
binds immutable financial authority. Both Razorpay routes remain distinct; callback
ownership disable and Paytm read-only GET match isolated cached Node handlers.
Actual invoice delivery/recovery proof, real in-call timer proof, failed-attempt policy, full
reconciliation and actual provider/datastore/mobile/load proof remain open.

The eight support-bot/catalog/check/ticket surfaces now have local implementations,
source/Joi/Mongoose comparisons and direct executor tests. Ticket writes stay OFF.
Owner-filter, role isolation, language caching, Unicode hash and null validation
differences are documented, not hidden. Real ticket transactions, TEST S3/chat/admin
effects, write/number ownership and deployed display settings still require proof.
See spec section 37 and `audit-20261112/support-bot-handover-20261114.md`.

Internal payment-worker routes and both Node mount aliases now exist, default OFF.
They preserve distinct polling wrappers, require an injected service key and a
verified unique order index, and bind provider amount/payer proof to the financial
completion CAS. Existing Node workers do not send the required key: caller/proxy
and ownership changes need explicit TEST validation. Mobile/callback/reconciliation
now also use verified financial proof locally (spec section 38), not provider or
production certification. See spec section 36,
`audit-20261112/internal-payment-handover-20261114.md` and final releasecheck log.

Latest payment-entry evidence: `audit-20261112/maven-payment-entry-clean-20261114.log`
and `payment-entry-handover-20261114.md`. New read-only Razorpay status access is
independently OFF. Signed-webhook amount/snapshot binding is now implemented locally
(section 39); receipt/timer runtime proof, full reconciliation selection/failure policy
and real provider/datastore/HTTP/load proof remain open.

Latest evidence: `AUDIT_REPORT.md`, `MIGRATION_SPEC.md` sections 20-34 and
`audit-20261112/verification-summary.json`. Acceptance recovery remains bound to
original progress/outbox proof. The opening entry and worker now use one ready
private-plan recovery protocol: transactional pending/clock checkpoints, scoped
retired-predecessor cleanup, checked original-device delivery, durable delay,
original-deadline Redis repair and known-carrier/acceptance recovery. Old HELD work
is not promoted; the deletion-based opener is test-only. See
`audit-20261112/opening-delivery-handover-20261113.md`.

These are locally tested implementations, NOT real Mongo/Redis/provider proof.
Bounded room ACK retries and a durable child/outcome protocol are now implemented
locally; two standalone loopback wire cases passed. Accepted-state handler wait
timing, actual Redis ACK aggregation/recovery, shared-DB Node read contracts,
provider delivery/recovery, production-like load/soak and go-live remain gaps.
See audit-20261112/join-ack-handover-20261113.md and next-surface-review-20261113.md
in that directory for remaining payment-worker/support route targets.
All execution defaults remain OFF and deployed state was not certified.

The terminal transaction, its effect consumers and scheduled-rejoin shared
settlement/continuation stages are implemented.
The approved single cancellation refund is protected against late carrier money work by
prior-receipt validation and a snapshot CAS fence; exact zero-refund missed-call healing
remains allowed. Automatic refund reversal is NOT authorized or implemented. Plain cancel,
pending HTTP/availability cancel, missed timer and zero-duration carrier entry points now
reach the shared terminal protocol. Scheduled consultant cancellation and second early
end now use original-attempt terminal settlement, not a blind accepted-status write.
The 192-case actual Node socket-handler routing oracle and 90 scheduled financial
adapter cases pass locally. First consultant reconnect is now wired through a durable
operation/clock/acceptance watchdog, not ordinary initiation. Its 12-case actual Node
payload/delivery/timer oracle and scoped preparation/readiness/recovery/worker tests
pass locally. Ordinary completion now carries the original authenticated guard,
requires explicit Java owner/attempt agreement, binds its money claim to the
original quote and enqueues required durable delivery. Redis/clocks/pending cleanup,
leave/push, fixed next-caller selection/grace and busy-time accounting are
original-receipt/lease fenced and retryable. Busy reporting uses its own Mongo
transaction/marker and never retries settled money. The approved single atomic
refund remains unchanged. See `audit-20261112/completion-delivery-handover-20261113.md`
for the file-by-file handover and remaining limits. Real datastore/provider
execution remains a separate unproven gate.

Notification audience/date and gated admin-sidecar transport corrections passed
their source/model/Joi/HTTP checks; see section 29 and the notification handover.
The later legacy support-refund audit found a source helper missing its encryption
binding BEFORE any financial writes. Java had invented successful refunds and
extra embedded-balance changes; these are removed in favor of the observed
shared failure path. This is NOT a healthy/working legacy refund or a new approval
to move money. The separately approved atomic scheduled cancellation is unchanged.
See section 30 and `audit-20261112/legacy-support-refund-handover-20261113.md`.

Post-call rewards now match the actual pinned Node helper across 252 source-oracle
cases, not the older five/ten-coin assumptions. Reward markers/wallet/ledger are
transactional and original-settlement/worker fenced; notice content/type, inbox
ObjectIds, recipient scope and independent delivery are corrected. Legacy/unbound
jobs require reconciliation, not automatic credit/reversal. Details:
`audit-20261112/post-call-handover-20261113.md`. Other notification writers, mixed
worker-version rollout and real provider/datastore verification remain release gates.

General consultation runtime recovery,
complete carrier/runtime recovery, acceptance/opening recovery and unversioned-client /
shared-worker cutover limits remain open. See the audit
for the complete original objective and release gates; no production cutover was performed.

The sprint sections below are historical implementation notes, not current verification
or release sign-off. Their older counts/scope must not override the audited evidence above.

> "Ported" ≠ "done". Per the repo rule, a route is done only when its code exists **and** its
> contract diff is clean vs TEST Node **and** it is on the gateway allow-list **and** the phone
> test passes. Today every ported route is at step 1 only.


## Week 1 — Foundation & safety net ✅ (built)

| Item | Status | Where |
|---|---|---|
| Spring Boot scaffold (Java 17, Web, Data Mongo, Redis, Validation) | ✅ | `pom.xml`, `AppServerApplication` |
| Shared Mongo connection (pool, secondary reads, timeouts) | ✅ | `config/MongoConfig` |
| Auth/JWT parity (`vm-user-auth`/`authorization`, HS256) | ✅ | `security/JwtService`, `JwtAuthFilter`, `RoleInterceptor` |
| Encryption parity (crypto-js `Salted__` AES) | ✅ | `crypto/CryptoUtil`, `CryptoService` |
| Error-contract wrapper (HTTP-200-`{success:false}`) | ✅ | `web/ApiResponse`, `GlobalExceptionHandler` |
| `/v2/health` + versioning | ✅ | `health/HealthController` |
| Contract-test harness | ✅ | `contract-tests/` |
| Parity unit tests (crypto + JWT) | ✅ | `src/test/.../CryptoUtilTest`, `JwtServiceTest` |

## Authentication feature migration — implemented, gated, awaiting TEST parity

The complete user/consultant/admin authentication surface from Node production snapshot
`bf308ee` is now implemented under `/v2`; see `AUTHENTICATION_MIGRATION_SPEC.md`.

| Area | Code | Isolated tests | Enabled for traffic |
|---|---:|---:|---:|
| Mobile OTP, registration, login, social, device, logout, deletion | ✅ | ✅ | ❌ |
| Consultant signup, approval and OTP/login gates | ✅ | ✅ | ❌ |
| Admin/sub-admin BCrypt login and management | ✅ | ✅ | ❌ |
| JWT headers, legacy `type`/current `role`, Redis cache and revocation | ✅ | ✅ | ❌ |
| HTTP contract/error compatibility and route safety annotations | ✅ | ✅ | ❌ |
| Provider sandbox, TEST Mongo names, Node-vs-Java diff, mobile/socket canary | — | ⏳ | ❌ |

Verification on 2026-09-08: `mvn test` = **235 tests, 0 failures, 0 errors,
0 skipped**. All mutating/external-effect auth routes remain protected by
`@MigrationWrite`; `vedicmeet.migration.writes-enabled` is still false by default.
This is code-complete for the scoped authentication feature, but production remains
**NO-GO** until the gates listed in section 24 of the specification pass on TEST.

## Week 2 — First low-risk READ modules on /v2 (in progress)

| Endpoint | Node source | Java | Ported | Harness fixture | Diff-green* |
|---|---|---|---|---|---|
| `GET /master` | `modules/master.js` → `utils/classes/master.js` | `master/MasterController`+`MasterService` | ✅ | `fixtures/master.json` | ⏳ needs test server |
| `GET /v1/category` | `modules/category.js` → `utils/classes/category.js` | `content/CategoryController`+`CategoryService` | ✅ | `fixtures/category.json` | ⏳ needs test server |
| `GET /v1/cms/details` | `modules/cms.js` → `cms.cmsDetails` | `content/CmsController`+`CmsService` | ✅ | `fixtures/cms.json` | ⏳ needs test server |
| `GET /v1/gallery` | `modules/gallery.js` → `gallery.listGalleries` | `content/GalleryController`+`GalleryService` | ✅ | `fixtures/gallery.json` | ⏳ needs test server |
| `GET /v1/explore` | `modules/explore.js` → `explore.listExplore` | `content/ExploreController`+`ExploreService` (+`AuthUserService`) | ✅ | `fixtures/explore.json` | ⏳ needs test server |
| `GET /updates/manifest.json` | `modules/app-updates.js` (+ BundleStorage) | `updates/UpdatesController`+`UpdatesService` | ✅ | `fixtures/updates.json` | ⏳ needs test server |

\* Diff-green requires recording golden responses from the TEST Node server and
running `contract-tests/run.js` against the Java service — needs test-server access
(and a test JWT) that I don't have from here. Everything up to that gate is done.

| `GET /v1/banner` | `modules/banner.js` → `banner.home`/`_fetchBannerHome` | `banner/BannerController`+`BannerService` (+`BoostTimeService`,`BannerMetricsService`,`pricing/OfferService`) | ✅ | `fixtures/banner.json` | ⏳ needs test server |

**All 7 Week-2 endpoints are now ported.** `banner` was completed as a full faithful port
following `BANNER_PHASE2_SPEC.md`: leaf deps first (`OfferService` = pricing/offer discount;
`BoostTimeService` = boost-time update **write**), then `BannerMetricsService` (waitlist/stats
metrics + banner-data builder), then `BannerService` (both branches). The five big
aggregations are the exact Node Mongo JSON parsed via `Document.parse` (validated); dynamic
reads/writes are programmatic.

> ⚠️ `banner` is the one ported endpoint that is NOT idempotent — the consultant branch
> **writes** to `consultant_boosts`, and the user branch computes **pricing**. Its contract
> gate must verify the boost write separately (the response diff alone won't), and its
> `banner_cons` fixture ignores the wall-clock-dependent boost fields. See
> `BANNER_PHASE2_SPEC.md`. Do not enable it on `/v2` until both the diff and the write are
> verified against the test server.

## Week 3 — Medium READ modules (authed + real data)

| Endpoint | Node | Java | Ported | Fixture |
|---|---|---|---|---|
| `GET /v1/membership-discount` (+ `/details`) | `membership-discount.js` | `content/MembershipDiscount*` | ✅ | `fixtures/week3.json` |
| `GET /v1/notification` (+ `/count`) | `notification.js` | `notification/Notification*` | ✅ | `fixtures/week3.json` |
| `GET /v1/support/i18n` (+ list) | `support.js` | `support/Support*` (+ locale resources) | ✅ | `fixtures/week3.json` |
| `GET /user/available_balance` | `user/index.js` → `myAvailableBalance` | `user/User*` | ✅ | (add) |

`available_balance` exercises **encrypted-field decryption** (wallet `coins` is AES at rest →
`CryptoUtil`). i18n bundles the `en/hi/kn` locale JSON as resources (te/ta are commented out
in Node). All authed reads reuse `AuthUserService`.

**Deferred (scoped): consultant discovery** — `consultant_list`, `top_consultant_list`,
`consultant_details`, `cons/get-list`, `cons/popular`. Large (~900-line `consultantList`),
membership-gated, encrypted, pricing/ranking-sensitive. Full plan: `WEEK3_DISCOVERY_SPEC.md`.

### Phase-2.1 progress (consultant discovery) — started 31-Aug-2026

| Step | Item | Java | Status |
|---|---|---|---|
| 1 | `checkUserHaveMembership` guard | `discovery/MembershipService` (+ `WALLET_TRANSACTIONS` in AppConstants) | ✅ ported (leaf, self-contained) |
| 2 | `ConsultantService.topConsultant` | `discovery/ConsultantRankingService` | ✅ ported (read-only ranking helper; diff-pending like banner) |
| 3 | `GET /v2/user/cons/popular` | `discovery/ConsultantPopularService` + `DiscoveryController` GET `/popular` (+ `CONSULTANT_SLOTS_BOOKS`) | ✅ ported (3 verbatim pipelines + 6 finds/counts; 2 waitlist reads via `WaitlistStatusService`→`TimerReadService`; raw shape; quirks: topConsultantStatus hardcoded "top", consAvailable 0, similar rating 4) |
| 4 | `cons/get-list` + `consultant_details` | `discovery/ConsDiscoveryService` (get-list) + `discovery/ConsultantDetailsService` + `UserDiscoveryController` | ✅ both ported (get-list raw shape; consultant_details envelope + 5 aggregations via Document.parse, diff-pending) |
| 5 | POST `consultant_list` / `top_consultant_list` | `discovery/ConsultantListService` + `UserDiscoveryController` POSTs (+ `TimerReadService`, `WaitlistStatusService`) | ✅ ported (both share one service; encrypted reqData via CryptoService; dynamic `$match` + verbatim tail; waitlist status batch; diff-pending) |

**✅ Phase-2.1 (Prompt B) COMPLETE — all 5 discovery endpoints ported + JSON-validated (0 invalid). Next: Prompt C (idempotent writes).**

`MembershipService` is a faithful 1:1 port of the Node middleware (utils/middle-wares.js L219),
including the quirk that `walletTransactionId` is only set when `planType` is truthy. It is a
leaf (no callers yet) and will be invoked by the discovery controllers after
`AuthUserService.load(...)`, mirroring how the Node middleware augments `req.user`.

> Steps 2–5 are **pricing/ranking-sensitive** and, per this repo's rules, must be
> harness-diff-verified on the TEST server before they are enabled on `/v2` — they are NOT
> shipped blind. See `DISCOVERY_PORTING_GUIDE.md` for the exact Node source map per step.
> Phases 2.2 (writes), 2.3 (wallet/payments), 2.4 (call lifecycle), 2.5 (real-time) remain
> staged in `PHASE2_PLAN.md` and require the shadow/reconcile gate — deliberately not
> blind-ported.

### Phase-2.2 progress (Prompt C — idempotent writes) — started 26-Aug-2026

| Endpoint | Java | Node | Status |
|---|---|---|---|
| `PUT /v2/v1/notification/mark_read` | `notification/NotificationService.markRead` + controller | `classes/notification.js` L543 | ✅ ported (returns pre-image; no idempotency guard, as Node) |
| `POST /v2/v1/notification/mark_all_read` | `NotificationService.markAllAsRead` + controller | `classes/notification.js` L352 | ✅ ported (`$addToSet`, idempotent) |
| `PUT /v2/v1/explore/action` | `content/ExploreService.action` + controller | `classes/explore.js` L1630 | ✅ ported (7 actionTypes; `notRecommand`→misspelled `notRecommed`; native-insert drift flagged) |
| `PUT /v2/user/live_like` | `social/SocialWriteService.likeLiveEvent` + `SocialController` | `classes/user.js` L4512 | ✅ ported (broadcast like toggle + comment insert) |
| `POST /v2/user/follow` | `social/SocialWriteService.followCons` + `SocialController` | `classes/user.js` L4556 | ✅ ported FOLLOW+COUNT; FOLLOWLIST throws NOT_PORTED (read out of scope); TDZ comment bug documented |
| `POST /v2/v1/support/initiate_query` | `support/SupportService.customerQueryInitiate` + `SupportController` | `classes/support.js` L507 | ✅ ported — chat-server via `ChatServerClient` (JDK HttpClient, trust-all TLS = Node); FCM = `PushNotificationService` seam; 2 `notificationns` writes + query create; dedup `QUERY_EXIST` |
| `POST /v2/v1/support/chat_send` | `support/SupportService.supportChat` + `SupportController` | `classes/support.js` L730 | ✅ ported — `customer_support_chats` write; admin first-reply thread; Node `user._id` (model) bug preserved; media via `MediaUploadService` seam |
| `PUT /v2/user/update` (profile) | `user/UserProfileService.updateUser` + `UserController` | `classes/user.js` L4161 | ✅ ported — field-merge `findOneAndUpdate({new:true})`; `"null"`-string guard; email `$nin:[userId]`; `details` merge; `profileImage` via `MediaUploadService` seam |

**7 of 7 Prompt-C endpoints ported.** New seams: `MediaUploadService` (S3), `ChatServerClient`
(chat-server HTTP), `PushNotificationService` (FCM). New collections: `NOTIFICATION_RECORDS`,
`CUSTOMER_SUPPORT_QUERIES`, `CUSTOMER_SUPPORT_CHATS`, `ADMINS`. New config `vedicmeet.chat.server-url`.
Fixtures + `_assertDoc` for all 7 in `contract-tests/fixtures/writes.json`. See `PROMPT_C_SPEC.md`.

### Phase-2.3 progress (Prompt D — wallet/payments) — STARTED, SHADOW-ONLY

⚠ **Highest risk. Unwired to any live route. Human review + shadow-reconcile REQUIRED before cutover.**

First slice = the Razorpay webhook money path (`POST /confirm/webhook`), ported from
`classes/transaction.js` `confirmPaymentWithWebhook` + credit half of `creditAndDebitOnWallet`:

| Java | Role |
|---|---|
| `payment/PaymentWebhookService` | Idempotency orchestration (unwired) |
| `payment/WalletGateway` + `payment/MongoWalletGateway` | DB port + Mongo impl (auditable effects) |
| `payment/RazorpaySignatureVerifier` | HMAC-SHA256 webhook signature |
| `payment/WebhookResult` | credited / already-processed / failed |

Idempotency guard = **atomic `INITIATED→COMPLETED` transition**; audit row always written first.
New collections `TRANSACTIONS`, `PAYMENT_WEBHOOKS`. Four shadow-only slices are now ported, all
unwired: (1) webhook idempotency, (2) plain wallet credit/debit (`WalletService`), (3) spend
orchestration (`PaymentFromWalletService` = Node `paymentFromWallet`), (4) **AES-encrypted `coins`
credit/debit** (`AesWalletService` = Node `userWalletUpdate`/`consultantWalletUpdate`) — coins READ via
`CryptoUtil.decrypt` and WRITTEN via `CryptoUtil.encrypt` (crypto-js `Salted__`, never stored plain;
user debit floors at 0). **JUnit: 24/24 passing** — compiled + executed here via `.m2` jars (no `mvn`).
Full detail + the two-wallets reviewer note in **`PROMPT_D_STATUS.md`**. Since then, **Razorpay order-create**
(`RazorpayOrderService` + SDK-backed `RazorpayGatewayImpl`) and **`purchaseMembership`** (reverted to the
FAITHFUL waitlist-`{userId}` coins read — the Node quirk is kept, not fixed) are also ported + tested. The
one remaining D gap is the **PhonePe/Paytm gateway callbacks** (source not in the Aug-26 snapshot — need the
newer live-branch `transaction.js`; see `PROMPT_D_STATUS.md`). All money/real-time work stays behind the
harness + human-review gate.

### Phase-2.4 progress (Prompt E — call lifecycle) — STARTED, SHADOW-ONLY

First slice = the `initiateCall` validation gates (Node `CallManager.initiateCall`, call.js L381) →
`call/CallLifecycleService` + `call/CallGuardStore`/`MongoCallGuardStore`. Reproduces the exact
transition order + cancel/miss log strings: party-not-found, already-closed no-op, insufficient
balance, mode-off, party-busy→`missed`, else→`openCall` (seam). Pricing + Redis + Socket.IO are honest
seams (throw until wired). **Now also ported (all FAITHFUL, shadow-only):** the two-phase **`acceptCall`**
(`CallAcceptService`, call.js L1494 — ghost/partial/reconnect/progress-start+billing-clock/no-op/re-join,
incl. the phase-2-vs-rejoin accessbilities coupon quirk), the user-pressed **`endCall`** (`CallEndService`,
L1224 — stop timer + `status='ended'` + notify, does NOT settle; `hgetall {}`-truthy quirk kept), and the
live **settlement math** (`CallTimeoutSettlementService`, `handleCallTimeout` L631-749 — platform-rate
selection + every coupon/session/offer branch, plain-`wallet` deltas). Remaining (progress/extend wiring,
the known-race / `'missed'` mislabel — kept faithful per the team decision) in **`PROMPT_E_STATUS.md`**.
All real-time/money work stays behind the harness + human-review gate.

### Phase-2.5 progress (Prompt F — real-time) — infra core only; mostly BLOCKED here

The one portable + testable piece is the **cron distributed lock** — Node `withRedisLock`/`withCronLock`
(redis-lock.js) → `cron/RedisLockService` + `RedisLock`/`RedisLockImpl` (SET NX EX + the exact Lua
compare-and-delete safe release). **JUnit: 4/4 passing**. Also ported the **Socket.IO handshake JWT
authenticator** (`realtime/SocketHandshakeAuthenticator`) — verifies `handshake.auth.token` via the same
HS256 `JwtService` as REST (strips Bearer, rejects missing/tampered), **4/4 passing**. Plus the Prompt-E
billing-clock **writes** (`call/TimerWriteService`, 4 tests). **Now also ported:** the **call socket
handler bodies** (`realtime/CallSocketDispatcher` + `CallSocketBackend` seam) — a faithful port of the
app-namespace call events (accept_call, cancel_call, end_call, verify_end_call, extend_call,
join/leave_room) from `sockets/namespaces/app.js` L321-473, delegating to `CallManager` (the E services),
10/10 tests. The **Socket.IO server wiring** (needs a
Java socket lib + a live Node peer for byte-identical protocol parity + the event catalog from the KT
docs), **BullMQ** (keep on Node, same Redis keys/job names), and the `@Scheduled` task bodies
(Interakt/CleverTap) are genuinely blocked on external infra — see **`PROMPT_F_STATUS.md`**.

**Session total: 142/142 JUnit passing under REAL Maven** (incl. a full `AppServerContextLoadTest` that
boots the whole Spring context) — verified with `mvn clean test` using an
**isolated Maven 3.9.16 + a dedicated local repo** (`C:\Users\tiwaris5\vedicmeet-build`, JDK 17), kept
completely separate from the shared `~/.m2` (see `BUILD_ISOLATED.md`). Prompt E now covers initiate-gates,
two-phase accept, endCall, and the live settlement math; Prompt F adds the call-socket dispatcher. **One
documented gap** (faithful-only): PhonePe/Paytm gateway callbacks + `active-gateways` are NOT in the
Aug-26 snapshot's `transaction.js` (Razorpay-only there) — they live on a newer live-branch version;
will not fabricate, need the newer source (contract captured in `PROMPT_D_STATUS.md`). The only
verification step left is the **contract-harness diff against the TEST server** (needs the running TEST
env + tokens). Everything money/real-time remains unwired and gated. (Production secrets were NOT used.)

### Bootability & review response (31-Aug-2026)
A production review returned **NO-GO** (correct — this stays a shadow/strangler service, not a Node
replacement). Two of its findings were real defects and are now **fixed**:
- **App would not start.** (a) `CallAcceptService` was a `@Service` whose `CallAcceptStore` had no Spring
  impl → made it a plain (unwired) class like the other call-transition services. (b) `ChatServerClient`
  had two constructors with none `@Autowired` (Spring: *No default constructor found*) → added `@Autowired`
  to the injection constructor. A new **`AppServerContextLoadTest`** (`@SpringBootTest`) now boots the full
  context in the suite, so this class of bug fails the build instead of hiding.
- **Misleading readiness.** `management.endpoint.health.group.readiness` now includes `mongo,redis`, so an
  instance that cannot reach its datastores reports **DOWN** (no traffic) instead of UP.

The review's remaining findings are **accurate and already tracked as intentional deferrals**, NOT
regressions: payments HLD ownership split (Java owns gateway/webhook/reconcile; Node keeps wallet
ledger/coupons/invoice/Meta) → see `PROMPT_D_STATUS.md`; full call lifecycle (`openCall`, queue
advancement, progress/extend wiring) → `PROMPT_E_STATUS.md`; Socket.IO transport / BullMQ / crons →
`PROMPT_F_STATUS.md`; side-effect seams (S3/push/extend/follow-list); and the contract-harness diff
(needs TEST env). PhonePe/Paytm callbacks await the newer live-branch source. Nothing money/real-time is
wired; all of it stays behind the human-review + harness gate.
All diff-pending; because they mutate, the harness must assert the resulting document, not just the
response. Next: **Prompt D (wallet/payments)** and **E (call lifecycle)** — money + real-time state,
harness + human review mandatory (do NOT blind-accept).

### Phase-2 support cluster + mobile gallery (PROMPT 5) — ported, diff-pending

Faithful ports of the remaining user/consultant support surface and the mobile gallery write,
all gated and unverified (fixtures `contract-tests/fixtures/support.json`, `gallery.json`):

| Endpoint | Java | Node | Status |
|---|---|---|---|
| `GET /v1/support/query` | `support/SupportService.supportQueryList` | `classes/support.js` | ✅ read; FAITHFUL dead `customerSuportChat` `$lookup` built-not-projected |
| `GET /v1/support/support-number` | `SupportService` | `support.js` | ✅ read; `masterData?.supportNumber || ""` |
| `GET /v1/support/chat` | `SupportService.supportChatList` | `support.js` | ✅ read; throws `Query does not exist` when id absent |
| `GET /v1/support/costomer_message_count` | `SupportService` | `support.js` | ✅ read; `countDocuments` |
| `GET /v1/support/consultant/support_queries` | `SupportService.getConsultantSupportQueries` | `support.js` | ✅ read; FAITHFUL raw-String `consultant_id` (no ObjectId cast) |
| `GET /v1/support/consultant/read_list` | `SupportService` | `support.js` | ✅ **mutating read** (`@MigrationWrite`); marks cons chat read |
| `GET /v1/support/costomer_query` / `admin_query` | `SupportController` | `support.js` | ✅ DEAD ROUTES — FAITHFUL undefined-handler → HTTP-200 `{code:500}` |
| `POST /v1/support/costomer_query_init` | `SupportService.consultQuerysupportChatInit` | `support.js` L507 | ✅ **write** (`@MigrationWrite`); 5/day limit, ObjectId casts, NOTIFICATION_RECORDS + FCM seam; model-name-literal bug kept |
| `POST /v1/support/refund/amount` | `LegacySupportRefundService` via support wrapper | `support.js` | Source failure parity, gated OFF. Pinned Node throws before wallet/ledger/form writes; Java must not invent credits. Actual source/Joi/HTTP cases pass locally; TEST diff and real datastore checks still pending. |
| `POST /v1/gallery/add` (mobile) | `content/GalleryController` → `AdminGalleryService.addGallery` | `modules/gallery.js` L33 | ✅ **write** (`@MigrationWrite`); `consultantId`=caller `_id` (not body); multipart S3 seam; `GalleryControllerTest` ×2 |

All diff-pending (`contract-tests/RESULTS.md` = NOT-RECORDED); money/write rows additionally need
their switch ON + reviewer sign-off before any TEST diff. See `PARITY_SIGNOFF.md` for per-row gates.

## Week 4 — Harden, load-test, sign off, plan Phase 2

- ✅ **Load test** for the Java `/v2` reads: `load-tests/k6-v2-read-endpoints.js` (run against
  Node `/api` and Java `/v2`, compare).
- ✅ **Parity sign-off checklist**: `PARITY_SIGNOFF.md` (per-endpoint harness diff, k6 perf,
  collection-name verification, canary rollout — the gate before `/v2` goes live).
- ✅ **Phase-2 plan**: `PHASE2_PLAN.md` (remaining reads → idempotent writes → wallet/payments
  → call lifecycle → sockets/queues/crons).

> Running the load test, recording golden responses, and diff-verifying all need the TEST
> server + tokens — they can't be executed from the build machine. Everything up to that
> gate (code + configs + checklists) is done.

## Tail-end route ports + stays-on-Node ledger (15-Oct-2026)

Closes the last batch of app-called routes that still lived only on Node, and records — with a
reason and the caller for each — the routes that **intentionally stay on Node**. Build after this
batch: **883 passing**, 0 failures, 0 errors (**+13 tests** vs the prior 870 baseline). Every new
write is `@MigrationWrite`-gated (OFF by default); no runtime switch enabled.

### Ported this batch (5 routes)

| Node route | Java mapping | Auth | Gated | Notes |
|---|---|---|---|---|
| `PUT /v1/cons/phone_update` | `PUT /v2/v1/cons/phone_update` *(compat-gated)* | `@RequireRole(CONSULTANT)` | `@MigrationWrite` + `vedicmeet.compat.legacy-disabled-routes.enabled` (default **false**) | Secondary-number update. Node's route is **commented out** (consultant.js:219), so Java does **not** expose it by default: served by `ConsultantLegacyDisabledController`, registered only when the compat flag is true (route 404s otherwise). Preserves Node `$set` typo `secondaryuMobileVerify:true` and the `"Sucess"` envelope message. |
| `POST /v1/meta/purchase-event` | `POST /v2/v1/meta/purchase-event` | none (Node route has none) | `@MigrationWrite` | Defined **inline** in Node `index.js:170`, not a `meta` module. Preserves the CastError quirk (`!ObjectId.isValid` → `"Internal server error"`), `status != COMPLETED/paid` guard, and the `countDocuments > 1` previous-payment / already-fired checks. |
| `GET /waitlist/consultant-list` | `GET /v2/waitlist/consultant-list` | none | — (read) | Debug/ops read. Hardcoded consultant id `234567`, as in Node. |
| `GET /waitlist/user-list` | `GET /v2/waitlist/user-list` | none | — (read) | Debug/ops read. Hardcoded user id `67d0075268149ceb1304c424`; `estimatedWaitTime` double-count and `userPosition` always `0` are Node quirks, preserved. |
| `GET /waitlist/add` | `GET /v2/waitlist/add` | none | `@MigrationWrite` | **Write via GET** (Node quirk, preserved). Hardcoded user `123456` / consultant `234567`; `putIfAbsent` defaults (`used_for=private_call`, `status=waiting`, `priority=1`, `logs=[]`, `__v=0`). `"Waitlist entry added successfully"` message preserved. |

Tests added: `MetaPurchaseServiceTest` (5), `WaitlistDebugServiceTest` (2),
`ConsultantSecondaryPhoneUpdateTest` (4), `MigratedRoutesRegistrationTest` (2 — boots the context,
fails if any of the 5 routes is unmapped, and asserts the cons prefixes stay disjoint; it now enables
`vedicmeet.compat.legacy-disabled-routes.enabled` so the compat-gated phone_update route is present),
and `LegacyDisabledRouteGatingTest` (2 — asserts phone_update is **absent** when the compat flag is off
and that active cons routes are unaffected).

### Two cons-route decisions

- **`PUT /v1/cons/phone_update` → ported but COMPAT-GATED (default OFF).** In Node, both
  `PUT /v1/cons/phone_update` and `PUT /v1/cons/set_availability` are **commented out**. `phone_update`
  has a real backing service method (`updateSecondaryPhoneNumber`), so the faithful port is kept — but
  because **Node has the route disabled, Java must not expose it either**. The handler was moved out of
  `ConsultantMobileController` into `ConsultantLegacyDisabledController`, annotated
  `@ConditionalOnProperty("vedicmeet.compat.legacy-disabled-routes.enabled")`. Default **false** ⇒ the bean
  is never created and `PUT /v2/v1/cons/phone_update` returns 404, matching Node. Flip the flag to `true`
  only to deliberately restore the Node-disabled route; it then still stays `@MigrationWrite`-gated.
- **`PUT /v1/cons/set_availability` → SKIPPED (stays off).** It is a disabled **duplicate** of the
  already-active `POST /set_availability` + `PUT /set_availability_status` pair (both already on
  `/v2/v1/cons`). Porting it would add a second, conflicting availability writer. Left unported by design.
- **Prefix note:** the cons prefixes are **disjoint** in Node (`/cons` and `/v1/cons` mount different
  routers), so `phone_update` is served on `/v2/v1/cons` **only** — it is not dual-prefixed.

### Routes that intentionally stay on Node (reason + caller)

Per the strangler model these are **not** ported to `/v2`; they remain Node-owned. The caller column is
who invokes each route. Callers in repos **present in this workspace** (the Node server `new-app-server`,
the user app `new-vm-user-app-main`, the consultant app) are confirmed by file+line. Callers in services
**NOT in this workspace** (the chat/socket server, the marketing website) are **unconfirmed** — the repos
are not here, so no file+line can be shown — and are labelled as such below.

| Route(s) | Owner module | Why it stays on Node | Caller |
|---|---|---|---|
| `GET /auth/create-consultant` | `modules/auths.js:24` | **Dead/disabled.** The handler body begins with `return null;`, so the hardcoded "Gautam Bhattacharya" consultant-seed below it is unreachable. Dev seed, never productionized. | None (no app/Backend caller; disabled). |
| `POST /master/add_edit` | `modules/master.js:26` → `MasterService.addEdit` | Astrology **master/reference-data** admin write (categories, dasha tables). Admin-panel tooling, infrequent; not an app data path. | Internal admin/ops panel (no app-source match). |
| `POST /master/add_vimshotri` | `modules/master.js:47` → `addVimshotri` | One-time **Vimshottari-dasha seed** of astrology reference data. Data-seed utility. | Developer/admin one-off. |
| `GET /master/clear` | `modules/master.js:68` → `queueClear` (a 2nd `GET /clear` at :87 → `clear` is **shadowed/unreachable** in Express) | Queue/cache **maintenance** admin tool. | Internal ops. |
| chat-server callbacks: `/consultant-accepting-query`, `/send-chat-notification`, `/send-chat-notification-reply`, `/consultant-replied-query`, `/remove-chat-group`, `/listening-for-silent-notification` | inline `index.js` + `modules/notification-open-routes.js` | **Server-to-server** push hooks fired by the separate chat/socket server to trigger FCM/APNs. Belong with the realtime stack (Prompt F), not the app API. | VedicMeet **chat/socket server** — **unconfirmed** (separate service; repo not in this workspace, so no file+line caller can be shown). |
| `/updates/*` (manifest, android/ios bundle up/download, status, checksum, theme, health, `DELETE /clear`) | `modules/app-updates.js` | **OTA code-push** channel (CodePush/Expo-style bundle hosting). Infra/hosting concern, not business logic. | Mobile app **OTA updater at runtime**. |
| `/website/*` | `modules/website/consultant.js` | Public **marketing-site SSR/SEO** consultant pages. Server-rendered site — a separate concern from the mobile API. | VedicMeet **website frontend** (separate). |
| `GET /v1/migrations/shift-consultant-details` | `modules/migrations.js` | **One-off DB migration** with hardcoded OLD (`52.66.59.163`) + NEW (Atlas) Mongo URIs and AES decrypt. Destructive, run-once, developer-only. | Developer-run script. |
| test/debug: `/ip-address`, `/get-users`, `/health`, `/send-test-notification`, `/send-notification-test`, `/clear-redis-unused-keys` | inline `index.js` | **Diagnostics only.** (The Java equivalent `/v2/health` already exists and is the sole gateway allow-list entry.) | Manual dev/ops. |

### `PUT /v1/user/update_poll_message` — ownership

**Called by the user app; no in-workspace server implements it.** The earlier "no server owns it / called
by nothing" note was **wrong about the caller**. The user app calls this route:

- `new-vm-user-app-main/src/screens/DrawerScreens/CustomerSupport/smallComponent.js:1106` —
  calls `axios.put` against URL `${BASE_URL}/v1/user/update_poll_message` (inside the community-poll update
  handler), with `BASE_URL` imported at line 28: `import BASE_URL from '../../../config/index';`.

**What `BASE_URL` points to is UNCONFIRMED from this workspace.** `src/config/index.js` — the file that
defines `BASE_URL` — is **not present** in this copy of the user-app repo (the whole `src/config/` folder is
absent; it is *not* git-ignored, just not synced here), so its value cannot be read. A sibling call in
`src/components/styled.js:448` hits `https://api.vedicmeet.com/api/...`, which *suggests* `BASE_URL` is the
main app API host fronted by the gateway — but that is an inference, **not** the config value.

**No handler exists in any server in this workspace.** Zero matches for `update_poll_message` /
`updatePollMessage` / `poll_message` across Node (`new-app-server`), Java (`new-app-server-java`), and the
`Backend` placeholder. So the route is either served by a service **not in this workspace** (most likely the
chat/socket server) or it is a dead client reference against a route no running server implements.

**A human must verify (all out-of-workspace):**
1. The real value of `BASE_URL` in the user app's un-synced `src/config/index.js` — which host it targets
   (app API vs chat/socket server vs website API).
2. Whether the chat/socket server repo (NOT in this workspace) registers `PUT /v1/user/update_poll_message`
   and what it does.
3. If no server implements it, confirm the `smallComponent.js:1106` call is dead and can be removed from the
   app. **Nothing to port to Java** until ownership is established.

## Not in Month 1 (deliberately)

Call lifecycle (`call.js`), payment writes (`transaction.js`), wallet/settlement,
Socket.IO, BullMQ queues, the 15 crons, and non-authentication admin writes. These are the money/real-time
paths and get their own later phases.

## Known items to confirm before go-live

- Two Mongo collection names are Mongoose-pluralization guesses — confirm on the
  TEST DB (`db.getCollectionNames()`): `meditation-categories`, `meditation_media`
  (see `config/AppConstants.Collections`). Wrong name → empty list, which the
  harness diff will flag immediately.
- `/master` cache key uses `userType` from the full user doc in Node. Authentication
  read-through caching is now wired, but `MasterController` still passes null, so this
  endpoint continues to use the `default` bucket (response is identical; only the cache
  bucket differs). See `MasterService`.
