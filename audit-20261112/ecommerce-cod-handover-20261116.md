# Cash-on-delivery checkout migration handover

16-November2026. Local compile/test passed; real-database verification blocked.
Full migration NOT_CERTIFIED / NO-GO.

## Source and complete checkout scope

Cached Node735a12d3fe1001453d4e97cc58448fa77a7cd2f1,not deployed-SHA proof.
User StoreScreen/StoreAPI.js createOrder -> POST /api/v1/ecommerce/orders ->
optionalAuthorization -> EcommerceService.createOrder -> strict cart/quote ->
coupon counter -> ecommerce_orders -> coupon recount -> same cart clear ->
ecommerce_events.order_place. Java POST /v2/v1/ecommerce/orders implements this
complete COD path. Wallet/online intent/create/confirm/fail,paid commission,
order-history settlement,admin/shipping/tracking remain separate required work.

**Current mobile caller clarification:** cached user app a70b65fd Checkout.js
imports wallet/initiate/confirm/fail methods and offers WALLET,PHONEPE,RAZORPAY
only. Its placeOrder does NOT import/call the exported StoreAPI.createOrder COD
helper. COD is therefore legacy-REST/schema groundwork,NOT completion of current
mobile shopping. Active wallet/online checkout must be the next priority; no
purchase-flow recovery or production benefit is claimed from this pass alone.

Important source facts: stock is not reserved/decremented. Shiprocket is NOT
called by createOrder; admin initiates shipping later. COD creates PENDING/PLACED,
not PAID,and does NOT credit/notify a consultant. A positive share can be marked
held on creation without sending a hold notification. Do not invent delivery-
based release logic: current Node credits PAID orders even before delivery.

## Compatibility

- Exact public paymentMethod="COD" only. Other casing/methods retain source
  HTTP200/code400/ONLINE_PAYMENT_REQUIRED/result:{}.
- Success HTTP200/code200/Order placed successfully/result:<complete order>.
  Known errors retain source names; unexpected storage internals are redacted.
- Top-level truthy shipping fields win over nested shipping. JS String conversion
  and exact JS whitespace trim precede fullName/address/city/pincode required
  checks. No new phone or pincode regex; leading zeroes are retained.
- Source platform precedence and strict coupon/cart validation remain. Invalid
  saved coupon aborts checkout,not a silently more expensive full-price order.
- The generated actual order schema supplies nested/default fields and BSON
  ObjectId/Date references. Source does not expose an invented root currency/id
  virtual. No JSON-string dates or references are stored in place of BSON types.
- Item allocations,GST,market/normal totals,coupon snapshot and held fields are
  copied with source formulas. Optional body coupon fallback can change order
  totals without recomputing existing line allocation. A different body display
  code can coexist with the saved coupon ID. Both are source quirks requiring
  finance/product review,not silently corrected migration behavior.
- Zero-total COD remains allowed; wallet/online positive-amount rules are NOT
  copied onto COD. Negative client addon prices and the existing zero-offer
  truthy fallback remain review risks,not safe payment authority.

## Security and atomicity differences

Public userId cannot select an owner. Current verified user/consultant is required,
with the existing actor write fence in the transaction. Public private flags,
paidAt,gateway/intent/ledger identifiers are not trusted as payment proof or as
permission to skip coupon consumption. The security fixture records Node's unsafe
output and explicitly asserts a different,protected Java result.

One Mongo transaction includes actor fence,strict quote,coupon consume,full order,
coupon recount,same ACTIVE cart clear and required order event. Required failure
aborts all,not Node's partial commit/compensation pattern. COD never mutates
wallet/ledger,stock,provider,notification,outbox or Redis billing state.

Before writes,the service verifies an actual named,non-sparse,non-partial UNIQUE
orderNo index,read-only and outside Mongo transactions. No index is created by
runtime code. Index presence is an operational prerequisite,not an atomic defense
against an administrator concurrently dropping it. Source timestamp suffix
VED-<six digits> is retained for the first candidate. Known-aborted collisions
use another six-digit candidate; bounded transient retries are allowed. Other
duplicates and unknown commit outcomes never blindly replay checkout. Same-cart
serialization/clear prevents two committed orders from one unchanged cart; no
client command-ID/return-prior-order guarantee is claimed.

Driver-shape issue found during review: cached Mongo Java driver5.0.1
BulkWriteBatch.getWriteErrors copies errInfo to error details,so top-level
keyPattern is not a reliable presence assumption. The initial classifier was
strengthened: explicit keyPattern must match ONLY orderNo; when absent,only a
physical index name from the readiness-verified set may identify the collision.
Never classify arbitrary11000 errors as order retries. Unknown commit overrides
all retry labels. Index names are parsed internally; raw error/key values are
not copied into public responses. Inspection command used:

```powershell
javap -classpath C:/Users/tiwaris5/vedicmeet-build/repo/org/mongodb/mongodb-driver-core/5.0.1/mongodb-driver-core-5.0.1.jar -p -c com.mongodb.internal.operation.BulkWriteBatch
```

## Default-OFF ownership

Requires global MIGRATION_WRITES_ENABLED plus ECOMMERCE_CHECKOUT_ENABLED and
ECOMMERCE_CHECKOUT_REVIEW_APPROVED and VEDICMEET_OWNERSHIP_ECOMMERCE_CHECKOUT=java.
Existing reviewed Java cart ownership must ALSO be ready. New flags false,owner
blank; isolated runner forces new switches OFF. Invalid enabled startup fails
before checkout writes. An ownership declaration does NOT stop Node. Actual
cart/coupon/order/payment/admin writer drain and TEST evidence remain mandatory;
do not arm a partially migrated store concern.

## File map

| File | Review focus |
|---|---|
| EcommerceOrderModels | Actual descriptor-driven nested defaults and BSON/JSON conversion |
| EcommerceCodPlan | Shipping,source order projection,totals and trusted COD/PENDING fields |
| EcommerceCodStore | Transaction,coupon capacity/version predicate,order/count/cart/event ordering |
| EcommerceCodService | Cart+checkout gates,index readiness,selective/known-abort retry,no ambiguous replay |
| EcommerceOrderController | One source POST contract,current owner,platform and private-field stripping |
| EcommerceCartEngine / Store / Service | Internal strict summary/clear,order event ID,and shared ownership admission |
| application.yml / isolated runner | New flags defaultOFF;owner blank;test overrides OFF |
| generate-ecommerce-checkout-fixtures.cjs | Actual isolated source handler/createOrder and real Mongoose order schema |
| ecommerce-checkout-models-735a12d.json | Generated schema/default/index metadata,NOT live DDL |
| ecommerce-checkout-node-735a12d.json |31 COD cases plus4 schema cases;one explicit security delta |
| NodeCodContractTest / CheckoutFixture | Java handler/store/plan/schema against source summary/storage seams |
| EcommerceOrderModelsTest / OrderHttpTest | BSON/defaults/JS trim and HTTP/actor/gate contracts |
| EcommerceCodServiceTest / CodStoreTest | Admission,index/retry/error shape,ordering and required failures |
| ConsultationDatastoreTest | Ten new actual Mongo journey/race/rollback cases;187 total methods |

## Verification status

First compile found a coupon-query parenthesis syntax error; corrected without
weakening tests. Log maven-ecommerce-cod-focused-20261116.log (compile failure,
zero test execution). Next focused run passed115 tests/6 suites,no failures/
errors/skips,1m58s,14:15:46 IST; maven-ecommerce-cod-focused-verified-20261116.log.
The subsequent driver guard,store-failure and datastore additions were included
in the final verification below;the initial failed log remains as evidence.

Expanded focused run:127 passed,0 failures/errors/skips,7 suites,1m42s,
14:25:14 IST,maven-ecommerce-cod-focused-final-20261116.log. It includes the31 COD
cases,4 actual schema cases,HTTP/gates/guard/retry/write-order failures and prior
cart coverage. Final full CLEAN started14:26:03 IST: **10,020 passed,0failures/
errors/skips,341 suites**,514 main/346 default-test sources compiled,4m30s,
finished14:30:38 IST. Log:maven-ecommerce-cod-final-20261116.log;build:
C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cod-final-20261116.
No source/config/resource/fixture edit after that clean start.

The separate **187-method** datastore class compiled but failed Docker bootstrap
BEFORE ANY method ran:1setup error,0skips,29.487s,14:33:01 IST;
maven-ecommerce-cod-datastore-20261116.log. These are NOT187 passing DB tests.
verification-summary.json reflects actual XML/log results. Inventory refreshed:
718Java mappings/785Node declarations/415immutable files,69/69consultation
presence,75heuristic unmatched;no functional-parity percentage is claimed.
Read-only checks found no legacy tracked/staged change. No git-state,production,
shared database,provider or gateway activation occurred.

The31 source cases include30 ordinary source comparisons and1 explicit payment-
field security delta;4 additional cases compare real Mongoose hydration. Source
cart summaries/quote/count/storage are synthetic seams,not running Node HTTP or
real Mongo population/transactions. No real provider,shipping or money was used.

Real-datastore additions: COD journey/no money or stock effect;event rollback;
order insert/coupon rollback;competing coupon consumers;same-cart concurrency;
same-ms unique-number retry;missing-index admission;held share without payout;
HTTP-to-Mongo with a synthetic principal;post-insert recount validation failure
rolls everything back. Written/compiled is NOT executed proof.

## Reproduce and rollout/rollback

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cod-final-20261116 `
  -LogFile audit-20261112/maven-ecommerce-cod-local-rerun.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cod-final-20261116 `
  -LogFile audit-20261112/maven-ecommerce-cod-datastore-local-rerun.log
```

Working LOCAL Docker is required for the second command. Never substitute shared
or production Atlas/Redis. Generate fixtures only with Maven stopped:
`node tools/generate-ecommerce-checkout-fixtures.cjs ../Repos/new-app-server`.
Before any activation,verify real indexes/duplicates/query plans,concurrency and
rollback,Node/mobile contracts,BSON/casts,pricing/privacy and actual writer drain.
Stop/drain Java before ownership rollback. Preserve committed pending orders and
their cart/coupon/event evidence; do not delete orders,reset counters,refund money
or replay an uncertain checkout. Remaining wallet/online/commissions/admin/provider/
load/cutover work keeps full migration NOT_CERTIFIED / NO-GO.
