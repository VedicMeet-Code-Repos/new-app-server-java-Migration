# Owned order history and consultant-share settlement

16 November 2026. Local implementation verification complete for this pass. No production
activation or human financial sign-off. Full migration remains NOT_CERTIFIED.

## Source and real callers

Cached main Node735a12d3fe1001453d4e97cc58448fa77a7cd2f1,user app
a70b65fdb6ed8dd92293e4b95bc3da6326443c9b;not deployed-SHA proof.
User app src/screens/StoreScreen/Orders.js:48 calls getOrders(page1,limit50),
OrderDetail.js:128 calls getOrderDetail,and Checkout.js:129 hydrates its latest
order with getOrders(page1,limit1). StoreAPI.js:43/46 maps those to /orders and
/orders/:id. No mobile file was modified.

Node rest-apis/modules/ecommerce.js -> utils/classes/ecommerce.js:
orderList2006/orderDetail2018 -> persistConsultantShareSettlement1255 ->
settleConsultantCouponShare1262 -> credit1175/reverse2166/release1248 ->
ecommerce_orders,consultants,wallet_transactions and notification. No Redis
billing timer,gateway refund,recharge,user-wallet refund or stock change here.

## API and behaviour

Java GET /v2/v1/ecommerce/orders and /orders/{id};same ordinary full source
order/schema/date/reference JSON and business HTTP200 envelopes. List result
{list,total},descending createdAt,source numeric-prefix page/limit parsing;
detail owns its order and returns ORDER_NOT_FOUND for missing/foreign IDs.
Both GETs are @MigrationWrite because source reads can change money.

| Stored condition | Share effect |
|---|---|
| No consultant or rounded share <=0 | None |
| Paid,not failed,not yet credited | Credit rounded source share once |
| Paid,already credited | None |
| CANCELLED/RETURNED/RTO and credited | Reverse the outstanding share once |
| Failed,held,not credited | Release the hold without a money movement |
| Otherwise | None;do not invent a new hold |

Source case handling and Math.round(Number(share||0)) are preserved. Explicit
NaN follows its source zero fallback;other invalid financial values are review,
not fabricated money. Mongoose boolean meanings are preserved for native legacy
flags. The source reversal may make a consultant wallet negative;no new zero
floor or consultation-overdraft policy change was introduced.

Each required share transition uses one proxied Mongo transaction:current actor
fence,owned order,state/private-version claim,source-schema ledger,consultant
wallet $inc and required credit-notice staging. No external HTTP in that
transaction. Public __v and unrelated fields are not overwritten;private finance
version/generation are excluded from the source JSON. Ordinary no-op orders do
not acquire an extra write transaction for every history fetch. List rows settle
independently,as in source;one failed row does not undo a different order.

The bounded legacy ledger check accepts matching native/string order IDs and
consistent prior credit/reversal cycles;it rejects wrong consultant/user/coupon/
metadata,transfer masquerading,unbalanced evidence or an outstanding credit
behind a false credited flag. A failed transition rolls back under real Mongo
and leaves the order readable,matching the source's soft settlement-error
behaviour. Error logs use order IDs,not credentials,PII or raw exceptions. Unknown
commit is not blindly replayed;only labelled known-aborted transactions retry.
This does NOT prove/repair an old Node ledger-without-wallet partial write:
opening financial data needs reconciliation before any ownership approval.

## Notifications and coupled checkout changes

Source saveNotification(type=wallet) still fails its enum;Java does not broaden
that enum or claim working source notification history. Existing dedicated
post-commit consultant push outbox is reused. Credit notices have an explicit
orderId and a private creditGeneration. Wallet and online fresh-order credits
also set the first generation. History credit/recredit uses a deterministic
order+generation notice ID;reverse/recredit cannot revive an older notice even
when both transitions have the same timestamp. Unversioned old notices cannot
be revived after the order gains a new credit generation. Invalid/fractional
generation is not truncated into permission to send. An already in-flight push
cannot be retracted by a later reversal;eligibility is not exactly-once delivery.
No reversal push is invented. FCM delivery remains at-least-once and unverified
in a real provider.

## Explicit security and compatibility differences

- Source optional-auth list accepts a query-selected guest owner;Java requires
  a current verified USER,revocation/version/status checks and an owned order.
  Detail does NOT have that same query-owner bypass;the reference scenario
  was corrected to test the actual list route. Client/TEST review required.
- Source unbounded pagination/error leakage is not preserved:limit<=500,
  offset<=10000000,invalid/overflow input is a bounded business error. No silent
  truncation or partial success. Invalid IDs are bounded ORDER_NOT_FOUND.
- Source partial financial writes/compensation are replaced by one required
  transaction;inconsistent old evidence is retained for review,not repaired.
- Extra internal finance fields and dedicated notification states are additive
  storage,not source response fields. Exclusive all-writer handoff is essential;
  old Node/shipping writers do not maintain these private generation counters.

## Changed files

Under src/main/java/com/vedicmeet/appserver/ecommerce:
EcommerceHistoryController (two routes/auth/errors),EcommerceHistoryService
(admission,pagination,per-order retry/fallback),EcommerceHistoryStore (owned
native reads),EcommerceSharePlan (source branches/evidence/ledger),
EcommerceOrderFinanceStore (atomic transitions). Existing EcommerceWalletStore,
EcommerceWalletPlan and EcommerceCouponNoticeStore gain generation-safe push
staging/eligibility for the same financial concern. application.yml and the QA
runner add/force OFF the order-management switches.

tools/generate-ecommerce-history-fixtures.cjs executes pinned actual Node
handlers/helpers/Mongoose schemas with synthetic query/opening-ledger/wallet/
notification seams. Positive and negative financial controls check that credit
and reversal REALLY execute in the reference seam.34 scenarios are exported;
32 ordinary contracts compare full JSON/ledger/notification shapes. The guest
bypass and technical rollback scenario are explicit separate checks,not weak
source assertions. No reference fixture proves Mongo concurrency or delivery.

New default tests:NodeOrderHistoryContractTest,EcommerceSharePlanTest,
EcommerceHistoryStateTest,EcommerceHistoryHttpTest,
EcommerceHistoryReadAndNoticeTest;HistoryFixture is an interaction seam,NOT a
database/rollback emulator. Eight additional real-Mongo methods cover duplicate/
parallel credit,reversal,fractional/negative wallet,required-notice rollback,
contradictory old evidence,foreign ownership and notification generation.

## Verification history

Initial focused195 tests,9 assertion failures,0errors;1m38s,16:46:59 IST;
maven-ecommerce-history-focused-20261116.log. Five list comparisons exposed
Jackson in-memory LongNode/IntNode identity,not different JSON numbers;the test
now serializes/reparses actual JSON,keeping full field/type/value comparison.
Two synthetic-wallet assertions compared Integer with Long rather than their
numeric value;they now assert the exact numeric balance. The guest scenario
used detail,not the vulnerable list;reference input/control was corrected.
The last premise contradicted source NaN||0:added a distinct no-money fallback
assertion while invalid private generations still reject. No monetary assertion
was removed and no production code was changed to accommodate a fake DB.

Rerun197 passed,0failures/errors/skips,1m42s,16:51:17 IST;
maven-ecommerce-history-focused-verified-20261116.log. Subsequent hardening adds
transfer-evidence rejection,strict notice-generation and no-op write tests;the
current final CLEAN run includes those edits. Final suite/profile outcomes are
recorded below only after actual completion;old green runs do not cover later
source edits.

## Final current-source evidence and local rerun

Final CLEAN:maven-ecommerce-history-final-20261116.log,BUILD SUCCESS,
**10282 tests/357 suites,0failures,0errors,0skips**,4m01s,16:57:05 IST.
Build:C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-history-final-20261116.
532main/364default-test Java files compiled;no source/config/resources/fixtures
changed after16:53:02 IST final-clean log creation. The65-test addition is:

| Class | Passed |
|---|---:|
| NodeOrderHistoryContractTest | 32 |
| EcommerceSharePlanTest | 10 |
| EcommerceHistoryStateTest | 11 |
| EcommerceHistoryHttpTest | 6 |
| EcommerceHistoryReadAndNoticeTest | 6 |

Separate datastore attempt:maven-ecommerce-history-datastore-20261116.log;
221-method class compiled,then Docker @BeforeAll failed before ANY method:
0methods executed,1setup error,0skips,28.856s,16:58:21 IST. Eight new real-Mongo
methods remain unexecuted. verification-summary.json records BLOCKED_DOCKER
separately from the green default suite. No real provider,Node/Java/mobile
server comparison,load/soak or production result is inferred.

Refreshed static inventory:724Java mappings/785Node declarations/415immutable
files,69/69consultation presence,69heuristic unmatched. Those numbers are NOT a
behavioral parity percentage or verified-endpoint count. Legacy Node,
payment-service and both mobile tracked/staged diff checks all exit0;no Git
state,shared Mongo/Redis,provider,production or live index DDL change was made.
The approved single scheduled-session cancellation refund remains unchanged.

PowerShell from the Java project (runner uses isolated configuration,no .env):

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-history-review-local `
  -LogFile audit-20261112/maven-history-review-local.log

# With local Docker healthy: TEST-owned Mongo replica set and Redis only.
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-history-review-local `
  -LogFile audit-20261112/maven-history-review-local-datastores.log
```

Choose new local log names to preserve prior evidence. Dedicated qa-* build
outputs are under vedicmeet-build/runs,not the repository/dependency cache.
For isolated local startup prerequisites/SmokeStart,see the online handover;
no fresh running-service or provider-start claim is made by this pass.

## Admission,indexes,release and rollback

ECOMMERCE_ORDERS_ENABLED and ECOMMERCE_ORDERS_REVIEW_APPROVED defaultfalse;
VEDICMEET_OWNERSHIP_ECOMMERCE_ORDERS defaultsblank and must equal java exactly.
Existing reviewed wallet/checkout/cart ownership and global writes also apply.
QA explicitly forces the new switches OFF. Flags do NOT stop any Node or admin/
shipping/cancellation writer. Do not arm partial order ownership yet.

Review TEST plans for ecommerce_orders{userId:1,createdAt:-1} and per-order
wallet_transactions{transactionFor:1,meta.orderId:1};financial history/notice
collections must exist. No runtime index DDL or financial TTL. Historical
wallet/ledger inconsistencies require an opening-balance review,not automatic
Java repair. Real Mongo/Redis,Node-vs-Java HTTP/mobile,provider delivery,load/soak
and all-writer canary/rollback remain mandatory evidence.

Next coupled work is admin catalog/list/cancel plus shipment/tracking/webhook
ownership using the shared financial rules. The current transactional entry
point is USER-scoped;trusted admin/provider authority must be separately
verified,not forged from a customer/order ID. Those routes/transports are NOT
claimed implemented here. Scheduled-session refund approval does not authorize
automatic Razorpay/PhonePe store refunds;source prepaid cancellation remains a
separate refund-pending path. Stop/drain orders/checkout/notices together before
returning the whole concern to Node;review private generation/version and all
pending notices/evidence before a future Java handoff. Never delete financial
rows/reset balances/issue refunds as routing rollback. Full migration NO-GO.
