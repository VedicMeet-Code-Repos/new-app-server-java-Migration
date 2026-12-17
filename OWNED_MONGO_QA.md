# Owned Windows MongoDB verification (spec81)

This is an explicitly selected local QA mode, not a production configuration and
not a replacement for the complete MongoDB + Redis datastore suite. Docker stays
stopped. No existing database, service, shared data, provider, Git state, gateway,
execution flag or production owner is changed.

## What this mode checks

The reviewed `all` selection contains 324 methods in `ConsultationDatastoreTest`:
135 previously executed methods plus189 additional methods. The retained focused
groups cover cancellations/refunds,offers,payments,booking,call persistence,
intake/admission/publication and two combined HTTP/Mongo cases. The additional
selection extends the Mongo-only checks across existing consultation,content,
admin,ecommerce,shipping and rollback scenarios. Group names are not full feature
certification;the exact method inventory and terminal execution receipts determine
what ran. Selection alone is not evidence of execution.
They execute real MongoDB reads, writes, replica-set transactions and the existing
assertions. There is no Redis emulator; Redis-dependent methods are not selected.
Twenty-three separate guard cases check selection, existing @Test method identity and process/control-file safety
without connecting to a database.

The full class has391 business test methods. Current partition:324 selected and67
excluded methods that still require Redis or the full datastore environment.
Spec81's two exact324-case runs passed;the final terminal receipt below also
records the default/package and guarded-delivery verification.
Historical spec80 passed135 twice with256 unexecuted;that is not current324-case
proof. Repeating324 is not648 distinct cases or a functional-parity percentage.

## Portable dependency: no installer or Docker

Only the live Mongo-only mode requires this portable binary; guard-only and
default local tests do not. The optional mode uses MongoDB Community 8.0.38 for Windows x86_64, extracted
outside the repository into:

`USERPROFILE/vedicmeet-build/tools/mongodb-8.0.38/bin/mongod.exe`.

Archive: `https://fastdl.mongodb.org/windows/mongodb-windows-x86_64-8.0.38.zip`.
Detached signature: the same URL plus `.sig`.
Release public key: `https://pgp.mongodb.com/server-8.0.asc`.
Official installation/package-verification documentation:

- https://www.mongodb.com/docs/v8.0/tutorial/install-mongodb-on-windows-zip/
- https://www.mongodb.com/docs/v8.0/tutorial/verify-mongodb-packages/

Vendor-published checksum at the archive URL plus `.sha256`, independently
matched to the locally calculated archive SHA256:
`85147AE32F9BB9A2E5A0A3875B0FFCC4423AB7A49BC4F75CB4BBC9811883D3DE`.

Extracted executable SHA256 (also pinned in both guards):
`33F04B3C295BA02D39683507C39132A27D38D2D19E5D0711971F3CB2569BCA68`.

The executable reports **NotSigned** under Windows Authenticode. Its archive's
detached PGP signature was verified against the TLS-published MongoDB 8.0 release
key, fingerprint `4B0752C1BCA238C0B4EE14DC41DE058A4E7DCA05`, in a separate QA
keyring. This is not a Windows-signing or personal web-of-trust assertion. No OS
policy, security product, global trust store, service, firewall or PATH changes.
If local security blocks the executable, stop; do not bypass it. The runner does
not download, install, upgrade or start any pre-existing server automatically.

## Run in PowerShell from the Java project root

Use an absolute local `qa-*` build directory directly inside the user's
`vedicmeet-build/runs` folder. Use a new log path for each evidence run.

```powershell
# Pure safety guards only. Datastores selects native test sources; this exact
# class does not initialize Testcontainers or contact/start Docker.
./tools/run-consultation-qa.ps1 -Datastores -Test OwnedMongoTestInstanceTest `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-native-local" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/owned-guards-local.log" -Offline

# Real Mongo-only cases. Groups: all (324), payments (37), adversarial (6),
# cancellation (5), offers (5), consume (10), coordination (10), activation (4).
# booking (12), lifecycle (13), consultation (25=booking+lifecycle).
# intake (41), wire (2), entry (43=intake+wire).
# supplement (189 additional), review (17 focused regressions/origin checks).
# activation is the first four coordination cases. supplement excludes the135 prior cases.
./tools/run-owned-mongo-qa.ps1 -Group all `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-native-local" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/owned-mongo-local.log" -Offline

# Full default local suite, still mock-isolated and not native datastore proof.
./tools/run-consultation-qa.ps1 `
  -BuildDirectory "$env:USERPROFILE/vedicmeet-build/runs/qa-native-local" `
  -LogFile "$env:USERPROFILE/vedicmeet-build/runs/default-local.log" -Offline
```

`-Offline` requires the existing Maven dependency cache (not re-audited by this
increment). Missing Maven dependencies must fail visibly. The portable binary
is required only for `run-owned-mongo-qa.ps1`, not for guard/default commands.
The full, unselected `-Datastores` command
still needs Docker; do not invoke that command while Docker is to remain stopped.

## Success checks and exact selected methods

Successful cleanup is NOT proof of successful tests. For each live run require
ALL of the following:

- Maven log ends in `BUILD SUCCESS`, with zero failures, errors and skipped tests.
- The exact test count equals the selected group: all324, payments37, adversarial6,
  cancellation5, offers5, consume10, coordination10, activation4, booking12,
  lifecycle13,consultation25,intake41,wire2,entry43,supplement189 or review17. A partial or
  missing selection is not a passed group.
- In `BuildDirectory/native-mongo-<nonce>/run-receipt.json`, `Status` is `PASSED`,
  `Methods` equals that group count, and `Selection` contains the exact reviewed
  method names. A failed run may ALSO have `OwnedProcessStopped:true`.
- `OwnedProcessStopped:true` separately proves owned-child cleanup. Check this
  even when Maven fails. No receipt or interrupted log means unverified, not pass.

Guard-only success is separate: the exact OwnedMongoTestInstanceTest run reports
23 cases with zero failures/errors/skips; it does not create a live-run receipt.
Default-suite results are also separate, not proof the native group ran.

Exact group method names are the literal arrays `$cancel`, `$offers`, `$payments`,
`$adversarial`, `$consume`, `$coordination`, `$booking`, `$lifecycle`,
`$intake`,`$wire`,`$supplement` and `$review`
in `tools/run-owned-mongo-qa.ps1`; their union must match
`OwnedMongoTestInstance.METHODS` in the native test helper. This avoids maintaining
a second stale selection list in this guide. Each live receipt records the actual
`Selection`, and the final audit's `native-expanded-selected-cases-20261119.json`
lists the executed methods. Use those exact names when reviewing method-level
coverage; group labels or process cleanup alone are insufficient.

## Safety boundary and cleanup

The runner verifies the exact executable hash, launches its own hidden child on
an ephemeral **127.0.0.1-only** listener, and checks the port belongs to that PID.
It creates a fresh nonce-named data directory and single-member replica set.
Java accepts neither a URI nor an existing database path: it checks control
schema, nonce, executable/path/hash, PID/start time, launch options, replica-set
name and single loopback member before initiating or writing, before each test
and before dropping each synthetic `audit_*` test database.

Only the reviewed allowlist's method names are allowed. Wildcards, omitted/unknown/
duplicate selections and unsafe/partial controls fail closed. `Clean`, Docker
mode and smoke startup cannot be combined with the live owned mode. The normal
profile remains unchanged; there is no skip-on-missing-Docker success.

Finally, the runner stops only its child after rechecking PID, start time and
executable identity. Under the chosen BuildDirectory, inspect
`native-mongo-<nonce>/run-receipt.json` for
`OwnedProcessStopped:true`. Data/log folders and dependency files are retained,
not deleted. This QA dependency occupies about 0.9 GB plus run artifacts. If the
PowerShell host is forcibly terminated, inspect `control.json` and
`run-receipt.json` in that same nonce directory and
process identity rather than stopping all MongoDB processes or deleting folders.

## Fixture correction exposed by native execution

The earlier manual-coupon case inserted a raw coupon with missing required
`validFrom`/`validTo`, missing Mongoose `usageLimit:null` default and invalid
`type:TEST`. It was not valid happy-path Node data. Production Java's aggregate
already matched Node and is unchanged. The corrected test first proves both
queries reject the incomplete raw row, then supplies source-valid fields and
retains all original pricing/mode/default/state/ledger assertions. It additionally
executes the actual captured Node pipeline from the existing pinned fixture on
the same MongoDB rows and compares results, including exact date boundaries,
expired/future rows, zero limit and available usage.

## Offer-consume verification boundary

The ten consume cases run the actual Java service against real MongoDB. A pinned
Node function plus its actual Mongoose schemas compile reference queries with
synthetic transports. Those compiled writes are independently replayed on native
reference collections in the same owned audit database. Tests compare response
values and persisted offer/coupon states, including limited/unlimited defaults,
variant changes, absent fields and first-consultation recharge exhaustion. Row
IDs and timestamp instants differ; foreign IDs, field presence and BSON dates are
checked. The unit query-shape tests also check actor-scoped marker reads and ODM
timestamps/default paths. Numeric query bounds normalize equal values, not fields.

Redis lock acquisition/release is mocked. These consume tests are service/storage
tests, not full HTTP/mobile journeys or native Redis/lease proof. The separate
coordination group below adds actual cross-writer transaction evidence.
No wallet/ledger mutation is expected or permitted in these test scenarios.
These consume-only cases do not prove activation rollback or cross-writer safety;
the separate coordination group below adds covered rollback/interleaving evidence.
Admin policy edits and mixed Node/Java writers remain release blockers. Passing
consume cases alone does not prove global coordination or complete migration parity.

## Cross-writer coordination boundary (spec78)

Ten cases exercise a per-user Java-only Mongo conflict document in
java_discount_write_fences. Actual Spring transaction proxies are required; a
boolean flag or unrelated/fake resource is not a valid transaction. Separate six
default guard/annotation cases exercise rejection and manager wiring; the source
query/response unit and synthetic-storage HTTP fixtures explicitly stub only this new dependency. Those
stubs are not native proof and never run in this native group.

Real server validators inject three activation/exhaustion failures. Tests require
the previous active discount and all other changed rows to survive unchanged.
The consume/manual interleaving uses a delegate acquired inside the active Mongo
session, not a raw collection cached before the transaction. Source compiled-query
tracing uses the same session-aware decoration. No legacy assertion is removed.

Other cases cover String/ObjectId canonical identity, malformed/exhausted counter
rejection, metadata/business rollback, separate-user parallel progress, and the
same actor fence across real reward/cancellation/settlement and impression/stale/
internal-consume writes. Real bonus and settlement wallet/ledger effects are
checked, including replay. The bonus extension collaborator remains mocked; no
Redis runtime, provider or mobile/HTTP/socket flow is invoked. Internal booking
consume remains unused by production booking; these tests do not enable it.

This is NOT a global policy lock: admin/influencer edits, eligibility quoted
outside the transaction, Node writers, namespace/index/ownership provisioning,
Atlas failover/unknown commit, full E2E and100-user load/soak still require review
and verification. The additive namespace has no TTL and is not a billing clock.
No production namespace/index is created by the QA runner. Production remains OFF.

## Payment verification boundary

The payment group checks confirmation/webhook financial claims, ledger/reward
failure rollback, reconciliation retry/terminal fencing, receipt numbering and
stale dispatch authority, and order-init/create schema/rounding. Six adversarial
methods add Paytm replay and proof rejection, changes during provider lookup,
payer/gateway/index admission, and Razorpay cross-channel/event-order races.
Paytm merchant comparison uses the real adapter with synthetic configuration;
only its status response is stubbed and its disabled/mock transport cannot issue
HTTP. Other provider results, coupon reward collaborators and external delivery
remain mocked. No credentials or provider accounts are used.

Razorpay webhook cases invoke the service directly, after the HTTP controller's
signature boundary. They do not test a real signed provider request. Direct Node
confirmation and webhook receipt side effects differ; tests preserve that rather
than assuming every winning confirmation creates an invoice. Concurrent losers
may encounter known aborted transaction conflicts; retries are checked explicitly.
This does not establish automatic request retry or unknown-commit recovery.

The required orderId unique index and synthetic approved invoice counter exist
only in owned test databases. Do not install an index or seed a counter on shared
data from this guide. Actual order deduplication/index review and a human-approved
legacy invoice-number handoff remain release gates. Native receipt tests do not
prove SMTP, PDF, S3, CleverTap, Meta delivery or real tax/invoice authority.

The source fixture captures the Node function's query, not a running Node HTTP
server. This does not certify deployed Node runtime, the full Node/Java contract
harness, Linux/Atlas HA, failover/unknown commit, Redis clocks/workers, external
providers, money ownership, mobile journeys or 100-user load/soak behavior.
No human financial or production sign-off is implied. Full migration: **NO-GO**.

## Booking and call-persistence scope (spec79)

The consultation25 group adds the existing booking12 and lifecycle13 tests,
without using Redis or altering the default Testcontainers path. It checks real
Mongo transactions, both-party booking claim fences, expiry/stale authority,
duplicate request and shared-queue behavior, changed quotes, rollback, ordinary/
carrier settlement replay, stale attempt rejection, pending records and terminal
receipts. Chat/push/continuation/timer collaborators remain mocked; full opening/
acceptance, billing clocks and delivery are not exercised by this selection.

The oneHundredOpenClaims test submits100 row-claim operations to12 worker threads
for one synthetic waitlist. This is not100 simultaneous users/calls, a full
HTTP/Socket.IO journey, a soak test or service capacity proof.

Use -Group booking, -Group lifecycle or -Group consultation for focused reruns.
Keep exact allowlist validation, no skip-on-unavailable behavior, fresh loopback
replica sets and owned-child cleanup. Default-suite passes remain separate from
native proof. No runtime gate, pricing/refund rule or production resource changes.

Historical spec79 result18 November2026: strengthened consultation25 passed and all92
passed twice;21 owned-process guard cases passed separately. Full default14,510
passed/451 suites,zero failures/errors/skips/stale reports. Package built;all914
application class/resource entries match spec78 byte-for-byte. Then-current native
coverage92/389 distinct methods;297 unexecuted. One interrupted earlier attempt
is retained as unverified with independently checked process/port absence, not
counted as a pass or successful runner cleanup. See
audit-20261112/native-consultation-verification-20261118.json and its detail report.
All execution/ownership gates remain unchanged. Full migration is NO-GO.

## Combined booking entry and real HTTP boundary (spec80)

intake41 uses real Mongo transactions and synthetic downstream responses;wire2
add own ephemeral127.0.0.1 Tomcat/MVC listeners, the actual booking controller,
the configured JSON/message converter, actual Mongo stores and the transactional
publication service. A blocking test bridge waits before invoking that service;
it does not replace publication with a success stub. The real HTTP/1.1 client
must finish the200 body while Mongo still holds the call;after release the
transaction either publishes receipt+call atomically or rolls back on validator121.
Authentication is injected synthetic principal/account resolution,chat is mocked,
and no real Redis/provider/mobile or running Node service is used. This is not
complete API/auth/Node-vs-Java/load certification.

Tomcat is stopped/destroyed in finally;its newly created vm-native-booking-wire-*
temporary directories are retained. No existing HTTP service is adopted. The
actual Redis-dependent scheduled-opening scenario remains outside this selection
and a separate guard asserts that exclusion.

The exact135-method selection is8,526 characters. Windows mvn.cmd rejects the
long command before running tests. Only for long owned-Mongo selections,the QA
script now launches the same vendor Maven classworlds entry point via java.exe
with the identical arguments and isolation overrides. No shortening,wildcard,
skipping or replacement filter. Ordinary/default/short commands stay unchanged.
If custom MAVEN_OPTS,MAVEN_ARGS or project .mvn JVM/CLI config exist,the long path
fails closed for review;do not blindly remove corporate/security settings.
The direct command is capped below the OS limit;it requires the normal Maven
distribution layout and existing JDK. No installer/global PATH/service change.

Spec80 native result,18 November2026:22 guards and entry43 passed; the exact135
selection passed twice,with zero failures/errors/skips in both runs. Five existing
failure cases require actual Mongo validator121; two new HTTP/Mongo cases passed.
The failed R1 long-command launch and failed R2 fixture-timeout attempt remain
recorded,not relabelled as passes. R3 used identical frozen inputs to R2.
An external temporary AC-only system-idle request supported the repeat run and
was released afterwards; it is not project or production configuration. Driver
timeouts and business assertions were not increased or removed. This verification
does not enable migration,providers,financial ownership or production release.

Final spec80 default run:14,510 cases across451 suites passed,zero failures,
errors,skips or stale reports (18 November2026,18:16:00 IST). Package built;
all914 application class/resource entries are byte-identical to spec79. The
two new cases are in the native profile,not added to the default-case total.
Full migration remains NOT_CERTIFIED / NO-GO. Detail and terminal receipt:
audit-20261112/native-booking-entry-parity-20261118.md and
audit-20261112/native-booking-entry-verification-20261118.json.

## Expanded verification and checkout repair boundary (spec81)

Current exact groups:all324=prior135+supplement189;review17 is a subset of all,
not17 extra methods. The retained original draft selected326;actual execution
exposed a real Redis read in expiredTimerWithOldWorkerTokenCannotDebitWallet.
The related timerExecutionWriteRollsBackTogetherWithMoneyWhenLedgerFails could
otherwise pass its broad exception assertion for the wrong reason. Both bodies
remain unchanged in the complete suite,but neither counts as Mongo-only proof.
The source partition guard checks the exact324 selected and67 excluded names
against all391 written methods. The parse-only dependency scan is triage,not
semantic safety or execution evidence. No Redis mock is inserted for this mode.

Three fixture repairs retain original business assertions:history lookup now
matches the real resolver's account-backed principal;the no-cart-creation case
starts without its own empty pre-created cart collection;shipping setup verifies
and clears its readiness call before checking operation-time non-interaction.
Eleven rollback cases now require actual Mongo validator121 provenance,including
all write errors in a bulk failure. Existing state/ledger checks are retained.

The broader run exposed two checkout defects,so this increment DOES change four
application classes. Completed online orders retain a private,transactionally
written completedGatewayOrderId after SDK-material redaction. Replay requires
the same financial binding,successful states and linked order identities;active,
tampered,unlinked or legacy commands without valid evidence remain fail-closed.
COD and online transaction retries yield with bounded jitter only after a known
abort;the five-attempt limit remains. Unknown commit outcomes are never replayed,
provider operations stay outside Mongo retry loops,and interruption preserves
the original failure. No public money/GST/coupon formula or response shape changes.
Ten default regression cases were added in two existing unit-test classes.

Retained red evidence includes R1's191-case run (3 failures,4 errors),the six-case
old-code binding reproduction (2 expected failures),and R2's focused online
WriteConflict failure. R3 failed during native setup before any business method;
its host suspend/resume correlation is recorded separately. R4 uses identical
frozen source,not a relaxed assertion or enlarged driver timeout. Its44 focused
default cases,23 guards and17 native review methods passed. Both combined324 runs
also passed,zero failures/errors/skips (564.803 and561.287 seconds). Full default
verification passed14,520 cases/451 suites with no failures,errors,skips or stale
reports. Package verification passed with914 application entries,910 unchanged
and only the four intended ecommerce classes changed. The terminal spec81 receipt
additionally records guarded delivery and final source hashes.

The external QA launcher uses a bounded AC-only system-idle request per stage,
released on completion or AC loss. It does not edit a power plan,keep the display
on,enable away mode or override manual sleep. Earlier battery runs retained normal
host sleep policy;their failures remain retained,not rewritten as passes.

Final detail and machine-readable terminal evidence:
audit-20261112/native-expanded-parity-20261119.md and
audit-20261112/native-expanded-verification-20261119.json. Those records must show
both exact324-case passes,14,520 default cases/451 suites,23 separate guards,
owned-child cleanup and reviewed package differences. Expected application
archive entries:914 total,910 unchanged and only four ecommerce classes changed.
No test helper or actual local/prod profile may ship. Full migration remains
NOT_CERTIFIED / NO-GO until Redis,complete contracts,actual TEST providers,
authority review,load/soak and human release gates are satisfied.
