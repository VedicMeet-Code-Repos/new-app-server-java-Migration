# Shipping callback inbox and controlled drain — 16 November 2026

## Scope and evidence boundary

Implements MIGRATION_SPEC section56 against cached immutable Node production
735a12d3fe1001453d4e97cc58448fa77a7cd2f1. It is not a fetch/deployed-version claim.
No legacy Node,mobile,payment-service,Git state,secret file or production resource
was changed. All new execution/review/admission/dispatch flags defaultOFF and
owners defaultblank. Full migration remains NOT_CERTIFIED / NO-GO.

The documentation co-authoring workflow is used for a separate reader check of
scope,activation,refund authority,rollback and evidence limits. The user's
autonomous workflow replaces the skill's interactive approval questions. Reader
testing is not human architecture/security/financial approval.

## Request,provider and database flow

Provider callback -> token check -> bounded/sanitized body -> durable inbox receipt
-> worker/request lease -> uniquely bound native order -> shared order pointer/
version transaction -> provider GET outside Mongo transaction -> fresh parent/
merchant/account/shipment/AWB proof -> transactional status/history + applicable
coupon/share/wallet/ledger + prior-command resolution + receipt completion.

No callback status or provider POST acknowledgement alone can move money. No
provider mutation is issued by this inbox; even recovery of a timed-out CREATE
uses GET/discovery only. No new Redis billing clock or consultation timer is
involved. Financial notice delivery continues through the existing durable store
notification mechanism; a green callback test does not prove FCM delivery.

Node mounts POST `/api/webhook/shiprocket`. Java POST
`/v2/webhook/shiprocket` preserves that callback suffix under migration routing. POST
`/v2/webhook/delivery-events` is an additive configurable alias. Existing accepted
credentials are x-shiprocket-token,query.token and root body.token; x-api-key is
also supported. Every supplied nonblank value must agree,including repeated
header/query values. Unlike Node,blank configuration is never public access.
Use a reviewed nonblank key ID and a random token of at least32 UTF-8 bytes.
Header credentials are preferred: query tokens can leak through upstream access
logs even though Java never persists/logs them. This is a static shared-token
check,not a cryptographic provider signature or replay-timestamp guarantee.
Protocol reference:[Shiprocket's official collection](https://www.postman.com/shiprocketdev/shiprocket-dev-s-public-workspace/collection/qu05zax/shiprocket-api).
Its guidance describes JSON POST,x-api-key and HTTP200 responses;the additive
delivery-events alias also avoids the discouraged provider-brand URL keywords.
Protected401/503 behavior must be validated with the TEST provider integration,
not assumed compatible with all delivery/retry configurations.

Exact invalid-token response:HTTP401 `{success:false,message:'Unauthorized webhook'}`.
Healthy success retains HTTP200 `{success:true,result:order}`; source business
errors remain HTTP200/successfalse. New protected pending/review messages are
explicit,not Node byte parity. Durable pending work receives HTTP200/successfalse
and the private worker retries it. Disabled service or uncertain/failed durable
insert/commit returns503 with Retry-After30,not a false success acknowledgement.
Do not assume Shiprocket will retry a503; provider retry/replay behavior must be
verified on the approved TEST account,with operational reconciliation for gaps.

## Persistence and identity protection

New reviewed namespace:`java_ecommerce_shipping_notices`. `_id` is a canonical,
type-preserving SHA256 of the sanitized body. Map key order/token rotation does
not duplicate a receipt; different events/types remain distinct. This deduplicates
identical normalized bodies,not every semantically similar provider event. A
changed timestamp or additional safe field creates another receipt. Financial
state/evidence checks and Mongo transactions remain essential.

Persist auth kind and key ID only; never persist token/query credential or its
hash. Source credential-like/operator/dotted/NUL keys are removed recursively.
Limits:64KiB JSON body,16 nested levels and20,000 traversal nodes. Safe-key
filtering does not erase personal information embedded in free-text values;
retention/access control still require review. No TTL index is allowed on inbox
uncertainty/audit records. Require an existing visible nonunique,nonpartial,
nonsparse ordered `{phase:1,nextAttemptAt:1}` recovery index. Startup verifies;
it does not create collections/indexes in production.

Native fields distinguish provider parent sr_order_id,merchant order_id/
channel_order_id,account channel_id,shipment IDs and AWB. Every recognized alias
must agree with the SAME native row and fresh provider proof. Multiple candidate
orders are review,not Node's unsafe first OR match. Unknown/unattached orders
stay pending. A legacy row without provider IDs is not adopted from an arbitrary
body. Only a valid parked non-force CREATE may provisionally route through its
acknowledgement/body hints; those hints are independently verified before binding.

Parent/child cancellation must both be final; multiple child shipments or
contradictory/unknown states cannot refund the whole order. Cancellation can be
verified before AWB allocation using bound parent/single-child GET,without calling
an empty-AWB tracking endpoint. Newly assigned AWB may attach only if native AWB
was blank; a differing existing AWB is never silently replaced. Source SQL event
dates use the pinned Node runtime's UTC. Metadata is overlaid only when callback
and fresh provider status agree,so a delayed callback cannot override fresh state.

## Concurrency,recovery and refund boundaries

Receipts share `javaEcommerceShipmentCommand` and the native financial version
with admin shipping/cancellation. Admission and finalization are separate Mongo
transactions; HTTP is always outside them. An inbox lease is120seconds. The
worker backs off30seconds up to10minutes;48attempts require review. Duplicate HTTP
deliveries obey the same nextAttemptAt deadline and cannot consume that budget
faster than worker backoff. Uncertain
records and owned pointers are retained,not deleted/expired as cleanup.

A different notice,fresh admin dispatch or live lease cannot be stolen. READY
admin work is not discarded. An expired dispatched non-force command may be
parked as AWAITING_PROVIDER_NOTICE with original creator/role/acknowledgement and
binding retained. Successful fresh proof completes a fulfilled/obsolete intent,
or restores UNKNOWN with audited updated binding for read recovery. It never
restores READY or blindly resends the external POST. Force/ambiguous cases need
manual review. Unavailable proof retains the receipt and parked work. Lost claims
cannot finalize or release another owner's pointer. Late already-sent external
requests cannot be recalled; no global exactly-once provider operation is claimed.

For a NEW provider-confirmed cancellation,webhook follows Node's own single
refund branch:the prior native order is not CANCELLED,paymentMethod is WALLET,
paymentStatus is PAID,and walletRefunded is not true. An inconsistent refunded
but noncancelled order instead requires review. The finite nonnegative order
total is rounded to two coin decimals. For a positive refund,the original
walletTransactionId must identify exactly one user debit with transactionType1,
transactionFor ecommerce,userType user,the same user ID and amount,and matching
orderNo/merchantOrderId plus meta.source ecommerce_wallet_debit. An existing
refund-source credit or contradictory/oversized evidence set requires review.
Zero amount only records completion,no invented coin credit. Coupon rollback,
share reversal,order/history,wallet/ledger and receipt completion are atomic.
Already-cancelled missing-refund rows require review,not automatic
historical balance repair. Prepaid gateway cancellation remains refund-pending;
no invented automatic gateway refund. Pending matching admin cancellation may
be resolved by provider authority while retaining its original admin audit; no
fake admin/current-user identity is created. Noncancel provider proof parks a
contradictory pending admin cancellation for review.

This webhook-source rule is independent of the unresolved store SYNC trigger
choice (LEGACY_SYNC versus ATOMIC_ALL). ECOMMERCE_SHIPPING_REFUND_MODE staysblank;
no store policy approval is implied. The user's scheduled-consultation single
atomic refund approval is a different feature and is not reused here.

## Activation and controlled rollback

All names below are environment variables. Before any TEST activation,review
native schemas/indexes,the provider contract and financial reconciliation.

- MIGRATION_WRITES_ENABLED; existing reviewed orders/wallet/checkout/cart chain.
- ECOMMERCE_SHIPPING_WEBHOOK_ENABLED and
  ECOMMERCE_SHIPPING_WEBHOOK_REVIEW_APPROVED; both defaultfalse.
- VEDICMEET_OWNERSHIP_ECOMMERCE_SHIPPING_WEBHOOK and
  VEDICMEET_OWNERSHIP_ECOMMERCE_SHIPPING; both defaultblank,must be exactly java.
- SHIPROCKET_ENABLED separatelydefaultfalse; provider URL/credentials/pickup/
  account channel remain reviewed runtime configuration,not checked-in secrets.
- SHIPROCKET_WEBHOOK_TOKEN / SHIPROCKET_WEBHOOK_KEY_ID defaultblank.
- ECOMMERCE_SHIPPING_WEBHOOK_WORKER_ENABLED defaultfalse; separate worker gate.
- ECOMMERCE_SHIPPING_ADMISSION_ENABLED and
  ECOMMERCE_SHIPPING_DISPATCH_ENABLED defaultfalse,even when other shipping
  switches are enabled. These apply to the admin command service,not provider
  callbacks. They do not grant ownership or bypass its explicit SYNC policy.

These are instance-local deployment controls,NOT an instant distributed/fleet
revocation mechanism. A restarted replica can still run old settings/code; an
already-sent HTTP mutation cannot be unsent. Explicitly drain/replace EVERY old
Node and Java writer before transferring whole-order ownership. Node ignores the
new private fences; mixed ownership against active work is unsafe.

Rollback sequence:

1. Close admission and dispatch on every Java admin-shipping replica. No new
  commands/POSTs should be accepted. Verify the actual deployed settings.
2. Keep compatible owner-gated shipping recovery and inbox/worker available for
  already-dispatched work. READY is excluded from paused recovery claims so its
  attempts do not exhaust while paused. UNKNOWN/DISPATCHING/VERIFIED use GET and
  finalization only. Do not turn global writes/ownership off prematurely.
3. A native admin may transactionally retire only READY commands with no dispatch
  markers or live lease,via the internal retireReady operation. The audit is
  retained. Anything ever marked dispatched,including auth-failure READY,requires
  reconciliation/review instead. No public force/clear-pointer endpoint exists.
4. Reconcile pending/review receipts,parked commands,provider status,wallet/ledger,
  coupon/share and callbacks with a reviewed operator. REVIEW is not auto-success;
  this increment does not provide an operator UI or a generic force-release tool.
  Backend release lead and finance owner must first approve and TEST-verify an
  evidence-bound resolution procedure/tool. No such procedure is implemented or
  approved by this increment;ownership transfer is BLOCKED while relevant REVIEW
  work or unexplained balances remain. Do not improvise direct balance/pointer
  edits as an operator procedure.
5. Only once uncertainty is resolved,stop compatible workers,drain all writers,
  transfer callback routing and one whole-order owner,then re-enable the reviewed
  destination. Preserve audit records; never blindly replay unknown POSTs.

## Verification

First focused run:172tests passed,zero failures/errors/skips,20:25:10 IST. Includes
26actual isolated Node webhook/service/Mongoose-save comparisons. Synthetic BSON
and HTTP transport ports are explicit,not native transaction/provider evidence.
The first full clean passed10,806/380suites,zero failures/errors/skips,20:33:50 IST,
3m50s. Subsequent review found HTTP redelivery could bypass worker backoff;the
claim predicate now enforces nextAttemptAt for both callers and has exact-deadline
and rapid-duplicate tests. The final second clean is the authoritative result.
Final second CLEAN:10,808tests passed,zero failures/errors/skips,380suites,
3m50s,20:39:08 IST. Compiled563main and391default-test Java files. No source,
configuration,resource,fixture or tool edits after clean began20:35:15 IST.
Authoritative log:`maven-shipping-notice-final-v2-20261116.log`;build directory
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-shipping-notice-final-v2-20261116`.
This increment adds130local tests:26source/save-hook contracts,28plan,27state,
13HTTP,12pause/retirement,22safety and2provider-protocol cases. Eleven additional
real-Mongo methods bring the native profile to270methods. The class compiled,but
local Docker setup failed before any method:0executed,1setup error,0skips,
25.463s,20:39:52 IST. Log:`maven-shipping-notice-datastore-20261116.log`.
No local Docker client/engine pipe was found;the running Docker-monitor service
is not a container engine. No shared/production fallback was attempted. This is
NOT successful transaction coverage;270native methods,including11new,are unrun.

Static discovery:747Java mappings/785Node declarations,415immutable source files,
69of69consultation route presence,47heuristic unmatched. These are discovery
counts,not functional-parity percentages or behaviorally certified endpoints.

Repeat the isolated default suite from the Java root:

```powershell
./tools/run-consultation-qa.ps1 -Offline -Clean -BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-notice-repeat -LogFile audit-20261112/maven-notice-repeat.log
```

With a working local Docker engine,run the same command with `-Datastores`,
without `-Clean`,and with a distinct log name. This uses local Mongo8.0 replica-set
and Redis7.2 containers; no shared/production database fallback is permitted.
For a local service context use the runner's `-SmokeStart` with its documented
isolated loopback stores available. Do not start the normal profile against an
unreviewed environment. No local service/provider start is certified by a green
mock/contract suite.

Independent document reader testing clarified the exact refund predicates and
the missing REVIEW-resolution operational prerequisite;the targeted re-read
found both ambiguities resolved. This was document-only testing,not code review
or human architecture/finance approval.
Four legacy repositories' tracked/staged diff--quiet results stayed0. No owned
QA Java process or document-reader sidecar remains;no source edits followed the
final clean or native-profile compilation. Overall NOT_CERTIFIED / NO-GO.

Full Node-vs-Java running-server/Socket.IO/mobile comparisons,real provider sandbox
delivery,production-like load/soak,restore/reconciliation and human release review
remain mandatory. This concern does not certify the entire migration or unrelated
consultation/payment/provider behavior.
