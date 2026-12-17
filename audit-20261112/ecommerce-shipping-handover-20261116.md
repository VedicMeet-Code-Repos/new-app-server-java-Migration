# Admin store shipping — 16 November 2026

## What this increment implements

Admin store UI -> four POST routes under `/v2/admin/ecommerce/shiprocket/` ->
native admin/sub-admin fence -> durable shipment command + native order pointer
-> provider POST outside Mongo transaction -> sanitized acknowledgement -> fresh
authenticated provider GET -> bound proof -> atomic order/history/share/refund
and command completion. Worker recovery uses leases and read-only reconciliation
after an unknown external POST outcome. Legacy Node/mobile/payment repos are not
changed. Source is cached `origin/production`735a12d3,not a fetch/deployment claim.

| POST suffix | Source success message | Source effects |
|---|---|---|
| create | Shiprocket shipment created successfully | Source payload,provider IDs,CONFIRMED/SHIPROCKET_ORDER_CREATED,history;selected user population;existing shipment/no force returns unchanged |
| assign-awb | Shiprocket AWB assigned successfully | Stored shipment ID,optional courier,AWB/status/history,consultant-share transition |
| pickup | Shiprocket pickup requested successfully | Stored shipment ID,PACKED/PICKUP_SCHEDULED,pickupScheduledAt,history;NO source share settlement |
| sync | Shiprocket tracking synced successfully | Stored AWB,bound tracking,status/history,source share transition;explicit cancellation policy |

JSON and source URL-encoded/multipart bodies are mapped. Body id||orderId,truthy
force (including string 'false'),courierId retain their meaning. Success is HTTP200
code200;business failure HTTP200 code500/result:{};unexpected private errors are
redacted. Source HTTP/auth/parser failures are distinct and tested separately.
No customer identity,provider ID,price,refund flag or shipment proof is accepted
as authority from a request body. Current native admin status/version is fenced.

## Durable commands and financial boundaries

`java_ecommerce_shipment_commands` is a new namespace requiring DBA review. A private order
pointer + financial version CAS serializes admission with cancellation. Both
concerns WRITE THE SAME ORDER inside their admission transactions;only checking
another collection would allow write skew. Pending cancellation blocks shipping;
active shipping blocks independent cancellation admission/dispatch/finalization;
its own verified cancellation may finalize under the reviewed store policy. Generic admin
CRUD cannot mutate order states. All overlapping Node writers must be stopped and
drained for a real Java handoff;Node does not maintain these private fences.

Phases READY -> DISPATCHING -> UNKNOWN/VERIFIED -> COMPLETED,or REVIEW. A dispatch
has a120-second recovery deadline so the poller does not steal a fresh HTTP POST.
Acknowledgement/candidate IDs are persisted before independent verification.
Auth failure before mutation can return READY. Unknown POST outcome is never
blindly repeated within that command. Recovery reads exact provider IDs or a
bounded exact merchant/channel lookup. Forced recovery excludes old IDs;zero
matches remains pending,multiple matches/pages or missing account-channel scope
require review. Leases,dispatch tokens,order binding and proof freshness fence
late replies. Expired/exhausted work retains its pointer for manual reconciliation;
never expire/delete uncertainty records as cleanup.

Optional Idempotency-Key is additive. Same key/input reuses completed work;
conflicting input is rejected. Without a key,active same-input work is reused,
but a post-completion request is a NEW source operation (CREATE no-force with
existing shipment remains a no-op). No global exactly-once external delivery is
claimed. Adopt stable keys in the admin caller before relying on completed-request
retry deduplication. This does not change the existing JSON schema.

Applicable wallet/refund/coupon/share/order/history writes and command completion
are one Mongo transaction at FINALIZATION. Admission,leases and acknowledgements
are committed separately;the whole provider round trip is not one transaction.
Source CREATE/PICKUP do not settle share. AWB/SYNC use the trusted package-only
share helper under native admin authority,not a forged USER. Source reversal
ledger text uses PRE-SAVE status. Unknown commit is not blindly replayed;known
aborted transactions may retry. New history entries include actual Mongoose save-
hook child createdAt/updatedAt and source __v increments;old history is not rewritten.

## Provider proof and explicit compatibility protections

Provider is separately OFF;credentials and dimensions/pickup/channel/email remain
runtime configuration. No secret file was read,no real provider account called.
Twenty-three-hour token caching follows Node. TLS verification remains on;URLs
must be HTTPS (or explicit loopback HTTP for isolated tests). Raw account errors
and credential-like response keys are not logged,persisted or returned.

A POST acknowledgement is NOT final proof. Fresh reads bind provider order,
merchant/channel reference,account channel,shipment and AWB. More than one child
shipment requires review rather than letting one child's cancellation refund an
entire multi-shipment order. Final cancellation requires matching parent and child
confirmation;an order cancellation-requested18 is not completed cancellation5,
and shipment8 is not order8. Contradictory or unknown states cannot move balances.
The native tracking envelope is explicitly adapted and bounded;the legacy flat
envelope remains supported only when fully bound. Pickup acknowledgement needs
a fresh scheduled state or valid scheduled date. No cancellation/refund revival.

Known source unsafe cases are preserved as explicit protected differences in the
reference set:forced resurrection of CANCELLED,mutation of a cancelled shipment,
and unknown status treated as CONFIRMED. Java rejects these;it does not claim byte
parity for unsafe behavior. Known create acknowledgements keep source AWB field
semantics even when the verification read has additional data;unknown-ack recovery
may attach verified data because no original acknowledgement is recoverable.

Protocol path/status reference:[official Shiprocket API](https://apidocs.shiprocket.in/).
Documentation checks do not prove account-specific provider compatibility;the
actual adapter has only synthetic transport evidence in this pass.

## Store refund policy still requires a separate decision

`ECOMMERCE_SHIPPING_REFUND_MODE` defaults BLANK and activation refuses to guess.

- LEGACY_SYNC:retain Node sync cancellation's no-wallet-refund behavior. Its later
  Node-style webhook may skip refund;this is a known business defect,not recommended
  as a new policy or an approval to enable it.
- ATOMIC_ALL:every NEW provider-confirmed cancellation through this Java flow uses
  one guarded wallet refund/coupon/share/ledger transaction. Existing cancelled
  rows with missing refund evidence require manual review,not old-balance repair.
  Prepaid gateways remain refund-pending;no automatic provider refund is invented.

The user approved one atomic SCHEDULED-CONSULTATION cancellation refund. That
approval DOES NOT choose the store SYNC trigger. Product/finance must explicitly
approve the store policy before setting the shipping mode/review flags.

## Activation, handoff and rollback

Default OFF:ECOMMERCE_SHIPPING_ENABLED,ECOMMERCE_SHIPPING_REVIEW_APPROVED,
ECOMMERCE_SHIPPING_WORKER_ENABLED,SHIPROCKET_ENABLED. Exact
VEDICMEET_OWNERSHIP_ECOMMERCE_SHIPPING defaults blank (must be exactly `java`). Global migration writes
(`MIGRATION_WRITES_ENABLED`) and the existing whole-order ownership chain are ALSO required,including
for the worker. Enabled startup verifies namespace and a visible,nonpartial,
nonsparse,nonunique `{phase:1,nextAttemptAt:1}` index. TTL indexes on commands are
rejected. There is no production auto-DDL or credential loading.

The upstream chain requires ECOMMERCE_ORDERS_ENABLED/REVIEW_APPROVED with exact
VEDICMEET_OWNERSHIP_ECOMMERCE_ORDERS=java;ECOMMERCE_WALLET_ENABLED/REVIEW_APPROVED;
ECOMMERCE_CHECKOUT_ENABLED/REVIEW_APPROVED with exact ownership ECOMMERCE_CHECKOUT;
ECOMMERCE_CART_ENABLED/REVIEW_APPROVED with exact ownership ECOMMERCE_CART. Those
ownership environment variables have the same VEDICMEET_OWNERSHIP_ prefix.
All remain OFF/blank. Setting review flags does not supply human approval.
ATOMIC_ALL shipping-scope refunds are authorized by shipping's reviewed policy;
the separate admin-cancellation route's OFF flag does not disable that scope.

Backend/release owner must reconcile pending payments,shipping/cancellation and
native opening balances,drain every overlapping Node writer and verify TEST
single-owner behavior. Review native schemas/indexes,stable caller keys,provider
identity/status/timeout cases,transaction rollback and financial reconciliation.
Route presence or a green mock suite is not evidence that Node stopped.

Rollback first stops new admission/dispatch,retains a compatible fenced path to
reconcile uncertain/verified work,and only then disables recovery and transfers
ownership. A dedicated automated recovery-only/quiesce switch/runbook is not yet
implemented;the controlled reconciliation procedure must be completed and TEST-
verified before production approval. Do NOT run older Java
or Node writers that ignore active private pointers against unsettled work,clear
pointers by hand,replay unknown POSTs,or delete commands as a rollback shortcut.

## Verification status

Final verification:129added local tests (32actual-source,36provider protocol,
28state/retry,25safety,8HTTP). Focused168 including40 existing cancellation checks
passed19:44:49 IST before one final dispatch deadline guard. Final CLEAN10,678
passed,0failures/errors/skips,374suites,557main/384default-test files,4m30s,
19:50:32 IST. No source/config/resource/fixture edits after clean began19:45:59 IST.
Log:`maven-ecommerce-shipping-final-20261116.log` in this folder;isolated build
`C:/Users/tiwaris5/vedicmeet-build/runs/qa-ecommerce-shipping-final-20261116`.
32 actual isolated Node route/service/provider-payload cases execute
real Mongoose8.9.3 save/child-timestamp/version hooks. Synthetic collection,
population and axios ports are explicit;no live Node/Mongo/provider parity claim.
The older cancellation reference harness was upgraded to real save hooks as well.
Twelve new real-Mongo methods cover financial rollback,refund/share retry,cross-admin
admission races,leases,BSON/history and unknown transport outcome.259-method class
compiled,but Docker setup failed before any method:0executed,1setup error,0skips,
36.219s,19:53:07 IST. Log:`maven-ecommerce-shipping-datastore-20261116.log`.
This is NOT successful DB coverage. Current summary:verification-summary.json;
static inventory745Java/785Node,415immutable files,69of69consultation presence,
48heuristic unmatched;not a behavioral-parity percentage.

Repeat default tests with `./tools/run-consultation-qa.ps1 -Offline -Clean
-BuildDirectory C:/Users/tiwaris5/vedicmeet-build/runs/qa-shipping-review -LogFile
audit-20261112/maven-shipping-review.log` as one PowerShell command. With local
Docker available,run the same runner with `-Offline -Datastores`,the same build
directory,a separate log and no -Clean. Never use shared Mongo/Redis/providers.
Four legacy repositories' tracked/staged diff--quiet results stayed0.

Independent reader review clarified transaction scope,cancellation authority,
completed unkeyed retries,policy approval and rollback ordering. The missing
quiesce/recovery-only procedure is explicitly retained as a release gap. This was
document reader testing,not human code/architecture/financial approval.

Provider webhook/inbox is STILL UNWIRED and is the next coupled concern. These four
admin APIs do not certify that webhook,recharge,consultation or the full migration.
Real provider/Node/mobile/datastore/load/cutover and human financial/release review
remain required. Overall NOT_CERTIFIED,no production change or human sign-off.
