# Consultant wallet-history and payout-history parity — spec69

17 November 2026. Implementation and tests are in an isolated copy. The pre-review
version passed 417 focused tests. Two further review findings are corrected and an
expanded reference is being tested; no passing-current-full-suite, native execution, merge, financial
or release approval is claimed here. Docker remains stopped by user decision.

## Scope and authoritative flow

Cached Node `origin/production` is independently checked as
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`; no fresh-fetch or deployed-SHA claim.
Cached consultant app is `3f52b3b39bab6ed44c84fb33d78667feafa1057d`.

- `src/screens/HomeScreen/wallet.js:468` calls payout history; lines483and504
  fetch monthly history and then `?month=<selected YYYY-MM>` day-wise history.
  `src/constants/Networking.ts:93–94` supplies the endpoint paths.
- GET `/api/v1/cons/wallet-history` → consultant auth → actual authenticated
  callback → `consultant-service.js:3468 walletHistory(user, req.query)` → master
  rates then typed wallet ledger read → seven-month and optional daily summaries.
- GET `/api/v1/cons/payout-history` → consultant auth → inline router callback →
  consultant payouts read → six-calendar-month lower bound and instant ordering.
- Both routes retain HTTP200 success/failure envelopes. Catch result is `{}`, not
  null. No Joi validation, merged-body substitution or reqData decryption exists
  on these two Node routes. Java paths use `/v2/v1/cons/...`.

These are reads. No wallet balance, ledger, payout, Redis billing clock, job,
notification, provider or media mutation belongs to this flow. No new index,
transaction or read-snapshot consistency guarantee is introduced.

## Confirmed defects and implemented behavior

1. Preserve strict numeric transaction types, exact `wallet_refund` credit and
   `payout` debit checks, then the source's lowercased earnings buckets/modes.
   Fractional types must not become credits/debits by Java int truncation.
2. Count only JavaScript-truthy order IDs and preserve string/Set behavior.
3. Preserve `Number(coins) || 0`, truthy rate fallback and binary-double fixed
   decimal ladder. String "0" rates are not numeric-zero fallback. History fee
   fields are numbers, unlike the separate overview's fee strings.
4. Capture time once; use IST for wallet months/day grouping. The optional month
   follows source split/parseInt behavior, including valid leading components,
   malformed scalar empty day lists and non-string source errors. Unknown query
   keys cannot replace the authenticated actor or ledger role.
5. Preserve master-before-ledger read order and exact source BSON filters. No
   aggregation, extra read or financial write is invented.
6. Payout fallback uses truthiness, comparisons/sorting use full instants, future
   payouts retain source behavior, equal instants retain stable ordering and only
   the temporary `__sortableDate` is removed from response copies, not DB documents.
7. Payout calendar cutoff uses the runtime clock zone, like Node's native Date;
   wallet history remains explicitly IST. Deployments must align Node/Java runtime
   timezones before cutover. No deployment timezone was changed here.
8. Only history catches switch null result to the exact source empty object; all
   unrelated controller envelopes, wallet-overview code, money writes and default
   execution/ownership settings are preserved.

## Actual source reference, not a rewritten expected formula

`tools/generate-consultant-wallet-history-fixtures.cjs` executes only the pinned
method and two route callback bodies in Node VM contexts, with synthetic
typed rows/master and fixed clocks. Date/ID/nonfinite input markers preserve BSON
types. Output expectations are actual callback JSON, including errors/nulls; every
ordered read is captured. It does not bootstrap the Node application, import config/secrets, run
Express/auth middleware, open Mongo/Redis or contact a provider.

The expanded reference contains 298 observations: 261 wallet and 37 payout, covering month/IST/leap/year boundaries,
nullable/array/object/repeated-shape inputs, classification, coins/rates/order IDs,
master/read order, missing dates, fallback, UTC/IST payout windows, date forms,
within-day ordering, future rows and temporary-field removal. Independent review
found two source-verified whitespace mismatches outside the first 211 cases.
The expanded cases exercise all 25 ECMAScript whitespace/line-terminator characters
in rates, coins and month parsing, plus four nearby characters that must NOT be
trimmed. Shared overview numeric coercion uses the same exact set; earlier overview
tests remain in the focused selection. The 417-pass result predates this change.

Exact source SHA256:

- walletHistory method: `63f053c56b7af018fd856fb982b57ffc7be2a93879f264d28e91ff461601e152`
- wallet callback: `22382c5d2c03f715ddaa8ae68e88a5e260dfa50702f2fd74825a7dcf9eab8cb2`
- payout callback: `2c50987a1e2d0acb3e5deffdf12bab5d645a0c560957297979242de5a5a64429`

Actual pinned master/wallet/payout Mongoose schema modules are evaluated offline
over cached Mongoose8.9.3 to verify their physical collection bindings: `masters`,
`wallet_transactions`, `consultant-payouts`. Schema file hashes and version/clock
metadata are in the generated fixture. Java constants must match these names.
This is not verification of the actual production data/index inventory.

## Verification receipts and remaining gates

Baseline copied from current shared Java with matching before/after source hashes
at16:34:15 IST:1170inputs,
`538BC26C3E3C82B0C52902CD3EB424809E2CF4BE9A9BCA3B854AD5F7E0FE0D93`.
Only actual application-local.yml/application-prod.yml are excluded as packaging
does; resource/security tests are not broadly excluded. Snapshot:
`C:/Users/tiwaris5/vedicmeet-build/snapshots/consultant-wallet-history-20261117-1635`.

- Initial red: `maven-consultant-wallet-history-red-20261117.log`, BUILD FAILURE
  16:39:21 IST,2m40s;8tests,7failures,1error,0skips. The error was Java's invented
  INVALID_MONTH for a source-valid leading year/month, not a harness setup error.
- First focused: `maven-consultant-wallet-history-focused-20261117.log`, BUILD
  FAILURE16:51:49 IST,2m45s;417tests,0assertion failures,1mock-setup error,0skips.
  Restubbing into(any()) invoked its existing answer with null during setup;
  changed only that setup to doThrow().when().into(any()). No assertion weakened.
- Corrected pre-review focused: `maven-consultant-wallet-history-focused2-20261117.log`,
  BUILD SUCCESS at 16:54:50 IST, 1m22s; 417 passed, 0 failures/errors/skips. Includes 211
  actual callback/method observations plus provenance, 8 red regressions, 14 HTTP
  contracts and the unchanged overview/controller compatibility selections.
- Four new native history tests bring ConsultationDatastoreTest to 348 written
  @Test methods. Pre-whitespace-review compile-only
  `maven-consultant-wallet-history-native-compile-20261117.log` is BUILD SUCCESS
  16:57:02 IST,34.724s. Zero native methods executed; no engine/datastore substitute.
- Expanded focused retry is running as `maven-consultant-wallet-history-focused3-20261117.log`.
  Current source/full/native compilation will be revalidated after review; do not
  apply the earlier pass to the updated copy without that evidence.
- Actual Java MockMvc tests include role guards and production BSON/Jackson
  configuration, raw query shape, ignored body/encryption fields, empty-object
  errors and unchanged write-gate behavior. Principals are synthetic request
  attributes; this does not replace the separate real JWT-chain tests.
- A second isolated subtask is addressing independently confirmed payment
  tracking/persistence defects. Its code is not merged or certified by history
  tests; any combined copy needs explicit hash comparison and a complete suite.

Full Node-vs-Java HTTP/socket comparison, allowed isolated Mongo/Redis execution,
provider delivery, production-like load/soak, restore/rollback and financial/owner
approval remain outstanding. Date behavior is being checked against the explicit
fixture set; no claim of all possible JavaScript implementation-dependent freeform
Date.parse strings follows from it. Full migration remains **NOT_CERTIFIED / NO-GO**.

## Final combined receipt (18 November)

The expanded focused history result completed with 505 passing tests. The combined
history/payment verification later passed all 12,514 default tests across 438
suites, no failures/errors/skips, on a stable 1183-input copy. The current shared
inputs matched that copy exactly after guarded 22-file delivery at 00:04:57 IST.
Native 351 methods compiled, zero executed; four are the history additions and
three are payment persistence/rollback additions. Docker was not started.
See history-payment-combined-20261117.md and history-payment-verification-20261117.json
for failed/interrupted attempts, package inspection, exact hashes, backups, safety
exceptions and outstanding gates. Earlier RUNNING/not-merged entries are historical.
