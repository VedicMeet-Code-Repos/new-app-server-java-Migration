# Consultant mobile wallet overview — spec67, 17 November 2026

Status: initial red reproduced4failures/5tests; corrected focused run passed187
tests. Full CLEAN frozen verification passed12,060tests/424suites with zero
failures/errors/skips at15:31:54 IST (9m11s). All1,161inputs/path set stayed stable.
Native compile-only succeeded at15:34:36 IST (53.944s);344written methods,0executed.
Merged after the shared builds stopped, at15:58–16:00 IST. All12 delivered
code/test/generator/resource files match the verified copy; the two generated
resources were regenerated offline from the pinned Node method. Wallet
implementation code changed, but no financial data, ledger entries, provider
settings, gateway routing, legacy source or production activation changed.
Full migration remains NOT_CERTIFIED / NO-GO. Docker must stay stopped.

## Source and flow

Cached origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1:
consultant app wallet screen → GET /api/v1/cons/wallet → consultant authentication
→ consultant-validators.js walletSchema:384 → consultant-service.js wallet:3080
→ wallet_transactions aggregates + consultant ranking + master PG/TDS settings
→ HTTP200 {code,success,message,result}. This is NOT the admin wallet function in
the similarly named consultant.js. No Redis timer, wallet write or notification
belongs to this read flow. Java is /v2/v1/cons/wallet.

## Confirmed mismatches / implementation specification

- Preserve all returned numeric balances/earnings without extra decimal rounding.
  Node only uses toFixed(2) at the PG and TDS stages; those two fields are strings.
  Subtotal/payable keep source binary-double subtraction, including negative values.
- Preserve PG/TDS truthy fallbacks: numeric zero/false/null use defaults, string
  zero does not. Do not replace JS binary rounding with display-decimal rounding.
- Preserve query order: lifetime, rolling-seven-day, selected-period earnings,
  selected-period available balance, global ranking; when absent from ranking,
  perform the source own-consultant fallback query. A positive but inactive/
  unranked consultant has null ranking, not zero. No/zero/negative transactions
  give zero ranking. Source $toDouble errors must not silently become zero.
- Capture the source moment-timezone time once. Calendar windows are IST, week
  is current ISO Monday-to-Monday; rolling weekly earnings keep the exact time.
  Named future months refer to the previous year. Echo the original filter value
  in the service result; do not invent the weekly alias or lowercase inputs.
- Restore actual walletSchema validation: filterBy is a required case-sensitive
  enum. Validate body + query with query precedence; decrypt truthy reqData for
  validation only, as Node does. The handler still uses original query values.
  Preserve HTTP400/code400/error:false/result:[] for Joi failures, HTTP500/code500/
  error:true/result:[] for validation exceptions, and HTTP200/code500/result:null
  for handler failures. Authenticate before validation; use the actor's ID.
- Preserve the existing successful envelope/message. Do not expose another
  consultant's ledger or add write paths, indexes, retries or provider calls.

## Planned coverage (actual execution receipts below)

Generate golden observations by executing only the actual pinned wallet method
and walletSchema with cached Mongoose8.9.3/Joi17.13.3/moment-timezone. Stub aggregate
responses and clock; record every query pipeline. Never bootstrap Node, read real
configuration, or connect to a database. Goldens prove source transformations,
not Mongo execution. Include calendar/year/leap boundaries, each filter, ranked/
unranked/empty/negative cases, numeric rates versus string zero, binary-rounding
edges, fractional balances, duplicate/malformed query fields and encrypted input.

Add full HTTP envelope checks and native Mongo read tests (compiled only while
Docker stays stopped). Preserve the latest recording/LiveKit edits and prior
availability fix in the tested snapshot. Any correction to an older Java-only
expectation must be justified by the new actual-source oracle, not weakened to
hide a Java defect. Read-only rollback is reverting this increment; financial
data repair is not part of this work.

## Initial evidence (not a final pass)

The isolated current-source copy contains1,153inputs. Whole-source before/after
hashes and copied bytes matched at15:00:18 IST,including the latest recording/
LiveKit/IST edits and spec66 availability fix. Actual pinned wallet method SHA256:
`bd22527abfa8e746404de95e87ba3023c22366a1ce1fa41df22fbafbe3763b1b`.
Offline generator produced128method observations,30Joi observations and6pipeline
templates. It imports cached reference libraries but never application modules,
real configuration or database clients. These are source-transform observations,
not executed Mongo aggregation or HTTP-vs-Node integration results.

Current-source means the local shared checkout captured against the explicitly
cached Node ref,not a fresh fetch or a claim about the currently deployed server.

Initial regression receipt: `maven-consultant-wallet-red-20261117.log`, BUILD
FAILURE at15:09:06 IST,3m12s;5tests,4failures,0errors/0skips. Reproduced42.675→42.68,
null→zero ranking,missing fallback query,and missing-filter HTTP200 instead of400.
The numeric-zero rate regression already passed and remains as a guard. No test
was changed to hide any of those four failures.

One older Java-only helper test assumed `weekly` meant `week` and renamed unknown
filters to `today`. Actual pinned Node does neither; walletSchema rejects weekly,
and a direct service call echoes it while using today's dates. The helper is now
source-backed,its old assertions corrected rather than removed;128goldens and
real-Joi observations independently enforce that behavior. HTTP still invokes
only the mapped validated method; its old three-argument Java helper remains an
unmapped compatibility entry point for pre-existing isolated tests.

Focused receipts: the first fixed-code run stopped at test compilation because a
new assertion incorrectly treated this project's String role constants as an
enum. Only the test's array type was corrected; authorization expectation stayed
consultant-only. `maven-consultant-wallet-focused2-20261117.log` then passed187tests,
0failures/errors/skips at15:20:20 IST,1m54s. All128method/pipeline observations and
30Joi observations passed,alongside the original five regressions and HTTP checks.

The final source also removes obsolete unused overview helpers and adds an
explicit HTTP `month` rejection check. Clean full-run baseline15:22:33 IST:
1,161inputs/path set,manifest SHA256
`2BBCA2C308AF3C39F25F33A9955504BA4FC0640EC6DDF520CC14FCF943EF95EE`.
The full run's actual receipt and after-manifest must still be checked.
The187-test focused pass predates those final edits;only the full final receipt
can verify the resulting snapshot. No native execution or financial sign-off is
implied by any local/mock test result.

Final default receipt: `maven-consultant-wallet-verified-20261117.log`, BUILD
SUCCESS at15:31:54 IST,9m11s;12,060passed,0failures/errors/skips,424suites.588main/
436default-test Java files compiled. Before/after manifest is identical:
`2BBCA2C308AF3C39F25F33A9955504BA4FC0640EC6DDF520CC14FCF943EF95EE`.
Native profile now contains344written methods,including4new read tests for exact
precision/null ranking,active ranking lookup,IST boundary,and malformed stored
coins. `maven-consultant-wallet-native-compile-20261117.log` is BUILD SUCCESS at
15:34:36 IST,53.944s;zero native methods executed. Another shared full Maven build
was observed at15:37:53 IST (PID44676),so no implementation merge was attempted
while it remained active. Receipt:consultant-wallet-overview-verification-20261117.json.

## Caller and related-surface review

Cached consultant app origin/production3f52b3b39bab6ed44c84fb33d78667feafa1057d:
`src/screens/HomeScreen/wallet.js:223` builds the URL from
`src/constants/Networking.ts:82`. It maps UI weekly→API week,so rejecting literal
weekly does not remove that normal app flow. Its monthly→month branch conflicts
with the pinned Node enum; named month tokens are supported,but month is not.
Do not silently invent a backend alias or change the mobile repository. Verify
whether that UI branch is reachable and coordinate a separate client correction.

The frozen source preserves the eight latest recording/wallet-timezone/LiveKit
edits and spec66. This does not sign off recording privacy/provider behavior:
Node's unscoped recording-ID updates and swallowed provider failures are explicitly
retained there under existing disabled gates. Review the adapter's full SDK egress
request/file-output serialization,room authority and real S3 delivery separately.
Wallet-history and payout-history remain separate source-parity review targets.

This overview remains read-only and preserves the source's multiple sequential
aggregates,including independent period-earning and available-balance reads. It
is not a query-performance or atomic-read-snapshot optimization. Native query/
index/load evidence is still needed; do not claim this fixes DB capacity issues.

## Guarded delivery and later combined-source boundary

The shared Maven processes44676,38768 and27076 all terminated before delivery.
The original three wallet inputs still matched their reviewed base hashes. The
9-file Java/test patch and generator were applied only during the quiet window;
the6source query templates and158output/validation observations were regenerated
without application startup. A trailing blank line in the generator was removed
so all12files are byte-identical, not merely semantically similar.

Shared source has continued to receive separate changes. At16:02:45 IST it had
1164packaging-safe inputs versus1161in the spec67 snapshot:21changed inputs and
3new test files. They were preserved, not overwritten or certified by the older
12060-test pass. A separate spec68 combined snapshot has incorporated those24
paths with stable before/after shared-source hashes and is being fully tested.
Until that run completes and delivery is compared again, whole-current-tree
verification remains outstanding. This does not invalidate the narrower wallet
increment receipt or authorize financial/provider/native execution.
