# Store PhonePe/Razorpay checkout — implementation and evidence

16 November 2026. Local verification complete for this pass;no production activation or financial
sign-off. The full migration objective remains NOT_CERTIFIED / NO-GO.

## Actual boundary and callers

Cached main Node735a12d3,user app a70b65fd,payment-service78ccc1e6. These are
cached production refs,not deployed-SHA proof. Current mobile store Checkout calls
initiate/confirm/fail,not recharge confirmation. The legacy main server delegates
to payment-service /api/payment/internal/create-order,status,verify-razorpay.
Java preserves that external gateway boundary and separates store intent/order
authority from recharge transactions/wallet credits. No legacy code is changed.

New Java POST routes: /v2/v1/ecommerce/payment/initiate,/confirm,/fail. Business
HTTP200/code200 or400 envelopes and source SDK/order payloads remain. Only a
verified current USER can act; body owner,total,paid flags and gateway success
assertions are not financial authority. Default-OFF online/review/provider/worker
switches supplement reviewed cart/checkout/wallet ownership and global writes.

## Durable workflow

- Prepare intent,immutable authority,owned cart claim and coupon reservation in
  one Mongo transaction BEFORE provider HTTP. Exact source cart hash and store
  rounding are not replaced with recharge truncation or arbitrary JSON.
- Claim creation once; persist minimal validated create observation; attach
  provider order/SDK response and required initiation event. A timeout is UNKNOWN,
  not permission to repeat a potentially successful external create.
- Confirm uses stored order/amount/INR and fresh authenticated provider evidence.
  Razorpay signature alone or order.status=paid is insufficient. Payment entity,
  receipt,amount,currency,captured/refund fields must agree. PhonePe native order,
  minor amount,state and transaction identity must agree.
- Persist verified paid evidence independently before the paid-order transaction.
  Order creation,provider-payment receipt,coupon finalization,consultant share
  ledger/wallet,cart clear,event and final intent link are atomic. No user recharge
  or wallet debit is introduced by online checkout.
- Duplicate confirmation returns the same bound linked order. Technical rollback
  retains external payment evidence. Failed/expired intents remain terminal;
  paid-after-terminal is reviewable,not automatically reopened/refunded.
- Independent recovery worker uses fenced leases and bounded retry. A stale
  dispatch is reconciled,never blindly dispatched again. Receipt lookup can
  recover a unique exact Razorpay order; ambiguous/not-found results are not
  proof of nonpayment. PhonePe status cannot invent a lost SDK token.

New operational collections: java_ecommerce_payment_commands,
java_ecommerce_checkout_claims,java_ecommerce_payment_receipts. No financial TTL.
Commands use native intent/cart IDs,immutable binding,creation/proof/recovery
state and a persistent review backlog. SDK token access is owner-bound,never
logged; terminal cleanup removes unneeded SDK response/request fields.

## Source findings and explicit differences

1. The external payment-service webhook worker resolves recharge transactions,
   not ecommerce intents. Existing recharge webhooks do NOT prove an app-killed
   store purchase will finish; the new store reconciler is a separate gate.
2. Source creates the external provider order before durable intent insertion.
   Java prepares a recoverable command first and never assumes create timeout
   means failure. Repeated identical pending checkout resumes its command;
   conflicting active cart checkout is rejected rather than creating two charges.
3. Store Math.round(total*100) differs from the old Razorpay recharge helper's
   integer truncation. Exact source cart hash also needs JavaScript number and
   string serialization,not plain Jackson/Java Double formatting.
4. Source accepts a Razorpay callback order/signature without full immutable
   intent/amount/currency/capture checks. Java requires fresh server proof.
5. Source coupon reservedCount is absent from its schema getter. Native atomic
   counters and exclusive all-writer handoff are required; do not infer safety
   from synthetic source update results.
6. The payment-service internal route has an insecure fallback-key pattern.
   No value is copied into Java or this report. Configure and rotate real
   internal authentication before TEST/production handoff; no fallback is used.
7. Current Razorpay mobile catch can call failStorePayment after a confirmation
   error too. An ambiguous confirm can therefore become terminal. No permission
   was given to reopen failed intents or auto-refund; retain paid proof and
   require coordinated client/finance review. Server code alone cannot certify
   that client behavior resolved.
8. Terminal/cancel can race creation attachment. A known external order ID must
   remain recoverable even when no SDK response may be returned and no terminal
   state may reopen. This is an explicit adversarial review target.

## Verification status

Spec50 was recorded before implementation. The checked-in generator evaluates
actual cached Node HTTP handlers,online service/cart hash and actual Mongoose
intent/order schemas with synthetic cart/model/provider seams:41 online cases,
6 hashes and13 numeric formatting cases. No real provider/Mongo/Node HTTP or
mobile runtime verification is claimed. Invalid SDK and ambiguous create are
explicit protected differences rather than weakened source expectations.

Initial focused run:59 cases,4 failures,0errors;1m53s,15:32:38 IST.
Log:maven-ecommerce-online-focused-20261116.log. Two assertions exposed one real
Java defect:minimum/subnormal number formatting differed from JS and changed
the cart hash. Java shortest-number formatting was corrected;the original hash/
number expectations were retained. The other two failures exposed a REFERENCE
fixture bug:its fake findOne ignored Node's status:$in predicate. The generator
was corrected to honor that actual query and rerun;terminal/linked fail now
correctly returns IGNORED,not an invented second failure transition.

Expanded run:156 cases,0failures/1error,1m52s,15:45:29 IST;
maven-ecommerce-online-focused-expanded-20261116.log. The one error was Mockito
restubbing invoking an existing answer with null matcher arguments. Switched to
doReturn/doThrow;no production assertion or source expectation was weakened.
Next run:157 passed,0failures/errors/skips,1m41s,15:52:00 IST;
maven-ecommerce-online-focused-verified-20261116.log.

Static/adversarial review also corrected cancellation-before-attachment (retain
known provider ID without reopening/returning SDK),duplicate receipt rejection,
same-millisecond merchant collision classification,terminal creation fencing
and provider-independent expiry release. Subsequent focused run160/0fail/error/
skip passed15:57:01 IST (maven-ecommerce-online-focused-final-20261116.log).
The first CLEAN run10213/352suites passed16:03:34 IST,4m43s;that baseline was
superseded by the additional expiry repair,not silently reused as final evidence.

Final targeted expiry/wallet/online run167/0fail/error/skip passed16:10:43 IST,
1m53s (maven-ecommerce-online-expiry-20261116.log). Old terminal commands no
longer occupy expiry candidates;prepare replaces its OWN expired pending cart
claim and reservation in the same transaction,even if the bounded global sweep
does not reach it. Historical paid proof remains REVIEW and no old payment is
reopened/refunded. An expired attached snapshot cannot return an SDK response.
The additional real-Mongo replacement/coupon test is separate from the
synthetic-seam tests.

Intermediate CLEAN (superseded by failure-isolation repair):10216 tests,
352 suites,0failures/errors/skips,BUILD SUCCESS,
4m21s,finished16:15:33 IST. Log:maven-ecommerce-online-final-verified-20261116.log.
Build:C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-online-final-verified-20261116.
Compiled527main/358default-test sources;no source/config/resources/fixtures edited
after16:11:08 IST final-clean log creation.129 additional default-suite cases
relative to the10087 wallet baseline. Legacy Node,payment-service,user mobile,
consultant mobile tracked/staged checks all exit0 (no changes).

Intermediate datastore attempt:212-method class compiled;Docker unavailable in @BeforeAll,
so ZERO methods executed,1setup error,0skips.32.335s,finished16:16:29 IST;
maven-ecommerce-online-datastore-20261116.log. Fourteen added real-Mongo methods
are NOT successful DB coverage. verification-summary.json records BLOCKED_DOCKER
separately from the green default suite. Live Node/Java HTTP/mobile comparisons,
TEST provider delivery and production-like load/soak remain NOT_RUN.

Refreshed cached static inventory:722Java mappings/785Node declarations,
415immutable files,69/69consultation presence,71heuristic unmatched. None of these
is a behavioral parity percentage or proven completed-endpoint count.

## Final current-source verification

Changed Java files (paths below relative to
src/main/java/com/vedicmeet/appserver/ecommerce):

- EcommerceOnlineController:three source-shaped authenticated mobile routes.
- EcommerceOnlinePlan:immutable authority,minor-unit arithmetic,exact JS cart
  hash/number/string shapes and safe SDK payloads.
- EcommerceOnlineGateway and EcommercePaymentServiceClient:existing authenticated
  payment-service boundary,fresh native provider proof and read-only recovery.
- EcommerceOnlineStore:transactional prepare/claims/reservations,proof/receipts,
  paid-order completion and token-fenced recovery checkpoints.
- EcommerceOnlineService:one-dispatch orchestration,confirm/fail/reconcile,
  expiry/unknown-commit rules and unrelated cleanup-failure isolation.
- EcommerceOnlineWorker:separately disabled recovery scheduler.
- EcommerceCartStore exposes the existing actor fence for transactional reuse;
  EcommerceCartEngine adds trusted internal reservation-aware payment summary;
  EcommerceWalletStore shares its paid-order commission helper;
  EcommerceOrderModels loads the actual generated intent schema.
- application.yml and tools/run-consultation-qa.ps1 add/force the four default-OFF
  online/provider/review/worker controls. No secret values or default auth fallback.
- tools/generate-ecommerce-online-fixtures.cjs and the two online JSON resources
  capture pinned Node/schema/hash expectations with synthetic dependencies.
  Five new default-test classes plus OnlineFixture and15 new datastore methods
  cover source contracts and adversaries;the fixture is not a Mongo emulator.

Final XML counts for the new default-test classes:

| Class | Passed |
|---|---:|
| NodeOnlineCheckoutContractTest | 59 |
| EcommerceOnlineStateTest | 25 |
| EcommercePaymentServiceClientTest | 14 |
| EcommerceOnlineHttpTest | 7 |
| EcommerceOnlineSafetyTest | 25 |
| Total added since wallet baseline | 130 |

CLEAN log:maven-ecommerce-online-final-isolated-20261116.log;BUILD SUCCESS,
**10217 tests/352 suites,0failures,0errors,0skips**,3m54s,16:26:16 IST. Build:
C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-online-final-isolated-20261116.
527main/358default-test Java files compiled;0source/config/resource/fixture
files changed after16:22:20 IST final-clean log creation.130 added default
tests since spec49's10087 baseline. Final targeted168 passed16:21:55 IST.

The updated213-method real-datastore class compiled,then failed before ANY
method executed:local Docker unavailable,1setup error,0skips,31.031s,
16:27:02 IST. Log:maven-ecommerce-online-datastore-final-20261116.log. All15
additional online Mongo cases remain UNEXECUTED. verification-summary.json
points to this final build/log pair;it does not reuse the earlier baseline.
No provider/live Node/Java/mobile/load result or full migration sign-off follows
from the green default suite. Keep all execution defaults OFF. NO-GO remains.

## Repeat locally (PowerShell,Java project directory)

The checked-in runner isolates configuration and forces execution/transport
flags OFF. It does not import the project's .env or connect to the shared DB.

```powershell
.\tools\run-consultation-qa.ps1 -Offline -Clean `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-online-review-local `
  -LogFile audit-20261112/maven-online-review-local.log

# After local Docker is healthy;creates TEST-owned Mongo replica set + Redis:
.\tools\run-consultation-qa.ps1 -Offline -Datastores `
  -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-online-review-local `
  -LogFile audit-20261112/maven-online-review-local-datastores.log

# Only with the separately configured isolated local replica set on37017
# and Redis on16379;NOT a way to enable payments or use production:
.\tools\run-consultation-qa.ps1 -Offline -SmokeStart
```

The -Clean target is a dedicated qa-* build output under vedicmeet-build/runs,
not the repository or dependency cache. Choose a fresh local log name for each
review to preserve evidence. No real provider credentials or test orders are
supplied by this runner. SmokeStart is a local start instruction,not a successful
smoke-start claim for this pass. Full migration remains NOT_CERTIFIED / NO-GO.

## Provider documentation used

- [Razorpay Fetch All Orders](https://razorpay.com/docs/api/orders/fetch-all):
  receipt filtering is contains-style; exact-match and ambiguity checks are
  necessary for read-only recovery.
- [PhonePe mobile order status](https://developer.phonepe.com/payment-gateway/mobile-app-integration/standard-checkout-mobile/api-reference/check-order-status):
  native orderId,state,minor amount,transaction details and optional metadata.

Documentation checked16November2026;not sandbox/provider delivery tests.

## Release and rollback

Keep defaults OFF. Verify real unique indexes/replica transactions,provider
credentials/account consistency,Node/mobile contracts,real failed/cancelled/
late-paid journeys,reconciliation/review alerts,load/soak and all overlapping
Node/Java/payment/history/admin writers before routing. Legacy in-flight intents
without a Java authority record need Node drain/explicit routing,not adoption.

Index/data prerequisites (review first in the TEST environment): exact existing
unique/nonpartial/nonsparse orderNo and merchantOrderId indexes;native _id unique
indexes on command/cart-claim/payment-receipt/notice collections. Review query
plans and operational compound indexes for commands(state,nextAttemptAt),
commands(state,leaseUntil),commands(state,terminal,createdAt) and intent
status/orderId/expiresAt access. Runtime verifies the financial indexes and
namespaces only;it does NOT create indexes or certify these query plans. No TTL
deletion of financial commands,evidence,receipts,intents,orders or ledgers.

Final failure-isolation repair: one corrupt candidate's binding/expiry
transition no longer denies an unrelated customer's initiation. The failed
candidate is retained and a safe command-ID warning is emitted;own checkout
still needs its complete financial transaction. Focused168/0fail/error/skip
passed16:21:55 IST,2m00s,maven-ecommerce-online-poison-20261116.log. This source
edit supersedes the earlier10216 final baseline;the replacement10217 CLEAN
result is in Final current-source verification above. A fifteenth online
real-Mongo case is written to test that foreign corrupt state remains untouched
while an owned checkout proceeds;it compiled but did NOT execute without Docker.

Known remaining operational limits: expiry sweep is bounded;failure isolation
is NOT complete poison-record quarantine. The recovery worker's REVIEW queue
and alerts need an owner. Razorpay recovery credentials must be verified to belong
to the SAME merchant account as the existing payment-service;configuration
alone is not proof and no account-match RPC or live provider check ran here.
No claim of zero orphaning,exactly-once provider delivery or automatic refund.

Stop/drain Java creation/reconciliation/notification work before routing the
whole reviewed concern back to Node. Inspect unknown commands and paid evidence.
Do not delete intents/orders/ledgers,reset balances or issue refunds as routing
rollback. The approved single scheduled-session refund remains unchanged.
