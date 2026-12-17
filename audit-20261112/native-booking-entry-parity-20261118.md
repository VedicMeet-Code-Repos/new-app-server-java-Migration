# Booking entry and combined wire/datastore verification — spec80

**Native, full default, package and guarded delivery checks passed.**
Full migration remains **NOT_CERTIFIED / NO-GO**. Docker stays stopped.
This pass combines real Java HTTP response framing with real Mongo publication,
plus review/execution of the intake/admission/publication persistence tests.

## Source and flow

Read-only cached Node origin/production:
735a12d3fe1001453d4e97cc58448fa77a7cd2f1; user app:
a70b65fdb6ed8dd92293e4b95bc3da6326443c9b. No fresh-fetch/deployed-SHA claim.
Mobile src/utils/controller/sessions.js calls /user/session/book. Node
rest-apis/modules/user/session.js awaits chats/feed-first-message-form around
line738 before returning the booking response and detaching call continuation.

Java path: UserSessionController -> SessionBookingService/MongoSessionBookingStore
-> original intake outbox -> BookingChatFormDeliveryService/BookingHttpResponseService
-> BookingResponseEnvelope -> configured BookingResponseMessageConverter ->
BookingResponsePublication -> HELD call becomes PENDING. Mongo owns durable
booking/ledger/slot/intake/publication rows. Redis runtime/timers,notifications,
opposite app and LiveKit/Exotel follow later and are not executed by these cases.
The internal durable publication protocol is Java hardening,not a Node schema.

## Tests and intended assertions

| Set | Scope |
|---|---|
| Existing intake/admission/publication41 | One original form delivery;success/false-body versus unknown transport;lease/replay/concurrent claims;missing/expired proof;mode-bound admission;publication receipt/fences/call committed together or rolled back |
| New real wire2 | Real Tomcat/MVC route /v2/v1/user/session/book and HTTP/1.1 client plus actual Mongo stores/publication transaction |
| Safety guards22 | Exact reviewed selection,real test-method identity,owned process/control/replica checks,and explicit exclusion of the Redis-opening test |

Wire success: the client finishes the JSON200/success body while a test bridge
blocks publication. Mongo call stays HELD and origin awaits publication. After
release,the actual transactional service commits receipt,intake fence and PENDING
call together. No ticket/responseId leakage;one original booking/form,no chat debit.
Wire failure: an actual Mongo validator rejects PUBLISHED. The already-finished
client response remains unchanged;the transaction aborts with121,call stays HELD,
origin has no response receipt,intake fence rolls back,and no second debit/ledger
or continuation appears. This is server-response completion,not device ACK.

The bridge blocks before calling a real Spring transactional publication delegate.
It is not a mock-success publication store. The old assertions remain and five
existing injected-failure cases now require the actual Mongo validator121 code.
No new application defect or application repair is claimed merely from new tests.
The41 old cases were unexecuted before this spec80 pass;R1 focused43 has now
executed them. The two wire cases run inside the43 and135 groups;no separate
wire-only command is implied by their group name.

## Real versus synthetic dependencies

| Component | Evidence boundary |
|---|---|
| MongoDB | Owned Windows8.0.38 replica set;actual BSON,queries,validators and Spring transactions |
| HTTP/MVC | Two new ephemeral127.0.0.1 Tomcat listeners,real controller,JSON/converter/installer and HTTP/1.1 client |
| Authentication/account | Fixture interceptor injects a synthetic principal;account lookup mocked;no JWT/filter/role-security certification |
| Chat | Mockito synthetic thread/form responses;no chat-server network or saved-message provider proof |
| Publication | Actual transactional service and Mongo claim/fences;test bridge only controls timing |
| Redis/billing clocks | Not run;scheduled-opening test using AtomicCallOpeningRepository remains explicitly excluded |
| Provider/push/mobile | Not run;carrier identifiers/status are synthetic and no actual gateway/call/notification is made |

No Boot-wide component scan,production resource/config file or existing service
is loaded. Tomcat is stopped/destroyed in finally;new private temporary folders
are retained. Owned Mongo startup/loopback/PID/hash/nonce controls remain required.

## Windows launcher failure—not business-test failure

InitialR1 passed22 guards and43 entry cases,including both combined wire cases.
The combined135 selection then failed before test launch because the exact
selection alone is8,526 characters and Windows mvn.cmd hit its batch-line limit.
The failed orchestration/owned-child receipts and console error are retained.
This is not135 failed or passing business cases.

A harmless same-length synthetic property with -v reproduced batch exit1 and
succeeded via the same vendor Maven3.9.16 Java launcher. The QA script now uses
that entry point directly only for long owned-Mongo commands,with the same exact
arguments/control/flags. No wildcard,subset,skip or filter substitution.
Custom Maven JVM/CLI configuration causes a closed failure for review rather
than being silently discarded;command length is bounded below the OS limit.
Detected/rejected sources are MAVEN_OPTS,MAVEN_ARGS,.mvn/jvm.config and
.mvn/maven.config. JAVA_HOME chooses the existing JDK;ordinary JDK-managed
environment behavior remains inherited as with the batch launcher. This is not
a claim that all Maven/global settings have been audited or rewritten.
Default/short/native guards retain their original Maven path.
The long-command probe is startup evidence,not business-test coverage.

## Verification ledger

| Check | Current status |
|---|---|
| R1 guards22 and focused43 | Passed |
| R1 combined135 | Launcher failed before tests;not coverage |
| R2 guards22,focused43,first135 | Passed |
| R2 second135 |135 tests,0 assertion failures,1 fixture error;retained as failed,not coverage proof for this run |
| R3 guards22 and focused43 | Passed; zero failures, errors or skips |
| R3 combined135, twice | Passed; 326.949 and 279.236 seconds; zero failures, errors or skips |
| Full default |14,510 cases/451 suites passed;zero failures/errors/skips/stale reports;18:16:00 IST |
| Package | BUILD SUCCESS;all914 application entries unchanged versus spec79 |
| Delivery/backups | Six tested paths delivered18:18:06 IST;12 originals backed up;all1,221 scoped hashes match |

The class now has391 @Test methods:389 prior+two new wire methods. The exact
selection135=92 previously verified+41 prior unexecuted+two new passed twice.
Native execution coverage is135/391 distinct methods,leaving256 unexecuted.
Repeated135 means270 method-runs,not270 distinct methods.22 guard cases and
parameterized default-suite case counts are separate units;do not add them.
The final method-inventory and selected-case JSON files must map actual source
names/lines and fresh terminal XML. A stale prior report cannot prove a new run.

The collector verified all135 selected names against the terminal XML and the
391-method source inventory. It wrote native-booking-entry-method-inventory-
20261118.json and native-booking-entry-selected-cases-20261118.json in this audit
folder. Eight owned Mongo attempts are recorded: six PASSED,two FAILED,all with
owned-process shutdown verified. The failures are not omitted from the evidence.

## Local host sleep correlated with one fixture timeout

R2's second full run failed in BeforeEach newDatabase/createCollection before
bookingCommitPartlyAcceptedQueueDoesNotStartASecondCall entered its body. Failed
case elapsed299.5 seconds. Windows Power-Troubleshooter reports sleep17:42:58.3267
and wake17:48:11.1121;the retained timing receipt contains those limited power
events. This is strong environment correlation,not proof of a production issue.
The XML/logs remain FAILED. No driver timeout,assertion or case was weakened.
R3 repeats the exact same1,221 source/tool hashes from fresh replicas.

The external QA wrapper uses a dedicated-thread temporary system-idle request,
only on verified AC power with battery saver off. It clears the request when
the QA phase ends,AC is lost,battery saver activates or35 minutes elapse. It does
not edit a power plan,keep the display unlocked/on or request away mode. Manual
sleep remains possible. Focused/full receipts must confirm acquisition/release;
this helper is not part of the Java project/package or production configuration.
References:[Microsoft execution-state API](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-setthreadexecutionstate),
[system power status](https://learn.microsoft.com/en-us/windows/win32/api/winbase/ns-winbase-system_power_status).

## Rerun,delivery and rollback boundaries

Use OWNED_MONGO_QA.md with -Group entry (43),wire (2),intake (41) or all (135) and fresh
qa-* build/log paths under USERPROFILE/vedicmeet-build/runs. Use JDK17,the pinned
portable Mongo8.0.38,Maven3.9.16 and existing offline repository. Guard-only runs
do not start Mongo/Docker;the full unselected datastore profile still needs Docker.
Do not invoke it while Docker is to remain stopped.

Application input bytes and all914 non-directory BOOT-INF/classes entries must
match spec79. Baseline JAR SHA256:
0B6918FAA9235DB39C36E66BD045B2B10B98DD945D7C12550CFEFC48700BA6E9.
The outer ZIP timestamp/hash need not match;actual local/prod YAML,test helpers
and test-only dependencies must not be packaged. Back up originals,guard shared
source/docs against drift,copy only verified paths and compare the full scoped
source manifest before recording delivery. No Git-state changes or legacy edits.

Rollback here is file restoration after checking for later user edits,not live
financial recovery. No production enablement or ownership transfer is performed.
Remaining gates include256 unexecuted native methods,real
Redis/workers,full Node/Java HTTP/socket/mobile/auth contracts,actual TEST providers,
authority/privacy/financial/admin/mixed-writer review,shared namespace/index/counter
preflight,HA/unknown commits,100-user load/soak,restore,canary/cutover and human
release sign-off. The new wire cases do not certify those.

## Frozen inputs and evidence

The1,221 scoped source/tool/pom inputs remained unchanged throughout final R3.
Digest:0721C842892FBABB23B5DEB6346181ADE1C5BCB8236D7887CDE7EC70EC8E2A1D.
Only five scoped files differ from spec79:the native business test,the owned
selection helper/guard test and two QA scripts. The guide is a sixth delivered
path outside that scoped manifest. No src/main,src/test or pom.xml change.

Verified package SHA256:
9587C990070B1A24EFD3FCFD5CECAF400188CB5AE0260651FDCFA44DCB887D00.
All914 uncompressed application-entry hashes match spec79;the archive itself
need not match because ZIP metadata may differ. No actual local/prod YAML,
native test helpers or test-only libraries were packaged.

Machine evidence,relative to USERPROFILE/vedicmeet-build/runs:

- native-booking-entry-focused-r3-process-20261118.json
- native-booking-entry-full-r3-process-20261118.json
- native-booking-entry-pre-delivery-evidence-20261118.json
- native-booking-entry-idle-focused-r3-20261118.json
- native-booking-entry-idle-full-r3-20261118.json

Final audit receipt:[native-booking-entry-verification-20261118.json](native-booking-entry-verification-20261118.json).
Delivery/backup details must come from the guarded transfer receipt,not a planned
file count. Release status remains NOT_CERTIFIED / NO-GO after delivery.

Guarded delivery receipt:native-booking-entry-delivery-20261118.json under the
external runs folder. Original backup folder:
USERPROFILE/vedicmeet-build/delivery-backups/native-booking-entry-20261118-f58efe3539.
All12 backup hashes were checked before transfer; six tracking documents are
updated separately and their final hashes belong in the terminal audit receipt.
Restoration requires checking for later user edits; no automatic rollback or
production data operation is authorized by this backup.
