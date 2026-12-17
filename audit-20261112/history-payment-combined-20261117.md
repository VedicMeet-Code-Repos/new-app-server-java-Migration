# History reads and recharge persistence/handoff — combined verification

Work began 17 November 2026. Final local receipt: **12,514 default tests passed
across 438 suites; 351 native methods compiled, ZERO executed; JAR packaged and
inspected**. All 22 increment files were delivered at 00:04:57 IST on 18 November;
all 1183 verification input paths/hashes then matched the tested copy exactly.
The ten replaced files have recoverable backups. No activation, Git or legacy
change, and no production, financial, native-datastore or provider sign-off.
Full migration remains NOT_CERTIFIED / NO-GO. Earlier attempts below are history.
Machine-readable current receipt: history-payment-verification-20261117.json.

## Scoped changes (verification history follows)

History (10 files): consultant wallet/payout read service, scoped HTTP contracts,
pure calculation/date/query plan, source fixtures/generator and regression/HTTP/
native tests. Shared overview numeric coercion now uses the exact ECMAScript
whitespace set rather than ASCII-only trimming. No balance/ledger/payout mutation.

Payment (12 files): separate initial/final persistence and response projections;
restore best-effort PhonePe tracking; retain callback/idempotency/wallet-credit
logic. Initial snapshot coins/gst fields are schema-cast Strings; recharge/GST
numbers, defaults and virtual id follow the actual Mongoose model. Final stored
paidAmount/coins/baseAmount are numeric BSON and retry flags receive source
defaults. Encrypted order response remains the original pre-Mongoose projection,
including the source numeric provider timestamp quirk. No backfill or live data write.

PhonePe tracking is NOT confirmation or wallet-credit proof. It is a one-shot,
10-second best-effort sidecar handoff after successful initiation; lookup/transport
failure cannot replace the successful initiation envelope. The existing migration
write, payment-service and PhonePe gates must ALL be enabled before any lookup or
handoff. They remain default-off. Configuration uses existing MICRO_SERVICE_URL;
missing/unsafe values fail closed and non-fatally. No retry or endpoint default,
TLS bypass, PII/token/downstream-text logging is added.

Transport security is an intentional compatibility boundary: Java keeps normal
TLS verification and rejects non-loopback plain HTTP, userinfo, query or fragment
configuration. The legacy permissive agent must not be silently replicated.
Validate the TEST sidecar TLS/configuration before enabling the handoff. Caller
request/response and best-effort behavior remain source-compatible.

Main review added actual-source PhonePe cases for Unicode numeric whitespace,
arrays and a NUL prefix. These preserve JavaScript parseFloat coercion instead of
Java String.valueOf/ASCII-control trimming. Nonfinite values become JSON null,
not invalid JSON or an exception that changes the initiation result.

## Source evidence

Pinned cached Node origin/production:
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1` (independently checked; not a deployed or
freshly fetched assertion). Cached consultant app:
`3f52b3b39bab6ed44c84fb33d78667feafa1057d`.

- History reference: 298 actual method/callback observations (261 wallet,
  37 payout), with typed rows, fixed clocks, exact ordered queries, model/hash
  provenance and actual cached Mongoose collection binding. No Express/auth or
  native Mongo execution is implied.
- Recharge reference: actual pinned fragments and cached Mongoose 8.9.3 schemas
  over synthetic inputs: 16 successful initial schema cases, five exact limit
  errors, one final BSON-versus-plain response case, ten PhonePe callback cases.
  BSON codec round-trip verifies the
  persisted type boundary; the reference bypasses authority/HTTP/model seams
  explicitly, not production services. Existing independent authority tests remain.
- No .env, Node _constant, Firebase/APNs credential, production URI/password,
  real gateway or shared datastore was used.

## Prior isolated receipts (not the combined full result)

History snapshot:
`C:/Users/tiwaris5/vedicmeet-build/snapshots/consultant-wallet-history-20261117-1635`.
Initial red: 8 tests, 7 failures, 1 product error (invented INVALID_MONTH).
Corrected pre-review focused: 417 passed at 16:54:50 IST. Expanded review-focused:
**505 passed, zero failures/errors/skips**, 17:03:55 IST, 2m28s. Its 1176 inputs
were frozen before that invocation; manifest
`41D94E7EF222DB4856992792AC46742F344C4F86C19FE4DA2CCB2935302B332B`.
The earlier native compile succeeded with 348 written methods and zero execution;
it predates the whitespace change and is not current combined-native proof.

Recharge snapshot:
`C:/Users/tiwaris5/vedicmeet-build/snapshots/recharge-persistence-20261117-1645`.
Corrected red: 8 assertion failures/8 tests; the earlier mock setup issue remains
separately recorded. Exact focused: **182 passed across 15 suites**, zero failures,
errors/skips, 17:03:34 IST, 1m38s. 1177 input before/after hashes matched. Main's
three extra tracking cases were added afterwards and need the combined result.
The 12-file receipt was verified before overlay; no whole older snapshot replaced
the current combined source. See recharge-persistence-exact-green-20261117-1645-c61a.log.

## Combined source boundary and run

Current shared Java was copied at 17:58:11 IST with identical before/copy/after
hashes: 1171 src/tools/pom inputs,
`83C47B51584CB5DD58B6C36D7894008D940640B8F1997EDD82BC5AF5935D5AFA`.
Only actual application-local.yml/application-prod.yml were excluded as packaging
does; all security/secret-named tests were retained. No .git or root .env copied.

History diffs were reviewed against that current base; all six payment modified
base hashes and six addition hashes matched the isolated receipt. Overlaid only
10 history + 12 payment paths, preserving unrelated source. Extra tracking source
cases/coercion fix were then applied to the combined copy, before Maven started.

Frozen combined copy:
`C:/Users/tiwaris5/vedicmeet-build/snapshots/consultation-history-payment-combined-20261117-1705`.
1183 inputs, 18:01:45 IST,
`D0FF3CBC990817F0685A464E38EC535E5A55CAE427788DC8B44E0CA00077486A`.
Digest is SHA256 of PowerShell Sort-Object ordered relative-path|uppercase-file-
SHA256 lines joined with LF, no trailing LF. Build output is outside the source:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-history-payment-combined-20261117`.

`maven-history-payment-combined-20261117.log` ran through the safe offline runner
with CLEAN and no test selector: **12,500 tests, 1 failure, zero errors/skips**,
finished 18:14:02 IST, elapsed 12m10s. The sole failure was unchanged
BookingResponseServletTest: publication was not entered within its existing
10-second deadline. The HTTP-future outcome is not captured by that failure,
so no network, timeout or converter root cause is asserted. An unchanged isolated
rerun is required; no deadline or response-order assertion has been weakened.
All 1183 input paths/hashes were independently re-read after Maven exited and
matched the frozen D0FF3CBC... manifest exactly. No combined pass or delivery is claimed.

Post-run source review found further payment-init cases requiring exact checks:
exclusive GST on 50.25 (source rounds 9.045 to 9.04), numeric versus String zero
GST, missing/zero commission while independent bonus settings remain present,
and String/numeric isGstInclusive. Seven actual pinned-method/Mongoose cases were
added to the original seven, without altering their inputs or expected arithmetic.
The payment reference now contains 14 initial schema cases, one final BSON case
and ten PhonePe callback cases. A focused red run also reruns the servlet test
unchanged. The tested payment fixture must be copied byte-for-byte on delivery,
not regenerated: actual Mongoose assigns nondeterministic nested ObjectIds.

Focused red at 18:22:56 IST: 16 tests, five assertion failures, two product errors,
zero skips. BookingResponseServletTest passed unchanged (12.46s including startup)
and all of its original deadlines/response assertions remained intact. The earlier
full-run failure is retained and its root cause remains unproven, not called fixed.
Payment failures reproduced exclusive 9.04 versus 9.05 GST, numeric-zero fallback,
commission-guarded metadata and String/numeric inclusive-setting ClassCastExceptions.
One of the five assertion failures was a test-comparison defect: Jackson IntegerNode
0 versus DoubleNode 0.0 despite identical JSON numeric value. The comparison now
canonicalizes exact decimal numeric values only, without epsilon or rounding;
String/Number, BSON numeric checks, field presence and coin arithmetic assertions
are preserved. No cent-level difference is tolerated.

The reference was further expanded to 16 successful initial cases and five exact
limit errors, plus the unchanged final BSON and ten handoff cases. Numeric zero
limits use source defaults while String zero remains truthy. Java's existing
validation-before-delete transaction boundary is deliberately retained: invalid
input must not destroy the previous snapshot merely to replicate Node's destructive
pre-validation deletion. This is an explicit safety exception, not claimed full
side-effect parity. No payment confirmation or wallet-credit path is changed.

Second focused red, 18:26:45 IST, 2m01s: 22 payment-boundary tests,
five failures and three product errors, zero skips. The exact-decimal comparison
had removed the JSON 0/0.0 false positive before this run. This independently
confirmed the numeric-zero maximum rejection and numeric-zero minimum admission
defects as well as the tax/metadata/type defects. Original arithmetic assertions
were not removed. The source-derived error messages remain exact.

The isolated production fix now uses source truthiness for limit/tax fallbacks,
source nullish-then-truthy inclusive selection, independent raw bonus settings,
commission-guarded tax metadata, and binary-double toFixed(2)-equivalent rounding
for the bounded recharge money path. No human financial approval is implied.
A combined focused rerun covers both history and payment plus the unchanged
servlet response-order test. Nothing is merged into shared Java at this checkpoint.

Focused combined result: **391 passed, zero failures/errors/skips**, 18:30:51 IST,
3m27s. Both main and all 450 default-test source files were freshly recompiled.
The input manifest captured after launch and rechecked after exit matched across
all 1183 paths: 5EF1773CA3758DBBAD3F32ECDA2A07A915DCE5FDF4B271FD06DDFC78E36060EE.
The unchanged servlet test passed again (11.89s including startup). This does not
retroactively explain or erase its earlier full-run failure.

Three native payment methods were then added: exact initial schema/GST persistence,
rollback of snapshot replacement on encryption failure, and final numeric BSON
versus the original encrypted response projection. They use only isolated Mongo
and synthetic gateway/crypto adapters. They have NOT run. Together with the four
history methods, the native suite now has 351 written methods awaiting compilation.

Final full-default invocation has no test selector and uses the unchanged freshly
compiled main/default-test outputs. Native-only source additions do not affect
that default compilation; the native profile will be separately compiled with
tests explicitly skipped after the default run. Frozen before-run manifest at
18:32:24 IST: 1183 inputs,
57355C2A5DBF7BBD6CA07D52268F53AAC68260E4757CFFB517286500BD1CA655.
See maven-history-payment-final-default-20261117.log. Result/delivery are pending.

That final invocation did NOT finish: at 23:52:58 IST its known Maven/test PIDs
were absent, the log stopped at the first test class without a result, and no
new test reports beyond the earlier focused run existed. It is INTERRUPTED,
not passed/failed product verification. Read-only process inventory found no
surviving Maven/Surefire process; there was no duplicate restart of a live handle.
All 1183 input paths/hashes still matched the frozen 57355C2A... manifest at
23:53:26 IST. A persistent hidden local launcher restarted the same full-default
scope at 23:54:02 IST, with its own terminal receipt and log:
maven-history-payment-final-default-retry-20261117.log. Docker stayed stopped.

## Final local verification (17 November, late evening)

Full default **BUILD SUCCESS at 23:58:23 IST**, 4m10s: **12,514 tests across
438 suites, zero failures/errors/skips**. All 438 XML reports were newer than
this invocation; no stale focused reports were counted. The Maven terminal log,
XML totals and persistent launcher's exit-zero receipt agree. No test selector.

All 1183 input paths/hashes matched before and after the full invocation:
57355C2A5DBF7BBD6CA07D52268F53AAC68260E4757CFFB517286500BD1CA655.
Main/default-test classes came from the unchanged fresh compilation in the
preceding focused run, as explicitly logged by Maven; this final invocation is
not described as another CLEAN rebuild. The previously failed unchanged servlet
test passed in this full run. Its earlier failure remains recorded; no unproven
host/network root cause or claimed code repair is substituted for that evidence.

Native profile **test-compile BUILD SUCCESS at 23:59:56 IST**, 32.635s:
**351 written methods, ZERO executed**. Command was -Pdatastore-it -DskipTests
test-compile; it never invoked Surefire or started Docker/containers/datastores.
No datastore pass, rollback proof or provider execution is inferred from compilation.

Packaging is a separate step with tests explicitly skipped only AFTER the full
default pass; it is not a second test result. First attempt had an unquoted
PowerShell dotted-property argument; corrected offline retry lacked the cached
JAR plugin. Neither is an application/test failure. An isolated settings file
then resolved public Maven Central packaging artifacts only, without editing or
importing user/global Maven credentials. Package BUILD SUCCESS: 18 November
00:02:28 IST, 33.725s (maven-history-payment-package3-20261117.log).

JAR SHA256: 97ADED2174C282B79BBDFF12216EB3B6A73AE00B7262FE741BEEA3EFD61E75ED.
Inspected 1235 entries: required history/tracking/order classes present, packaged
application.yml hash identical to the tested source, no actual local/prod profile,
.env, .p8, test class or Testcontainers library found by the targeted archive checks.
The archive was not deployed or started with any real environment/configuration.

## Delivery and reviewer handover (18 November)

22 paths copied mechanically from the verified copy: ten replacements and twelve
new files. Whole shared base (1171 inputs, 83C47B51...) was unchanged at the guard;
no Maven/Surefire process was live during delivery. Each overlap/new path was
checked before copying. Existing files were backed up under
`C:/Users/tiwaris5/vedicmeet-build/delivery-backups/history-payment-20261118-0003`.
No files were deleted; restore those copies for the ten originals if review
rejects the increment, and separately review the twelve added paths. No Git reset
or automated destructive rollback was run.

Delivered 00:04:57 IST. All 1183 shared input files/path set matched the frozen
57355C2A... digest at 00:05:03 IST: no changed, added or removed input relative to
the tested copy. Source/model fixtures were copied byte-for-byte, not regenerated.
Exact changed-path list and machine-readable gates are in the JSON receipt.

Reviewer focus: wallet/payout history is read-only; initial/final model-versus-
response type boundaries and GST stages are source-backed; PhonePe handoff is
gated best-effort tracking only; no callback/wallet-credit/idempotency policy was
changed. Confirm the documented safety/TLS exceptions before approving ownership.
Legacy files and Git state were not changed. Cached Node production ref was
rechecked as 735a12d...; this is not a fresh fetch/deployed-SHA assertion.

To rerun locally from new-app-server-java, use the existing safe runner:
`./tools/run-consultation-qa.ps1 -Offline` (optionally supply a unique absolute
qa-* BuildDirectory below USERPROFILE/vedicmeet-build/runs and absolute LogFile).
It forces synthetic configuration and disabled execution. Do not start from real
.env/local/prod configuration. Native execution remains NOT_RUN by user choice;
neither service startup with real dependencies nor TEST/provider/load sign-off
can be inferred from these commands. See the recording adapter gap report for
the next safe offline verification surface.

Procedure used: recheck the input hashes/path set, compile native tests without
executing, package without importing real configuration, inspect the archive,
then deliver only while builds are idle and overlap bases still match.

## Release boundary

Docker stayed stopped. Read-only host discovery found no ready MongoDB/Redis
runtime on PATH or installed WSL distribution; no engine, distro, installation,
database or substitute service was started. FFmpeg was not on PATH either; native
codec/S3 behavior remains unproven. This is not a global software-inventory claim.

Real isolated Mongo/Redis behavior, sidecar/provider delivery and valid TLS,
Node-versus-Java full HTTP/socket comparison, native mobile callback authority,
runtime timezone alignment, load/soak, restore/rollback and financial/owner approval
remain gates. No execution or ownership setting changed. Full migration remains
**NOT_CERTIFIED / NO-GO** until the complete objective is actually proven.
