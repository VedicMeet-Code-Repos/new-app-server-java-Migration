# E-commerce catalog and product-pricing migration handover

16 November 2026. **Catalog slice implemented; full e-commerce/migration NOT_CERTIFIED.**
No production, gateway, provider or money-processing activation occurred.

## Source discovery and full remaining scope

Cached Node origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1 and user
app a70b65fdb6ed8dd92293e4b95bc3da6326443c9b. These are not deployed-SHA proof.
StoreScreen/StoreAPI.js calls the live /v1/ecommerce family. The module is not
absent from this cached production version, despite older migration exclusions.

Flow: mobile Store/Product view -> StoreAPI.js -> /api/v1/ecommerce ->
optionalAuthorization -> EcommerceService.storefront/productDetail -> five Mongo
catalog collections + populated category -> model virtuals/platform/offer pricing
-> plaintext Node-style JSON. No Shopify/PSP/Shiprocket/S3 HTTP is called by these
two source paths. URLs are computed, not fetched/uploaded.

| Source endpoint | New Java endpoint | Status |
|---|---|---|
| GET /api/v1/ecommerce/storefront | GET /v2/v1/ecommerce/storefront | Implemented locally; actual TEST contract/mobile proof still required |
| GET /api/v1/ecommerce/product/:id | GET /v2/v1/ecommerce/product/{id} | Implemented locally; same verification gates |
| Cart/get/add/update/remove, coupon validation | Not added by this pass | Remaining atomic cart/coupon/consultation-eligibility work |
| COD, wallet and provider checkout/initiate/confirm/fail | Not added by this pass | Remaining financial-purpose/stock/reservation/proof/idempotency work |
| Order list/detail | Not added by this pass | Source reads ALSO settle consultant shares; cannot be treated as pure reads |
| Admin e-commerce, tracking, shipping, Shiprocket webhook | Not added by this pass | Remaining auth/transport/state-machine/side-effect work |

Do not call the whole module complete from two routes, or substitute existing
wallet-recharge completion for an e-commerce order payment. The complete A-D
implementation sequence is recorded in MIGRATION_SPEC.md section46.

## Preserved source contracts

- Source middleware is optional, not mandatory auth: missing/invalid/unsupported
  JWT identity is guest. A verified current user OR consultant personalizes catalog
  scope; query/body userId cannot choose that identity. Java also treats revoked
  or version-invalid tokens as guest, using the existing account/cache service.
  This is not a guarantee of deployed cache-invalidation freshness.
- Platform precedence: query.platform -> GET body.platform -> platform/app-os/
  platform-type headers, then appPlatform/deviceType service fallbacks. Lowercase
  substring ios wins before android; otherwise default. Valid query.id overrides
  the detail path ID as in source's params-then-query merge.
- Both routes return HTTP200, code200, success:true, message and result. Known
  absent/hidden product is code500/success:false/PRODUCT_NOT_FOUND/result:{} at
  HTTP200, not a new404. Unexpected storage/cast errors are bounded/redacted.
- Categories/products/banners filter persisted status:true/isDeleted:false;
  targeted products filter current identity. Source sort and nullable banner time
  windows are retained. Offers require their own non-null inclusive time window
  and priority/createdAt ordering. Zero-stock products are NOT silently removed.
- Populated product category selects _id/title/slug even when that category is
  inactive; missing refs become null. Category population is batched, not N+1.
- Positive platform-specific price/compareAtPrice overrides generic values.
  Offers match product/category/all scope plus user scope; maximum discount wins,
  first sorted offer wins a tie, including a zero-discount qualifying offer.
  Source rounding/cap/clamp and default/final/compare/platform fields are retained.
  No GST/coupon/stock/currency conversion is introduced into catalog pricing.
- Product detail returns at most50 source-sorted active reviews. The summary is
  based on THOSE reviews, not a fabricated all-time count. Binary floating-point
  toFixed(1) behavior is preserved; it is not ordinary decimal HALF_UP on a string.
- Source hydration defaults/casts/nulls/arrays/addons/timestamps and toJSON media/
  id virtuals are covered. The source always prefixes stored image values; its
  doubled-absolute-URL quirk is not silently normalized in this module.

## File-level changes

Under src/main/java/com/vedicmeet/appserver/ecommerce:

| File | Responsibility |
|---|---|
| EcommerceCatalogController.java | Two GET mappings, optional identity, source platform/input precedence and exact wrappers |
| EcommerceCatalogService.java | Source model/offer orchestration, audience-protected detail, recent-review summary, injectable test clock |
| EcommerceCatalogStore.java | Five read-only Mongo model queries, filters/sorts/time bounds, projected rows and batched category references |
| EcommerceCatalogPricing.java | Scope/actor/platform/best-offer display calculation; NOT payment/debit authority |
| EcommerceCatalogModels.java | Schema-owned DTO hydration/virtuals using auditable pinned descriptors |
| EcommerceValues.java | Required JS-like scalar/number/platform/identity conversions only |

Other changes:

- tools/generate-ecommerce-catalog-fixtures.cjs: isolated actual cached models,
  service helpers and GET handlers; fake media and model selection, no bootstrap,
  real constants/env/provider/database imports.
- src/main/resources/ecommerce-catalog-models-735a12d.json: five actual Mongoose
  collection/schema/default/array/virtual/index descriptors. This data is NOT
  automatic Mongo schema or index deployment.
- src/test/resources/ecommerce-catalog-node-735a12d.json:40 price cases,22 route/
  service cases and explicit unknown-field privacy policy evidence.
- Six focused test classes: NodeCatalogPricingContractTest, NodeCatalogRouteContractTest,
  EcommerceCatalogModelsTest, EcommerceCatalogServiceTest, EcommerceCatalogHttpTest,
  EcommerceCatalogStoreTest; CatalogFixture is shared test data/clock support.
- ConsultationDatastoreTest: seven added real-Mongo checks for audience queries,
  hidden product,50-review summary, inactive-category population, banner boundary,
  platform/capped offer/read-only effects and unknown-field projection. Five
  catalog collections are created only in each owned synthetic audit database.
- Spec/audit/status/signoff/remaining-surface evidence updated separately.

## Explicit differences and genuine release risks

1. Schema-owned projections remove unknown ad-hoc back-office fields. Source
   Mongoose hydration can expose those fields on a raw product. A dedicated test
   records BOTH source exposure and Java exclusion; normal goldens are unchanged.
   Known Node userIds targeting arrays remain a separate privacy-review gate,
   not an undocumented DTO removal. Confirm real clients need no ad-hoc fields.
2. Bounded queries fail above10,000 rows, never truncate displayed totals. Regex
   search remains raw case-insensitive, limited256 chars with query maxTime5s.
   This does not prove total request latency or immunity to every expensive regex.
3. Internal cast/storage details are redacted; invalid detail IDs use the known
   PRODUCT_NOT_FOUND path rather than leaking Mongoose internals. One captured
   instant replaces several source wall-clock samples. Nonfinite/corrupt prices
   can fail closed. All malformed legacy BSON widths/types are not certified.
4. Generated index metadata surfaced duplicate slug declarations already present
   in Node. No index was created/dropped or legacy definition changed. Audit TEST
   indexes/query plans and duplicates before any later DDL; metadata is not proof
   deployed indexes match. No performance/savings percentage is claimed.
5. Display pricing is not immutable checkout authority. Revalidate stock, audience,
   offer/coupon dates, amount and provider proof in the future gated money path.

### Money decision pending: zero-price offer fallback

Pinned ecommerce.js:822 uses productWithOffer.finalPrice || product.price ||0 in
coupon quote; line925 uses product.finalPrice || normalPrice in cart. Thus the
catalog can show0 for a full offer while later calculations restore normal price.
No money behavior was changed. A non-blocking product-policy question was sent:
preserve source fallback, or honor the zero offer consistently with a tested free-
order flow. Until answered, do not silently fix/reprice checkout or create a
zero-amount gateway payment. Addons/GST can still make an overall total positive;
stock/coupon consumption/idempotency are required even for a truly free order.
The earlier independent failed-payment terminal-state policy is also unchanged.

## Verification evidence

Focused corrected run: **98 passed**, zero failures/errors/skips, six suites;
maven-ecommerce-catalog-focused-verified-20261116.log,1m46s, finished13:12:15 IST.
Normal price and route outputs are checked against actual isolated cached source
with actual Mongoose8.9.3 models. Model selection/population is synthetic; route
goldens invoke Java controller directly, with separate MVC/auth-wrapper tests.
These are NOT running Node HTTP, Mongo populate, provider or device comparisons.

The initial run's18 failures were a TEST CONFIGURATION mistake: media URL passed
as AppConstants' bucket name. Production derives a URL from bucket/region. The
fixture now injects its explicit synthetic model media; a separate test verifies
the real AppConstants wiring. Node golden expectations and production media URL
logic were NOT changed to mask this. Initial log is retained.

Final CLEAN regression: **9,868 passed**, zero failures/errors/skips,331 suites.
`maven-ecommerce-catalog-final-20261116.log`: BUILD SUCCESS,5m14s, finished
16-Nov-2026 13:18:55 IST. Compiled505 main/334 default-test sources. No main/test/
config/resource/fixture changes occurred after the13:13:34 IST clean start.

The expanded **168-method** real-datastore class compiled, then failed Docker
bootstrap BEFORE ANY method ran: **1 setup error,0 skips**. Log:
`maven-ecommerce-catalog-datastore-20261116.log` (38.788s,13:21:10 IST). Its seven
new methods and existing refund/transaction/concurrency cases remain unexecuted
real-Mongo/Redis proof. Actual XML totals are in `verification-summary.json`;
do not report the setup error as a passed/skipped integration suite.

Static refresh:712 Java mappings /785 Node declarations /415 immutable files,
69/69 consultation presence and81 heuristic unmatched rows. This is not a parity
percentage or81 verified defects. Cached source is not deployed-SHA certification.
Legacy Node/git state, production, providers, secrets, index DDL and gateway were
not changed. Full e-commerce and migration remain NOT_CERTIFIED / NO-GO.

The user reaffirmed ONE atomic scheduled USER-cancellation refund, booked minutes
x stored price. That existing implementation is unchanged; this answer does NOT
approve the separate zero-price checkout policy or later refund reversal. Local
refund tests are green; real Mongo refund/replay/rollback proof still needs the
datastore profile to execute on working local Docker.

## Reproduce and rollout

From Java root, use the isolated runner (fake process-only configuration, no real
.env import):

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-catalog-final-20261116 `
  -LogFile audit-20261112/maven-ecommerce-catalog-local-rerun.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-catalog-final-20261116 `
  -LogFile audit-20261112/maven-ecommerce-catalog-datastore-rerun.log
```

The second run needs working LOCAL Docker and synthetic Mongo/Redis containers;
setup failure is not successful integration coverage. To regenerate descriptors
and goldens ONLY while Maven is stopped:
`node tools/generate-ecommerce-catalog-fixtures.cjs ../Repos/new-app-server`
using the existing isolated pinned Mongoose reference cache, then rerun tests.

These are genuine reads; global writes/provider flags remain OFF and do not need
to be enabled to inspect this catalog. No gateway was changed. Before any read
canary, compare real Node/Java TEST HTTP, both guest and current identities, actual
mobile Store/Product screens, media base/virtuals, schema field privacy, query
plans and load. Roll back read routing to Node on discrepancy; do not delete data
or reverse money. All cart/checkout/order-settlement/admin/shipping/track work,
native-call ingress and broader datastore/provider/load/cutover gates remain open.
