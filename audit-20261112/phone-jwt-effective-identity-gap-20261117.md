# HTTP account identity for legacy phone JWTs — spec68

17 November 2026. Latest status: the8-file fix is merged and matches its verified
copy. Full local default suite12112passed/428suites; native344compiled/0executed.
Later13changed/5added shared inputs remain unverified. No production or financial
release approval. The discovery, red runs and intermediate pending states below
are retained chronologically; the final delivery section supersedes them.

The older static inventory calls manual coupon apply unmapped,but current
OfferController.java:215 DOES map it. Do not add a duplicate route. A different
confirmed identity gap needs a focused regression:

- Cached Node735a12d consultant/user JWTs may carry phone/phonePrefix/role without
  _id. Node middleware resolves the Mongo account and handlers use req.user._id.
- AuthPrincipal.java captures getId only from the JWT _id claim at construction.
- JwtAuthFilter.java constructs that principal from decoded claims,not the DB.
- RoleInterceptor validates loadForHttp and stores AUTH_DOCUMENT_ATTR,but does not
  hydrate/replace the principal;CurrentUserArgumentResolver returns it unchanged.
- OfferController.applyCoupon passes principal.getId into applyManualCoupon.
  GalleryController also consumes principal.getId. Thus a valid legacy phone-only
  token can pass account validation but still provide null to these handler paths.

Original discovery plan (subsequently completed):write a real HTTP-chain regression over a signed synthetic phone-only JWT,
fake account lookup and enabled test-only write interceptor;assert canonical DB
actor ID is passed without real coupon/media writes. Check user and consultant
roles,email identities,stale/conflicting signed IDs,admin/sub-admin paths,revocation
and raw-claims preservation. A possible design is a separate immutable resolved
account identity at the HTTP argument boundary;do not mutate the JWT/signed claims
or let request-body/query IDs supply identity. Review exact Node middleware first.
Socket identity resolution must be checked separately,not changed incidentally.

This is not evidence that the coupon service or all getId consumers are fully
parity-verified. Existing execution/ownership controls remain unchanged and OFF.
No public maintenance callback or production credential is needed for this test.

## Spec68 source observation and intended change

At 15:55 IST the cached Node middleware was executed in a VM with synthetic
decoded claims and stubbed AuthCache/Sentry/model dependencies. No tokenizer,
configuration file, application bootstrap, real JWT, datastore or provider was
loaded. The source SHA is `735a12d3fe1001453d4e97cc58448fa77a7cd2f1` and the exact
`utils/middle-wares.js` SHA-256 is
`6aa4007512960879ffc1d6ac5b80c4bf0f1b0cb7cfad084c3e0ac8a76ab28900`.

Six observed outcomes all called `next`, with HTTP status 200 and canonical
`req.user._id = 000000000000000000000001`: user middleware with a phone-only
user claim; shared authorization with a phone-only user claim; shared
authorization with a conflicting user claim `_id = ...0002`; consultant
middleware with phone-only consultant claims; shared consultant authorization;
and admin authorization with an ID-bearing admin claim. This establishes only
middleware handoff behavior, not Mongo queries, provider delivery or full Node
HTTP execution.

The proposed fix is confined to HTTP argument resolution: a separate immutable
effective account ID from the already validated request account document. Keep
the signed claims, role, phone, email, expiry, jti and token version unchanged.
Do not derive identity from body/query parameters, add lookup queries, change
header precedence, bypass account/revocation/version checks or affect socket
authentication. Optional/public routes without a validated document retain
their existing raw-JWT behavior. A malformed trusted document must never make a
conflicting signed ID win.

The isolated snapshot is
`C:/Users/tiwaris5/vedicmeet-build/snapshots/phone-jwt-identity-20261117-1550`.
It starts from the complete spec67 frozen source (1161 inputs) and adds a real
MockMvc/JWT/role/write-gate/argument-resolver/controller regression. Its account
lookup and money/upload services are mocked. Red run is in progress; no passing
test or implementation is claimed yet. The shared project remains untouched
while a separate shared-project Maven process is active.

## Red, fix, review and verification receipts

- Red: `maven-phone-jwt-identity-red-20261117.log`, BUILD FAILURE15:55:47 IST,
  2m51s;23cases,12failures,0errors/skips. The observed service arguments are null
  for phone/email-only tokens or the stale signed ID instead of the resolved ID.
- Implementation in the isolated copy: two production classes only,
  `AuthPrincipal` and `CurrentUserArgumentResolver`. The immutable identity copy
  keeps the existing signed-claims map unchanged (not a new deep-immutability
  guarantee). No new account lookup, request/SecurityContext replacement,
  socket change, token format, authorization envelope or flag change.
- First focused: `maven-phone-jwt-identity-focused-20261117.log`, BUILD SUCCESS
  16:00:14 IST,2m41s;45passed,0failures/errors/skips. Includes27new cases and the
  existing auth/socket/offer/gallery selections. This predates the final additions.
- Independent read-only code review found no blocking implementation issue.
  It requested genuine jti-less legacy-token coverage, socket non-regression,
  the other coupon read consumers and copy-aware matching in one existing HTTP
  test fixture. These were added without changing production equality or reducing
  assertions. The fixture now matches canonical ID, role and the original claims.
- Expanded new identity suite has32cases. Genuine legacy tokens use an independent
  synthetic HS256 encoding without Java sign(), jti or _id. This is not a real
  customer token or provider test. Sockets retain raw-token ID behavior.
- First combined clean attempt failed testCompile16:05:53 IST,2m30s: the new
  analytics mock returned Map instead of the declared List. Corrected to List;
  no assertion or production code was weakened. No tests executed in that attempt.
- Before final clean retry:1165inputs,16:06:48 IST,
  `2C1686C242DD39DC9D76F50F786E2E2212442279CD81D6152FF9FB19987DB329`.
  Hash algorithm: SHA256 of PowerShell Sort-Object ordered relative-path|uppercase
  file-SHA256 lines, joined with LF and no trailing LF. All src/tools/pom inputs
  are included; actual application-local.yml/application-prod.yml remain excluded
  as with packaging. Security tests are not excluded by name.
- The retry `maven-phone-jwt-identity-verified2-20261117.log` is in progress.
  No final pass, shared-tree delivery or native execution is claimed yet.

The combined copy incorporated24later shared paths at16:02:45 IST with matching
before/after shared manifest
`EBB255F819E74FAA6508EC9DF1A02D1C75A0A6EE82177F903F037B6EB98F805C`.
Keep subsequent shared changes separate from that fixed verification boundary.
The six exact Node VM results are saved in phone-jwt-node-observations-20261117.json.
Full migration, financial and release sign-off remain NOT_CERTIFIED / NO-GO.

## Combined-run findings and retained negative coverage

The clean combined run finished16:14:19 IST in7m22s: **12110tests,4failures,
0errors/skips,428suites**. The1165input manifest before/after was identical
(`2C1686...DB329`). All32new identity cases and all9consultant session-extras
HTTP cases passed; this was still a failed full run, not a certificate.

Three failures were old admin HTTP fixtures stubbing `isRevoked(admin)` by
reference. Protected handlers now receive a different principal with the same
signed token identity. Admin/cancel/shipment fixture stubs now match the same
claims-map identity and admin role; every false-success/denial assertion and
no-business-service assertion is retained. No production authorization change
was made to accommodate mocks. Two further tests exercise the REAL
TokenRevocationService and AuthUserService.tokenVersionValid over a derived
principal, including exact jti/TTL cache writes and changed-version rejection.

The fourth failure was a stale AppCallsValidationParityTest expected enum after
the separately preserved Explore/report port. Actual pinned Node Joi schema
`utils/validators/mobile/explore-validators.js`, SHA256
`7539ff3cf61734bc7013d8122fab760258e668a7247f803e747b9149f8b1b4ae`, was executed
offline. Its actual invalid-action message includes `report`; report without
reason returns `"reason" is required`; report with reason Spam validates.
The test now requires that exact complete enum and both report branches rather
than removing the invalid-input assertion or reverting correct production code.

Final identity suite now has34written cases. Total delivery expands to8files:
two production classes, the new identity test, four copy-aware HTTP fixtures and
the source-corrected AppCalls validation test. The latest focused retry is
running; full suite will be repeated unchanged afterwards. Before that retry:
1165inputs,16:16:06 IST,
`944539C9AADBF0BF71F3AA206754CF17F142BD68B0D3D26A3F88A01FB96F1C62`.
Main source is unchanged since the last clean compilation; changed test sources
are recompiled. Do not call the pending retry a clean-build pass before evidence.

Focused follow-up `maven-phone-jwt-identity-focused2-20261117.log` finished
16:18:03 IST in1m47s: **86passed,0failures/errors/skips**, including all34identity
cases and all previously failing fixture families. The complete default suite is
now rerunning as `maven-phone-jwt-identity-verified3-20261117.log`; same frozen
source, no `-Dtest`, no changed assertions between focused and full. Main classes
are reused from the clean compilation and all changed tests were recompiled.
The pending full run must still pass before guarded delivery. No native execution,
flag change, shared-provider traffic or financial approval follows from86passes.

## Final frozen-source verification (subsequently delivered)

`maven-phone-jwt-identity-verified3-20261117.log`: **BUILD SUCCESS16:22:57 IST,
4m30s;12112tests passed,0failures/errors/skips,428suites**. All1165inputs and paths
were unchanged before/after; SHA256
`944539C9AADBF0BF71F3AA206754CF17F142BD68B0D3D26A3F88A01FB96F1C62`,
independently checked16:23:45 IST. Surefire XML totals agree with Maven. This
includes the unchanged resource/secret safety tests and all combined default
tests, not a selected subset. Final compilation reused the unchanged main
classes from the clean build and the fresh full test compilation; it is not
represented as a second clean main-source compilation.

Native profile `-Pdatastore-it -DskipTests test-compile`: **BUILD SUCCESS16:24:41
IST,48.766s;344written methods compiled,0executed**. No Surefire native execution,
Docker start, provider call, shared or production datastore substitution occurred.
The five legacy repositories' tracked/staged diff exits were all zero16:22–16:23
IST. Existing compile/deprecation/duplicate-JSON warnings are not claimed fixed.

Code delivery is still guarded by the separate shared-project Maven process
PID43304, started16:20:09 IST. Do not mutate its source while it runs. When quiet,
verify all7existing file base hashes and the new identity-test path, apply the
8-file increment and compare every delivered byte and the whole current input set.
The frozen pass alone does not certify later shared edits or enable a route.

## Guarded delivery and senior-review handover

Merged **16:27:10 IST**, only after shared Maven43304 terminated and a fresh process
sweep found no shared build. All7existing base Git-blob hashes were unchanged and
the new test path was absent. The8-file patch applied atomically; **8of8files were
byte-identical** to the verified copy at16:27:37 IST. No legacy repository, Git
state, activation flag, production routing, financial data or provider setting
was changed by this increment.

Whole-source comparison16:27:44 IST: frozen1165inputs versus shared1170, with
**13changed inputs and5new files**, no removals. These later consultant/order,
media/transcoder, payment-client/order, user-wallet and config/runner changes
were preserved. Exact paths are in phone-jwt-identity-verification-20261117.json.
They are NOT certified by this frozen pass; review and test a new stable combined
snapshot before any current-tree or release claim. A previously delivered
spec67controller also differs now; its old byte-match receipt remains historical.

What was broken: protected handlers could receive null or stale JWT_id despite a
correctly resolved account. What changed: an HTTP-only identity copy from the
verified document; raw claims and authorization semantics are unchanged. No new
index, schema write, wallet formula, refund rule, provider call or transaction is
introduced. One existing consultant HTTP fixture, three admin revocation fixtures
and the exact source-backed Explore validation expectation were corrected; all
denial/validation assertions were retained and extended.34new identity cases,
86focused tests and12112complete local tests passed;344native methods only compiled.

Repeat the safe local default suite using `tools/run-consultation-qa.ps1 -Offline`
with fresh absolute `-BuildDirectory` under `C:/Users/tiwaris5/vedicmeet-build/runs`
and absolute `-LogFile` under the audit folder. This runner uses synthetic secrets,
closed loopback datastore addresses and default-OFF execution settings. Do not
start the ordinary Java service with real environment files as a substitute for
native testing. Docker stays stopped; TEST Mongo/Redis/provider/socket comparison,
load/soak, restore/rollback and financial/owner approval remain outstanding.

Rollback this increment by reverting only these8reviewed changes in the normal
user-controlled review workflow, preserving other writers' edits. No data rollback
is needed because this increment did not write business data or enable traffic.
Next bounded code review is wallet-history/payout-history; its source differences
and red-test plan are in wallet-history-followup-20261117.md. Full migration,
financial and production release remain **NOT_CERTIFIED / NO-GO**.
