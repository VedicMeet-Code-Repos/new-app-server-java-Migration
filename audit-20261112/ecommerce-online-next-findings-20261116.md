# Next required store surface: active online checkout

> Historical discovery captured before spec50. The online surface is now locally
> implemented;see ecommerce-online-handover-20261116.md for current evidence and
> limitations. This file's NOT-implemented wording records the earlier boundary,
> not today's implementation status. Real TEST/provider/mobile proof is still open.

Static trace,16Nov2026,cached Node735a12d3,user app a70b65fd. NOT implemented or
certified by the COD/wallet passes. No provider calls or financial changes here.

Current mobile Checkout.js offers WALLET,PHONEPE,RAZORPAY. After wallet locally
implemented,next priority is the THREE actual online routes:
POST /v2/v1/ecommerce/payment/initiate,/payment/confirm,/payment/fail.
Do not substitute recharge/payment routes or add store PAYTM support:the source
store intent schema/logic only supports PHONEPE/RAZORPAY. Paytm remains a separate
recharge migration concern. No lower-value reads should mask this purchase gap.

## Source rules and reuse hazards

- ecommerce_payment_intents has user/cart/order native IDs,unique merchantOrderId,
  gatewayOrderId,gateway/status,amount+amountPaise/currency,pricingPlatform,
  cartHash,coupon reservation,shipping,provider-response/failure and expiry.
  source has20min expiry;initiate also releases up to100 expired reserved intents.
- Store paise=Math.round(total*100),NOT the old recharge RazorpayOrderService's
  int-truncation rule. Reusing that helper blindly can charge a different amount.
- Cart hash is SHA256 of JS JSON.stringify in exact insertion order:items
  (productId,quantity,normalized addons,lineTotal,linePayable),couponCode,total,
  discountAmount. Java's JSON number formatting/order must compare with actual
  source goldens,not an arbitrary sorted-map hash.
- Source gateway enabled list comes from TransactionService.getActivePaymentGateways.
  PHONEPE uses ecommerce purpose/1200sec and SDK payload;RAZORPAY returns public
  key/order/minor+major amounts/currency/receipt. No credential defaults copied.
- Source reservation increments reservedCount on a coupon schema that does NOT
  declare that field. Raw JSON visibility is not a Mongoose getter or a safe
  capacity claim. Real Mongo concurrency/schema/ownership review is required;
  do not pretend that the old reservations already provide correct isolation.
- Source provider-order create occurs before intent insert. A create timeout or
  process failure can orphan a real provider order. Use durable purpose-bound
  command state and reconciliation;never hold a Mongo transaction open across
  provider HTTP or blindly retry an ambiguous creation.
- Confirm must bind stored actor,intent,gateway,order,amount,currency and fresh
  authenticated captured/completed provider proof. Source accepts a submitted
  Razorpay order ID/signature without independently binding every property;
  do not reproduce cross-order/recharge reuse or trust client success/amount.
  Existing PaymentProviderVerifier has strong recharge proof but expects a
  transactions paidAmount/coins shape:it is NOT a store adapter as-is.
- Confirm re-quotes/hash-checks before paid order,then links ORDER_CREATED.
  Lost response/duplicate delivery must return the same linked order without
  re-consuming coupon,crediting consultant or creating another debit/credit.
  Any verified external payment with failed order must stay reconcilable;
  do not erase payment evidence or silently claim a refund occurred.
- Fail/expiry currently make pending intent terminal and release coupon;late
  captured-payment disposition is unresolved. No permission has been given to
  reopen terminal FAILED or auto-refund/reverse unrelated money. Preserve/
  explicitly surface for reconciliation until policy is reviewed.
- Paid order/history/administrative status changes can credit/reverse consultant
  shares. All overlapping writers need one owner and atomic ledger/wallet/order
  protection,not read-only classification or independently enabled endpoints.

## Evidence required before enabling

Full source request/error/schema/branch inventory;actual isolated source cases;
gateway sandbox create/status/signature/timeout fixtures;Mongo intent/coupon/
order/ledger concurrency and unknown-commit tests;real Node/Java/mobile contract
comparison;provider delivery/reconciliation and soak;all-writer drain/handoff;
TEST canary/rollback and human financial sign-off. Source gates remain OFF.
