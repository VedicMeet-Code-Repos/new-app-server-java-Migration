# Support-bot migration handover — 14 November 2026

## Outcome / scope

Implemented the eight missing mobile support API surfaces against cached Node
production **735a12d3fe1001453d4e97cc58448fa77a7cd2f1**. Deployed revision and live
data/provider state were not verified. Ticket writes remain independently OFF.
This is a migration increment, not full-repository completion or release approval.

Inspected end-to-end: user app CustomerSupport/customerSupportAPI.js -> support
router/authorization/Joi -> SupportService and five support-check modules -> Mongo
collections/Redis catalog -> screenshot S3, admin tracking and chat support thread.
No legacy Node, git state, production database or provider was changed.

## Routes and contracts

All paths below start `/v2/v1/support` in Java, `/api/v1/support` in Node.

| Method/path | Implemented behavior |
|---|---|
| GET /bot/categories | Active role/language main categories; source result envelope |
| GET /bot/subcategories | Main-category filter; source real HTTP400 on missing category |
| GET /bot/queries | Source selected fields and optional whitespace-subcategory semantics |
| GET /bot/recent-consultations | Latest five owned waitlists, source requested-minute display, consultant/media enrichment and rawItem |
| GET /bot/recent-payments | Latest five owned wallet ledger rows; source amount/reason/status labels |
| GET /catalog | Sorted/grouped role/language catalog, literal-UTF8 MD5 version, ETag and empty HTTP304 |
| POST /queries/{queryCode}/check | Static FAQ or whitelisted check, input selection, timeout/error escalation and templates |
| POST /bot/raise-ticket | JSON/form/multipart ticket, owned record links, optional screenshot, dedupe, admin tracking and support thread |

JWT user/consultant authorization applies to every surface. Actor IDs never come
from body/query userId. Ticket creation needs both global migration writes and
`SUPPORT_BOT_TICKET_ENABLED=false` (default). Read-only checks do not acquire
permission to settle calls, refund wallets, allocate offers or contact gateways.

## Checks migrated

- Duration: seven-day eligibility, source rounded/ceiled minute comparison,
  duration/fee/charge/offer/disconnect summaries. Does NOT execute a refund.
- History: owned consultation, persisted duration/amount/status and consultant;
  no dispute-window rejection.
- Payment: five owned recharge transactions; pending/completed/failed/unknown
  source status interpretation. Does NOT verify with PSP or credit a wallet.
- Refund: owned session and request-form refund evidence, then legacy own-ledger
  fallback/review state. **The source ledger fallback is not session-specific**;
  preserve it as advisory behavior, never treat it as financial authorization.
- Offers: active/used state, rule and variant labels/usage. No allocation or spend.

## File-by-file review

| Files under src/main/java/com/vedicmeet/appserver | Responsibility |
|---|---|
| support/SupportBotController.java, SupportBotValidation.java | Route/auth/body/envelope/ETag compatibility and specific write gate |
| support/SupportBotStore.java | Read-only Mongo port with bounded command deadlines |
| support/SupportBotCatalogService.java | Role/lang filters, grouping/hash, Redis cache and weak ETag matching |
| support/SupportBotReadsService.java, SupportBotValues.java | Recent-record display, source coercion/rounding, dates and media paths |
| support/SupportBotQueryService.java | Whitelist/remapping, whole-body input semantics, result templates and escalation |
| support/SupportBotChecks.java, SupportCheckExecutor.java | All registry aliases/five real check families, bounded five-second execution pool |
| support/SupportBotTicketService.java | Actor binding, owned associations, schema context/defaults, upload and best-effort post-commit effects |
| support/SupportBotTicketStore.java | Transactional open-ticket claim/counter, old-ticket adoption, terminal-ticket replacement, upload review record |
| config/AppConstants.java, WebConfig.java | Explicit collection names and exposing ETag to browser clients |
| application.yml, .env.example, QA runner | Default-OFF ticket gate and explicit display environment; no secret introduced |

Six new test classes cover HTTP, isolation, source-function parity, Joi parity,
ticket behavior and actual bounded executor/deadline behavior. DualPrefixRoutingTest checks exact app-called registration.
Four datastore-profile methods cover real claim contention, closed-ticket rejoin,
transaction rollback and the call-mode owner-filter leak. Missing Docker does not
make those successful tests.

## Deliberate corrections / migration risks

1. **Owner-filter bug:** Node call-selection object spread overwrites the owner
   `$or`. Java uses `$and` so another account's call cannot appear as an option.
2. **Role isolation:** Node queryCode lookup omits userType. Java binds user/cons
   catalogs/checks to the authenticated role; verify/backfill old catalog rows in
   TEST before routing, not through production writes from this workspace.
3. **Language cache bug:** old bot cache keys omit language and persist forever.
   Java bot keys include role/lang and expire after an hour. Catalog's existing
   role/lang payload remains compatible. Review admin invalidation/cache ownership.
4. **Locale assumption:** source omitted-locale dates depend on process settings.
   The first fixture run inherited this PC's en-IN locale. Reproducible fixtures
   now explicitly pin en-US/UTC; Java settings are configurable. This is not a
   claim that today's deployed Node uses those settings. TEST must establish it.
5. **Actual output defects fixed during tests:** Sept versus Sep, literal-emoji
   catalog hashing, nested Mongoose snapshot casts/defaults and required-null Joi
   messages. Assertions/source expectations were retained. Two test-double
   restubbing errors were corrected with Mockito doReturn/doThrow.
6. **Ticket concurrency/ownership:** private Mongo claims prevent duplicate Java
   bot admission. Node writers do not participate. Exclusive bot ownership and
   coordination of all older #QUERY_ writers are release gates. The atomic bot
   counter alone is NOT global ticket-number uniqueness.
7. **External effects:** admin tracking/chat are best effort after commit, like
   Node. No claim of atomic HTTP/S3 effects, background recovery or completed
   provider delivery is made. Unknown commit and orphan review need an operator
   procedure; no automatic object deletion or blind ambiguous-commit retry.
8. **Input/error differences are explicit:** associated records now require
   ownership; infrastructure errors are generic; Java consistently executes
   decrypted reqData instead of Node's validator-only decrypted copy. Inspected
   mobile bot sends ordinary fields. Nested form/root-body/MIME differences and
   any alternate encrypted clients still need a running HTTP comparison.

## Verification record

- First compilation/context/HTTP slice: **18 passed**, zero failures/errors/skips.
- Source comparisons initially failed on display-locale/date/hash differences;
  corrected implementation and made fixture environment explicit, not host-dependent.
- Next slice passed all 261 check/catalog/recent comparisons and all Mongoose
  candidate-shape comparisons; four required-null Joi mismatches were then fixed.
- Intermediate clean builds passed 9,074 and 9,075 tests; their logs are retained.
- **FINAL clean build: 9,079 passed, zero failures/errors/skips, 291 suites**,
  `maven-support-bot-verified-20261114.log`, BUILD SUCCESS. Includes direct deadline,
  interrupt/shutdown and absent-Content-Type authentication checks.
- Real datastore profile: **102 methods compiled, ZERO executed**. Docker setup
  failed before test methods (one setup error, zero skips),
  `maven-support-bot-datastore-final-20261114.log`. No datastore atomicity proof is
  inferred from unit mocks or transaction annotations.
- Static inventory: **704 Java mappings / 785 Node declarations**, not a behavioral
  completion percentage. Full parity remains NOT_CERTIFIED / NO-GO.
- Source oracle: **94 check/engine scenarios, six catalogs, 67 recent-record
  scenarios, seven Mongoose samples and 139 Joi cases**, with stubbed external
  dependencies. No running Node server or Mongo/provider integration is implied.

Safe rerun from Java root, using only synthetic process-scoped settings. Oracle
regeneration is optional: fixtures are included; the generator needs isolated
cached Mongoose 8.9.3/Joi 17.13.3 under NODE_REFERENCE_MODULES or the documented
local node-reference dependency directory. Maven tests do not require Node:

```powershell
node tools/generate-support-bot-fixtures.cjs
./tools/run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-support-bot-20261114 `
  -LogFile audit-20261112/maven-support-bot-verified-20261114.log
./tools/run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-support-bot-20261114 `
  -LogFile audit-20261112/maven-support-bot-datastore-final-20261114.log
```

## TEST activation / rollback

Do not enable from this handover. First prove replica-set transactions and claim
contention, role/language data mapping, current Node locale/timezone, exact mobile
HTTP/auth/form contracts, TEST S3 upload/reconciliation, admin entry tracking and
valid-TLS chat thread creation. Drain Node bot writers before Java admission.
Retain wallet/payment backups; none are changed by this feature.

Rollback stops new admission, drains/reconciles committed ticket work and restores
the reviewed previous owner. Flag OFF does not delete a ticket, undo an upload or
repair a missing support thread. Do not replay unknown provider/commit outcomes
or delete private claims/legacy ticket history as a shortcut.

The original full migration objective remains open: other payment confirmation
channels, ACK timing/transport, alternative webhooks/ecommerce/OTA, actual Node/
Java/mobile/provider/datastore proofs, 100-user load/soak and controlled cutover.
