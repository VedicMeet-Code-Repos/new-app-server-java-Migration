# Next store concern: order history, administration and shipping

> Original discovery note. Owned history and its share branches are now locally
> implemented under spec51;see ecommerce-history-handover-20261116.md for current
> evidence/limitations. Admin/cancellation/shipping/tracking/webhook transport and
> trusted authority remain subsequent work;the USER-scoped history entry point
> must not be used to impersonate a customer from an admin/provider request.

16 November 2026. Discovery only,not implementation or go-live approval.
Source is cached Node origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
not a deployed-SHA verification. No legacy/provider/database/Git mutation.

## Source flow that must not be mistaken for read-only

Mobile order history -> GET /api/v1/ecommerce/orders and /orders/:id ->
EcommerceService.orderList/orderDetail -> owned ecommerce_orders ->
persistConsultantShareSettlement -> settleConsultantCouponShare -> consultant
wallet,wallet_transactions,order flags and notification delivery.

Source files:rest-apis/modules/ecommerce.js,utils/classes/ecommerce.js,
utils/models/ecommerce-order.js,and the actual notification/wallet schemas already used in
spec49/50. orderList uses descending createdAt,pagination and {list,total};
detail returns ORDER_NOT_FOUND on absent/foreign order. Business HTTP200 envelopes
must stay compatible. Do not trust a body/query-selected payer over current auth.

Source settlement can CREDIT paid orders,REVERSE credited failed/cancelled/
returned/RTO orders,or release a hold. It catches internal settlement errors.
Those are monetary state transitions,not display formatting. Java's current
settlePaidShare is for a newly inserted paid order in its owning transaction;
it cannot simply be called over arbitrary old orders and credited flags.

## Coupled admin and shipment surface

rest-apis/modules/admin/ecommerce.js delegates catalog CRUD/status/delete and
admin list to the same class. It also exposes shipment create,assign-awb,pickup,
sync and order cancellation. Shipping calls occur through ShiprocketService;
source response aliases map into order/shipping status/history and may settle
the same consultant share. handleShiprocketWebhook finds orders using AWB,
shipment and provider/channel/orderNo aliases. Authentication,matching ambiguity,
event order,callback replay and any source cancellation/refund paths must be
fully traced before implementation;not inferred from this discovery note.

Source finalizeOrderCancelled separately handles coupon rollback/recount,
consultant share reversal or hold release,one wallet refund for a paid WALLET
order,and PREPAID_CANCELLED_REFUND_PENDING messaging for other prepaid orders.
This is NOT the scheduled-consultation single-refund decision. Do not turn a
prepaid cancellation message into an automatic Razorpay/PhonePe refund policy.

## Implementation gates and tests required next

- Finish endpoint/DTO/error/auth/schema/DB/provider branch inventory in the
  migration spec BEFORE code. Generate actual isolated source route/helper/
  schema cases;label synthetic storage/provider results explicitly.
- One owner must cover checkout,history,admin,status/cancellation and shipment
  writers. Default-off Java gates alone do not stop Node or payment-service.
- Native transactional order/wallet/ledger/notice/coupon guards;idempotent share
  credit/reversal/refund tied to the same order;no find-decide-update money path.
  Ambiguous old flags or missing/contradictory financial evidence require review,
  not silent adoption or invented replacement ledgers.
- External shipment-create/cancel side effects need durable command/observation
  recovery outside Mongo transactions. Never retry an unknown shipment creation
  blindly. Provider callbacks require real authentication and replay tests.
- Test owner isolation,pagination/dates/schema,old/new status branches,parallel
  history-vs-confirm/cancel/ship transitions,required-write rollback,unknown
  commit,duplicate/late/out-of-order provider events and notification ambiguity.
- Execute real replica-set tests,Node/Java HTTP/mobile comparisons,TEST provider
  delivery/load/soak and all-writer cutover/rollback before enabling. Green mocks
  are not proof of wallet,shipping or whole-migration parity.

This list is a next-work map,not an endpoint-completion claim. The entire
migration remains NOT_CERTIFIED / NO-GO.
