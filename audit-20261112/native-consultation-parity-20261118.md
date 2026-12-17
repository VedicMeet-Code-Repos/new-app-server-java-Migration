# Native consultation persistence — spec79, 18 November 2026

The filename follows the existing audit series. It does not itself claim
Node-versus-Java contract parity; see the precise service/storage scope below.

**Verified and delivered local test-only increment; not a production release.**
This pass targets25 previously unexecuted Mongo-only consultation methods, not
new runtime features or complete migration certification. Full migration remains
**NOT_CERTIFIED / NO-GO**. Docker stays stopped.

## Why this work

Spec78 supplied67 real Mongo business cases, leaving322 of389 written methods
unexecuted. The next reviewed set comprises twelve booking-commit and thirteen
call-persistence methods. This is evidence against current Java behavior; a
passing Java-only test is not automatically a Node-versus-Java contract diff.
No new code defect is claimed merely because an old test has now been selected.

## Source and end-to-end boundary

Read-only cached production references checked for this pass:

- Node:735a12d3fe1001453d4e97cc58448fa77a7cd2f1.
- User app:a70b65fdb6ed8dd92293e4b95bc3da6326443c9b.

No new fetch or deployed-SHA claim. Mobile
src/utils/controller/sessions.js calls /user/session/book. Node's
rest-apis/modules/user/session.js validates the booking, creates/reuses its
chat thread, writes waitlist/slot/wallet/ledger state and starts the call path.
utils/classes/call.js owns initiation, acceptance and completion. Redis holds
runtime state and billing clocks; notifications inform both participant apps.

Java maps this through UserSessionController, SessionBookingService and
MongoSessionBookingStore; call persistence is in MongoRedisCallRuntimeStore,
MongoRedisCallCompletionStore and MongoCallTerminalStore. Native tests here
cover the Mongo service/store portion, not real chat, Redis, Socket.IO, push,
LiveKit/Exotel or the complete mobile route journey. Direct carrier evidence is
synthetic; no actual provider callback or recording transport is validated.

## What the25 methods require

| Set | Assertions |
|---|---|
| Booking12 | Both claim writes precede commit, exact lease expiry, successor-owner safety, duplicate transaction exclusion, shared-consultant queue fencing, partly-accepted behavior, wallet/rate changes during chat lookup, scheduled ledger/outbox rollback, repeated booking |
| Lifecycle13 | Scheduled booking/outbox rollback, ordinary/carrier settlement replay and financial rollback, stale owner/SID/attempt rejection, atomic open claim, terminal intent/outbox atomicity, pending-record rollback, eligible zero-refund carrier healing |

Concrete expectations include BOOKING_LEASE_LOST_RETRY at the exact120-second
claim deadline with no waitlist/jobs; BOOKING_INPUTS_CHANGED_RETRY after a wallet
or consultant-rate change with no booking insertion; partly-accepted user rejects
another booking and partly-accepted consultant queue stages no second CALL_INITIATE.
The100-operation claim case expects exactly one winner and99 false results, one
initiation log, and no resurrection of completed or Node-owned rows.
The shared-consultant store race explicitly retries only known aborted Mongo
transactions in its test harness. It is not proof of automatic HTTP retries,
unknown-commit recovery or provider idempotency. Authentication and upstream
financial eligibility remain separate from these direct store assertions.

Dependency scope for these25 cases:

| Dependency | Actual scope |
|---|---|
| MongoDB and Spring transaction proxy | Real owned replica set, reads/writes/validators and commits/aborts |
| ChatServerClient in booking fixtures | Mockito synthetic thread/form responses; no chat-server HTTP |
| SessionBookingSafetyGuard and selected pricing collaborators | Mocked; store fencing is real, upstream safety/policy is not independently certified |
| Timer service, socket publisher, push and continuation in completionStore | Mocked; no timer scheduling, socket or provider delivery |
| Redis field in selected runtime/completion stores | Not initialized and not called on these selected branches; real Redis methods deliberately excluded |
| Exotel completion evidence | Synthetic SID/duration/recording URL; no provider network |
| Terminal/outbox Mongo rows | Real writes; downstream delivery workers are not executed |

Existing assertions must stay intact. Validator-based failure tests must reach
the intended Mongo error, rather than passing because an unrelated exception was
thrown. Synthetic fixtures need source-valid state; any fixture correction must
be distinguished from an application repair and recorded with the failed attempt.

The100-open-claim case submits100 operations via12 executor threads against one
synthetic row. It is NOT100 concurrent users,100 connected consultation sessions,
full HTTP/socket load or a soak/capacity benchmark.

## Code and safety scope

Only the explicit native test allowlist, matching guard expectation, runner group
mapping, verified assertions (if necessary) and documentation are intended to
change. Application inputs should remain byte-identical to spec78. Compare every
packaged application entry to the verified spec78 JAR rather than assuming this.
Do not alter clocks, price/refund arithmetic, HTTP contracts, ownership or gates.

The pre-existing portable Mongo binary is pinned and verified; the runner starts
its own fresh127.0.0.1-only child and confirms executable/PID/start/replica identity.
Tests use fresh synthetic audit_* databases. Data/log folders are retained.
The runner stops only its own child. No Docker startup, production/shared DB,
existing service adoption, provider access, actual credential/config loading,
legacy source edit or Git state mutation is permitted.

## Verification ledger

| Check | Evidence |
|---|---|
| Owned-process guards21 | R3:21 passed;0 failures/errors/skips;0.674 seconds |
| Newly selected consultation25 | R3:25 passed;0 failures/errors/skips;62.748 seconds |
| Complete native92, twice | R3:92 passed in each run;0 failures/errors/skips;198.400 and200.093 seconds;67 prior+25 new, not184 distinct |
| Full default suite |14,510 passed/451 suites;zero failures/errors/skips/stale;receipt17:05:37 IST |
| Package comparison |BUILD SUCCESS17:06:50 IST;all914 application class/resource entries unchanged |
| Delivery and backups |Five test/runner/guide paths delivered17:09:06 IST;11 originals backed up and hash-checked;all1,221 scoped inputs match |

InitialR1 passed the original25 assertions and the complete92 selection twice,
with21 guards separately. After that terminal success and confirmed child cleanup,
five rollback cases were strengthened to require the actual Mongo validator121
error;three also gained explicit zero-ledger checks. No existing assertion was
removed and no application code was changed. R2 ended without a terminal receipt;
its launcher, Java process and owned Mongo PID15632 were absent and port50816 had
no listener when independently checked at16:44:48 IST. The original incomplete
record/logs are retained. A separate recovery-receipt.json records absence only,
not a successful test or runner cleanup. The interruption cause is unknown.
R3 uses the exact same1,221 input hashes as R2 and fresh owned databases. It
re-ran the strengthened25 and all92 twice successfully; terminal process evidence
finished16:56:26 IST. Separate full default/package verification also passed.
Fresh XML timestamps are checked per stage; stale R1/R2 reports cannot supply proof.
This is stronger test evidence, not a claim that five application bugs were found.

The exact complete native92 selection passed:92 of389 distinct methods executed,
297 unexecuted.21 guard cases are separate; repeated methods are
not new coverage. Tests using mocks remain labeled as such.
The final native-consultation-method-inventory-20261118.json maps all389 native
@Test methods and source lines to selected/unselected/newly-selected status.
native-consultation-selected-cases-20261118.json lists the actual92 executed case
names from terminal XML. These are method counts; parameterized default-suite
cases and suites use different units and must not be added to them.

The package baseline is the verified spec78 JAR under
USERPROFILE/vedicmeet-build/runs/qa-discount-fence-proof-20261118,
SHA256 DF4B600AB6F3A5F6ACD24D3DD1D757DF9E290F9A15F8C9C01670E13C428D36AC.
Compare uncompressed bytes of every non-directory BOOT-INF/classes entry,
including application classes/resources. Test helpers/dependencies and actual
local/prod YAML must remain absent. This is not a byte-identical outer ZIP claim.

Final JAR SHA256:
0B6918FAA9235DB39C36E66BD045B2B10B98DD945D7C12550CFEFC48700BA6E9.
The scoped source fingerprint (1,221 inputs,including test/tool files) is
5FE943FCD304AF275DB27C36BB447AA3AD356A4C3360D52299583E3FB979E43A.
All914 compared application entries are unchanged,so no runtime repair or new
behavior is claimed from this pass. Five test/runner/guide paths were delivered
at17:09:06 IST;11 originals,including six tracking documents,were backed up at
C:/Users/tiwaris5/vedicmeet-build/delivery-backups/native-consultation-20261118-3c89e21744.
The final machine receipt records exact delivered,backup and document hashes:
audit-20261112/native-consultation-verification-20261118.json.

Seven owned Mongo launches are accounted for:six passing runs stopped by their
runner and one interrupted run independently confirmed absent. The latter is
not a pass or a claimed successful runner cleanup. Retained data/log folders
were not deleted. Docker stayed stopped;no production activation was performed.

## Rerun

From the Java project root:

```powershell
./tools/run-owned-mongo-qa.ps1 -Group consultation -Offline `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-consultation-local" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/consultation-local-native.log"
./tools/run-owned-mongo-qa.ps1 -Group all -Offline `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-consultation-local" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/consultation-local-all.log"
./tools/run-consultation-qa.ps1 -Offline `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-consultation-local" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/consultation-local-default.log"
```

Use fresh log/output evidence names and JDK17 with the pinned portable
MongoDB8.0.38, Maven3.9.16 and offline repository documented in OWNED_MONGO_QA.md.
The full unselected datastore profile needs Docker and must not be run while
Docker is to remain stopped. A failing or absent receipt is never passing proof.

## What this does not close

Full Node-versus-Java HTTP/socket/mobile contracts, real Redis clocks and workers,
actual TEST providers, account/rule/financial authority, admin/mixed-Node writer
coordination, namespace/index/invoice-counter preflight, Atlas HA/unknown commits,
100-user load/soak, backup restore, canary/cutover and human release sign-off remain.
No production activation or live financial ownership transfer is authorized.

Rollback here means restoring only the backed-up changed source/doc paths after
checking for later user edits. No data rollback or post-enable operational
recovery is certified. Never delete coordination metadata or replay money calls
as a workaround. Runtime ownership and flags remain unchanged.
