# Consultant availability / online-time atomicity — 17 November 2026

Status: implementation is merged at 14:50:32 IST; all five changed files exactly
match the verified copy. Shared builds were allowed to finish before merging.
Initial regressions reproduced
seven failures in ten tests. Fixed focused verification passed 352 tests. The
complete default suite passed **11,874 tests / 421 suites, zero failures/errors/
skips** at 14:45:20 IST (3m50s), with all 1,153 inputs unchanged. Native profile
compiled successfully at 14:46:32 IST (23.884s); **zero of its 340 written business
test methods executed**. Docker stays stopped by user decision. No full migration
certification or production-switch authorization is implied.

## Source and end-to-end path

Cached Node `origin/production` is
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`; it is not a fresh fetch or deployed-SHA
claim. Consultant app availability toggle → Node
`PUT /api/cons/availability/sessions-status` (`availability.js:17`) → consultant
`sessionsStatus` update → `consultant-online-time.js:132` → CHAT/CALL/VIDEO/BOTH/ANY
online records and daily counters → asynchronous call/notification effects. Java
equivalent is `PUT /v2/cons/availability/sessions-status`, consultant-role and
`@MigrationWrite` guarded. No Redis billing timer or wallet calculation changes.

## Confirmed defect in Java

`ConsultantPreferenceService.updateSessionStatus` opens a Mongo transaction, but
`ConsultantOnlineTimeStore.reconcileAvailability` starts `REQUIRES_NEW`. That inner
transaction uses a supplied status snapshot and can commit tracking independently.
If availability/outbox later rolls back, it leaves phantom tracking. Independent
reconciliations also lacked the consultant write-fence used by dashboard repairs.
The pre-fix online-time service swallows tracking exceptions, hiding transactional failure.
The event ID uses millisecond time, so distinct same-key toggles in one millisecond
can collide in the outbox's idempotent insert.

## Implementation specification / explicit compatibility decision

- Keep request fields, validation, actor scoping, mode formulas, rounding, return
  shape, HTTP 200 success/failure envelope and successful behavior unchanged.
- Join the caller's Mongo transaction for tracking; when no transaction exists,
  the repository starts one. Use a consultant write-fence and read its persisted
  status inside that transaction, never a caller/body/cache snapshot.
- **Deliberate failure-behavior difference from Node:** if enabled tracking fails,
  fail and roll back availability, counters, records and outbox together. Node
  catches tracking failures and may keep availability. Do not describe this as
  exact Node failure parity. It prevents a successful response for partial writes;
  it must be reviewed and TEST-validated before enabling the existing flags.
- Do not automatically retry unknown commits or notify before transaction commit.
  Retrying an already-applied same-state toggle must not duplicate records/counts.
- Give each separate availability request a collision-resistant outbox identity.
  This is NOT a new client idempotency key: a repeated successful HTTP request
  retains a new notification job, as before. Only tracking records/counts are
  same-state idempotent; unknown commits require reconciliation, not blind retry.
  Keep the existing job type and payload. No new worker, public endpoint, index,
  external call or credential is required by this increment.
- Existing online-time/reconciliation/review/writes/ownership controls stay OFF.
  Node and Java must never own this tracking family concurrently.

## Verification plan (not execution claims)

Unit/contract: transaction propagation, persisted-state authority, disabled-gate
matrix, failure propagation and sanitized error, ordering/no outbox after tracking
failure, unique event IDs, unchanged controller envelope and mode counters.

Native Mongo replica-set tests: late outbox failure rolls back all writes; tracking
validator failure rolls back availability; stale status cannot reopen records;
same-state retries do not double counts; parallel dashboard/toggle transactions
never create duplicate open mode records. Real Mongo transactions are required;
mock assertions do not prove rollback. Docker is installed/stopped; the user
explicitly chose **Leave Docker stopped**. No engine startup, container test or
shared/production datastore substitute is authorized. Native tests may be
compiled, but their execution must remain reported as unverified.

## Exact tracking controls (unchanged)

All must agree before tracking runs: `CONSULTANT_ONLINE_TIME_ENABLED=true`,
`MIGRATION_WRITES_ENABLED=true`, `CONSULTANT_ONLINE_TIME_REVIEW_APPROVED=true`,
`ONLINE_TIME_RECONCILE_ENABLED=true`, and
`VEDICMEET_OWNERSHIP_CONSULTANT_AVAILABILITY=java`. Defaults stay OFF / owner blank.
A controller's general
write gate is not evidence that tracking or calls have been enabled. Tests supply
synthetic constructor values only; this is not production configuration.

## Verification receipts (chronological; final receipts supersede pending notes)

- Frozen work copy:
  `C:/Users/tiwaris5/vedicmeet-build/snapshots/availability-atomic-20261117-1415`.
  Initial whitelist copy verified 1,151 files against before/after source hashes.
- Red: `maven-availability-atomic-red-20261117.log`, 10 tests / 7 failures /
  0 errors / 0 skips, BUILD FAILURE at 14:10:01 IST, 2m05s. The failures demonstrate
  independent transactions, stale authority, missing account fence, swallowed
  errors and colliding event IDs. No production datastore was involved.
- First green attempt: `maven-availability-atomic-green-20261117.log` ended during
  compilation with no terminal Maven receipt. Process handle was gone and no
  matching Java/Maven process existed at 14:30:23 IST. **Not a pass**; re-run only
  after that authoritative absence check.
- Focused: `maven-availability-atomic-green2-20261117.log`, 352 passed / 0 failures /
  0 errors / 0 skips, BUILD SUCCESS at 14:33:06 IST, 1m55s. New atomicity class has
  75 cases including 64 activation combinations, HTTP failure envelope and UUID
  identity assertions. Original regression expectations were not weakened.
- Full-run baseline: 1,152 source/test/config/tool input files, manifest SHA256
  `211DCC8F2427DEAD5C4282EDB51ED3BC48974871F2B1785B99243EFC955F61BA`
  at 14:31:01 IST. Verify the path set and contents again before certifying it.
- Six new native tests are written, not executed: outer outbox failure; tracking
  insert rejection; real outbox validator rejection; stale snapshot; same-state
  repeats; and competing dashboard/toggle transactions. Combined native method
  inventory and compilation must be checked from actual sources/results.

The first full frozen run (`maven-availability-atomic-verified-20261117.log`)
passed 11,873 tests at 14:40:42 IST, 6m50s, with zero failures/errors/skips.
Its 1,152-input manifest stayed identical. However, the snapshot filename filter
also excluded `ResourceSecretScanTest.java`, which is test code, not a credential.
That run is therefore NOT the complete default-suite receipt. The test was restored
unchanged in content after Maven stopped; only the two environment-specific local/
production resource profiles remain excluded from copying, as Maven packaging also
excludes them. The complete rerun began at 14:41:21 IST, with 1,153 inputs and
manifest `06171C11E09DA93F8476C1F61A96D13B30B3455E52B005C79F81F9FCB2C982E8`.

Final rerun: `maven-availability-atomic-complete-20261117.log`, BUILD SUCCESS,
11,874 tests / 421 suites, zero failures/errors/skips, 14:45:20 IST, 3m50s.
Before/after input manifest is identical. 586 main / 433 default-test Java files
compiled in this sequence. Native compile-only log:
`maven-availability-atomic-native-compile-20261117.log`, BUILD SUCCESS at
14:46:32 IST, 23.884s. Its 340 written test methods include the six additions above;
none executed. This is compile evidence, NOT MongoDB/Redis rollback proof.

At 14:46:34 IST a separate Maven process was confirmed to target the original Java
project, so source merge was deferred without stopping that process. The frozen
verification receipt is `availability-atomicity-verification-20261117.json`.

## Final merge / senior handover

Merged at 14:50:32 IST after a fresh guard confirmed no relevant Maven/test
process. All five files matched frozen verification bytes; only targeted hunks
and the new test file were applied. No unrelated edits were replaced.

| File | Change |
| --- | --- |
| ConsultantOnlineTimeStore.java | REQUIRED transaction; shared actor write-fence; persisted status authority |
| ConsultantOnlineTimeService.java | Tracking failure propagates with safe client text |
| ConsultantPreferenceService.java | UUID suffix for separate availability jobs |
| ConsultantAvailabilityAtomicityTest.java | 75 default cases, including gates and HTTP error envelope |
| ConsultationDatastoreTest.java | Six native transaction/concurrency tests, compiled but unexecuted |

Shared comparison also found eight unrelated changed files: consultant recording
service/controller/wallet-read service; LiveKit provider interface/implementation;
and their three consultant tests. They were preserved. Therefore frozen green
results do NOT certify the current combined checkout. Current native source has
340 written methods. No post-merge combined-tree default run is claimed here.

Five legacy repositories' tracked/staged diffs were quiet at 14:51:14 IST; cached
Node production remains735a12d. No legacy code,Git state,production data/traffic,
provider credentials or activation settings changed.

Final 14:53:33 IST check: all five merged code/test files still byte-identical to
the verified copy; tracking source defaults remain false/owner blank. A fresh
documentation-only reader correctly distinguished the deliberate Node failure
difference, compile-only native status and NO-GO release boundary. That was a
clarity check, not an independent code review or financial sign-off.

Rerun from the Java root using the existing isolated QA tool (fake credentials,
closed loopback services,all switches OFF):

```powershell
& ./tools/run-consultation-qa.ps1 -Offline -Test ConsultantAvailabilityAtomicityTest
& ./tools/run-consultation-qa.ps1 -Offline
```

The second command validates the checkout at its actual run time, not this frozen
receipt. Coordinate active writers first. Native compile-only used Maven
`-o -Pdatastore-it -DskipTests test-compile`. Native execution is NOT approved in
this turn because Docker must stay stopped. These instructions do not authorize
production routing,real callbacks or financial activation.

## Operational limits / remaining risks

This increment concerns the nested `sessionsStatus` availability endpoint, not a
claim that every legacy availability endpoint, socket presence path or notification
job has been fully parity-verified. The reused consultant write-fence adds a
write/contention point. TEST must measure transaction conflicts, request latency
and interference with settlement/statistics writes before activation. The tests
do not guarantee every racing HTTP request will succeed; legitimate Mongo write
conflicts must fail safely and be handled by a reviewed retry/reconciliation policy.
There is no automatic retry of an unknown financial or notification outcome.

## Rollback / review gate

Keep all execution controls OFF until TEST verification and owner approval. Revert
only this code increment if necessary; no data schema conversion is introduced.
Never restore whole consultant documents over wallets or other live fields. Any
existing inconsistent tracking needs a separately reviewed field-scoped repair,
not an automatic deletion or financial adjustment.
