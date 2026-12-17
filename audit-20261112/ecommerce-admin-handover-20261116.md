# Admin store catalog and listing — spec53

## Verification status

FINAL LOCAL: **10,451 tests passed**, zero failures/errors/skips, **365 suites**.
Clean build log: `maven-ecommerce-admin-final-20261116.log`, BUILD SUCCESS,
4m10s, finished 16-Nov-2026 18:19:19 IST. Build output:
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-admin-final-20261116`.
545 main / 374 default-test files compiled. No source/config/resource/fixture
edits after clean began at 18:15:06 IST.

98 new local tests: 71 actual isolated source contracts, 17 safety tests and
10 HTTP tests. Focused run passed 153 cases before the final three guard tests
were added; those passed in the full clean run. Focused evidence:
`maven-ecommerce-admin-focused-r7-20261116.log`, 1m37s, 18:13:46 IST.

The 243-method real-datastore class compiled, then Docker setup failed before
any test method: 0 executed, 1 setup error, 0 skips. Evidence:
`maven-ecommerce-admin-datastore-20261116.log`, 54.849s, 18:21:04 IST.
All 12 added native-Mongo cases are UNEXECUTED, not passed by mocks.
`verification-summary.json` records BLOCKED_DOCKER separately from local success.
No running Node/Java/provider/mobile/load/cutover result is inferred.
The full migration remains **NOT_CERTIFIED / NO-GO**.

Refreshed inventory: 740 Java mappings / 785 Node declarations, 415 immutable
source files, 69/69 consultation presence, 53 heuristic unmatched. These are
not a parity percentage or behaviorally verified endpoint count. Tracked and
staged legacy Node/payment-service/both mobile checks all remained unchanged.
All source execution gates remain OFF; production/provider/Git state untouched.

### Issues caught and corrected

Three initial compilation issues (pipeline parentheses, helper-name shadowing,
generic test-map inference) were corrected before successful execution.
The first 142-case execution found two missing null-reference fields in tracking;
Java was corrected. Expanded references exposed an artificial dirty-flag/save
artifact in synthetic population; that seam was corrected to a read-only
population and given positive controls. A subsequent real-source shape check
found a selected-field default missing in Java; Java was fixed, not the golden.
Review also fixed hydration reapplying setters, internal order projections
dropping financial fences, malformed-ID false success and service type bounds.
Dedicated regressions and the full clean suite cover those local corrections.
A fresh read-only documentation check led to explicit flags, bounds, source
defects and release/unknown-outcome handling; it is not human/code sign-off.

## What this pass implements

Cached Node `origin/production` at `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`
was reverified locally, not fetched or checked against a deployed server.
The source trace is admin UI -> admin authentication mount -> admin ecommerce
router/Joi validator -> ecommerce service normalizers -> native model writes,
list/population or per-order share settlement. Media calls use the existing
default-off S3 adapter; no consultation Redis billing clock is changed.

Java routes under `/v2/admin/ecommerce`:

- `GET /list`: category, product, banner, offer, coupon, review, order, tracking.
- `POST` and `PUT /category`, `/product`, `/banner`, `/offer`, `/coupon`, `/review`.
- `PUT /status`: those same six catalog types only.
- `DELETE /{type}/{id}`: those same six types; soft deletion, not record removal.

These are 15 distinct method/path contracts. JSON, multipart and form dispatch
share those contracts rather than counting as separate migrated APIs.
Existing `/order/cancel` is spec52 and is not replaced by generic status/delete.
Shipment create/AWB/pickup/sync, shipping webhooks and mobile event submission
are not implemented by this pass.

## Contracts and intentional source behavior

Normalizers preserve source reset-on-PUT behavior rather than inventing patch
semantics. Omitted normalized fields reset to the source defaults. Product and
review images are different: an update preserves existing images unless
`existingImages` is supplied or new files arrive; creation uses new uploads.
`images` takes precedence over `image`. Category/banner use one image. Native
object IDs and dates remain BSON, not JSON strings in MongoDB. Public `__v`
does not increment for source `findOneAndUpdate` catalog edits.

Create applies schema required/minimum/enum validation and defaults; update
casts values without silently enabling source-disabled update validators.
The source coupon normalizer emits `NO_CONSULTANT` for its general/default
scope, but the create schema rejects that enum. The same value can be persisted
by an update. This defect remains an explicit source contract requiring product
review; Java does not silently invent a replacement scope.

Handler business failures remain HTTP 200 with code 500. Joi failures retain
HTTP 400, `error:false` and `result:[]`; crypto-validation failures use its
HTTP 500 envelope. Missing updates return a successful `result:null`, not an
invented NOT_FOUND. Invalid Mongo identifiers fail rather than producing false
successful-null updates. Unknown internal database/transport errors are redacted.

Validation checks merged body/query/path input but does not replace the raw
handler body with Joi conversions or decrypted validation input. This source
quirk is preserved. GET body validation and JSON/form/multipart dispatch are
covered separately. Body-supplied admin/user IDs do not select authority.

## Financial and authorization protection

Order listing is not financially read-only: source share CREDIT, REVERSE and
RELEASE_HOLD branches execute through an admin-authorized Mongo transaction.
It does not impersonate a customer or weaken the public USER history method.
Native private financial version and credit generation stay in internal order
projections and are excluded from DTOs. Required ledger/notice failure aborts
the whole transition; errors defer settlement and return current native state.
No gateway refund, user-wallet refund or cancellation is added to generic CRUD.

Current ADMIN/SUB_ADMIN, revocation and token version are checked at HTTP entry;
writes and financial transactions fence native admin status/deletion/version
again. No new permission matrix is inferred from frontend-only rights. Catalog
normalizers cannot overwrite usage/reservation counters, financial fields,
private metadata or arbitrary collections. Single native updates and Mongo
transactions serialize coupon edits with coupon reservations.

Required unique slug/code indexes include soft-deleted rows. Startup admission
rejects absent, sparse or partial unique constraints. No production index DDL
was run. Query/index explain plans and real concurrency still need TEST evidence.

## Read, population and media details

Ordinary lists preserve source filters, sorting, totals, selected references,
nested order item/coupon populations and schema virtuals. Hydration must not
reapply write-time trim/lowercase setters. Populated selected fields receive
their own defaults without exposing the excluded remainder of the document.
References to inactive/deleted catalog rows are still populated as in Node.

Tracking uses the source group/count pipeline and retrieves the whole matching
user/device group's history, not only the events matching the initial search.
Lean events/reference documents do not acquire hydration defaults or virtuals.
Schema projections, selected references and recursive credential-key removal
protect private data; this is an explicit security difference, not unrestricted
raw-document parity.

Protected limits: page size 500, offset 10 million, search 256 characters,
5-second native query limits, 10,000 events per group, 20 product/review uploads,
one category/banner image, plus the existing media byte/pixel safeguards.
Excess histories fail explicitly; they are not silently truncated.

Uploads occur outside Mongo transactions. Known keys and failures enter
`JAVA_MEDIA_RECONCILIATION` for reference review; no objects are blindly deleted
after an uncertain commit. A timed-out PUT can leave an unknown key requiring
S3 inventory review. Catalog creation has no public idempotency key in Node;
only known-abort internal retries share a creation ID and uploaded keys.
After unknown commit, inspect native records before client resubmission.
The legacy error envelope returns no public creation/correlation ID. There is
no automated resolver: backend/on-call must investigate native records, unique
slug/code where available, time/input and media references. Non-unique creates
remain an operational ambiguity, not an exactly-once guarantee or permission
for blind retries. A missing media-review write escalates to manual S3/native
reference investigation; the API still fails and no cleanup is claimed.

## Implementation and test map

- `EcommerceAdminController`: source route/messages/envelopes, transport formats,
  current admin authority and validation input composition.
- `EcommerceAdminValidation`: pinned actual Joi schema constructs, not coercing
  the handler's body; safe validation failures.
- `EcommerceAdminPlan`: source normalizers, type/query bounds and tracking pipeline.
- `EcommerceAdminModels`: pinned schema-owned native creation/update/hydration,
  public DTOs, selected-path defaults and virtuals.
- `EcommerceAdminStore`: guarded transactions, explicit namespaces, unique-index
  admission, batched reference queries, tracking and trusted share transition.
- `EcommerceAdminService`: ownership, upload orchestration, known-abort retry,
  unknown-outcome handling, admin share orchestration and population.
- Pinned model/Joi descriptors and Node fixture generator; application defaults
  and the isolated QA runner retain the new gates OFF.
- `NodeAdminStoreContractTest`, `EcommerceAdminSafetyTest`,
  `EcommerceAdminHttpTest`, and the extended `ConsultationDatastoreTest`.

The generator executes actual pinned routes, Joi, normalizers, Mongoose schemas
and update casts. Its database, population, aggregation and media are synthetic
seams, not live Node/Mongo/provider execution. Positive population controls are
explicit; the synthetic population clears artificial dirty flags just as a real
population read must not create a save. Source goldens are not manually rewritten
to match Java. Mockito seams do not prove rollback, rounding or concurrency.

## Running verification and release/rollback

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-admin-review-local `
  -LogFile audit-20261112/maven-admin-review-local.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-admin-review-local `
  -LogFile audit-20261112/maven-admin-review-local-datastores.log
```

Use a new dedicated output/log name for fresh evidence. The runner supplies only
local test overrides and never imports the project's secrets or production URI.
The datastore profile needs a working local Docker engine; it must not be
replaced by H2 or a production connection to obtain a green result.

New flags: `ECOMMERCE_ADMIN_ENABLED=false`,
`ECOMMERCE_ADMIN_REVIEW_APPROVED=false`; exact owner
`VEDICMEET_OWNERSHIP_ECOMMERCE_ADMIN` defaults blank, must equal `java`.
Global write and existing reviewed order/checkout/wallet/cart ownership also
apply, including GET listing. Media has its own gate. Flags do not stop Node.

Before any activation: verify the TEST native database profile, real Node/Java
HTTP/mobile contracts, S3/provider sandboxes, query/load/soak, opening financial
evidence, all overlapping writers and human QA/finance/product approval.
Drain/fence the whole overlapping order concern before routing ownership.
Rollback must reconcile pending financial commands, notices and ambiguous media;
never delete ledgers, reset balances or issue refunds as a routing rollback.
None of this pass activates production or constitutes human sign-off.
