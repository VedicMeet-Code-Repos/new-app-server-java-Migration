# Consultant document-request and follow-up history handover

16 November 2026. **Local implementation verified; full migration NOT_CERTIFIED / NO-GO.**

## Outcome and evidence

The three mobile history reads previously missing literal Java routes now exist.
They do not book, refund, charge, notify, upload files or change call state.

| Evidence | Actual result | What it does not prove |
|---|---|---|
| Final isolated clean Maven build | **9,633 passed; 0 failures/errors/skips; 319 suites**, 3m00s, finished 11:50:17 IST | Real Node/mobile/provider/database parity or release approval |
| Five new focused test suites | **71 passed**, including **39 isolated cached-source/Joi/Mongoose cases** | Running Node HTTP, real Mongo population, device behavior |
| Real-datastore profile | All **152 methods compiled**; **0 methods executed**, **1 setup error**, 0 skips: no valid Docker environment | Mongo joins/transactions/concurrency or Redis Lua success |
| Refreshed static discovery | **709 Java mappings / 785 Node declarations**, 415 immutable source files; 69/69 consultation presence; 84 unmatched rows | A parity percentage, 84 proven defects, or verified endpoint count |

Full build directory:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-consultant-history-final-20261116`.
Authoritative logs: `maven-consultant-history-final-20261116.log` and
`maven-consultant-history-datastore-20261116.log` in this audit directory.
Machine-readable result: `verification-summary.json` (actual Surefire XML totals).

The full clean compiled **495 main / 321 default-test source files**. No main,
test, config or fixture edits occurred after its **11:47:14 IST** start. The
datastore run followed the clean run and used a separate report/classes directory.

## Source of truth and end-to-end paths

All source evidence is from locally cached refs, NOT a fetched/deployed revision:

- Node `origin/production`: **735a12d3fe1001453d4e97cc58448fa77a7cd2f1**.
- Consultant app: **3f52b3b39bab6ed44c84fb33d78667feafa1057d**.
- User app: **a70b65fdb6ed8dd92293e4b95bc3da6326443c9b**.

| Screen/caller | Node route | Java route | Storage |
|---|---|---|---|
| Consultant SideDrawer/BankRequestHistory.js; Networking.ts:51 | GET /api/v1/cons/bank_request_history | GET /v2/v1/cons/bank_request_history | requests, own consultantId, BANK/BANK_EDIT |
| Consultant SideDrawer/PanRequestHistory.js; Networking.ts:49 | GET /api/v1/cons/pan_request_history | GET /v2/v1/cons/pan_request_history | requests, own consultantId, PANCARD/PAN_EDIT |
| User ConsultationHistory/consultationHistoryAPI.js:42 and controller/sessions.js:79 | GET /api/v1/cons/order/follow_ups | GET /v2/v1/cons/order/follow_ups | consultant_daily_calls plus projected users, consultants, waitlists |

Node route locations: `rest-apis/modules/consultant/consultant.js:407,426,1155`.
Request services: `utils/classes/consultant-service.js::{bankRequestHistory,panRequestHistory}`.
Serialization: `utils/classes/bank-edit-access.js`; schema:
`utils/models/request-model.js` / exported `models.request`, collection **requests**,
NOT `consultantRequestModel.js` / **consultantformrequests**.

Flow: mobile history screen -> GET + existing auth headers -> current-account and
role checks -> validation/pagination -> history service -> owner-scoped Mongo read
-> source-specific serializer -> plain JSON response. **No response encryption,
Redis/timer changes, provider request, notification, media fetch/upload or money.**
The read may still use the existing authentication cache; no new cache was added.

The consultant controller/waitlist.js:130 calls `/cons/order/follow_ups`, not the
literal `/v1/cons` path above. Its API base is imported from a protected constants
module. That module was not read; no undocumented alias was guessed. Resolve the
actual TEST client base/gateway rewrite before routing this client to Java.

## What was missing and what changed

Java's existing private followUpHistory helper serves a different session-history
response. Returning it would silently change this route's contract. The new small
read stack keeps document-request and follow-up DTOs separate from that helper.

Files relative to Java project root:

| File | Responsibility |
|---|---|
| src/main/java/com/vedicmeet/appserver/consultant/ConsultantHistoryController.java | Three read mappings, current principal, exact success/soft-error/null envelopes; distinct validation HTTP statuses |
| .../ConsultantHistoryInput.java | Joi-style request input, body/query merge and reqData-validation-only quirk; query multiplicity and JS pagination |
| .../ConsultantHistoryPayloads.java | Mongoose-compatible request casts/defaults, JSON/media/title/status enrichment; separate follow-up projection and numeric formatting |
| .../ConsultantHistoryStore.java | requests owner/type/projection/sort/count; actor-first follow-up lookup/facet with bounded Mongo execution |
| .../ConsultantHistoryService.java | Actor identity/role binding, pagination/search limits and route-specific response assembly |
| src/test/java/com/vedicmeet/appserver/consultant/NodeConsultantHistoryContractTest.java | 39 synthetic source/model/Joi and explicit policy comparisons |
| .../ConsultantHistoryInputTest.java | 10 input, type, merge, decrypt and pagination cases |
| .../ConsultantHistoryServiceTest.java | 7 actor/role/owner/search/projection cases |
| .../ConsultantHistoryHttpTest.java | 11 MVC/auth/error/alias/writes-OFF cases with synthetic auth seam |
| .../ConsultantHistoryStoreTest.java | 4 Mongo command/pipeline/projection/time-bound/no-write cases using driver mocks |
| tools/generate-consultant-history-fixtures.cjs | Executes selected pinned Node methods/helpers, Mongoose hydrate and Joi over synthetic values only |
| src/test/resources/consultant-history-node-735a12d.json | 16 request + 13 follow-up + 9 validation cases, plus one explicit role-policy difference |
| src/datastore-test/java/com/vedicmeet/appserver/consultation/ConsultationDatastoreTest.java | Seven additional real-Mongo tests; compiled but not executed because Docker setup failed |
| MIGRATION_SPEC.md section44; AUDIT_REPORT.md; MIGRATION_STATUS.md; PARITY_SIGNOFF.md; OWNERSHIP_AND_FLAGS.md | Design-before-code, actual evidence, safety differences and release gates |
| audit-20261112/current/*; next-surface-review-20261113.md; verification-summary.json | Refreshed generated discovery and current verification status |

## Preserved contracts and issues caught by tests

- Bank/PAN history: defaults page1/limit20, source decimal parseInt fallback;
  independent count, newest-created first, no new status filter. Result contains
  list/total/page/limit. approveStatus defaults only when missing, not on every
  corrupt value. Invalid cast may omit the field, matching Mongoose hydration.
- Stored currentData/newData are JSON **strings**, not a newly invented schema.
  Invalid/unavailable data becomes null. Empty objects/arrays retain JavaScript
  truthiness. Pending/Approved/Rejected/Unknown and submit/edit titles are source
  specific. Bank attachment and PAN image aliases preserve source URL cleanup.
- Input validation merges body then query. Truthy reqData replaces validation input
  after decryption, but handler pagination still reads the original query. Unknown
  fields, null/type/empty-string and repeated/nested query validation remain tested.
- Success remains HTTP200 `{code:200,success:true,message,result}`. Service failure
  remains HTTP200/code500 with **explicit result:null**. Validation400 includes
  **error:false**, decrypt/processing500 **error:true**, both result:[]. Explicit
  map envelopes avoid the project's POJO null omission changing this contract.
- Follow-ups: actual actor ID, source role behavior except the explicit unsafe
  override below, defaults page1/limit10, search opposite-party name/phone, newest
  first, no added status/day filter. Result is **total/list only**, not page/limit.
  Missing refs, recordings, fallback form/order ID, audio/Follow Up Call labels,
  durations, rounded minutes, zero totals and plain JSON match synthetic fixtures.
- Exact source fixtures exposed **13 first-run failures**: Java returned integral
  minutes as `1.0` where Node JSON is `1`. Fixed Java canonical numeric output;
  did not loosen golden assertions. Initial failed log is retained as
  `maven-consultant-history-focused-20261116.log`; corrected focused evidence is
  `maven-consultant-history-focused-verified-20261116.log`.

The generator does NOT import legacy bootstrap, real constants, .env, credentials
or a database connection. It uses Mongoose8.9.3/Joi17.13.3 from the isolated local
reference cache. Follow-up handler fixtures supply already-populated synthetic
rows; they do not prove real Mongoose population or Mongo query equivalence.
Unusual corrupt stored types and every V8/Mongoose edge are not certified.

## Explicit safety differences requiring TEST compatibility review

1. A USER cannot select the consultant collection using listFor=cons. Java returns
   a soft500 role-mismatch response, preventing an actor-ID collision across two
   collections exposing another history. A real consultant stays consultant even
   if listFor=user. Verify existing token role labels; never promote query identity.
2. Reject unsupported integer/skip ranges, negative bank paging and limit>1000
   instead of unbounded allocation. Follow-up negative paging still clamps to1
   like source. No silent clamp to an unrelated smaller limit.
3. Raw case-insensitive regex search is retained, with a 256-character limit and
   Mongo maxTime5s. This does NOT prove protection against every expensive regex.
   Unexpected storage/regex errors are bounded/redacted, not leaked verbatim.
4. Follow-ups use an actor-first lookup/facet instead of an unbounded party-ID
   materialization and per-row fetches. Intended stable-data results match, but
   real query plans and concurrent-changing-data behavior require TEST proof.
5. Existing CallOpeningPublicProjection removes the known private opening anchor
   and joinDispatchRevision from nested form/session data. It is NOT a blanket
   private-field scrub or a claim that arbitrary nested values are public-safe.

No new transaction is necessary for these reads. Request count/list can observe
concurrent changes, as the separate Node queries can. No index DDL was run. On
TEST, examine actual indexes/plans before considering requests
`{consultantId:1,requestType:1,createdAt:-1}` or daily calls
`{userId:1,createdAt:-1}` / `{consultantId:1,createdAt:-1}`. These are **to verify**,
not an instruction to create duplicates or unreviewed production indexes.

## Test/rollout checklist

- [x] Reverse-engineer cached routes/mounts/callers/model/Joi/helper before code.
- [x] Run source fixtures and five focused suites, fix failures, keep assertions.
- [x] Run clean full local regression and regenerate static inventory.
- [x] Attempt isolated real-datastore profile; record Docker setup failure honestly.
- [ ] Provide working local Docker; execute all152 datastore methods successfully.
- [ ] Run Node and Java against equivalent isolated TEST data; compare all three
      HTTP bodies/statuses/auth outcomes, paging/search/media and missing refs.
- [ ] Exercise consultant bank/PAN screens and both apps' follow-up histories;
      resolve consultant API-base/gateway alias and legacy role labels.
- [ ] Review explicit security/range/error differences, TEST query plans and bounded
      load behavior; approve per-endpoint read canary and observe errors/latency.

All execution source defaults remain OFF. No gateway, legacy Node, git state,
production/shared data, credentials, provider transport or infrastructure changed.
The approved **single atomic scheduled-session refund** remains unchanged. The
separate failed-payment policy is still unresolved: preserve terminal FAILED and
do not reopen orders or replay money automatically.

Rollback for these read surfaces: restore the reviewed per-endpoint route to Node
and investigate the response/query difference. No data deletion, billing-key clear,
money reversal or blanket ownership change is needed for this read-only pass.
This does not replace financial/worker drain procedures in earlier handovers.

## Reproduce from the Java project root

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-consultant-history-final-20261116 `
  -LogFile audit-20261112/maven-consultant-history-local-rerun.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-consultant-history-final-20261116 `
  -LogFile audit-20261112/maven-consultant-history-datastore-rerun.log
```

The checked-in runner uses fake process-only settings, closed-loopback defaults,
local named-pipe Docker and separate build/reports; it does not load actual .env.
Do not replace its isolated connections with shared production/test accounts.
Offline runs require the existing isolated Maven dependency cache.

Optional fixture regeneration, **only while Maven is stopped**, with the pinned
Mongoose/Joi reference cache already installed:
`node tools/generate-consultant-history-fixtures.cjs ../Repos/new-app-server`.
Rerun tests after regeneration. Static source presence is not release evidence.

## Full objective remains open

Real datastore/provider/Node/mobile contracts, runtime ownership/drain/failover,
wider remaining feature/route review, 100-user load/soak and reviewed gateway canary/
cutover have not been completed. See next-surface-review-20261113.md and previous
payment-reconciliation-runtime, receipt, recharge and join-ACK handovers. A green
local suite is not a substitute for these gates or human production sign-off.
