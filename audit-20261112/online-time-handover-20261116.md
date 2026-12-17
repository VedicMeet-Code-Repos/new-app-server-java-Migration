# Consultant online-time dashboard migration handover

16 November 2026. **Local implementation verified; full migration NOT_CERTIFIED / NO-GO.**

## Source and behavior

Cached Node origin/production: 735a12d3fe1001453d4e97cc58448fa77a7cd2f1.
Cached consultant app: 3f52b3b39bab6ed44c84fb33d78667feafa1057d.
Networking.ts:91 and controller/home.js:113 call /cons/availability/online-time.
Flow: consultant online-time view -> GET /api/cons/availability/online-time ->
consAuthMiddleware -> availability.js -> consultant-online-time.getDashboard ->
consultant persisted toggles -> repair onlines / consultant_online_dailies ->
own onlines plus progress waitlists -> source-shaped dashboard JSON.

The Java route is **GET /v2/cons/availability/online-time**. It is NOT a pure read.
Node repairs five availability types on this GET, including after a restart. A
success-only placeholder or a read-only approximation would miss that behavior.
It does not change wallet, call state, Redis billing clocks or send notifications.

Source success: HTTP200 {success:true,data,message:"Online time fetched successfully"}.
Errors remain soft HTTP200 {success:false,message}. No result/code/encryption is
introduced. Existing current consultant role/account/revocation checks still apply.

Ranges today/7d/30d/1m use IST midnight and now; invalid values default today.
One calendar month is not always30 days (the inclusive range can contain32 days).
Nine session types feed totals, counts, live elapsed, busy time, averages, daily
goal480, usual start-hour buckets and newest40 timeline rows. ANY is the stored
availability union, not the sum of CHAT/CALL/VIDEO; BOTH is subtracted for exclusive
chat/call totals. Live elapsed is not clipped to the selected dashboard range.
Hourly average is source LINEAR arithmetic, not a changed circular-clock formula.
Each overlap/day slice rounds independently; endOf(day) is midnight minus1ms.

## File-level changes

- ConsultantOnlineTimeDashboard.java: pure source calculations, full DTO, range
  and date/rounding/hour/day helpers. No database or transport in the projector.
- ConsultantOnlineTimeStore.java: atomic account fence using existing __v, current
  persisted toggles, latest-open repair, conditional close, daily increments/upsert,
  owner-projected reads and payload calculation in one Mongo transaction.
- ConsultantOnlineTimeService.java: explicit feature/write/review/owner admission,
  startup validation and actor identity. No empty success when execution is OFF.
- ConsultantOnlineTimeController.java: exact /cons route and source wrappers,
  @RequireRole consultant and @MigrationWrite because this GET has writes.
- application.yml / run-consultation-qa.ps1: default-OFF feature/review settings,
  blank ownership and forced-off isolated test environment. No secret added.
- generate-online-time-fixtures.cjs / online-time-node-735a12d.json: selected real
  cached helper/route executed with frozen time and in-memory model seams.
- NodeOnlineTimeDashboardContractTest / NodeOnlineTimeRepairContractTest: exact
  dashboard output and start/close/daily mutation trace comparisons, respectively.
- OnlineTimeDashboardBoundaryTest, ConsultantOnlineTimeServiceTest,
  ConsultantOnlineTimeHttpTest, ConsultantOnlineTimeStoreTest: boundary, gate,
  current-account/role, MVC envelope, query/projection and failure coverage.
- ConsultationDatastoreTest: nine new real-Mongo tests for reuse, IST-day flush,
  rollback on daily/close/projection failure, account rejection, parallel same-actor
  repairs, actor-scoped progress, and HTTP-to-real-transactional-store integration.
- MIGRATION_SPEC.md section45: design recorded before implementation. Discovery
  of the separate native callback gap is recorded in native-call-callback-findings-
  20261116.md; that callback was NOT ported as an unsafe public writer.

Main/test Java names above are in com/vedicmeet/appserver/consultant, except the
existing consultation datastore class. No legacy Node or mobile code was edited.

## Transactions, safety differences and activation

Global MIGRATION_WRITES_ENABLED and CONSULTANT_ONLINE_TIME_ENABLED must be true,
CONSULTANT_ONLINE_TIME_REVIEW_APPROVED true, and
VEDICMEET_OWNERSHIP_CONSULTANT_AVAILABILITY exactly java. Defaults are false/blank.
Enabled but unreviewed/misowned startup fails; default startup remains unchanged.
There is no gateway activation or production ownership claim in this change.

Repair's FIRST atomic consultant write verifies current enabled/approved/not-deleted
account, returns persisted toggles and increments existing __v. Same-actor Java
repairs serialize/conflict through that write rather than racing find->insert.
All record/count/read/calculation work is inside the Mongo transaction: errors
roll back, not partial success. Concurrent conflicting requests may fail softly and
need retry; no automatic success is promised. No arbitrary session/body owner IDs.

This is NOT a distributed exclusion guarantee against Node or older tracking
writers. Review ownership and stop/drain overlapping dashboard/toggle/socket/cron/
terminal tracking writers before activation, not only traffic for this single URL.
Existing duplicate open rows are not deleted; source closes only the latest one.
APP and BUSY rows are not repaired by availability toggles. Only unflushed minutes
are added when closing; no inferred pre-restart historical backfill is created.

Explicit differences requiring TEST review: one consistent captured instant versus
Node's several wall-clock samples; atomic rollback instead of partial writes;
strict current-account fence; redacted internal errors; explicit failure above
10,000 session/1,000 progress query results (no truncated totals); >3,660 unflushed
day spans held for review. These bounds do not certify all corrupt-data behavior,
total request latency or every legacy BSON numeric/date width.

Actual indexes and duplicate tracking records are **to verify on TEST**. Check
onlines consultantId/type/endTime/_id for latest-open repair and consultantId/
startTime/endTime for range reads, daily consultantId/date uniqueness and waitlist
consultant_id/status. Do not add unique/partial indexes before a duplicate audit,
or create guessed production DDL. No index was created here.

## Verification evidence

- Fixture generator executed **36** synthetic cases from the actual pinned Node
  helper and HTTP handler. It freezes moment/Date and stubs model IO; it does not
  import a real environment, bootstrap, constants, database or provider.
- Separately loaded the actual two pinned schemas through isolated Mongoose
  model construction: online-model.js resolves to **onlines** and
  consultant-online-daily-model.js to **consultant_online_dailies**, matching the
  existing Java constants. This checks naming, not live collection/index contents.
- Source cases cover all toggle combinations, nine modes, restart repair/reuse,
  latest duplicate closure, IST-midnight flush, month/leap/year bounds, counts,
  goal threshold, interval rounding, timeline40, hourly ties and busy-now actors.
- A model seam, driver mock or MVC fake-auth test is NOT a running Node/Mongo/mobile
  comparison. The separate datastore profile must actually execute before a
  transaction/concurrency claim.
- Corrected focused run: **137 passed**, zero failures/errors/skips, six suites,
  maven-online-time-focused-verified-20261116.log, 2m54s, finished12:36:34 IST.
  The first run failed TWO source trace cases: Java closed before the daily flush.
  Java now matches flush-before-close. Exact source expectations were retained;
  the mock's incorrect no-earlier-increment assumption was replaced by explicit
  source-order/exception propagation checks and a real-datastore rollback case.
  This is not a claim the unexecuted real-Mongo rollback test passed.
- Final CLEAN: **9,770 passed**, zero failures/errors/skips, **325 suites**,
  `maven-online-time-final-20261116.log`, BUILD SUCCESS4m15s, finished12:41:51 IST.
  Build: C:/Users/tiwaris5/vedicmeet-build/runs/qa-online-time-final-20261116.
  Compiled499 main /327 default-test sources. No main/test/config/fixture edits
  occurred after its12:37:29 IST start; audit/spec Markdown updates are separate.
- Expanded **161-method** datastore class compiled, then failed local Docker
  setup BEFORE ANY method ran: **one setup error, zero skips**. Evidence:
  `maven-online-time-datastore-20261116.log`, finished12:42:30 IST. No real-Mongo
  rollback/concurrency/Redis success claim. `verification-summary.json` sums the
  actual default/datastore XML separately and keeps full parity NOT_CERTIFIED.
- Refreshed static discovery: **710 Java mappings /785 Node declarations** across
  **415 immutable source files**,69/69 consultation presence,83 heuristic unmatched
  rows. These are NOT a verified endpoint total, percentage or83 confirmed bugs.
- Execution defaults remain OFF. Legacy Node tracked/staged diff checks returned
  zero/zero; no git-state, deployed configuration, production/shared database,
  provider, secret, index DDL or gateway changes. The approved single atomic
  scheduled refund and source terminal failed-payment policy remain unchanged.

## Reproduce and release gates

From the Java project root, use the checked-in isolated runner, never an imported
production .env:

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-online-time-final-20261116 `
  -LogFile audit-20261112/maven-online-time-local-rerun.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-online-time-final-20261116 `
  -LogFile audit-20261112/maven-online-time-datastore-rerun.log
```

The second command requires working LOCAL Docker and synthetic Testcontainers;
absence is a setup failure, not a skipped/passing integration result. Source
fixtures may be regenerated only while Maven is stopped:
`node tools/generate-online-time-fixtures.cjs ../Repos/new-app-server` (existing
isolated moment-timezone/mongodb reference cache required), then rerun tests.

Before activation: real Mongo repair/rollback/concurrency tests, source-versus-Java
HTTP with equivalent TEST data (including repeated/nested query parsing),
consultant device dashboard/range checks, tracking
writer ownership/drain, index/duplicate review, bounded load and human release
review. Stop routing/drain Java repair before returning ownership to Node; do not
delete tracking history, reset counts, clear billing keys or alter money.

Full migration remains open: real datastore/provider/mobile/HTTP/socket/load proof,
native receipt ingress, remaining features/routes and reviewed canary/cutover.
