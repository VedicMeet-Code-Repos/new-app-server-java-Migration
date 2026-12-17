# Cart and coupon migration handover

16 November2026. In-progress verification; NOT a full e-commerce or migration sign-off.

## Source, callers and scope

Cached Node origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1;
cached user app a70b65fd,src/screens/StoreScreen/StoreAPI.js. No deployed SHA proof.
Store/Product/Cart screens call /api/v1/ecommerce; optional auth attaches current
user/consultant, routes call utils/classes/ecommerce.js, then ecommerce_carts,
products/categories/offers/coupons/orders/events and completed waitlists. These
five paths call no payment/notification/shipping provider,Redis or billing timer.

| Node method/path | Java method/path | Effect |
|---|---|---|
| GET /api/v1/ecommerce/cart | GET /v2/v1/ecommerce/cart | Can create cart/save coupon state; NOT read-only |
| POST /api/v1/ecommerce/cart/add | POST /v2/v1/ecommerce/cart/add | Add/merge ordered addon identity,save,event,summary |
| POST /api/v1/ecommerce/cart/update | POST /v2/v1/ecommerce/cart/update | Owner-scoped item quantity,save,event,summary |
| POST /api/v1/ecommerce/cart/remove | POST /v2/v1/ecommerce/cart/remove | Owner-scoped deletion,save,event,summary |
| POST /api/v1/ecommerce/coupon/validate | POST /v2/v1/ecommerce/coupon/validate | Quote; may synchronize usage from orders; NOT a reservation |

See MIGRATION_SPEC.md section47 for complete source formulas,DTO inputs,
HTTP200/code200 or400 wrappers,mapped coupon text,model and query contracts.
Catalog/platform/offer arithmetic reuses the prior catalog implementation.

## Concurrency and security boundaries

- Every route,including GET/quote,is @MigrationWrite. Service also requires global
  writes,ECOMMERCE_CART_ENABLED and ECOMMERCE_CART_REVIEW_APPROVED plus exact
  VEDICMEET_OWNERSHIP_ECOMMERCE_CART=java. New flags defaultfalse,owner blank.
- Cart needs a current verified user OR consultant. Missing/revoked/unsupported
  identity cannot fall back to caller-supplied userId. Node's guest/body owner leak
  is deliberately not reproduced. Guest quotes do not acquire a spoofed user.
  If a current mobile guest-cart path depends on that leak/body owner, it needs a
  reviewed login prompt/client adjustment before rollout; no client compatibility
  or client change is silently assumed here.
- First current-account Mongo write fences same-actor Java commands. Cart changes,
  event insertion,coupon refresh and saved-coupon repair share ONE transaction.
  Cart owner/status/version CAS and coupon write fencing prevent unfenced decisions.
- A known-aborted transient transaction may retry up to3 attempts. Unknown commit
  NEVER automatically repeats an additive cart add. Repeated independent client
  adds remain additive as source; there is no invented client idempotency key.
- Database failures are not swallowed as an invalid coupon. Node can leave a cart
  saved when a later event/summary fails; Java rolls required failure back. An
  invalid standalone quote also rolls its usage refresh back. These are explicit
  atomicity differences,not silently claimed exact side-effect parity.
- Coupon fencing increments __v even for an unlimited quote. Returned coupon is
  the BEFORE snapshot,as source output; do not use its version to approve payment.
- Owner configuration cannot stop Node. Handoff must cover cart,checkout,coupon
  refresh/reservation/order/admin writers. Mixed Node/Java ownership is NOT proven.

## Source quirks retained; not safe payment authority

Cart/quote includes addon prices and per-line rounded GST. Platform offer-zero
falls back to normal price in these source paths; the separate free-order policy
question is unresolved. Source proportional coupon allocation spans all cart
lines; invalid saved coupon is cleared but the same response echoes old code.
Client addon prices can be negative and ignoreUsageLimit is source quote input.
These are display/quote behavior,NOT permission to charge or allocate stock.
Future checkout must independently validate immutable product/addon/amount proof,
reserve coupon/stock atomically and apply the reviewed money policy.

The source coupon schema lacks a reservedCount getter even though helper code
reads it. Actual Mongoose fixtures expose that distinction: an unknown stored
reservedCount may serialize but does NOT become a direct property for the source
limit check. This quote intentionally does not claim reservation correctness.

Specific-consultant eligibility uses completed waitlists with String/ObjectId
identity variants,seconds fallback precedence and an exact minutes threshold.
ANY listed consultant can satisfy eligibility without a requested ID,while source
attributes the result to its FIRST listed consultant. No wallet/share is credited.

Input/query limits and redacted internal/corrupt-data failures are explicit review
differences. Cart root unknown BSON fields are preserved by partial updates;
public coupon/model projection remains schema-owned (plus source reservedCount).
No live data sampling,index DDL,Node/mobile edits or provider calls were performed.

## Verification

52 fixtures currently execute actual isolated cached Node handlers/service and
Mongoose8.9.3 schemas at a fixed instant. DB reads/order counts/aggregate results
are synthetic; duration aggregation pipeline is compared structurally as well.
These are not running Node HTTP,Mongo aggregation/population or device/provider
proof. Initial focused run passed131 cases in six suites (45 cart/coupon source
cases plus existing catalog coverage),1m53s,13:35:34 IST. Expanded focused run
passed152 cases in eight suites (47 cart/coupon source cases plus HTTP/store,
gate/retry and catalog coverage),1m24s,13:41:17 IST. Both had zero failures/errors/
skips. Logs: maven-ecommerce-cart-focused-20261116.log and
maven-ecommerce-cart-focused-verified-20261116.log.

Final review added three source-backed minimum-duration cases: malformed stored
threshold must fall back to25,whereas explicit null/zero disables it. Java now
distinguishes missing (failed Mongoose cast) from null rather than treating both
as zero. It also uses ordered JS-style floating addition,casts addon titles at
cart insertion (not quote/event),and rejects an add leaving invalid quantity<1.
Repository CAS loss is an internal abort,NOT a business-invalid coupon that the
summary may swallow. No Node golden expectation was weakened. Full clean started
13:42:10 IST and passed9,951 tests/336 suites at13:47:24 IST (5m10s,no failures/
errors/skips),but that is NOT the final baseline after adversarial expansion.

Two additional source-derived cases then failed as expected in
maven-ecommerce-cart-adversarial-20261116.log:52 run,2 failures,0 errors/skips.
They exposed actual Java drift,not a fixture-wiring failure: without a coupon,
Node keeps a negative linePayable and zero line coupon discount while flooring
only the cart total; Java had clamped the line and invented a negative discount.
Also,legacy numeric stored addon titles are String-cast by Mongoose before
summary/merge,not returned as numbers. Java now reproduces both source behaviors.
Exact source expectations were unchanged. A NEW final CLEAN regression started
13:49:00 IST (maven-ecommerce-cart-final-verified-20261116.log). Negative/client addon pricing remains
explicitly unsafe checkout authority; this is not a zero/free-order decision.

**FINAL CLEAN:9,953 passed,0 failures/errors/skips,336 suites**,4m06s,finished
16-Nov-2026 13:53:12 IST.52 source cases now all pass,85 new local tests overall.
Compiled509 main/340 default-test sources; no source/config/fixture edits after
the13:49:00 IST final clean start. No owned build process remained after completion.

**Datastore:177 methods compiled,0 methods executed,1 setup error,0 skips.**
maven-ecommerce-cart-datastore-20261116.log: local Docker bootstrap failed before
ANY method,31.347s,13:54:14 IST. Its nine new cases and prior refund/wallet/call
concurrency cases are NOT passed integration coverage. Read-only PATH/known-service
checks found no Docker/Mongo/Redis tool/service; WSL list returned no entries. No
shared/production database or provider fallback was attempted. Generated
verification-summary.json records actual XML totals and overall NOT_CERTIFIED.

Static717 Java mappings/785 Node declarations/415 immutable files,69 consultation
presence and76 heuristic unmatched rows: NOT a completion percentage or76 proven
defects. Node tracked/staged diff checks stayed clean,no Node/git-state edits.
All execution defaults OFF; no real money,credentials,providers,routing or live DDL.

## File-by-file senior review

| File | Responsibility |
|---|---|
| ecommerce/EcommerceCartController.java | Five source route envelopes,platform precedence,current optional identity; no body-owner impersonation |
| ecommerce/EcommerceCartService.java | Feature/global/review/owner gates; bounded known-abort retry; no unknown-commit replay |
| ecommerce/EcommerceCartStore.java | One Mongo transaction,current actor fence,cart CAS,coupon fence/count,actual eligibility pipeline and required event persistence |
| ecommerce/EcommerceCartEngine.java | Source cart item identity/mutation,pricing/GST/discount allocation,coupon and consultant eligibility |
| ecommerce/EcommerceCatalogModels.java | Reuses pinned model renderer for generated cart/coupon/event descriptors; catalog outputs retained |
| application.yml / tools/run-consultation-qa.ps1 | New feature/review defaults OFF,owner blank; isolated runner explicitly forces OFF |
| tools/generate-ecommerce-cart-fixtures.cjs | Reads immutable cached source; actual isolated service/routes/Mongoose; synthetic data,no provider/env imports |
| resources/ecommerce-cart-models-735a12d.json | Generated three-schema/default/index metadata; NOT deployed DDL |
| test/resources/ecommerce-cart-node-735a12d.json |52 actual-source cases,including response,event,usage-sync and pipeline expectations |
| NodeCartContractTest / CartFixture | Actual Java controller+engine/codec versus source; synthetic database seams explicitly identified |
| EcommerceCartEngineTest / ServiceTest / HttpTest / StoreTest | Boundaries,auth/contracts,gates,ordering,CAS,required failures and retry safety |
| ConsultationDatastoreTest.java | Nine added real Mongo tests;177 total methods; execution still a separate gate |

New real-datastore cases: add/update/remove journey; event failure rolls all back;
blocked account; foreign item cannot mutate or leave a new cart; usage ID/code OR
and source cancellation semantics; invalid saved coupon clearing; actual mixed-ID
duration aggregation; concurrent adds with exact committed-quantity/no-duplicate
invariants; invalid standalone quote rolls usage refresh back. Their presence or
compilation does NOT prove they ran or passed.

## Reproduce locally with isolated synthetic configuration

From Java root:

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cart-final-20261116 `
  -LogFile audit-20261112/maven-ecommerce-cart-local-rerun.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cart-final-20261116 `
  -LogFile audit-20261112/maven-ecommerce-cart-datastore-local-rerun.log
```

The datastore profile requires working LOCAL Docker and creates only owned
synthetic databases/containers. Never substitute the production/shared Atlas URI.
Regenerate fixtures only while Maven is stopped:
`node tools/generate-ecommerce-cart-fixtures.cjs ../Repos/new-app-server`.

Checkout,stock/reservations,COD/wallet/provider payment,order/share settlement,
admin,shipping/Shiprocket and tracking endpoint still remain full-scope work.
The approved ONE scheduled USER-cancellation refund is a separate flow,unchanged.

## TEST activation and rollback prerequisites

Verify actual userId unique cart index,duplicates/archived carts,BSON types,
coupon/order/waitlist query plans,raw negative addons and privacy expectations.
No index is automatically created here. Run real Mongo replica-set/Redis tests,
Node/Java/mobile contract comparisons and multi-instance concurrency/load first.
Review all source quirks and stop/drain conflicting Node writers BEFORE enabling
any Java cart flag. Rollback stops/drains Java commands and routes concern back
to Node without deleting carts,coupon history,orders,wallets or billing keys.
Unknown commit outcome requires reading the actual owner cart/event result,not
blindly replaying the add or refunding any money. Production stays disabled.
There is no client command-id receipt; cart quantities/events alone may remain
ambiguous under concurrency. Such a result needs review or a separately reviewed
client operation-ID enhancement,not an exactly-once-add guarantee. Actual Mongo
dirty-field/cast persistence and source-versus-Java BSON need TEST comparison,
not just hydrated JSON equality.
