# Active mobile wallet checkout — migration handover

16 November2026. Clean local compile/test passed;real-DB setup blocked. Full migration
NOT_CERTIFIED / NO-GO; no real money,providers,production or routing used.

## Source and caller

Cached Node735a12d3fe1001453d4e97cc58448fa77a7cd2f1 is source,not deployed-SHA
proof. Cached user app a70b65fd Checkout.js defaults to WALLET;StoreAPI
payStoreWithWallet -> POST /api/v1/ecommerce/payment/wallet -> optional
authorization -> payWithWallet -> strict cart -> wallet debit/ledger ->
paid order -> consultant coupon credit -> cart clear/events.
Java implements POST /v2/v1/ecommerce/payment/wallet. PhonePe/Razorpay online
initiate/confirm/fail,order history with settlement,shipping/admin/tracking
remain separate unfinished work. Do not call store purchases fully migrated.

## Contract

HTTP200 retains code200/success true/message "Paid with wallet coins. Order
placed successfully"/result complete order + walletBalance,WALLET method/gateway.
Insufficient coins retains code400/message and result.errorCode,walletBalance,
requiredAmount,shortfall. Known source cart/shipping/coupon/payment errors remain
soft errors. Unexpected storage failures are redacted.

Shipping alias/JS truthy/trim and query/body/header platform priority retained.
Only verified,current,non-revoked USER can spend their own USER wallet;consultants
do not gain access to the user collection by supplying a body owner. Body totals,
coupon override,internal proof and selected ledger/gateway identifiers are ignored.
One strict server quote supplies the amount and item allocations. Positive
two-decimal JS wallet coins are required;COD zero rules are not copied here.
The source zero-offer fallback/negative-addon pricing still require finance review.

## Atomicity and source differences

One Mongo transaction covers account fence,strict quote,coupon capacity/version
CAS,source guarded Mongo balance pipeline,user debit ledger,paid order,consultant
credit/ledger when applicable,durable push job,coupon recount,cart clear and TWO
required events. It deliberately replaces unsafe partial writes/reservation/
compensation. Required downstream persistence failure aborts the purchase rather
than returning success with a missing financial step. No stock reservation,
recharge/session bonus,provider checkout,Shiprocket or Redis billing operation.

The source debit $expr checks $round($toDouble($ifNull(wallet,0)),2)>=coins;
the update pipeline subtracts then rounds with Mongo $round. Do not replace this
with Java floating read/decide/write. Actual Mongo rounding/race tests remain
necessary;synthetic fixtures compare the exact source BSON rather than pretending
to run the database's arithmetic. Native ObjectId/Date/schema defaults retained.

Consultant share follows actual source PAID/nonfailed behavior,not hold wording
claiming delivery is required. Math.round positive share to whole coins;0.49 can
remain held without credit. Order credit claim,cons ledger and numeric wallet
increment are in the SAME transaction. Missing/corrupt beneficiary aborts for
review. No automatic cancellation/share reversal policy is introduced here.

Read-only named UNIQUE orderNo readiness before transaction;first source-shaped
number VED-<last6timestamp>,bounded alternative6-digit collision candidates.
Only known-aborted transient/verified-index collisions retry. Unknown commit
returns CHECKOUT_COMMIT_OUTCOME_UNKNOWN without blind re-debit. No fabricated
client-command receipt/exactly-once API guarantee:after completed cart clear,
a manual duplicate gets CART_EMPTY,not an invented old-order response.

## Notification finding and replacement transport

Actual source saveNotification(type=wallet) FAILS actual notification schema
validation because its enum lacks wallet;the helper swallows that error.
The FCM call can still succeed. Isolated actual schema+source fixtures record
the rejection,not fake successful source notification history.

Java stages an order-keyed job in java_ecommerce_coupon_notices inside the money
transaction,then delivers source-shaped FCM AFTER commit. It does not silently
insert schema-invalid history or broaden the enum. Dedicated worker defaultsOFF,
requires reviewed wallet/checkout ownership and ready consultant FCM. Claim
tokens,stale-lease recovery,per-token SHA256 acknowledgements and bounded retry
avoid ordinary duplicate sends;ambiguous provider delivery remains AT-LEAST-ONCE.
No raw FCM token,error payload or secret is stored in outbox/logs.
No-devices and superseded credit are explicit no-send terminal outcomes.

## Files

- EcommerceWalletController:source HTTP contract,actor binding,whitelisted input.
- EcommerceWalletService:independent feature/review plus cart/checkout admission;
  read-only index readiness,bounded retry and no unknown-commit replay.
- EcommerceWalletStore:one financial/order/cart/coupon/event transaction.
- EcommerceWalletPlan:source coin arithmetic,ledger/merchant IDs,notice payload.
- EcommerceOrderModels:actual wallet schema/default/BSON descriptor support.
- EcommerceCouponNoticeStore/Worker:independent durable post-commit push delivery.
- EcommerceCodStore/Service:reuse existing coupon CAS and ownership admission.
- application.yml/QA runner:new defaults OFF and forced isolated overrides.
- generate-ecommerce-wallet-fixtures.cjs:actual pinned source helper/HTTP/order/
  commission/schema evaluation with SYNTHETIC database/cart/updated-wallet/push.
- ecommerce-wallet-models-735a12d.json and ecommerce-wallet-node-735a12d.json:
  generated source evidence,not live schema DDL or running service contracts.

## Gates, verification and remaining work

Require global writes,reviewed Java cart AND checkout ownership,and
ECOMMERCE_WALLET_ENABLED/ECOMMERCE_WALLET_REVIEW_APPROVED. New wallet switches
defaultfalse. ECOMMERCE_COUPON_NOTIFICATION_WORKER_ENABLED independently false.
Setting Java owner does NOT stop Node;drain all overlapping user/consultant wallet,
cart,coupon,paid-order,admin/read-settlement and cancellation writers before
TEST handoff. Real unique indexes/transaction replica set and outbox collection/
indexes must be reviewed outside runtime startup. No live DDL here.

Written evidence:27 actual isolated source wallet cases including source
notification-schema rejection;Java HTTP/gates/rounding/negative/required-failure/
retry/lease/provider-readiness tests;eleven additional actual Mongo journey/
concurrency/rollback tests in the separate datastore profile. Actual completed
run outcomes are recorded below. Local synthetic proof does NOT certify actual Mongo,
Node HTTP/mobile,FCM delivery,load/soak or production ownership.

Initial focused run compiled520 main/352 test sources and executed106 cases:
13 failures,all in the new ledger comparison because the test helper serialized
native Java Date as numeric milliseconds while Node toJSON uses ISO strings.
The test representation was corrected to source ISO3 WITH explicit assertions
that stored values remain native BSON Date/ObjectId;source goldens and production
storage were not changed. This is a harness issue,not13 claimed production bugs.
Failed log:maven-ecommerce-wallet-focused-20261116.log,1m37s,14:52:54 IST.

Focused rerun:106 tests passed,0failures/errors/skips,8suites,1m13s,
14:54:54 IST,maven-ecommerce-wallet-focused-verified-20261116.log.
This includes67 new wallet/notice tests and39 prior COD/model regression cases.
All27 isolated source cases now compare exact order/ledger/event responses,
native BSON types,guard/update BSON and source push/history decision.
Additional real-database tests now include numeric-string balance,Mongo
half rounding,coupon competition and actual notification-lease takeover.
Final full CLEAN:10,087 passed,0failures/errors/skips,347suites;520main/
352default-test sources;4m04s,15:00:31 IST.
maven-ecommerce-wallet-final-20261116.log;build:
C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-wallet-final-20261116.
No source/config/resource/fixture edit after14:56:25 IST clean log creation.

Separate198-method datastore class compiled,then failed Docker bootstrap before
ANY method ran:1setup error/0skips,27.750s,15:01:40 IST;
maven-ecommerce-wallet-datastore-20261116.log. Eleven new methods are NOT executed
database proof. verification-summary.json derives actual XML/log results.
Current static inventory719Java/785Node/415files,69/69consultation presence,
74heuristic unmatched;not a parity percentage. Read-only legacy staged/unstaged
checks unchanged;no git-state,production,shared DB,provider,gateway or index DDL.
No activation or human financial sign-off. Full migration remains NO-GO.

Reproduce from this Java project,with local Docker only for the second command:

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-wallet-final-20261116 `
  -LogFile audit-20261112/maven-ecommerce-wallet-local-rerun.log
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-wallet-final-20261116 `
  -LogFile audit-20261112/maven-ecommerce-wallet-datastore-local-rerun.log
```

Generate pinned source fixtures ONLY when Maven is stopped:
`node tools/generate-ecommerce-wallet-fixtures.cjs ../Repos/new-app-server`.
Do not substitute shared/production Mongo or Redis for unavailable Docker.

Rollback:stop/drain Java wallet+notice workers,inspect ambiguous commands and
pending jobs,then route reviewed concern back to Node. Do NOT reset balances,
delete ledgers/orders or issue refunds as a routing rollback. User-approved
single scheduled-session cancellation refund remains unchanged and unrelated.
