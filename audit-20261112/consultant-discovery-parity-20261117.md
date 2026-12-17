# Consultant discovery: source specification and verification record

## Scope and evidence

Pinned cached `origin/production`: `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`.
No fetch or claim about the currently deployed revision. Authoritative method:
`utils/classes/user.js`, `async consultantList(input, type, user)`.
This increment corrects the shared Java read service; it does not transfer call,
wallet, notification or background-job ownership. All release gates remain OFF.

The map is user-app consultant discovery/home list -> `/api/user/consultant_list`,
`/api/user/top_consultant_list` (also `/api/v1/user/...`), or
`/api/user/cons/consultant_list` -> UserService.consultantList -> `consultants`,
`waitlists`, `seed_masters`, `review_and_ratings`. There are no Redis billing-clock,
timer, provider, write, or notification operations in this pinned method.
Existing Java controllers also reuse this service for consultant website-top reads.
The doc-coauthoring fresh-reader check was completed with a documentation-only
reader; conditional boost behavior and language triples were clarified afterwards.
This is not human, code, financial or release approval.

## Focused verification checkpoint (not a full-suite verdict)

17 November 2026,12:42:26 IST: BUILD SUCCESS,1m43s,184 tests,0 failures/errors/skips.
171 shared-method/provenance cases +8 standalone main-handler HTTP cases +5 existing
consultant-controller regressions. Log:maven-consultant-discovery-focused3-20261117.log.
Before/after hashes for1119 discovered source/test/config/fixture/tool inputs matched.
The next full run also checks additions/deletions,not just hashes of existing paths.

170 golden observations come from the actual pinned method (method SHA256
15765674ece0dd4bea93f9e0eb75c9c9cb5e91923e7a6aacbfde15aadef41453),including exact
ordered BSON sorting. Initial red run found a Mockito generic-inference harness
bug; expectations were not changed to accommodate production results. A later
MAIN compile failed on a concurrently edited SupportService missing Arrays import;
the other writer added that import. This increment did not patch that support work.
The successful retry follows those changes; do not describe all earlier red runs
as application defects. Added five native Mongo cases remain separately unverified.

## Exact shared-service contract

- Destructuring defaults apply only to absent input keys: page1,limit10,search'',
  filter{},boostType'',language'en',problems[]. `region`, `consType`, and `sort`
  are not applied by this method. Page/limit use JavaScript parseInt, not a silent
  Java fallback. Invalid values reach the database pipeline; no invented cap.
- Search is a case-insensitive accountName regex. Gender/language/skills filters
  use truthiness; expertise overrides skills unless it contains the exact `All`.
  Only when `filter.isOnline` is boolean true or string `true`, a falsy boostType
  throws `BOOST_TYPE_REQUIRE`. Otherwise absent boostType is valid. Only exact
  CHAT/CALL/VIDEO adds the corresponding live flag inside that online-filter branch.
- Problems: string or array; trim nonempty strings and capitalize first character,
  lowercase the remainder. Language lookup lowercases/trims, using the exact
  synonym triples: english/en/English,hindi/hi/Hindi,kannada/kn/Kannada,
  telugu/te/Telugu,tamil/ta/Tamil,marathi/mr/Marathi. Unknown languages
  retain the original value. ConsultType trims and uppercases CALL or CHAT.
- Read progress waitlists with projection `{consultant_id:1}`, and consultant
  master settings. Node starts these independent reads in parallel; Java may run
  them sequentially, with the same failure/result contract (no side effects).
- Busy strings are preserved for response matching; valid hex ObjectIds are
  converted for aggregate matching. Duplicate busy identifiers are NOT deduplicated
  in the pinned pipeline, despite its source comment saying unique.
- Aggregate uses match -> addFields -> facet(list,count). No per-consultant lookup.
  CALL ranks serviceModes.audio and voice availability; CHAT uses serviceModes.chat
  and chat availability. Positive integer-converted ranks precede unranked entries.
  Sort order: availability,rankingPriority,sortRank,mode-specific weekly time,
  language,repeat customers,new customers,query conversions,loyal customers,
  problem match,busy minutes. No extra tie-breaker or projection is invented.
- Fetch approved review counts for valid ObjectIds on the current page in ONE
  aggregate. Empty/invalid-ID pages do not issue that query. Group extra reviews
  come from settings.data.AddReviews; defined null/invalid numeric values become0,
  missing group settings default100. This product rule is preserved,not endorsed
  as genuine customer reviews. Ignore stale totals on the consultant document.
- Each consultant gains totalReviewsOfConsultant,isBusy,and
  `_consultantWaitlistStatus:{consultantId,status:{isBusy}}`. Return only
  list,total,userMembership at root: no extra root statuses. Truthy membership
  includes optional planType/discountPercentage only when present; explicitnull
  remainsnull. Anonymous/missing callers are allowed by this shared method.
- Node aggregateOnRead optionally uses a separate secondaryPreferred connection
  when MONGO_READ_URI exists; otherwise primary. Current Java MongoTemplate uses
  the primary fallback. Separate read-connection configuration remains a stated
  infrastructure parity gap; no production connection is introduced here.

## HTTP boundaries (do not conflate)

Main user consultant_list/top_consultant_list use authorization/membership/Joi
and encrypted reqData middleware. Their handler catches return actual HTTP500.
Nested user/cons list passes plain body plus app-device-language, no membership
augmentation, and its catch returns HTTP200 with body code500. Existing Java
controller validation/auth/decryption must be audited separately from this shared
method. A golden service/pipeline test is NOT full middleware or endpoint parity.

## Confirmed discrepancies in the starting Java service

1. Old Ranking-based sort ignored mode-specific rank and weekly/customer/problem
   signals; language variants differed and problems were ignored.
2. Old correlated waitlist/review lookups and Redis status enrichment did not
   match the source's batch queries and simple busy-only response.
3. Extra root waitlist statuses and absent membership fields serialized asnull.
4. Pagination/filter truthiness and review Number conversion silently differed.

## Privacy and release gate

Node's public `/api/website/website_consultant_list` is not added by this increment.
It delegates to an unprojected consultant aggregate. Before adding that public
adapter, agree a public field contract and review PII/device/bank/credential
exposure; do not equate copying that leak with safe compatibility. The pre-existing
public website-top adapter also needs that review. This is not silently certified.

## Test plan and limits

Generate immutable observations by evaluating ONLY the pinned method in a VM
with synthetic Mongo/ObjectId ports. Compare input coercion, exact BSON query/
pipeline, sort-key order, post-query enrichment, errors, and no Redis calls.
Fixtures are not a Mongo aggregate interpreter. Add real Mongo pipeline tests in
the isolated datastore profile; absence of local Docker is not a passing test.
Run targeted tests then the complete isolated suite with source files frozen.
Record actual results below when available. Do not reuse another writer's green
run as verification of these later changes. Full migration remains NOT_CERTIFIED.

## Changed files and review boundaries

- `discovery/ConsultantListQuery.java`: source-derived query construction and
  required JavaScript coercions; exact ordered sort keys and typed ObjectIds.
- `discovery/ConsultantListService.java`: replace old per-row lookup/Redis status
  path with progress-session prefetch and one current-page review aggregate.
- `discovery/UserDiscoveryController.java`: only list/top-list catches changed to
  source HTTP500. Details handler and nested user/cons HTTP200 are unchanged.
- `discovery/ConsultantListNodeParityTest.java`:170 actual-method observations
  plus provenance; complete response/effects and explicit sort precedence.
- `discovery/DiscoveryListHttpContractTest.java`:8 standalone MVC cases covering
  the two main-list handlers at both mounts,not real authentication/middleware.
- `consultation/ConsultationDatastoreTest.java` in the native profile:5 real-Mongo
  cases written for availability/rank,busy state,weekly priority,approved reviews,
  prefix pagination and invalid pagination. Not a skipped/passing native result.
- `tools/generate-consultant-list-fixtures.cjs` and
  `src/test/resources/consultant-list-node-735a12d.json`:pinned-source oracle.

Run from the ORIGINAL Java project root (generator resolves the pinned sibling
Node repository and is not intended to run from a copied QA snapshot):

```powershell
node tools/generate-consultant-list-fixtures.cjs
./tools/run-consultation-qa.ps1 -Offline -Test 'ConsultantListNodeParityTest,DiscoveryListHttpContractTest,ConsultantLegacyControllerTest'
./tools/run-consultation-qa.ps1 -Offline
# Requires a working LOCAL Docker engine; never substitute a shared/production URI.
./tools/run-consultation-qa.ps1 -Offline -Datastores
```

Do not enable routing based on these commands alone. Review source-specific
middleware/validation,public fields,read-replica configuration and TEST contract
results first. Rollback is retaining Node routing; no ownership was transferred.

## Concurrent-source verification boundary

The full shared-worktree attempt failed TEST compilation at12:44:28 IST,1m15s:
ConsultantSessionControllerTest expected ResponseEntity while the concurrently
edited controller returned Map. Hash checks detected6 changed source/test files
during that run (consultant controller/test/integration,user writes,socket publisher,
post-call store). No default/native tests ran in that failed attempt. Other changes
were not reverted or rewritten to make this increment green.

To avoid repeated moving-target builds,a separate copy was verified against source
hashes before and after copying:1125files,captured12:47:50.563 IST. Snapshot:
`C:/Users/tiwaris5/vedicmeet-build/snapshots/consultant-discovery-20261117-1247`.
Manifest digest and exclusions are in consultant-discovery-snapshot-20261117.json.
Actual .env/Git data and application-local.yml/application-prod.yml were excluded;
the latter match the pom's resource-packaging exclusions. A snapshot result does
not certify later shared edits or environment-specific profiles. Do not deploy its
test output. Static refresh remains760Java mappings/785Node routes/415source files,
69consultation presence matches and34heuristic unmatched,not runtime parity.

### Full-run red checkpoint and confirmed cross-surface fixes

Frozen baseline completed12:52:49 IST,4m29s:11,545tests,4failures,0errors/skips,
407suites. All discovery cases passed. Stable1125file/path-set check confirms
these are reproducible snapshot failures,not a moving-source false green.
Existing assertions exposed an unset optional ApiResponse.error being included by
plain Jackson serialization in payment callback/refund responses,and missing enum
query parameters being treated as PRESENT JSON nulls in coupon/task-remedy reads.

Two narrow application fixes were made in the isolated copy: annotate ONLY the
optional error getter NON_NULL (false is still serialized),and add a null/missing
guard ONLY in requireEnumParam. Body enum null handling is unchanged. Four new
regression guards were added;none of the existing four failing expectations were
changed. This is not a global null-removal policy or response-contract redesign.
Shared-source application is separately tracked while another Maven build runs.
The corrected full rerun logs to the original audit directory using an absolute
path:maven-consultant-discovery-snapshot-fixed-20261117.log.

## Final checkpoint for this increment (not migration/release sign-off)

Corrected isolated snapshot:BUILD SUCCESS12:59:45 IST17November2026,4m39s,
**11,549tests,0failures/errors/skips,408suites**.580main/420default-test Java files.
1126source/test/config/tool files and their path set remained unchanged. Final
snapshot manifest SHA256:0ECC964B5E267035BCE25F2FD2F9E05B3AA4AB42B4549D7E736C769EFE4FB67F.
Default Surefire XML is under
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-consultant-discovery-snapshot-20261117/surefire-reports`.

ApiResponse/JoiValidation application fixes and the4new regression guards were
applied to the shared Java project at13:00 IST after active Maven builds reached
zero. All source/test/tool files changed by this increment matched the passing snapshot afterwards.
The WHOLE shared tree did not:9other-writer configuration,cron and consultant
preference/online-time source/test files differed at13:00:37 IST. Current source
is not globally certified by this snapshot. Never overwrite those edits to force
an artificial green result. Compare the latest combined tree before another run.

Native profile main classes were up to date and its one source file compiled.
At13:01:37 IST,BeforeAll failed because no valid local Docker environment existed.
Actual JUnit report:1test/1setup error,0failures,0skips. **0native business methods
executed;329written methods unverified**,including the5new discovery cases. Unlike
earlier attempts,this reached datastore setup. Do not call the native suite passed.

No source flags,legacy code,Git state,gateway routing or production/provider data
were changed by this increment. Source defaults MIGRATION_WRITES_ENABLED,
SOCKET_ENABLED,CALL_EXECUTION_ENABLED,OTA_EXECUTION_ENABLED,FCM_ENABLED,CRON_ENABLED
were checkedfalse. Five legacy repos' tracked/staged diffs werequiet13:03:03 IST;
pinned Node SHA unchanged. Native mobile callback/public projection/TEST HTTP+
socket/provider/load/restore and financial approval remain gates. Full NO-GO.
