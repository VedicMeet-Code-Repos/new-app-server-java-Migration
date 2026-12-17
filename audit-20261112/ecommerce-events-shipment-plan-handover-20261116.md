# Store event submission and shipping translation — 16 November 2026

## Scope and evidence boundary

This is spec54 PARTIAL implementation, not a completed shipping integration.
Node source is the immutable cached `origin/production` commit
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`; no fetch or deployed-source claim.
Legacy Node, mobile, payment-service and Git state must remain unchanged.

Implemented: mobile `POST /v2/v1/ecommerce/track`, native `ecommerce_events`
insertion, schema-owned fields/defaults/casts, optional account identity,
source-shaped success/failure envelopes, bounded/redacted metadata and explicit
default-OFF activation/ownership checks. Pure `EcommerceShipmentPlan` translates
the legacy outbound order payload, status mapping, response aliases and history
changes. It performs NO network call or settlement and is NOT provider proof.

Still unwired: four admin shipping endpoints, shipping webhook receipt/inbox,
durable shipping command/recovery worker, native provider-envelope verification,
cross-cancellation admission fences and coupled financial finalization. The
existing admin cancellation subsystem is separate prior work. Do not infer that
its provider client implements these remaining shipping paths.

## Trace and contracts

Mobile store activity -> optional Node authorization -> `/v1/ecommerce/track`
-> `trackEcommerceEvent` -> `ecommerce_events` -> admin tracking aggregation.
Java uses `/v2/v1/ecommerce/track` and preserves the public business envelopes:

- Success: HTTP200 `{code:200,success:true,message:'Event tracked',result:event}`.
- Business failure: HTTP200 `{code:400,success:false,message:...,result:{}}`.
- Global migration middleware can reject before the controller, as on other writes.
- Malformed HTTP/JSON and edge rejection remain parser/edge concerns, not business
  errors. TEST their statuses separately; HTTP200 alone never proves success.

The input is the request BODY, not a body/query merge. `eventType || action ||
'event'`, screen, product/order ObjectIds or null, cart item, metadata, device_id
then x-device-id, platform then platform-type retain source precedence. eventType
is trimmed by the actual schema. IDs and dates are native BSON, not JSON strings.
Mongoose empty-plain-object minimization is reproduced; empty arrays remain.
No Redis timer, notification, provider, booking, wallet or ledger work is triggered.

## Explicit protected differences, not silent parity claims

- Guest `body.userId` is ignored for identity; stored `userId` is null. Current
  authenticated user/consultant native ID wins. Admin/unsupported/missing/invalid/
  revoked/blocked/version-mismatched identity is a guest. Current-account lookup
  failure also becomes a guest, matching pinned optionalAuthorization catch/fallthrough.
  Events cannot authorize any financial action.
- A new event requires at most64KiB serialized JSON UTF-8 bytes, metadata depth12
  and2048 visited values. Field limits: eventType128, screen512, cartItemId256,
  deviceId512, platform64 characters. Oversize/complex/invalid values fail rather
  than truncate. These are explicit compatibility bounds requiring TEST review.
- Credential-like metadata keys are dropped recursively; operator/dotted/NUL keys
  are rejected. This is key-based protection, NOT a guarantee that free-text values
  contain no personal data or secrets. Do not log request bodies. Define an approved
  analytics retention/deletion policy and client allowlist before activation.
- Unexpected storage errors and schema cast details are redacted. HTTP200/code400
  remains; raw private database or input-echoing Mongoose messages are not copied.
- Separate HTTP requests produce separate events; no public exactly-once claim.
  An ambiguous insert acknowledgement is not automatically retried, but the insert
  may already have happened. A later client retry can duplicate analytics. A failed
  call can also lose analytics. This route is synchronous, not a background queue.

## Activation, rollback and operational review

`ECOMMERCE_EVENTS_ENABLED=false`, `ECOMMERCE_EVENTS_REVIEW_APPROVED=false`,
`VEDICMEET_OWNERSHIP_ECOMMERCE_EVENTS=` and global writes OFF remain defaults.
Enabled startup requires exact owner `java`, review approval, existing collection
and three existing visible, nonpartial, nonsparse, nonunique compound indexes:

1. `{userId:1,createdAt:-1}`
2. `{eventType:1,createdAt:-1}`
3. `{productId:1,createdAt:-1}`

The application performs no startup index creation. DBA reviews/provisions on
TEST first. Gateway/release owner must establish one upstream event writer per
request, payload/rate limits, retention and auth/DB-failure behavior. Check mobile
handling so analytics failure does not block commerce UX; that is not proven here.
Event-only activation may be reviewed separately, but flags and green local tests
are not activation evidence. No target or production setting was changed.
Rollback: disable event gate and route events to the reviewed Node owner. Keep
already-written events; do not bulk-delete or replay uncertain acknowledgements.

## Shipping and refund policy boundaries

The pure mapping preserves source unknown/numeric status -> CONFIRMED behavior;
it must NEVER be used to infer provider proof. Order status5, shipment status8,
and cancellation-requested18 are different provider status domains. Fresh binding
and contradiction checks are still required in the unwired provider adapter.
Source linePayable is used as selling_price even when quantity>1; not divided.
The pure extractor deliberately does not pretend native `tracking_data` support.
It is a legacy translation, not the future verified native-envelope adapter.

Scheduled consultation cancellation was explicitly approved for ONE atomic refund
(booked minutes * stored session price); spec23 and its existing financial tests
remain authoritative. This change does not modify that implementation.

Store SYNC cancellation is a SEPARATE unresolved policy: Node can mark CANCELLED
without refunding, then its later webhook skips refund. Product/finance must
choose legacy sync behavior or unified one-atomic-refund on confirmed cancellation.
That question was raised separately; no new money trigger or old-balance repair
is enabled here. Do not interpret the scheduled-session approval as store approval.

## Verification record

Generator: `tools/generate-ecommerce-event-shipment-fixtures.cjs`;65 actual isolated
Node cases:15 event route/schema,25 status,7 extraction,6 outbound payload,12 history.
Real Mongoose8.9.3 is used; insert/clock are synthetic. No external account or
database is contacted. Goldens are not handwritten Java expectations. Successful
event fields are compared exactly; invalid source casts must reject before insert,
but raw Mongoose error text is intentionally redacted. The reference generator
also preserves source empty-object minimization and selected fallback quirks.

Verification COMPLETE for this local increment,not the full migration:98new tests
(65source comparisons,17event safety,10HTTP,6shipping-plan safety). Focused97
passed18:49:54 IST before one final nonunique-index guard. Final CLEAN10,549passed,
0failures/errors/skips,369suites,550main/378default-test files,4m32s,18:55:13 IST.
No source/config/resource/fixture edit after clean began18:50:38 IST. Evidence:
`maven-ecommerce-events-final-20261116.log` in this folder. A first test syntax
error was corrected before execution;no behavioral expectation was weakened.

247-method real-Mongo/Redis class compiled,but local Docker setup failed before
all methods:ZERO executed,one setup error,zero skips,35.426s,18:56:17 IST. The
four new event methods remain UNEXECUTED. Evidence:
`maven-ecommerce-events-datastore-20261116.log`. This is not a passed integration
suite. Current summary is `verification-summary.json`;inventory741Java/785Node,
415immutable files,69of69consultation presence,52heuristic unmatched. No parity
percentage. Legacy Node/payment-service/both mobiles tracked/staged checks all0.

Repeat the isolated local clean run:
`./tools/run-consultation-qa.ps1 -Offline -Clean -BuildDirectory
C:/Users/tiwaris5/vedicmeet-build/runs/qa-event-review -LogFile
audit-20261112/maven-event-review.log` (one PowerShell command).
After local Docker is available,use the same runner with `-Offline -Datastores`
and the same build directory,a separate log and no `-Clean`. Do not point these
tests at shared Mongo/Redis or load real credentials. TEST Node/mobile/provider/
load/release verification remains a separate controlled gate.

Independent fresh-reader review found no permission to activate from local mocks,
and required explicit partial shipping scope, separate store-refund policy, exact
index shapes and duplicate/privacy/availability limits. Those clarifications are
included above. It was a document reader check, not human architectural sign-off.

Full migration remains NOT_CERTIFIED: remaining implementation, real Node/Java
contracts, Mongo/Redis, providers, mobile, load/soak, ownership handoff and human
financial/release approval are outstanding.
