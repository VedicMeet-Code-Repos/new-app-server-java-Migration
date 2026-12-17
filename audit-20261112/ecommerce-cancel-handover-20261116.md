# Store admin cancellation — spec52,16 November2026

## Status and evidence boundary

FINAL LOCAL:clean10,353 tests passed,0failures/errors/skips,362suites. Log:
audit-20261112/maven-ecommerce-cancel-final-20261116.log,BUILD SUCCESS4m03s,
finished16-Nov2026 17:36:49 IST. Isolated build:
C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-cancel-final-20261116.
Compiled539main/370default-test files;no source/config/resource/fixture edits
after clean began17:32:42 IST.71 local cases were added:26 source contracts,
14state,8plan,9HTTP and14adapter checks. Focused rerun201/9suites passed,
0failures/errors/skips,1m39s,17:32:07 IST.

First focused200-case run exposed one ledger-label mismatch:the actual source
helper reads the pre-save order status. Corrected Java's trusted transition to
preserve that ledger text;the source golden was NOT changed. Full legacy
history/wallet/online and other regression suites passed afterward.

Real-datastore class231methods compiled;Docker @BeforeAll failed before any
method:0executed,1setup error,0skips,30.009s,17:37:36 IST. Log:
audit-20261112/maven-ecommerce-cancel-datastore-20261116.log. Ten new native
concurrency/rollback/rounding/recovery cases are UNEXECUTED,not passed by mocks.
verification-summary.json records the distinction. No fresh running provider,
Node/Java/mobile E2E,load or cutover proof. Full migration remains NO-GO.

Fresh static inventory:725Java mappings/785Node declarations,415immutable source
files,69/69consultation presence,68heuristic unmatched. Not a parity score or
proven behavior count. Tracked/staged legacy Node,payment-service,both mobiles
unchanged (all diff--quiet exits0). No production/provider/Git-state mutation.

## Source trace and behavior

Cached Node origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
not fetched/deployed-verified. Admin order screen/API -> admin auth mount ->
POST /api/admin/ecommerce/order/cancel -> EcommerceService.cancelOrder ->
Shiprocket.cancelOrders (only provider-linked orders) -> finalizeOrderCancelled
-> ecommerce_orders,coupon usage,consultant share,users.wallet,wallet_transactions.
No Redis billing timer,call settlement or scheduled-session refund policy is
involved. No gateway refund or reversal notification is invented.

Java equivalent:POST /v2/admin/ecommerce/order/cancel. Authenticated native admin
or sub-admin only;id/orderId/reason allowed,body owner/admin ignored. Existing
HTTP200 success and code500 business-failure envelope preserved;raw transport/
database errors redacted. Store/checkout/order ownership and default-OFF gates
must all admit the operation before financial or provider work.

Already-CANCELLED returns unchanged. Source blocked order/shipping states are
rejected. New cancellation adds one source-shaped history entry and increments
public Mongoose __v once. Paid WALLET -> one source $round/$toDouble refund and
user/ecommerce/type0 ledger with meta.source=ecommerce_cancel. Other paid prepaid
orders remain PREPAID_CANCELLED_REFUND_PENDING;paymentStatus is not changed to
REFUNDED. No automatic Razorpay/PhonePe/Paytm refund has been implemented.

Consultant credited share is reversed;held share is released. Source reversal
label comes from the old stored status even though its response is CANCELLED:
the Node helper claims a DB row before saving the in-memory cancellation.
Java preserves the label while committing all financial state together.

## Explicit protected differences

One Mongo transaction contains cancellation flags/history,source commission
reversal/hold release,coupon recount,user refund,required ledgers and durable
command completion. Native CAS/version/authority fences prevent blind
find-decide-update. A matching historical user debit is required;pre-existing
refund without an acknowledged flag requires review,not another credit.
Deleted/blocked customers may receive a legitimate admin-issued refund;that
does not grant them login or impersonate a USER financial entry point.

Node coupon recount runs before saving cancellation and can count that same
PLACED order again. Java counts after changing native state within the same
transaction. This is an explicit source defect correction,not hidden parity.
Missing destination/ledger failure aborts financial changes rather than leaving
the source's partial-wallet write or compensated flag. Original financial
binding changes,unsafe provider IDs,oversized reason or contradictory proof
fail closed/review;source raw provider error strings are never returned.

## Durable external cancellation

java_ecommerce_order_cancellations keyed by native order_id holds the original
admin/reason and immutable order/financial/provider binding. READY -> DISPATCHING
claims the external submission. Local orders bypass provider credentials.
Unknown POST outcomes are not blindly posted again:authenticated GET inspection
must prove the same Shiprocket order and merchant channel reference CANCELLED.
HTTP204/200 acknowledgement alone is insufficient;status18 is only requested,
status5 is final cancellation. Protocol references,documentation-only access:
https://apidocs.shiprocket.in/ and Shiprocket public Postman Cancel an Order.

Bound,fresh confirmation is durably checkpointed separately from the financial
transaction. PENDING/UNAVAILABLE remain UNKNOWN;confirmed proof is retained even
when a later read is unavailable. Expired/stolen leases cannot finish financial
work. Recovery has bounded attempts/backoff and a manual REVIEW state;new
requests require active admin auth,but existing authoritative commands can
finish after that admin is disabled. Local shipping advancing meanwhile goes
to review,not a forced refund of shipped goods. Manual intervention must inspect
both provider/native state;never reset READY after an ambiguous POST casually.

## Changed components

- EcommerceCancelPlan/Store/Service/Controller/Worker:durable authority,source
  refund/history rules,admin contract and recovery.
- EcommerceShippingGateway/ShiprocketCancellationClient:explicit-config
  transport,ephemeral token cache,authenticated bound status verification.
- EcommerceOrderFinanceStore:package-only trusted transition within caller's
  admin-authorized TX;public history still requires a real USER actor.
- application.yml and QA runner:new execution/review/worker/transport flags OFF.
- actual pinned Node cancellation fixture generator +29 synthetic-seam cases;
  26 ordinary source contracts,3 protected differences kept as explicit evidence.
- focused plan/state/HTTP/provider tests plus10 new real-Mongo cases.

The Node generator invokes actual source routes/helpers/Mongoose schemas and
captures real Mongoose update plans. Storage/provider responses are synthetic;
it is not a live Node-vs-Java server comparison. Mock fixtures do NOT prove
Mongo rollback,concurrency or rounding;only executing the datastore tests can.

## Reproduction and release gates

Use tools/run-consultation-qa.ps1 -Offline with a new isolated qa-* build output
under C:/Users/tiwaris5/vedicmeet-build/runs. New focused tests:
NodeOrderCancelContractTest,EcommerceCancelStateTest,EcommerceCancelPlanTest,
EcommerceCancelHttpTest,ShiprocketCancellationClientTest. Run the full default
suite after final source edits,then -Datastores on that build with local Docker.
No external credentials/providers/shared Mongo/Redis are needed or permitted.

New flags ECOMMERCE_CANCEL_ENABLED,ECOMMERCE_CANCEL_REVIEW_APPROVED,
ECOMMERCE_CANCEL_WORKER_ENABLED,SHIPROCKET_ENABLED all defaultfalse. Shiprocket
base URL/email/password/pickup are explicit configuration;no real values read
or stored here. QA forces flags OFF. Pre-provision reviewed command namespace
and evaluate phase/nextAttemptAt/leaseUntil query indexes on TEST only;_id is
the idempotent key. No runtime DDL,financial TTL or financial record deletion.

Not done:remaining admin catalog/list/CRUD,shipment creation/tracking/webhook
ownership,real provider sandbox,real-Mongo execution,live Node/Java/mobile
contract comparison,load/soak,cutover and human financial sign-off. A shipping
webhook is NOT authorized by the new admin controller. Flags do not stop Node;
do not enable partially overlapping ownership. Drain/fence writers and pending
commands/notices before whole-concern routing rollback. Never reset balances,
delete ledgers or issue refunds as rollback. No production route was enabled.
