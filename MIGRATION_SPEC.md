# Consultation migration specification

> Current spec72 local verification (18 November 2026): **14,232passed/443suites,
> zero failures/errors/skips**. All1199verification inputs match frozen tested
> source and delivered shared project. Focused561passed; native356written methods
> compile-only,ZEROexecuted; JAR built/targeted archive checks passed. Not another
> clean compilation. Current receipt:audit-20261112/offer-stats-verification-20261118.json.
> Full migration NOT_CERTIFIED / NO-GO: native/provider/authority/HTTP/socket/load/
> restore/financial/release gates remain. Prior static route findings were not
> recomputed by this increment. All activation defaults unchanged/OFF; no deployment.

Original evidence date: 12 November 2026. Legacy source: `../Repos/new-app-server`, immutable
`origin/production` commit `735a12d3fe1001453d4e97cc58448fa77a7cd2f1` (26 October).
Target: the **existing Java working tree**, including the user's uncommitted changes.
The other nested Node copy has an older production ref and is not the baseline.

## Scope and evidence boundaries

### Spec67 — consultant mobile wallet overview (17 November 2026)

Source is `consultant-service.js:3080`, not the similarly named admin service.
App wallet screen → GET `/api/v1/cons/wallet` → consultant auth → Joi walletSchema
→ read-only earnings/balance/ranking aggregates → original HTTP envelope.
Java `/v2/v1/cons/wallet` now preserves exact balance precision, nullable rank,
conditional sixth aggregate, source BSON operators, IST windows, PG/TDS strings,
strict enum/unknown-key validation and merged/decrypted validation versus original
query handling. No wallet/ledger/timer/notification write belongs to this flow.

128 actual source output/query observations, 30 actual Joi observations and six
query templates support the implementation. Complete stable frozen default suite
12060 passed/424 suites; native profile compiled only (344 written, zero executed).
All 12 increment files delivered byte-identically after shared builds stopped.
Later shared-source deltas are not certified by that snapshot. No provider, native,
full HTTP/socket E2E, load, financial or release approval follows. Details:
`audit-20261112/consultant-wallet-overview-parity-20261117.md`.

### Spec68 — effective HTTP identity for legacy phone JWTs (17 November 2026)

The verified account, not an optional/stale signed `_id`, supplies protected HTTP
handler identity. An immutable AuthPrincipal identity copy is resolved from the
trusted account document; raw signed claims remain unchanged. Header precedence,
role/status/revocation/version checks, socket principals and public/optional
identity behavior stay unchanged. Coupon apply/validation/consultant-coupon reads
and gallery upload consume the canonical account ID without a new account lookup.

Initial real HTTP-chain regression:12failures/23cases. The final34identity cases
include genuine synthetic jti-less legacy tokens, conflicting IDs, claim retention,
body/query impersonation attempts, role/account/expiry/revocation/version denials,
write gates and real revocation/version service behavior. Focused86passed; full
frozen default12112passed/428suites,zero failures/errors/skips;1165stable inputs.
Native344methods compiled only,zero executed.8files merged byte-identically at
16:27 IST. Later13changed/5added shared inputs are not covered by that snapshot.
See `audit-20261112/phone-jwt-effective-identity-gap-20261117.md`. This is not
whole-current-tree parity, provider proof, financial approval or go-live sign-off.

The primary trace started with user consultation: booking, offers/pricing, waitlists,
quick queries, incoming-call actions, call state, timers, settlement, chat, media tokens,
notifications and related consultant/webhook actions. The active objective also includes
remaining payment, media, mobile feature/content, realtime/worker/cron and admin parity;
it has not been reduced to the locally finished slices. Repository-wide route/background
inventories are in `audit-20261112/`; they are static discovery, **not proof that every
feature in the entire app server has been ported or contract-tested**.

`tools/consultation_audit.py` reads the pinned Git objects without starting or modifying
Node. `route-inventory.csv` lists mounted methods, paths, inherited roles, validator names,
source locations and (when Java scanning is enabled) target handlers. `inventory.json`
also records observed request fields, model operations and background declarations.
The scanner is heuristic: indirect routes, dynamic registration and complete Joi semantics
require runtime/manual validation. No inferred schema is represented as a verified schema.

## 1. Common transport, security and document contracts

- Node entry: `worker.js` mounts `/api`; `rest-apis/index.js` mounts `/user` using
  `userAuthMiddleware`, and `/v1/user` using `authorization`. Both mount the user module,
  whose session router suffix is `/session`. Java exposes `/v2/...`; the gateway removes
  the Node `/api` prefix and selects the approved backend. These are not identical URLs.
- User-only prefix reads `vm-user-auth`; the shared authorization prefix accepts the roles
  permitted by Node middleware. Do not silently expand or contract these permissions.
  Relevant headers also include `authorization`, `platform-type`, `vm-user-type` and JSON
  or multipart `Content-Type`. Invalid/expired JWT, missing JWT and wrong-role contracts
  must be measured separately. JWTs are signed HS256 tokens, normally valid for 30 days.
- Most session handlers catch failures and send HTTP 200 `{success:false,message}`.
  Do **not** globally convert these to REST-style errors. `/book` has a special unavailable
  mode HTTP 400 path; inspect the exact handler for all other branches. Model/handler
  `next(error)` paths and body-parser errors can have different status handling.
- Response ObjectIds are hex strings; Date values use UTC ISO strings with milliseconds.
  Absent/undefined fields and explicit `null` are different. Java's global `non_null`
  value inclusion now omits unset POJO properties while retaining explicit BSON/Map
  null entries. Per-DTO null-versus-absent behavior still needs endpoint fixtures.
- Waitlist `_id` is a BSON ObjectId; `user_id` and `consultant_id` are commonly strings;
  wallet/relationship collections often use ObjectIds. Match each actual query type.
- Internal call/timer `roomId` means **waitlist ID**; `join_call_room.roomId` means the
  **chat thread ID**, and the payload separately supplies `waitlistId`.
- Do not reproduce embedded FCM tokens, provider credentials, private keys or connection
  URIs in this specification. Test users and secrets are synthetic; no production I/O.

## 2. User-session endpoint inventory and behavior

All suffixes below are mounted at both `/api/user/session` and `/api/v1/user/session`
by Node. Consult `rest-apis/modules/user/session.js` at the pinned commit for exact
source branches. Java maps corresponding suffixes beneath `/v2/user/session` and
`/v2/v1/user/session`. Unless explicitly stated, success is HTTP 200 and caught business
failure is HTTP 200 `{success:false,message}`. Financial writes remain independently gated.

| Method/suffix | Input and reads/writes | Successful response and significant branches |
|---|---|---|
| POST `/coupon-status` | JSON `coupon` or `code`, consultation/recharge context and pricing inputs; v2 coupon lookup with legacy fallback | `{success,data,message,version}`; legacy fallback can also include `deprecated`; invalid eligibility must preserve the Node message |
| GET `/request-forms` | Authenticated ID; aggregate waitlists with non-null `request_form`; group six identity/birth/marital fields; count and sort descending | `{success:true,data:[{request_form,count}]}`; no writes |
| GET `/waitlist-count` | Query `userId`; `Waitlist.getWaitlistCount` default completed-only filter | `{success:true,data:number}`; do not silently replace the requested ID without documenting authorization implications |
| POST `/book` | JSON `sessionMeta:{consultantId,mode,slotDay?,slotTime?:{from,to}}`, optional `fcmToken`, `isOfferApply`, `couponCode`, `trafficSource`; remaining fields are intake form | `{success:true,data:waitlist}`; mode-unavailable branch HTTP 400. Consult section 3 for side effects |
| POST `/book-fixed-session` | `preferredDateAt`, `preferredTimeAt`, `selectedLanguage`, `problemDescription`, `kundaliList`, `category`, `fcmToken`, `device_info`, `device_id` | Fixed-session request row and original response; exact slot/pricing validation needs differential fixture coverage |
| GET `/waitlist-status` | Authenticated user/device, `platform-type`; waitlists, wallet topups, seeds, review-upload reads | `{success:true,data:{...}}`, including accessibility/settings/history/review flags; current October rules must be compared field-by-field |
| GET `/consultant-follow-up-messages` | User ID; chat follow-up HTTP read with timeout; enrich via waitlist/consultant reads | `{success:true,data:[]}` if chat returns no list; catch returns `{success:false,message,data:[]}`; normalize relative media URL |
| GET `/waitlist-history` | User ID; newest-first waitlists with consultant lookup | `{success:true,data:[...]}`; returned Exotel rows with stored mode `chat` display mode `call`; do not change persisted mode |
| GET `/get_live_events` | Live event status read | `{success:true,data:[...]}` |
| POST `/block-chats-to-consultant` | `waitlistId`, `canConsultantAccessHistory`; user-owned waitlist read/update | `{success:true,message:'Chats blocked to consultant'}`; missing ownership gives `Waitlist not found` |
| POST `/recharge-status` | `waitlistId`, `type`; user wallet, hold amount, consultant rate and progress state; extend waitlist and Redis clock | `data` is the Node string, including misspelled `successfull_extended` or `recharge_required`; extend only once |
| POST `/call_status` | `type`, `appState`; pending `callInitated` row read/update/delete plus accept/cancel transition | Node branch-specific envelope; test `pick`, `cancel`, `voip_accepted` and foreground/background separately |
| POST `/upload-playstore-screenshot` | multipart `type` and `file`; existing upload check, media provider, upload row | `{success:true,message:'Screenshot uploaded successfully',data:...}`; duplicate upload rejected |
| POST `/get-progress-call` | Authenticated user ID; progressing waitlist read | `{success:true,message:'fetched successfully',data:{waitlistId,roomId,channel,callStatus,permissions}}`; no active row gives `No call in progress` |
| POST `/create-query` | JSON `queryText`, optional `requestForm`; trim and cap at 2000 characters; daily waitlist lookup, insert and consultant distribution | `{success:true,message:'We will notify you when a consultant is ready.',data:{id,dayKey,status:'pending'}}`; duplicate day has `code:'DAILY_LIMIT'` |
| GET `/today-quick-query` | User ID and **UTC** `YYYY-MM-DD` day key; aggregate optional consultant | `{success:true,data:{...query,waitlist:query}}`; assigned consultant forces returned status `completed`; otherwise preserve truthy status or use `pending`; none gives `No query found` |
| POST `/accept_incoming_session_request` | `roomId`, optional `type`; actor from auth; invoke common accept state machine | `{success:true,message:'Successfully fetched!',data:...}`; first/duplicate/ghost behavior must be distinguished |
| POST `/generate_token_1to1` | `roomName`, `canPublish`; identity from authenticated `_id`, **never display name** | `{success:true,message:'Successfully created!',data:tokenData}`; publish defaults true unless literal false; room fallback is random `room_...` |

Supporting consultation surfaces include `rest-apis/modules/consultant/session.js`,
`rest-apis/modules/waitlist.js`, `rest-apis/modules/call.js`, the Exotel webhook/router,
`sockets/namespaces/app.js`, `/live_event`, `utils/classes/waitlist.js` and `call.js`.
The generated full inventory is authoritative for their discovered mounted paths; their
presence alone does not complete the deep contract review described above.

## 3. Booking flow and persistence boundaries

Screen -> user-session route -> current `pricing.service.js` through business logic ->
waitlist/offer/user/consultant/relationship/slot/ledger models -> chat thread -> Redis,
call timers, notifications and next-user selection.

1. Read consultant and price, reject missing consultant and blocked relationship.
2. Reject **any** active user waitlist with status waiting/blocked/missed/progress/initiated.
3. Load current user and normalize FCM tokens: valid nonempty strings, deduplicate,
   incoming token last, latest three only. Never record real tokens in diagnostics.
4. Calculate current offer/coupon price and duration from production pricing service.
   Ordinary paid consultations require the configured minimum balance. July pricing
   alone is not a complete specification of October v2 coupons and offer windows.
5. **Snapshot the offer, do not consume its usage at booking.** Node explicitly defers
   finalization until completion so cancelling a waitlist does not spend eligibility.
6. Create chat thread; snapshot intake, pricing, coupon, device, priority and timestamps
   on waitlist. Scheduled mode reserves a slot and charges wallet/ledger per Node rules.
7. Feed the first intake message. If the consultant can serve the selected mode and the
   queue is ready, initiate call; otherwise preserve the queue behavior and response.
8. Node has detached work and multi-document non-atomic paths. Java transaction/outbox
   improvements are intentional safety differences requiring explicit parity approval,
   not reasons to reintroduce Node races or to claim byte-for-byte side-effect parity.

Java must use a real Mongo replica set for transaction verification, not H2. An annotation
alone is not proof: assert rollback of waitlist, slot, wallet, ledger and outbox on failure.
Java-only locks do not serialize concurrent Node writers. A whole consultation must have
one backend owner until completion; never split its booking and call events across stacks.

## 4. Call lifecycle, timers and background flow specification

- Waitlist states: waiting, initiated, progress, canceled, completed, blocked, missed.
  Redis call hash additionally uses partially_accepted and accepted; do not confuse the
  Redis vocabulary with Mongoose waitlist enum values.
- Initiation checks current parties, closed state, balance, consultant mode and busy
  participants; sends reachability/incoming notifications; writes call hash and
  call-initiation record; schedules missed-call timer. Current Exotel branches, auto-switch
  payloads, retry policy and price engine need their own verified provider fixtures.
- First accept records partially_accepted. A distinct second participant starts progress,
  cancels missed timer and starts duration clock. Repeated accepts must not charge twice.
- `join_call_room` carries `waitlistId`, chat `roomId`, channel and legacy misspelled
  `accessbilities`. Preserve current Node coupon/mode accessibility branches.
- Duration TTL is a billing clock, not disposable cache. Extension and reconnect must
  preserve elapsed billing and must not reset a completed/canceled session.
- End/timeout compete for one progress -> completed claim. Completion computes amounts,
  updates wallet and ledger, records completion/logs, clears runtime state, notifies both
  parties, finalizes coupon/offer and advances the queue. Side effects must be retry-safe.
- Java settlement rejects non-Java-owned Redis hashes before any money/database work,
  uses the stored waitlist parties, rejects conflicting supplied/hash identities and binds
  both parties into the atomic Mongo claim. These guards do not stop unmodified Node
  writers: full-life-cycle ownership and gateway isolation remain required.
- Discount consumption happens after the completion claim, not at booking: update the
  per-user coupon/offer state, v2 usage/redemption log and applicable influencer ledger.
  The Java implementation includes this in the money transaction. This stronger atomicity
  boundary differs from Node's best-effort finalization and requires integration approval.
- Background inventory includes missed retries, queue/timer jobs, consultant availability,
  presence/online time, stats and notification/reconciliation work. See generated inventory
  for names/schedules. A named Java method does not establish scheduling/ownership parity.
- Provider boundaries: chat REST/Socket.IO, FCM/APNs, LiveKit token/egress, Exotel telephony,
  Redis and Mongo. Unit mocks prove handling of a simulated response, not provider delivery.

Transport follow-up: `NodeBodyParserFilter` runs before security and enforces the
100 KiB inflated JSON/form limit, strict object/array JSON and replayable request
bytes. `RoleInterceptor` now chooses user/shared-user/consultant inherited roles
and headers using Spring's matched pattern. Migrated unknown routes and wrong
methods return HTTP 200 `{success:false,message:"Incorrect route"}`. Malformed
JSON status/shape is tested; exact V8 error wording and nested form DTO semantics
are not certified. These changes do not authorize any writer/provider flag.

## 5. Current production settlement formulas (money-critical)

Source: `utils/classes/call.js`, `computeCallSettlement`, pinned commit above.
Duration is measured in **seconds**, converted to fractional minutes; do not round up
whole minutes. Monetary outputs use Node `roundMoney` (round to two decimal places).

Let `m=max(seconds,0)/60`, base rate `b`, offer duration `d` seconds, offer price `p`.

| Type | Within offer window | Beyond offer window |
|---|---|---|
| NORMAL | `m * session_info.price` | same |
| PER_MINUTE | `m * p` | `(d/60)*p + ((seconds-d)/60)*b` |
| FIXED | `p` | `p + ((seconds-d)/60)*b` |
| PERCENT | `m * (b * (1-p/100))` | `(d/60)*(b*(1-p/100)) + ((seconds-d)/60)*b` |

For PERCENT, compute the discounted rate first, then multiply by fractional minutes,
matching Node's floating-point operation order. Algebraic reassociation can change the
final rounded amount by one paise at a boundary; the oracle suite tests this explicitly.

An offer-variant coupon obtains type/duration/price from its variant. A v2 coupon with
`couponId` and nonzero `discountWindowSeconds` synthesizes this offer from the snapshot:
type `pricingType || type || PER_MINUTE`, duration `discountWindowSeconds`, price is
`discountPercent` for PERCENT, otherwise `price`. Do not skip it merely because variantId
is absent. A variant with no loaded offer falls back to the Node non-offer rate path.

Prepaid SESSION: `sessionMinutes=session_info.sessionMeta.sessionTimeInMinutes`;
`prepaid=sessionPrice*sessionMinutes`. Beyond its duration, base adds extra minutes at
the consultant's current default rate and user wallet delta is **negative extra cost**.
Within duration, consultant-ended (`cons` or `consultant`) calls charge used minutes and
refund unused prepaid minutes; user/system-ended calls retain the prepaid amount.
Consultant settlement is **not zero** in current production.

Platform percentage is boosted 70, consultant-offer 50, otherwise `100-platformShare`.
A matching CONSULTANT/CONSULTATION v2 coupon with truthy consultantShare overrides it.
Platform amount is base * percentage/100; consultant amount is base minus platform.
Existing first-purchase conversion rules may suppress consultant payout separately.

## 6. Verification and release gates

- Preserve all default migration/worker/provider safety switches. Never enable real calls,
  money movement, OTP, FCM or external recording just to make tests green.
- Add regression tests tied to Node source behavior, not to stale July expectations.
- Parameterize time/window/price boundaries, missing/null data, duplicate/out-of-order
  events, database/provider failures and concurrency. Test HTTP and state/ledger effects.
- Run full Maven tests on Java 17 using an isolated repository and sanitized environment.
- Separately execute replica-set Mongo and real Redis tests. If infrastructure is missing,
  report BLOCKED/NOT RUN, never count skipped container tests as successful coverage.
- Differential HTTP/socket tests need two isolated fixtures, Node/Java TEST deployments,
  provider sandbox credentials and real mobile checks. No production calls or load tests.
- Final release requires zero unexplained contract diffs, verified transaction rollback,
  duplicate settlement and simultaneous acceptance tests, realistic load/soak evidence,
  provider delivery/recording evidence and explicit operational sign-off.

**Passing the local suite is necessary, but does not by itself establish 100% functional
parity. Unverified features and inaccessible sources remain open in AUDIT_REPORT.md.**

## 7. Evidence collected in this audit

- Current cached production SHA is pinned above; the actual deployed SHA was not queried.
- Latest static scan: 785 mounted Node routes, 690 Java mappings; all 69 consultation-related
  routes have a static mapping. Presence is not functional parity. The two previously
  missing consultant call/coupon paths are implemented as described in section 8.
- Latest clean local suite: 5,250 tests passed, zero failures/errors/skips, 190 suites
  (`audit-20261112/maven-payout-final.log`). It includes 1,570 comparisons
  against actual pinned Node functions (693 settlement, 221 booking pricing, 432 Exotel
  classification, 224 consultant follow-up formatting), plus the admin/media/payout
  coverage detailed in sections 15–16. Older totals below are historical evidence.
- Full context and standalone MockMvc are exercised. They do not prove real provider or
  database behavior, all middleware contracts, or every consultation branch.
- Fourteen real Mongo replica-set/Redis methods are supplied in the explicit `datastore-it`
  profile. Compilation succeeded, but Docker setup failed before any method executed
  (`audit-20261112/maven-payout-datastore.log`). The setup error is not passing coverage.
- Full live Node-versus-Java contracts, TEST provider delivery, 100-user app load/soak and
  operational cutover were not performed. No production environment was contacted.

The earlier transport follow-up clean run passed 1,906 tests with no
failures/errors/skips; see `audit-20261112/maven-release-followup.log` and the
follow-up section of `AUDIT_REPORT.md`. Earlier counts above describe the initial
audit, not additional integration coverage.

This specification is a reviewed core plus an explicit remaining-work ledger, **not** a
claim that every DTO/conditional in every one of the discovered Node routes is documented.
See `AUDIT_REPORT.md` and `audit-20261112/verification-summary.json` for the release verdict.

## 8. Consultant follow-up entry/read/coupon port

### Source and complete request path

Production consultant app `HistoryOrderCard.js` -> `controller.waitlist.callUserNow` ->
Node `POST /api/cons/session/call_user_now` -> consultant's completed waitlist -> user/
master -> `consultant_daily_calls` -> Exotel -> `exotel_direct:<sid>` -> callback ->
consultant follow-up history. Java equivalent lives at `/v2/cons/session/call_user_now`.

Production `screens/sessions.js` / `components/commons.js` ->
`controller.sessions.generateAndShareEcommerceCoupon` -> Node
`POST /api/cons/session/generate_and_share_ecommerce_coupon` -> `ecommerce_coupons` ->
chat REST message -> existing mobile toast. Java uses the same suffix under `/v2/cons`.
This creates a real coupon for the existing store; it does not port the entire commerce
checkout/redemption backend.

### Contracts

| Endpoint | Inputs and behavior | Responses and significant boundaries |
|---|---|---|
| POST `/v2/cons/session/call_user_now` | Consultant mount auth headers; JSON `waitlistId`; lookup is scoped to authenticated consultant and must be completed. Normalize own phone and user phone/intake fallback. Read `masters.consultantDailyCallProps`, reserve a direct-call record, then dial exactly once in this invocation | HTTP 200 `{success:true,message:'Call initiated. You will receive an incoming call shortly.',data:{callId,sid?}}`. Plain Node `next(error)` business failures use HTTP 500 with `{success:false,message}`. Missing ID, phone, owned record, completed status or active user retain Node messages |
| POST `/v2/cons/session/generate_and_share_ecommerce_coupon` | Consultant mount auth; JSON `waitlistId?`, `userId?`, `threadId?`; resolve from the owned waitlist or confirm an owned matching thread. Active user required. Allocate code atomically and insert actual defaults, then chat-share | HTTP 200 `{success:true,message:'Coupon generated and shared in chat successfully!',data:{coupon,code}}`. Plain business errors HTTP 500. Chat failure after insert still returns success, as Node does |
| GET `/v2/cons/session/waitlist_history` with `consultationType=follow_up` | Authenticated consultant; latest 100 `consultant_daily_calls` sorted newest first; populate selected user/waitlist fields; format duration, recordings, form/session defaults, zero consultant amount | HTTP 200 `{success:true,data:[...]}` with no extra message. Ordinary history retains its existing envelope |
| ALL `/v2/webhook/exotel/call-status` | Authenticated application callback secret in `x-vedicmeet-exotel-token` or query `token`. Merge query/form parameters and JSON body with body precedence. Classify flattened `Legs[0][Status]`/`Legs[1][Status]` exactly as Node. Only Java-owned direct-call records | HTTP 200 `{success:true,data:result}`; processing failure `{success:false,message:'error in exotel webhook'}`. Forged/missing secret is HTTP 401, a deliberate security change. Default-off/global-write gate returns the existing migration failure envelope without executing |

The existing consultant raw-token header convention is retained. The separate auth filter/
role hardening is described above; these new endpoints do not add a different login scheme.

### Direct call calculations, persistence and concurrency

- Node master defaults: `audioCallLimitInMins=2`, `maximumCallsPerDay=5`, `callPerUser=1`
  when the numeric configured value is zero/absent/invalid. Call limit is clamped to
  `max(30,min(minutes*60,14400))` seconds. Day key is UTC `YYYY-MM-DD`.
- Daily and per-user quota checks count **completed** calls. A same-user initiated record
  created at or after `now-180000ms` rejects another dial. Private-history UI counts a
  recent initiated call only when its age is **strictly less** than 180000ms. Preserve
  this small existing boundary difference rather than silently making them identical.
- Reservation runs in a Mongo transaction. Updating the shared
  `java_direct_call_claims` document for consultant/day before checking/inserting prevents
  concurrent Java transactions from passing the checks with write skew. Write conflicts
  abort before dialing. This is not a lock on unmodified Node writers.
- `consultant_daily_calls`: ObjectId consultant/user/waitlist IDs, UTC dayKey, status
  initiated/completed/unanswered/failed, optional callSid/recordingUrl, numeric duration,
  metadata and timestamps. Java adds owner `java`; `_id` is allocated before the call.
- Provider request is URL-encoded Basic-auth `POST /v1/Accounts/<sid>/Calls/connect.json`
  with Node `From/To/CallerId/Record/CallType/TimeOut/TimeLimit/CustomField` and callback
  events answered/terminal/ringing. `CustomField=direct_call:<recordId>` permits a callback
  to correlate before SID persistence. SID cache TTL is one hour, not a billing clock.
- Explicit rejection marks an initiated attempt failed. Unknown transport/server outcome
  stays initiated with UNKNOWN metadata and no automatic redial; this is a documented
  safety deviation from Node. A later SID cache failure does not hide carrier acceptance.
- Callback atomic filter binds owner and current SID. Positive conversation/completed
  events complete the record; missed/declined terminal events mark unanswered. Later
  non-completed events cannot downgrade completion or reduce duration. Full payloads,
  phone data and callback tokens are not copied into callback audit metadata.
- Direct calls are non-wallet follow-ups. They must not create ordinary waitlist billing
  clocks, debit user wallets, or credit consultant consultation ledgers.

### Coupon structure and side effects

Code remains `<two cleaned name letters><DDMMYY><counter>`; one-letter/empty name cleanup
uses Node's X fallback. `NODE_SERVER_TIME_ZONE` must match the deployed Node timezone;
UTC is the supplied default and the deployed timezone still needs operational confirmation.
An atomic counter seeded from existing count plus the verified non-partial unique `code`
index replaces Node's concurrent count/find/create race. Existing-code collisions allocate
another number; they never update an existing coupon.

Persist Node/Mongoose defaults: scope PRODUCT; empty product/category lists; PERCENTAGE
10; minOrderAmount 500; maxDiscountAmount 0; usageLimit 1; usedCount 0;
SPECIFIC_CONSULTANTS and SPECIFIC_USERS with BSON ObjectId lists; consultant percentage
share 10 on TOTAL_PRICE; minConsultationMinutes 25; startsAt now; endsAt +14 days;
status true; isDeleted false; timestamps and __v 0. `reservedCount` is absent because the
production strict schema drops the unlisted field. The chat payload contains the exact
gift text and ecommerce_coupon metadata, sender identity and thread ID.

The ownership checks, atomic allocator, secret callbacks, safe infrastructure-error text,
unknown carrier outcome handling and monotonic callback state are intentional improvements
that need rollout review. Valid current mobile payloads and success envelopes are retained.
Do not silently advertise these changes as byte-for-byte failure/side-effect parity.

### Default gates and verification remaining

All new execution/provider switches remain false. `ExotelSafetyGuard` refuses enabled
direct calls without migration/session writes, Exotel, authenticated callback handling
and explicit `VEDICMEET_OWNERSHIP_DIRECT_CALL=java`. The sanitized QA wrapper forces these
flags off and uses only synthetic/loopback dependencies. Provider test values must come
from environment injection, never committed credentials. Callback query tokens require
ingress/access-log redaction before any TEST/public exposure.

Fourteen real-datastore methods now include same-user parallel reservations, concurrent coupon
allocation, admin profile persistence and payout rollback/replay/races, but local Docker
setup prevents their execution. Provider delivery, actual
mobile follow-up/chat journeys and whole-stack differential verification remain open.
Ordinary Exotel consultation lifecycle/settlement callbacks are NOT implemented by this
direct-call handler; keep them Node-owned until their separate parity work is complete.

## 15. Admin consultant create/update and image transport

### Endpoints, input and contracts

| Node source -> Java target | Input | Branches and response |
|---|---|---|
| POST `/api/admin/consultant/add` -> `/v2/admin/consultant/add` | Admin/sub-admin authorization; JSON, URL-encoded or multipart fields; optional `profileImage` file | Validation failure HTTP 400 `{code:400,success:false,error:false,message,result:[]}`; duplicate phone/email/name or invalid referral HTTP 200 `{success:false,message}`; success HTTP 200 `{code:200,success:true,message:"Consultant created successfully",result:consultant}` |
| PUT `/api/admin/consultant/update` -> `/v2/admin/consultant/update` | Same role/form transports; `consultantId` required; optional `profileImage` | Same validation/simple-failure envelopes; missing consultant is a business failure; success message `Consultant updated successfully` |

Complete accepted keys/types/rules are pinned in `src/main/resources/admin-profile-joi-schema.json`.
This is generated from the actual admin create schema and mobile-consultant update schema
used by these two routes, not inferred from Java DTOs. Unknown root keys, including direct
wallet/status/nested-details mass assignment, are rejected. Joi's converted values are
used for validation only; Node handlers consume raw body values. Preserve string/form
versus JSON number/boolean distinctions and the schema's declared first-error order.

The source validator merges body/query/params for validation but handlers use raw body.
The new handler tests certify ordinary body/form requests; unusual mixed-query/body and
encrypted-validation payloads still need whole-stack differential fixtures. Do not count
the pinned schema checks as runtime verification of Node's Express parser/Mongoose stack.

### Create flow and stored rows

1. Check both global migration-write and independent admin-profile gates before execution.
2. Validate; preflight phone, email, name and optional referring consultant. Create identity
   lookups use `details.phone`, `details.email`, `accountName` and `isDeleted:false`.
3. Upload optional profile image outside the transaction. Source passes `folder:"cons"`,
   but `awsUpload` reads `type`, so the actual object prefix is `Vedic_Meet/general/`.
4. Start a Mongo transaction; increment the shared Java admin-profile fence before
   repeating all duplicate/referral checks. This protects only cooperating Java writers.
5. Build the source defaults: pending approval, active/not-deleted account, wallet zero,
   offline availability, source education/limits/device defaults; input userName becomes
   accountName, consType is cleared, details.phonePrefix is `91` regardless of countryCode.
   Raw string score is parsed like JS parseInt; non-finite values render null. Raw truthy
   price constructs `{default:raw,privateCallOnLive:29,platformShare:50}`; JSON zero stays
   zero while form string `"0"` enters that branch. Skills/language/expertise scalars wrap
   in arrays. Source conditional qualification/platform clearing is retained.
6. Insert consultant with ObjectId and `__v:0`; explicit source `created_at` and price date
   are retained. The source consultant schema has no automatic timestamps. Create the
   optional referral, wallet and consultant boost inside the same transaction. Wallet
   retains userType `cons`, String coins, paidAmount/savedAmount zero and status true.
7. Only after successful commit, trigger registration notification best-effort. A failed
   notification does not fabricate account rollback or return a misleading create failure.

### Update flow and transaction boundary

Validate and load the consultant, preflight identity edits, then upload twice if an image
is present. Preserve the two source keys (`image` and `profileImage`) rather than collapsing
the side effect. Inside the fenced Mongo transaction, re-read the current row, repeat
duplicate checks excluding self, and apply changed scalar/dotted nested fields only.
Preserve wallet and unedited price platform share/private-call settings. Source score
resets to zero when omitted; absent nested profile fields otherwise stay unchanged.
Invalidate old and new consultant authentication cache identities after commit.

Correct dotted identity/self-exclusion queries and initialized device merging are deliberate
fixes for the source update bugs. A missing consultant uses a safe error rather than the
source's missing-MESSAGE ReferenceError. Duplicate `profileImage` parts fail without a
write rather than selecting a file or copying Node's array TypeError. Invalid-DOB BSON
behavior is not certified by the mapper's JSON-null fixture; run real datastore and
whole-stack invalid-date fixtures before claiming that edge is compatible.

### Image/S3 behavior and failure handling

For lowercase `.jpg`, `.jpeg`, `.png`, `.webp`, Node uses Sharp resize width 1280 and JPEG
quality 70, including enlarging small images. Java implements matching dimensions/encoding
with bounded ImageIO/TwelveMonkeys decoding and JPEG output; lossy bytes are not promised
identical to libvips. Original filename extension and supplied MIME are retained, even
when they say PNG/WebP but stored bytes are JPEG. Uppercase extensions bypass conversion.
Other multipart file types pass through this helper; support/chat MP4/M4A-to-MP3 remains
unimplemented here and must stay Node-owned.

Default settings: `MEDIA_UPLOAD_ENABLED=false`, `ADMIN_CONSULTANT_PROFILE_ENABLED=false`,
max file bytes 10485760, max multipart request bytes 12582912, max decoded/resized pixels
40000000. Limits and corrupt-image rejection are reviewed safety differences. The QA
wrapper overrides execution flags off and never resolves real AWS credentials.

S3 is deliberately not in a Mongo transaction. Known new keys after later failure are
recorded in `java_media_reconciliation` with `REVIEW_REQUIRED`; never delete a possibly
committed reference. There is no automatic orphan-cleanup worker. An unknown PUT outcome
before key return requires object-inventory/reference reconciliation. No old image is
deleted automatically. Partial static AWS credentials fail; blank legacy fields select
the normal IAM credential chain. Code sends no public-read ACL or bucket-policy changes.

### Evidence and release requirements

- `generate-admin-profile-fixtures.cjs`: 674 real Node mapper cases and 1,495 actual Joi
  schema cases; only the selected functions/schema modules execute with allowlisted,
  synthetic dependencies. No legacy application startup or provider connection.
- `generate-media-fixtures.cjs`: 12 actual Sharp image/helper outputs from Node. The
  reference uses Sharp 0.34.5 from the pinned pnpm lock (not the package's ^0.34.3 minimum);
  Joi 17.13.3/address 4.1.5 are likewise version-checked. The deployed dependency lock
  still requires operational confirmation, as the source snapshot is cached.
  Real Java SDK HTTP PUT/GET runs on ephemeral loopback using fake credentials; dimensions,
  encoding, colors, original MIME/key, SigV4 and no-ACL behavior are checked.
- MockMvc checks JSON/form/multipart, PUT files, repeated fields, empty body, errors,
  role/write gates and duplicate-file rejection. Store/service tests inject failures and
  assert preflight-before-S3, partial updates, commit effects and media reconciliation.
- Real Mongo replica-set tests now include account/wallet/referral/boost rollback and
  persisted nested-field/funds behavior. They must actually execute on local Docker;
  compilation and mocks are not transaction proof.
- TEST AWS role/bucket/encryption/access policy, actual S3 readback and mobile/admin
  presentation remain unverified. Keep both gates off until these pass. Temporary IAM,
  encryption, private policies and redacted access/CloudTrail/CloudWatch monitoring must
  be reviewed by the account owner. Monitoring/storage/request/KMS costs need a regional
  estimate; no AWS resources were provisioned during this work.

## 16. Admin payout workbooks and settlement bookkeeping

### Source, caller and endpoint inventory

Source is `rest-apis/modules/admin/payout.js` -> `utils/classes/payout-service.js`, its
actual Mongoose payout/track/wallet schemas and `getWalletDateRangeExclusiveIst` in the
production date helper. No admin frontend repository was available to verify its screen.
Trace is admin export/upload -> payout route -> native workbook/parser -> Mongo
consultant/bank/master/ledger reads or transactional payout/claim/ledger/balance writes
-> existing media-upload adapter for the audit sheet. There is no consultation Redis
billing timer, mobile push or bank-transfer provider call in this flow.

| Node `/api/admin/payout` suffix -> Java `/v2/admin/payout` suffix | Request and response |
|---|---|
| GET `/export` | Query optional String page/limit/search/month/year; real `Payout Sheet` XLSX download with 14 source headers and attachment filename `<epoch>_payout.xlsx` |
| GET `/export-with-period` | Query page/limit/search/filter/startDate/endDate; same workbook plus Status and the source period text (16 columns) |
| POST `/upload-with-settlement` | multipart field `payOut` containing the filled sheet; JSON/form without a file returns a missing-file business failure when enabled; successful body `{code:200,success:true,message:"Payout settlement completed successfully",result:{message,totalProcessed,totalSettled,skippedRecords}}` |
| GET root | Existing active-consultant/faceted wallet/bank list, payable coins String and total |
| GET `/specific-month` | Query month/year/search; snapshot list and track, with legacy media-prefixed payoutSheet |

List-schema errors use HTTP 400 `{code:400,success:false,error:false,message,result:[]}`.
Handler failures retain HTTP 200 `{code:500,success:false,message,result:{}}`; unexpected
infrastructure details are redacted. Workbook success is binary XLSX, not CSV/JSON. Query
validators for list/basic export/specific-month accept only their five source keys.
Mixed duplicate-query/body validation and every browser download behavior still need
whole-stack comparison; a MockMvc controller check is not admin frontend verification.

**Deliberate authorization fix:** all five Java routes require ADMIN/SUB_ADMIN and current
account validation. The Node router accidentally omits adminAuthMiddleware here. Never
preserve public bank-data exports or public settlement just to match that vulnerability.
The client must send its admin Authorization token; unauthenticated old integrations need
to be updated before routing these endpoints to Java.

### Export calculations and time boundaries

Basic export aggregates active/non-deleted consultants, non-transfer consultant ledgers,
PAN and BANK documents; unwraps wallet data, preserves optional bank rows, projects source
fields and sorts newest joined first with raw-string skip before parsed limit. Export
search is ignored by the source and remains ignored; the separate list applies its legacy
AND of unescaped name/userName regexes. Displayed fee is available credit-minus-debit,
then PG default 2.5%, then TDS default 10%, rounding the exact binary double to two places
after each fee. Raw numeric zero defaults but String `"0"` is truthy and means zero charge.

Period filters use the CURRENT source helper, not its obsolete commented calculations:
IST day bounds; current ISO Monday week; current/previous month; preceding three/six full
months; previous calendar year; named month in current/previous year; strict inclusive
custom YMD dates, otherwise today's fallback. The helper returns an exclusive end, but
this payout export actually queries `$lte`, which is retained as a legacy boundary quirk.
It also displays range dates with Node's host timezone, not IST: `NODE_SERVER_TIME_ZONE`
defaults UTC and must match deployment. Consequently an IST midnight can display as the
previous UTC date. Headers/month strings retain that behavior rather than silently moving
which income is exported. Date ranges, workbook cells/types/widths/freeze and full Mongo
pipelines are compared with actual Node function/workbook outputs.

### Import, persistence and monetary transaction

1. Require admin auth/global writes plus payout execution. At enabled startup,
   `PayoutSafetyGuard` additionally requires media upload, `PAYOUT_REVIEW_APPROVED=true`
   and `VEDICMEET_OWNERSHIP_PAYOUT=java`. All default to disabled/Node ownership. An
   approval flag is an operator declaration, not proof or an automated financial sign-off.
2. Parse the original workbook bytes before S3 or DB. Read the first sheet, remove empty
   rows, use source headers as field names, derive period from the final header, and keep
   totalProcessed as all nonblank data rows, even missing-ID rows skipped by the source.
   Preserve values/types; Excel date cells become dates, no formulas are evaluated.
3. Enforce bounded bytes/expanded package/rows/columns. Reject duplicate headers,
   duplicate consultant rows, invalid ObjectIds, negative/nonfinite amounts, formula/
   macro/external-link packages and impossible explicit paid dates before financial
   execution. These are intentional validation restrictions, not arbitrary-input parity.
4. Store the original sheet through the media adapter with its extension/MIME and payout
   prefix. Java does not re-download from a public media URL. Private-bank-data policy,
   encryption, access logging and usable authenticated downloads require TEST verification;
   no bucket ACL/policy or AWS resource was changed here.
5. In ONE Mongo transaction, atomically write a per-consultant/period Java claim before
   duplicate reads. Canonical date ranges identify formatted period variants; non-date
   legacy headers include upload month/year. Existing settled claim, legacy meta.period,
   consultant-bound bank reference or overlapping legacy payout-date evidence prevents
   another debit. This is not a lock on unmodified Node writers: single-owner cutover
   and historical payout reconciliation remain mandatory.
6. Require the consultant to exist. Build the payout document using actual strict-schema
   fields/casts. The source drops `period` from payouts; only the Java claim retains it.
   Payout consultantId is ObjectId; accountNumber is Number (including legacy leading-zero
   loss), dates are BSON dates, status true; payout has no automatic timestamps. Preserve
   this schema until a separately approved bank-account String migration.
7. Only exact Status `Paid`, amount >=1, truthy wallet and enough balance create a debit.
   Use an atomic exact-old-wallet plus numeric `$gte` condition and source binary rounding;
   never overwrite an intervening credit/debit from a plain read/decide/update. Write
   numeric-coins wallet ledger with payout flags, source reason/meta/default fields,
   timestamps and payout-date behavior. If balance is insufficient or row is not Paid,
   source payout snapshot is recorded but wallet/ledger are untouched.
8. Payout row, ledger, consultant wallet, claim and track commit/rollback together. A
   recorded unpaid snapshot can later be upgraded to Paid without creating another payout
   row; a settled replay cannot debit again. Track preserves source month/year/period,
   media key, settlementDate and period dates. A known S3 key after DB failure goes to
   REVIEW_REQUIRED reference reconciliation; uncertain commit never triggers blind deletion.

### Explicit preserved quirks, fixes and unresolved financial gates

- Source opens a session but does not attach its bulk writes or commit it. Java does not
  copy that partial-write bug. Transaction and race behavior still require actual replica-
  set execution; mocked store tests are not proof of rollback.
- Source's dedupe reads a `period` field its strict payout schema drops, and duplicate
  rows in one unflushed batch can double-debit. Java uses a durable claim and rejects
  duplicate rows. Legacy ledger metadata/dates are checked, not assumed complete.
- Source clears its ledger batch before building the response, so published
  `totalSettled` is always zero. This response quirk is preserved for compatibility;
  it is NOT a trustworthy financial/reconciliation metric. Count committed ledgers/claims.
- Paid Date present leaves ledger payoutDate start/end null in Node, despite the payout
  snapshot having period dates. Valid date behavior is preserved. Invalid source
  `31/02/2026` can roll to February 2031 through permissive Moment parsing: Java rejects
  that impossible date instead. Other permissive textual-date edge cases are not certified.
- Source debits only uploaded WithdrawAmount, not separate PG/TDS withholding amounts.
  No new tax/posting policy was invented. Finance must confirm intended accounting and
  repeated-month residual handling before Java can own settlements. Bank transfer itself
  is performed outside this API; a `Paid` cell is operator input, not provider confirmation.
- Blank bank transaction references, partial payouts and historical duplicate cleanup need
  operational policy/reconciliation approval. Claims do not establish bank-provider
  exactly-once semantics. Do not enable Java and Node settlement writers together.
- Current import supports value-only XLS/XLSX and limits of 10 MiB input, 50 MiB expanded
  ZIP data, 256 parts, 10,000 data rows and 64 columns. Other SheetJS formats, formulas,
  oversized files and browser-specific downloads are not claimed compatible. Actual
  transaction duration at the batch limit needs measurement; transient conflicts fail
  safely and require retry, never a hidden second external transfer.

### Verification artifacts

`generate-payout-fixtures.cjs` executes the actual pinned Node class/date helper with
locked moment 2.30.1/timezone 0.6.0, excel4node 1.8.2 and mongoose 8.9.3, without importing
its startup mkdir/credentials/DB code. Fixtures cover 160 payable values, 150 IST ranges,
four real binary Node XLSX workbooks, 32 source/Mongoose-cast row mappings, and 14 date
examples (one intentionally rejected unsafe rollover). The model cast is offline schema
evidence, not a database write. HTTP, package/input, gate, duplicate, wallet-CAS and provider/
commit-failure tests cover Java. Four additional real Mongo methods cover rollback,
snapshot upgrade, replay and concurrent imports; local Docker must execute them before
any transaction sign-off. No production/bank-provider or real AWS operation was performed.

## 17. Exotel consultation completion foundation (12 November 2026)

### Legacy contract and relevant state transitions

Pinned source: `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`,
`utils/classes/call.js`: `handleCallTimeout` / `handleExotelWebhook`;
`rest-apis/modules/webhook.js`: `/exotel/call-status` classifier and request merge.
This section describes the internal completion layer, NOT a new public HTTP endpoint.

- Node's ordinary app end requires Redis `status=accepted` and Mongo waitlist
  `status=progress`. It floors elapsed wall-clock milliseconds to whole seconds and
  clamps a future start to zero. Missing start gives zero. Java now uses the same floor.
- Positive telecom `forcedDurationSeconds` selects the provider's **conversation**
  seconds, not total call/leg time (which includes ringing). Node then permits recovery
  from non-completed app states, including missed/canceled; completed rows cannot charge
  again. Zero duration does NOT bypass accepted/progress checks and uses app elapsed time.
- A supplied recording goes to `session_info.recordingUrl`, not the unrelated top-level
  LiveKit recording fields. A missing app start is synthesized as end minus positive
  carrier duration. Recording/time metadata must commit with the financial claim.
- Existing settlement calculator/coupon/payout policy, wallet deduction, two ledgers,
  durable post-call work and after-commit cleanup remain the shared path. No separate
  unguarded provider wallet updater is introduced.

### Java internal evidence and safety boundaries

`CallCompletionStore.ExotelCompletion(sid, conversationSeconds, recordingUrl)` is an
internal value, not a client DTO or proof of authentication on its own. The eventual
provider dispatcher MUST authenticate the callback, recompute classification and resolve
the room before invoking `CallCompletionService.completeFromExotel`. It must never trust
a mobile request's duration, actors or `callStatus`.

Validation: nonblank bounded alphanumeric/underscore/hyphen SID; finite nonnegative
conversation seconds at most 14,400; optional bounded HTTP(S) recording URL without
credentials/control characters/fragment. Recording URLs are not fetched here, not logged,
and are redacted from evidence `toString` because query strings can contain bearer tokens.
The duration limit follows the provider's documented four-hour Connect TimeLimit. These
restrictions intentionally reject malformed/unbounded legacy inputs; they are not arbitrary-
input parity. Recording metadata rejection needs durable callback retry/manual review.

For every provider completion:

1. Read Redis if available. Zero duration still needs accepted Java-owned state. Positive
   duration may recover an empty/missing or unavailable Redis record; a nonempty foreign-
   owned hash cannot be overridden by a Mongo marker.
2. Require durable `session_info.callOwner=java`, `session_info.callModeCourier=exotel`, and the
   exact bound `session_info.exotelCallSid`. If present, Redis SID/room/participant IDs
   must agree. Resolve both financial actors from the stored waitlist, never the payload.
3. Reject missing actors, explicit foreign ownership or stale/unbound SID before pricing.
   A completed row is a duplicate. Positive duration may recover another source state;
   zero duration still needs progress and cannot resurrect missed/canceled rows.
4. In **one Mongo transaction**, `claimExotelAndApply` repeats exact owner/courier/SID
   and party conditions in the atomic `findOneAndUpdate` that changes status to completed.
   Positive duration uses `status != completed`; zero uses `status=progress`. If synthesizing
   a start, also require the start to remain absent in the atomic claim. A lost claim causes
   no wallet/ledger/recording/outbox effects. Transient conflicts require a safe retry.
5. Commit metadata, coupon effects, wallet/ledgers and outbox together; only the winner
   runs post-commit cleanup. Ordinary app settlement also fences an explicit foreign
   durable owner; earlier Java rows without that marker remain compatible with accepted
   Java Redis ownership. Unmodified Node is NOT fenced by these Java claims: single-owner
   routing and draining active calls are still mandatory during cutover.

### Initiation ordering and ownership metadata

The app-call opener now uses a strict consultant-lock acquire (same room is not a second
permission to delete its active Redis hash). Before any incoming-call push, it atomically
claims only waiting/missed rows bound to the intended user/consultant and writes initiated
plus durable `session_info.callOwner=java`. Explicit Node ownership, active and terminal
rows cannot be stolen/reopened. A lost claim sends no push and starts no missed timer.
This fixes Java's former notification-before-Mongo-state ordering. The legacy waitlist
schema stores session_info as a mixed Object, so the additive marker fits its data shape.
This does not migrate legacy in-flight calls or solve recovery from every initiation failure.

### Evidence, unresolved machinery and release gate

`tools/generate-exotel-completion-fixtures.cjs` executes the actual pinned Node timeout
handler with synthetic reads, stopping at the settlement-calculator call before financial
effects. Its 360 cases cover Redis states, waitlist states, forced durations, missing/future/
fractional starts. It proves gate and duration selection, not Node HTTP/provider/DB execution.
Additional Java tests inspect the actual Mongo claim, ownership and metadata, failed commits,
malformed evidence, duplicate outcomes, early mobile acceptance ordering, and 100 mixed
app/provider calls using a modeled atomic store. That last test is NOT 100-user load evidence.
Four further datastore methods test real provider rollback/replay/SID fencing and racing
open claims when local Docker is available; merely compiling them does not certify them.

**Still NOT wired:** ordinary billed Exotel origination, independent consultation callback
gate/router, durable callback inbox/retry, provider SID binding/submission-unknown recovery,
late leg-accept healing, and atomic missed/declined/cancel handling. Existing direct-call
callbacks are a different flow and were not relabeled as ordinary consultation support.
The newly added settlement method has no public controller binding. Do not enable ordinary
Exotel Java ownership or copy Node in-flight rows to Java just because these unit tests pass.
Real TEST provider delivery, whole-journey comparison, datastore rollback/races and load/soak
remain mandatory. Production remains **NO-GO**; all switches remain default-off.

Provider references: [call details](https://developer.exotel.com/docs/voice-v1/api-reference/call-details)
and [Connect Two Numbers](https://developer.exotel.com/docs/voice-v1/api-reference/connect-two-numbers).

## 18. Ordinary Exotel origination, durable callback dispatch and queue restoration

### Corrected source schema and trace

This pass traces the actual booking row through initiation, carrier POST, both answers and
completion against the same immutable Node SHA above. The canonical Node booking field is
**`session_info.callModeCourier`**, NOT `session_info.courier`. The earlier completion fixtures
used the wrong name and therefore failed to expose that integration defect. Section 17's
field references and implementation/fixtures are corrected; no `courier` alias is introduced
to hide the mismatch. Java's real `SessionBookingService` now constructs the row used by
the chained journey test, so that wrong fixture shape cannot pass that journey again.

Source entry: `POST /api/v1/user/session/book` -> stored chat-mode Exotel waitlist ->
`CALL_INITIATE` -> `CallLifecycleService` (including Node's user-FCM reachability probe) ->
`CallOpenService` -> `ExotelConsultationDialService` -> `ExotelGateway` -> carrier.
Callbacks enter the existing Java `/v2/webhook/exotel/call-status` mapping, are authenticated,
and go through `ExotelConsultationWebhookService` -> durable integration outbox ->
`ExotelConsultationCallbackProcessor` -> existing accept/completion/missed/cancel services.
The carrier calls the consultant From leg first and then the user's To leg. No REST mapping
was added merely to inflate the route count; this extends the existing callback dispatch.

### Opening and durable provider submission

1. Only requested audio with `SYSTEM_AUDIO_USAGE=exotel` selects PSTN. Require its separate
   gate before locks, Mongo mutations or a silent fallback to an app audio call. Ordinary
   consultation gates are independent of consultant direct follow-up calls.
2. Normalize both phones using the actual Node last-ten-digits rule. Reject missing/invalid
   phones before initiation writes. Claim consultant lock and waiting/missed row as before,
   adding a fresh UUID in Redis `attemptId` and Mongo `session_info.callAttemptId`.
3. Store initiated state before pushes. Call-initiation payloads use chat mode for PSTN,
   preserving Node's mobile payload. The original requested audio mode remains in the row.
4. In a Mongo transaction, reserve this room/attempt and write SUBMITTING before any HTTP
   POST. The claim binds owner, courier, actors, current attempt and initiated state. A prior
   unresolved submission cannot be replaced by a later attempt. The provider call itself
   is NEVER inside a Mongo transaction and is NEVER automatically retried.
5. POST the source-compatible connect form, consultant From/user To, requested seconds
   capped at 14,400, recording, caller ID, events, `CustomField=waitlistId`, authenticated
   Java callback URL. The adapter still preserves the Node `ringing` event request; current
   public provider documentation lists answered/terminal, so actual account support needs
   provider verification. Do not silently call that third event officially guaranteed.
6. On a valid returned SID, transactionally bind it to both waitlist and submission audit.
   A missing/conflicting audit record aborts binding. Redis mapping `exotel:<sid>` and
   hash correlation are repairable caches, not permission to POST again. Publish source
   `call_status_update/pstn_initiated` to the two actors, best effort.
7. Arm the initial 30-second missed timer only if the same attempt still has initiated
   runtime state; don't reset leg-two/billing clocks if a callback beat the HTTP response.
   Send the user's source `exotel_call_alert` with raw stored phone and chat payload mode,
   title/body notification plus data, and 45-second Android TTL. Do NOT send ordinary
   incoming-call/VoIP notifications to either party on this PSTN branch.
8. A definite rejected submission cancels the bound row and queues next-consultant work
   in the same transaction. An HTTP timeout, invalid successful SID/JSON, ambiguous 5xx
   or persistence failure after POST is UNKNOWN. Preserve consultant ownership; don't
   send a success alert or automatically redial. SUBMITTING after a process crash is also
   ambiguous. UNKNOWN needs operator/provider reconciliation; no unsafe callback-SID
   adoption is used to pretend that it was resolved. These states can block availability
   until reviewed; this is an explicit safety trade-off, not exactly-once carrier support.

New `java_exotel_submissions` records use `_id=<room>:<attempt>`, owner, room/actor/attempt
IDs, state, requestedSeconds, SID/observedSid, safe error code and timestamps. They contain
no credentials, raw provider response or phone numbers. No TTL/data deletion was added.
The waitlist retains `exotelSubmissionAttempt`, `exotelSubmissionState`, `exotelCallSid`.
Source-model/index parity is not proved by this new collection. Before deployment, review
TEST index plans for SID fallback (`callOwner`, `callModeCourier`, `exotelCallSid`) and the
existing outbox status/due-time query. No production index was created or inferred healthy.

### Callback contract, receipt and replay

- The existing all-method callback mapping accepts form/query and JSON; JSON body takes
  precedence. Use a strong application-owned shared token, header or callback query; it is
  NOT an Exotel HMAC signature. Strip tokens before persistence. Ingress requests are bounded.
  Proxy/access-log/Sentry query redaction must be checked in TEST before using query tokens.
- Keep HTTP 200 success/failure shapes. Normal ordinary acceptance responds `{success:true}`
  with data omitted, matching Node's undefined result; unresolved room has explicit null data;
  stale/foreign bindings have a nested rejection reason. Auth failures are intentionally 401.
  A failed DB receipt returns the legacy failure body, not a fake persisted receipt. Because
  legacy HTTP 200 failure may not trigger provider retries, lost-receipt reconciliation is
  still an operational requirement; no guaranteed delivery claim is made.
- Direct-call prefixes retain their separate service/gate. An explicit ordinary room cannot
  silently update a direct record; SID-only input tries an enabled direct resolver before
  ordinary fallback. Ordinary SID fallback uses Mongo rather than relying on Redis survival.
- Require durable Java ownership, canonical Exotel courier, current attempt and compatible
  SID. A callback arriving before the provider response can queue for that current submission,
  but processing cannot adopt its unbound SID. Pending/UNKNOWN binding retries or goes to
  failed/review work. Old attempt/SID events must never mutate a newly opened attempt.
- Recompute the source classifier. Never trust callback `callStatus` (the source spread order
  allows an override). Persist only room/attempt/SID, classification, conversation seconds,
  validated recording pointer and server receipt time. Exclude tokens, phones and raw payloads.
- Job ID hashes current attempt + SID/classification/duration/recording, so ordinary duplicates
  enqueue once. The outbox recovers stale running jobs and retries failures. Money idempotency
  remains the Mongo financial claim, not merely that event hash or a completed-step marker.

### Worker actions

- Consultant answered: first-consultant acceptance; set leg-two missed deadline to original
  receipt plus 30 seconds. A replay can repair that deadline but cannot grant a fresh 30 seconds
  from retry time. Already live callbacks don't reset billing clocks.
- User answered: supply a missing first-consultant acceptance, then user acceptance, allowing
  the existing guarded progress transition and billing timer/join payload. The mobile room
  is still chat threadId and waitlistId is still the session row ID.
- Late user answer after a timer miss: only a source missed row may heal, not a cancellation.
  Require the same owner/attempt/SID, a consultant lease not owned by another room and no other
  active party row. Conditional Mongo healing is checkpointed with `exotelHealAttemptId`, so
  a crash before Redis healing can resume instead of silently acking a stuck session.
  Shared cross-store races still require the hardening/verification gate below.
- Positive carrier conversation (regardless of inconsistent terminal status) invokes the
  shared settlement with SID AND attempt evidence. Both are repeated in the money claim.
  Zero-duration completion retains accepted/progress rules. Completed rows cannot charge again.
- Non-live missed and declined events dispatch the corresponding existing missed/cancel flow;
  live zero-duration terminal events are ignored. Completed carrier submissions are marked
  TERMINAL; a later confirmed retry may reserve a new attempt instead of reusing a live SID.
- Shared `CallMissedService` now stores missed, not canceled, after partial acceptance, matching
  the current source and keeping the 30-minute retry eligible. This one state correction is
  NOT a claim that all old terminal-handler concurrency/failure problems are solved.

### Queue and actor corrections found on the same trace

Current `business-logics.js` includes stored chat rows when voice is live and restores audio
for `callModeCourier=exotel`. Java now matches that query/list behavior, including the duplicate
chat list entry when both flags are live, source missing-consultant no-op, priority/order and
failure propagation. It no longer hides a DB outage as an empty queue. `initiateCallAs` preserves
the source consultant/system/user actor through the concrete opener, rather than silently
turning queue-originated calls into user-originated notifications. The previous four-argument
entry remains compatible and defaults to user. No public request/response DTO was renamed.

### Enablement, verification and remaining critical work

All new switches default FALSE: `EXOTEL_CONSULTATION_ENABLED`,
`EXOTEL_CONSULTATION_WEBHOOK_ENABLED`, `EXOTEL_CONSULTATION_REVIEW_APPROVED`. Startup refuses
partial enablement without global writes, call/socket/timer/outbox/FCM/provider switches,
long shared token and explicit Java call ownership. The review flag is an operator declaration,
NOT test proof or automated human approval. Existing Node-owned in-flight calls must stay on
Node. Configure a callback URL actually routed to Java, never a Node endpoint that logs query
tokens. No gateway route, real transport credential, production provider or database was changed.

New evidence includes 29 actual-Node dispatcher action plans and 74 actual-Node queue results,
plus adversarial request/ownership/submission/deadline tests. The Java journey chains the real
booking builder, opener, carrier HTTP transport on loopback, callback controller, accept service,
processor and financial calculator, with deliberately modeled stores. It checks two answered
legs, correct thread/waitlist join IDs, duplicate/late callbacks and one charge. This is NOT
real Mongo/Redis atomicity, live Node HTTP parity or actual carrier delivery. Four additional
real-datastore methods cover reservation/binding, failed-insert rollback, callback dedupe/binding
and rejection-outbox rollback; Docker must execute them before database sign-off.

**Release remains NO-GO.** Shared missed/cancel handlers still require atomic terminal claims,
durable effect recovery and timer/accept race tests. Acceptance crash recovery between Mongo
progress and billing-clock creation also needs hardening. Review provider-rejection notification/
log parity, unknown-submission review/reconciliation and failed callback jobs. Then execute the
real datastore suite, TEST provider/phone/FCM journeys, full Node-vs-Java HTTP/socket comparisons
and production-like load/soak. The original migration objective remains broader than this pass.

## 19. Java timer fencing and acceptance crash recovery (12 November 2026)

### Scope and production behavior retained

Pinned Node source remains `origin/production` at
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`. The flow is mobile/socket `accept_call`
through the authenticated app dispatcher, `CallAcceptService`, the Mongo waitlist and Redis
call hash, the duration clock, then `join_call_room`. The mobile room remains the chat
`threadId`; the internal timer room remains the waitlist ID. No public DTO, HTTP error shape
or financial formula is renamed by this pass. Older Java accessibility/rejoin behavior is
corrected to the CURRENT pinned source, as detailed below; historical KT is not authoritative.

Source Node starts `timeLap.startTime` when the second-party Mongo progress update succeeds.
Java records that first successful progress time, separately from the Redis accept-claim
timestamp. A retry before the Mongo transition does not bill previously unstarted time.
Once progress commits, every repair uses the stored Mongo start plus `requested_time`;
neither a delayed join nor a worker restart grants another full duration. Active extensions
are preserved rather than reset to the original duration.

### Internal persistence and execution contracts

- `java_call_timers` retains its type/room primary key and adds an increasing `revision`,
  a per-schedule `generation`, current `attemptId` and a unique `claimToken` per worker lease.
  Callback completion and failure updates require the current generation AND lease token.
- Scheduling first persists ARMING, then writes the Redis clock, then conditionally publishes
  PENDING. A failed clock write records FAILED_TO_ARM. Workers can reclaim interrupted
  ARMING/FAILED_TO_ARM work after the stale-work interval and recover stale RUNNING leases.
  Backoff is `nextAttemptAt`, not a change to the original billing deadline.
- Redis clock payload remains `pending` at the legacy key. A separate persistent
  `java:timer-revision:<clock-key>` hash orders ARM/STOP/EXTEND writes in Lua. An older arm
  cannot undo a later stop; an older stop cannot clear a newer clock; replaying the same
  extension revision does not add more time. This is clock-command idempotency, not proof
  that every upstream paid-extension business request is idempotent.
- Before dispatch, the worker rechecks its current Mongo claim, waitlist participant IDs,
  attempt and state. An active Redis TTL, including zero while the key still exists,
  postpones execution. A missing clock does not bypass a future durable deadline. A clock
  without expiry fails for investigation. Foreign/stale work is retired WITHOUT deleting
  a clock which might now belong to another attempt.
- Timeout settlement uses a separate `claimTimerAndApply` transaction. It rechecks Redis
  absence, writes the exact timer generation/token/attempt in the SAME Mongo transaction
  as the waitlist/wallet/ledger claim, and repeats the attempt in the financial waitlist
  CAS. A losing worker cannot simply fall through to the ordinary unfenced settlement.
  A missing accepted Redis hash is retryable, not a successful acknowledgement of an
  unsettled call. Active clocks are deferred, not charged early.

### Acceptance checkpoints and durable recovery

The Redis Lua acceptance operation now returns both its decision and hash evidence
atomically. Reading a hash afterward could associate an old decision with a replacement
attempt. Rollback requires the original Java owner, attempt, second acceptor and Redis
start stamp; the old evidence-free rollback is rejected.

The successful second accept conditionally updates the Java-owned initiated waitlist with
matching participants/attempt to progress. In the SAME Mongo transaction it writes
`session_info.acceptanceAttemptId`, `acceptanceSecondBy`, `acceptanceClaimedAt`, the billing
`timeLap.startTime`, and a deduplicated `CALL_ACCEPT_RECOVERY:<room>:<attempt>` outbox job.
The job payload contains room, actors, attempt and stored start, not transport credentials.

After Mongo progress commits, missed-clock cancellation, duration arming or join delivery
failure MUST NOT undo Redis acceptance. The outbox repairs the same attempt and original
billing deadline. It refuses a different owner/attempt, mismatched checkpoint or terminal
row. A crash after Redis second acceptance but before Mongo progress is resumed through
the same guarded progress update, using the original second actor, not the retrying actor.

Recovery restores a missing/same-attempt Redis accepted hash only under the same-room
consultant lease. It preserves active duration extensions. Overdue work becomes due work,
not another full session. Join delivery uses the source phase-two accessibility rules and
the other participant; completed delivery steps suppress ordinary repeat sends. A crash
after a socket send but before recording the step can still deliver twice: delivery is
at-least-once, NOT a blanket exactly-once promise.

### Current-source join/accessibility correction

Final tracing of pinned `call.js` shows both initial connection and accepted-state rejoin
now invoke `utils/functions/session-accessibilities.js`. The old Java implementations
instead retained historical branch-specific coupon rules. Current accepted-state rejoin
also sends to BOTH participants, not just the user. Java now follows these current rules
and attempts both recipients even when one synchronous delivery fails. This does not
certify actual Socket.IO acknowledgement/retry behavior or provider delivery.

`SessionAccessibilities` is shared by acceptance/recovery and the consultant ongoing-read
enrichment. It normalizes `call`/`audio` and case aliases for abilities, preserves the raw
mobile `channel`, gives scheduled/video sessions chat/audio/video, and respects FIXED
chat-only discount snapshots instead of incorrectly enabling audio. The historical coupon
no-op on rejoin is NOT current behavior. The pure helper was executed from immutable Node
source without requiring the application/configuration: **642 generated source results**
cover modes, booking types, legacy IDs, FIXED/PERCENT/PER_MINUTE snapshots, mode restrictions,
empty snapshots and aliases. Their generated Java parity suite is executable evidence for
this helper only, not a claim of full Node server or database parity.

### Live-event shared-clock correction

Live-event progress claims now persist Java ownership and a fresh attempt atomically and
reject an explicit foreign owner. The accepted Redis hash repeats that owner/attempt.
Previously the hash omitted its owner and the shared settlement guard would reject it.
Failed-arming Mongo rollback is now bound to the same attempt. Public live-event payloads,
duration/pricing and source queue ordering are unchanged. Cross-store live-event arming
recovery and consultant-lease fencing still require the broader concurrency review.

### Index, retention and deployment conditions

No production index was created. Review TEST query plans for timer due lookup
`(owner,status,dueAt)`, stale lease `(owner,status,claimedAt)`, interrupted arming
`(owner,status,updatedAt)` and outbox due/lease lookups. Primary-key conditional claims
retain their existing `_id` index. Select final compound indexes from measured TEST plans.

Redis revision metadata deliberately has no TTL: expiring it lets a paused old writer win.
Do NOT independently expire/delete Mongo timer records and reset their revisions. Define
cleanup only after the room, all old workers and clocks are proven drained; measure its
memory/storage cost. Multi-key Lua requires a compatible Redis deployment. Redis Cluster
cross-slot behavior for these unchanged legacy keys is NOT certified. Drain Node/unfenced
writers before assigning the same room to Java; never allow both timer owners to run it.

All execution gates remain default FALSE. This pass changes no gateway, secret or live
database. Rollback is an ownership drain and route rollback for NEW sessions, not killing
Java-owned in-flight clocks or reassigning them to Node mid-call.

### Remaining verification and code work

The local adapter/logic tests are not a replacement for real Mongo transactions, Redis Lua,
Node/Java HTTP/socket comparisons, real TEST notifications/providers or 100-user soak tests.
The separate datastore profile adds actual Lua fencing, acceptance/outbox rollback,
deduped acceptance, stale settlement-token rejection, financial rollback of the timer
execution write and stale acknowledgement tests. Missing Docker is a setup failure, not
passing integration coverage. See the latest `AUDIT_REPORT.md` for executed counts/logs.

Final local evidence for this source revision: **6,566 tests passed, zero failures/errors/
skips, 211 suites**, from a clean isolated build. The separate datastore profile compiled
and then failed at Docker setup before all **29** test methods. Reports and exact build
directory are recorded in `audit-20261112/verification-summary.json`; no actual provider,
Node-server HTTP/socket comparison or production-like load/soak result is implied.

Shared missed/cancel handlers still need atomic terminal claims and durable effect recovery.
A timer dispatch precheck alone does NOT make those effects atomic. Paid-extension business
retry idempotency and the extension-versus-terminal cross-store race, full outbox-lease
fencing, terminal/recovery races and failed-job operations also remain review gates. The
complete migration and production release remain **NOT_CERTIFIED / NO-GO**.

## 20. Missed/cancel protocol core implemented; runtime wiring still pending

This section records the implemented core and remaining wiring contract, NOT a full
migration or runtime-completion claim.
Source is still immutable `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`: trace mobile/API
cancel or CALL_MISSED/provider callback -> call.js -> business-logics.js helpers -> waitlist,
wallet/ledger/flags -> Redis clocks/consultant lease -> sockets, notifications and next caller.

Full helper tracing changes the earlier narrow interpretation: initiated/both-missed invokes
userMissedCall(true), which ultimately CANCELS the row; partial consultant miss stays missed;
partial user miss invokes userMissedCall(false), which cancels and may chain the next caller.
Existing user-missed log-count >=2 is an early-cancel/no-notify branch. Scheduled rejoin miss
is different: settle the existing progress session as `cons`, then flag the consultant.
Cancellation does not decrement coupon/offer usage: current cancelOfferFromWaitlist explicitly
leaves eligibility unchanged because usage finalizes only on completion.

Confirmed source defects must be distinguished from migration fidelity: cancelCall has a
shadowed receiverIdToNotify (temporal-dead-zone failure) and duplicated user-refund code;
consultantCancelledCall references a block-scoped notification template outside its block.
Java must not reproduce these crashes or issue two refunds. The intended scheduled-user-cancel
formula is booked minutes * session price, credited ONCE in the terminal transaction; never
refund a completed row. These source-bug corrections require explicit release/money review,
not a claim of byte-identical execution of broken Node code. No production switch is enabled.

**User decision, 12 November 2026:** implement ONE atomic scheduled-session cancellation
refund using booked minutes * session price; do not preserve the crashing/no-refund Node
outcome. This resolves the migration behavior choice only. It is NOT production money,
deployment or go-live approval; integration verification and execution gates still apply.

Protocol: persist a Java-owned, attempt/actor-bound terminal intent AND processing outbox in
one Mongo transaction before any Redis reservation. Reserve the current Redis phase atomically
with a terminal-intent marker (without inventing a public status). Acceptance and ordinary
completion must respect that reservation. Missed/provider-decline claims cannot reserve an
already accepted call. Explicit client cancellation retains the source live-cancel branch.
Only one intent may reserve an attempt; retrying that same intent resumes its original phase.

The final Mongo transaction repeats owner/attempt/participants/current state, fences a timer
generation when applicable, commits terminal state, refund/ledger/consultant flag once, marks
the intent committed and enqueues delivery. Unknown Mongo commit outcomes retain the reservation
for recovery rather than blindly restoring Redis. Losing/stale work releases only its own
reservation after authoritative Mongo reconciliation. External notifications/socket delivery
are at-least-once; money and flags are not repeated on delivery retries.

Cleanup cancels only clocks for the committed attempt. Redis finalization/consultant-lease
release requires that exact intent/attempt; old deliveries cannot clear a replacement call.
Keep a terminal-effects-pending marker until required effects drain, and prevent Java reopen/
provider healing of that waitlist while its previous unversioned mobile events are pending.
Do not persist tokens, raw provider payloads or phones in intents; resolve device tokens only
inside the delivery adapter. Source templates, notification rows, availability tracking,
Interakt and first-purchase continuation must be traced and tested, not assumed optional.

Tests must include callback/accept/complete races, duplicate cancellation/refund/flags, original
retry timing, failed intent/effects inserts rolling back Mongo state, expired/rescheduled timer
generation, foreign owner/party/attempt, provider late-decline, Redis outage and unknown Mongo
commit. Real replica-set/Redis execution remains mandatory and is not replaced by mocks.

### Current implementation boundary (not runtime-complete)

`CallTerminalPolicy`, `MongoCallTerminalStore`, `AtomicCallTerminalRepository` and
`CallTerminalCoordinator` implement the protocol core. Prepare + required processing
record are transactional. Commit repeats the Redis reservation evidence and Mongo
owner/attempt/participant/state conditions, fences the missed timer generation, and
commits refund ledger, consultant flag and required effects record as one unit. A lost
idempotency-receipt update aborts, and missing booked-session refund evidence is an error,
not a silent zero refund. Ledger/flag `_id` remain BSON ObjectIds and refund numeric/default
fields follow the pinned model. A null source flag user does not invent a random ObjectId.

The coordinator can replay the same persisted intent; ambiguous Mongo failures leave its
reservation for recovery. Only a known lost guard is rejected/reconciled, and only matching
owner/attempt/participants authorize Redis restoration. Finalization cannot clear a new
attempt/lease or undo a carrier-healed phase on replay. Acceptance/rollback/recovery and
ordinary settlement now respect RESERVED terminal markers; timeout/provider workers retry
rather than acknowledge those pending transitions. Positive authenticated carrier duration
retains its separate financial-recovery path.

**The existing CallCancelService/CallMissedService entry points are NOT yet connected to
this core.** The subsequent effects revision wires the outbox consumers (section 21), but
that is not an enabled runtime promise. Finish scheduled-rejoin shared settlement,
terminal-versus-positive-carrier recovery coordination and integration tests before
routing entry points. The core rejects scheduled-rejoin commit
with SESSION_MISS_REQUIRES_SHARED_FINANCIAL_TRANSACTION; it must not fake settlement by
changing status/refunding. Do not manually invoke/enable this partially wired machinery.

New source fixtures execute the actual missed dispatcher AND userMissedCall from the
immutable Node commit against synthetic stores/transports. **76 dispatch/helper results**
cover phases, prior misses, availability and existing first-miss times. Scheduled financial
work in that oracle is dispatch-only, not real settlement; consultant-flag internals and
transport delivery are modeled. These checks prove the policy inputs covered, not API or
database end-to-end parity. Existing runtime mismatch remains open until actual wiring.

The datastore profile adds intent/outbox atomicity, duplicate refund/flag, failed ledger/
delivery rollback, Redis terminal/accept arbitration, stale finalization/heal protection,
active ring clocks and simultaneous accept-versus-miss tests. Execution requires LOCAL
Docker; source compilation alone does not prove those transactional/concurrency properties.

Verification for this core revision: clean isolated local build **6,695 passed**, zero
failures/errors/skips, **216 suites**. Real-datastore sources compiled with **39 methods**,
but Docker setup failed before any method executed. Logs and actual output path are in
`audit-20261112/verification-summary.json`. The full migration remains NOT_CERTIFIED.

## 21. Terminal delivery/recovery implementation — entry-point replacement still gated

The source chain extends through `consultant-online-time.js`,
`consultant-insights-service.js`, both notification-template modules and
`firebase.saveNotification`. The latter uses the `notifications` model, NOT the separate
typo'd `notificationns` collection. Required histories retain ObjectId IDs, role fields,
read/status defaults, source-specific omitted message fields and one-day expiry.

`MongoCallTerminalStore` now includes availability/stats closure, notification history and
required delivery jobs in the SAME transaction as its existing state/flag/refund changes.
`CallTerminalAvailabilityStore` closes only the latest open CHAT/CALL/VIDEO/BOTH/ANY rows,
not APP/busy sessions; it increments only unflushed minutes, rounded per IST day with
the source end-of-day-minus-1ms boundary. Chat insight history retains source UTC dates
and seven-day filtering. The source-derived daily collection is
`consultant_online_dailies`; its existing `uniq_consultant_online_daily`
{consultantId:1,date:1} unique index and actual deployed collection name must be verified
before rollout. This audit does not connect to production to verify them.

`CallTerminalNotificationStore` persists source templates and durable notification /
Interakt jobs without copying FCM tokens, full actor documents, or phone numbers into
the queue. User-missed early exit suppresses user history/Interakt; consultant-missed
helper notifications retain their distinct punctuation, payload and delivery method.
Cancellation notification uses the already-bound user instead of Node's erroneous
consultant-id user lookup/null dereference. This is an explicit source-defect repair,
not byte-identical reproduction of a crashing branch. It accompanies the separately
approved single scheduled refund; release/money review is still mandatory.

`CallTerminalEffectsService` and `CallIntegrationOutboxWorker` now consume
CALL_TERMINAL_PROCESS, CALL_TERMINAL_EFFECTS, CALL_TERMINAL_NOTIFICATION,
CALL_TERMINAL_INTERAKT and CALL_TERMINAL_NEXT_USER. Processing cannot acknowledge a
missing/pending commit receipt. Redis finalization respects the original attempt and
intent, then both timer removals use attempt filters and monotonic Redis revisions.
Source missed Redis status remains `missed` even when the helper made Mongo `canceled`.
Socket events preserve separate user/consultant payloads. The new required socket
submission method propagates unavailable transport/publish failure instead of hiding it;
submission is NOT proof that an offline mobile client received an event.

New terminal job claims carry tokens. Terminal checkpoints, saved next-caller selection,
acknowledgement and retry are lease-fenced. Unblocking a retry/heal writes the outbox
claim fence and the matching terminal/waitlist receipt in one Mongo transaction, then
enqueues next/free-caller work atomically. Next-user retries retain one selected caller
and initiate as `system`, not the queue selector's `cons`. Normal reopen, carrier heal
and missed-retry claim filters reject `terminalEffectsPending:true`.

Provider delivery remains AT-LEAST-ONCE: a crash after FCM/Interakt acceptance but before
checkpoint can repeat that notification/event. Required histories, refund/ledger, flags
and online-time mutations are transaction/idempotency protected, not repeated by a
delivery worker. Fresh device tokens are resolved at send time; checkpoints contain
only token fingerprints. Older non-terminal outbox processors still have id-only
checkpoints; do NOT claim that all legacy worker lease risks have been fixed.

Forty new source-oracle cases execute actual pinned Node notification template functions
and duration rounding. Branch selection in that template oracle is declared input, not
execution of the entire dispatcher; the separate prior 76-case fixture executes the
actual missed dispatcher/user-missed helper. Neither is a running-server comparison.
New datastore cases cover availability/history closure atomicity, notification-enqueue
rollback and stale-lease unblocking in addition to prior terminal cases.

Remaining release blockers: scheduled-session rejoin must enter the shared financial
transaction; positive carrier completion must reconcile pending terminal effects;
actual cancel/missed/timer/provider entry points must then be switched together so the
old unsafe implementation cannot race the new reservation. Real Mongo replica-set / Redis
execution, running Node/Java contract tests, provider tests, failure recovery operations
and load/soak are still required. Do not manually enable or invoke staged terminal code.
All critical execution defaults remain false. Full migration remains NOT_CERTIFIED.

Verification for section 21: **clean local build 6,814 passed, zero failures/errors/skips,
221 suites** (119 added checks, including the 40 pure source-oracle cases). The separate
datastore source compiled, but local Docker setup failed before its **42 test methods**;
one setup error is not successful integration coverage. Actual output path and logs are
recorded in `audit-20261112/verification-summary.json` and `AUDIT_REPORT.md`. No live
Node/Java server comparison, provider delivery or load/soak was executed in this pass.

## 22. Scheduled-session missed rejoin: shared settlement and durable source ordering

The same immutable Node commit remains authoritative. Trace:
CALL_MISSED(callType=session) / reconnect -> handleMissedCall(partially_accepted) ->
handleCallTimeout(callEndedBy=cons) -> original progress waitlist + prepaid wallet delta /
consultant credit / consult ledger / fixed-session status -> runtime cleanup / room leave /
next caller -> consultantMissedCall -> offline availability, flag and helper notices.

This is NOT the separately approved user-cancellation refund. For a missed rejoin, Node
uses ORIGINAL timeLap.startTime and current end time. It refunds unused prepaid minutes,
credits the consultant for used time, and preserves the current-default-price overtime
delta, including the existing signed/overdraft behavior. It must not blindly refund the
entire booked price or debit the prepaid amount a second time.

`CallCompletionService.settleScheduledTerminal` joins an EXISTING Mongo transaction;
it validates original owner/attempt/actors/prepayment evidence, then uses the SAME
input builder and `CallTimeoutSettlementService` calculator as ordinary completion.
Missing/non-finite financial evidence fails closed before a wallet claim. Missing start
time still follows Node's zero-elapsed calculation, not an invented new billing origin.
`MongoRedisCallCompletionStore.claimTerminalAndApply` writes the matching COMMITTING
intent fence, then repeats session/progress/owner/attempt/participant/pending guards in
the financial CAS. It joins the parent transaction for wallets, both consult ledger
rows, fixed-session completion, discount finalization, busy-time accounting, required
post-call work and terminal receipt. A lost claim cannot credit or penalize. No Redis,
HTTP/provider delivery or next-call initiation occurs inside that money transaction.

The source ordering matters: handleCallTimeout attempts continuation BEFORE the outer
consultantMissedCall. The implementation therefore has separate recoverable stages:

1. Terminal transaction commits the shared financial settlement and required work.
2. Terminal effects finalize/delete ONLY the original completed Redis attempt, clean
   original timers, emit leave_call_room using chat threadId, remove matching initiation
   records, and atomically record runtime-stage completion plus SESSION_NEXT work.
3. `CallTerminalScheduledContinuation` checkpoints one pending-session/private-queue
   selection, compare-deletes only the observed cache value, initiates as SYSTEM, then
   calls a fenced penalty transaction. A retry must not choose another caller. A newer
   pending cache or a foreign-owned call is not permission to overwrite/delete it.
4. The penalty transaction records one flag/offline availability/helper notification
   history plus required push work and finally unblocks the original waitlist. It does
   NOT settle/refund money again. A failed notification enqueue rolls back this stage,
   without rolling back or repeating an already committed financial settlement.

Busy rows use the source mode-to-BUSY_CHAT/CALL/VIDEO mapping, original time bounds,
IST day slices and per-day minute rounding/counts. App/availability sessions are not
closed by this busy insert. Audio/video call-ended pushes are data-only, use current
device tokens and the legacy session_ended/sessionId payload, and do not invent
notification-history rows; helper missed-call histories are a separate final stage.

Another confirmed source discrepancy: Java previously activated historical
first-purchase conversion payout withholding / device-token replay. BOTH conditional
blocks are COMMENTED OUT in the pinned Node handleCallTimeout. The concrete Java
completion policy now leaves those two behaviors OFF; other first-purchase accounting,
discount finalization and post-call rewards are not removed by this correction.

An adversarial source-oracle pass also exposed Java `Math.round(double)` saturating to
a long, unlike Node's number-valued round. `CallTimeoutSettlementService.roundMoney`
now follows the pinned JavaScript rounding, including signed zero / exceptional values,
without converting overflow into an apparently finite huge coin amount. Both ordinary
and scheduled completion reject non-finite calculated amounts BEFORE their financial
claims. This fail-closed validation of corrupt/overflowing financial state is an explicit
safety repair; no request DTO or HTTP-envelope change was made. Actual running-client
contract verification, including additive operational Mongo metadata, is still required. The new
oracle executes the actual pinned roundMoney on 24 tagged double boundary inputs.

Verification scope includes actual-Node SESSION calculation vectors through the shared
adapter, command/fault/actor/lease/source-order tests, and real-datastore source cases for
single financial claim, ledger/outbox rollback, busy/fixed-session rollback and deferred
penalty retry. Local/mock proof is not real replica-set or running-server parity.

Actual cancel/missed/timer/provider entry-point replacement is STILL pending. Positive
authenticated carrier recovery must reconcile older terminal work and any prior refund;
unversioned stale client events and failed-job operations also remain release gates.
All execution defaults remain OFF; no production money, service or git state was touched.
The full original migration objective remains active and NOT_CERTIFIED / NO-GO.

Section 22 verification: final CLEAN isolated local build **6,937 tests passed**, zero
failures/errors/skips, **225 suites**. This adds 123 checks above the preceding 6,814-test
baseline. The money-boundary regression first failed, then passed after the implementation
fix with the expected Node oracle unchanged (26 checks including the added ordinary-call
overflow guard). The separate 47-method datastore source compiled, but local Docker engine
setup failed BEFORE any method executed. Docker Desktop was found/started locally, but
its backend remained unavailable; no licence/setup prompts were accepted. Actual results
and logs are in `audit-20261112/verification-summary.json`. Running Node/Java comparison,
TEST providers and production-like load/soak remain NOT_RUN. This is not production approval.

## 23. Approved scheduled cancellation refund and late carrier evidence

### Approved behavior and explicit boundary

The user approved ONE atomic scheduled USER-cancellation refund: booked minutes multiplied
by the stored session price. `MongoCallTerminalStore.commit` performs the guarded session
transition, wallet credit, refund ledger entry, durable terminal receipt and required outbox
write inside the same Mongo transaction. A failed required write must abort the entire
transaction; replaying the same terminal intent must not repeat the credit. This intentionally
does not reproduce Node's broken/duplicate refund branch.

That approval does NOT authorize a later automatic reversal if the carrier reports actual
conversation time. Node's SESSION calculation assumes the prepayment is still retained;
using it after refunding the entire prepayment could pay a consultant without retaining the
corresponding user payment. Automatically debiting the refund back, especially after it has
been spent, is a separate product/money decision and is not implemented here.

### Transactional callback guard

`MongoRedisCallCompletionStore.claimExotelAndApply` handles positive carrier evidence as
follows, with no change to public request DTOs or the legacy HTTP failure envelopes:

1. If a terminal transition still has pending runtime effects, return the internal
   `TERMINAL_RESERVED` outcome. Do not race its money/effects transaction.
2. If a prior terminal ID exists, load its COMMITTED receipt in the money transaction,
   binding the exact room, attempt, Java owner and both actors. A missing, malformed,
   foreign or uncommitted receipt is NOT proof that no refund occurred.
3. A positive refund, invalid refund value or inconsistent receipt produces
   `REFUND_REVIEW_REQUIRED`, with no waitlist, wallet, ledger or post-call mutation.
   A zero-refund receipt also requires finished terminal effects before recovery. Its
   status must match, except for the established missed-call healing path: a MISS
   receipt for a missed row may now be initiated/progress only with an exact matching
   `exotelHealAttemptId`. A cancellation, foreign attempt or absent healing proof
   cannot use that exception. Healing never authorizes reversal of a positive refund.
4. The winning completion CAS repeats the EXACT pre-read terminal ID (null equality
   covers missing/null only) and requires pending effects not true. A cancellation
   committed after the read therefore defeats the stale financial claim. Existing
   owner/courier/SID/attempt/actor guards remain mandatory.
5. The service preserves the two internal rejection outcomes. The durable provider
   callback worker must not mark those events settled or discard them as a duplicate.
   It records the existing bounded retry/failure result, including the safe
   `EXOTEL_SCHEDULED_REFUND_REVIEW_REQUIRED` reason; it never reverses money automatically.

Compatibility exception retained: a zero-conversation completion without an accepted
Redis clock is a deliberate Node no-op (`REDIS_NOT_ACCEPTED`), not a failed positive-time
settlement. The unchanged 29-case actual-Node dispatch oracle checks that distinction.

### Verification and remaining risk

New command/fault tests cover prior refunds, missing/invalid receipts, changed actors and
attempts, unfinished effects, exact snapshot CAS, service rejection propagation and durable
callback handling. Three real-datastore cases additionally stage a refund before a late
callback, including a deliberately stale pre-read, plus a zero-refund same-attempt
healing recovery. Their execution remains a separate
replica-set/Redis gate; mocked commands do not prove transaction rollback or interleaving.
See the latest audit and verification-summary JSON for actual run results.

This is NOT complete carrier/terminal coordination or go-live sign-off. Attempt-bound
durable carrier runtime cleanup, older terminal notification/continuation work, failed-job
review/replay operations and the actual cancel/missed/timer entry-point replacement still
need completion and running dependency tests. Execution flags remain OFF. Never manually
reverse an existing refund or replay a FAILED callback against production to test this.

Section 23 verification: final CLEAN isolated build **6,978 tests passed**, zero
failures/errors/skips across **226 suites**; 41 added checks above the previous baseline.
The receipt/healing tests first exposed the missing guard and over-restrictive recovery
condition, which were fixed in implementation. The existing actual-Node dispatch oracle
was unchanged. Separate real-datastore source now has **50 methods** and compiled, but
Docker setup failed before any method ran (one setup error). Actual logs, output path and
gate status are recorded in the latest `AUDIT_REPORT.md` and verification-summary JSON.

## 24. Terminal entry-point composition — 13 November 2026

### Runtime paths now using the terminal protocol

| Entry | Authority retained | Runtime path |
|---|---|---|
| Plain mobile `cancel_call` | Authenticated actor; current durable Java attempt captured at receipt | Dispatcher -> socket backend -> `CallCancelService` -> `CallTerminalEntryService` -> coordinator |
| Mobile HTTP `/user/session/call_status` with type cancel, both `/v2` aliases | Original Java pending-record ID/attempt plus authenticated user | Controller -> call-status service -> pending cancellation facade -> terminal entry |
| Consultant availability-off cancellation of pending rings | Java pending-record owner/original attempt and consultant | Availability outbox -> versioned pending cancellation facade -> terminal entry |
| `CALL_MISSED` timer | Whole claimed timer: ID, generation, claim token, attempt, actors and due time | Worker -> `CallMissedService.handleTimer` -> terminal entry validation -> coordinator |
| Authenticated zero-duration Exotel miss/decline | Exact original room/actors/attempt/SID/submission attempt; before-accept only | Provider outbox -> versioned missed/cancel facade -> terminal entry -> coordinator |

The two facades no longer contain an independent direct-write terminal implementation.
The Spring cancellation bean takes the terminal entry service, not the old mutation port.
Historical `CallCancelStore` port methods/types remain for the other old adapter seams,
but are not the runtime cancellation path. There is no unversioned missed-call fallback.
Required state/refund/ledger/flag/history/outbox work uses the existing terminal transaction;
FCM, socket delivery and timer cleanup remain recoverable post-commit effects.

Positive carrier conversation settlement continues through the bound completion path
and the section 23 refund guard, not through the zero-duration miss/decline ingress.
The special consultant scheduled-session retry/force-end socket branches still require
separate attempt-safe wiring; they must NOT be inferred complete from this table.

### Snapshot authority and durable acknowledgement

The entry service resolves a Java-owned waitlist, validates original actors/attempt and
submits an immutable terminal request. Provider callbacks also bind courier and exact
SID/submission attempt. The Mongo provider claim repeats submission attempt, not just SID.
Redis reservation and Mongo transaction repeat the captured identities; this is not an
unprotected read/decide/update. A successful entry requires an exact COMMITTED receipt,
including origin restrictions, provider SID and timer proof, with a recognized outcome.
PENDING/COMMITTING, a foreign receipt or a missing outcome cannot be acknowledged as done.
A prepared intent that disappears raises a retryable failure rather than pretending no-op.

Timers check the fresh worker claim, due time, Java ownership and Redis TTL. A binding
change after that validation retires only the old claim and prevents clock acknowledgement.
Acknowledgement rechecks owner/attempt/actors before attempting revision-fenced clock cleanup.
Timer settlement's financial claim explicitly requires Java ownership. Unowned/Node rows
are not implicitly adopted by arming a Java timer. The timer switch alone cannot enable
mutation: both timer-worker and migration-write gates are required. Scheduled rejoin missed
timers may be armed against their original progress session, without resetting that session.

### Pending push records and recovery

New Java `callInitated` records store internal `owner=java`, `attemptId` and the existing
room ID. The mobile FCM/VoIP payload fields are unchanged. A transactional waitlist write
fence repeats owner/attempt/actors/status before inserting the record. Failed insertion
must roll back that fence. This adds operational `session_info.initiationWriteRevision`
metadata; raw-document response exposure still needs the running contract harness.

For HTTP cancellation, Java reads the exact pending Java record and submits durable
terminal work BEFORE deleting that lookup. Unknown commit/Redis failure retains it for
retry. Cleanup matches its original BSON ID, owner, attempt, user, room and unaccepted flag,
so it cannot remove a replacement notification record. The existing HTTP 200 envelope and
cancel success message/omitted data remain unchanged. Pending/provider cancellation loses
to an already accepted call; an ignored callback does not terminalize the carrier record.

### Source fidelity, explicit safety changes, and remaining protocol limits

- Current Node `handleMissedCall` invokes `business-logics.userMissedCall`, which ends
  its waitlist in canceled. The old Java adapter/test pinned only an intermediate missed
  update and omitted the helper. That assertion was corrected using the FULL current
  source flow, not weakened to satisfy Java. The 76-case source oracle was re-executed
  from commit `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`; the generated fixture hash was
  unchanged. Cancelled-by selection, penalty/notice/continuation plans remain pinned.
- Current `cancelOfferFromWaitlist` only reads/returns success and preserves eligibility;
  no invented coupon counter reset was added from historical prose.
- Transactional delivery, original-attempt pending records, stronger provider/timer
  ownership checks and preserving retry lookup after failure are explicit reliability/
  security repairs. They do not authorize the application to move production money.
- Old socket clients and HTTP `call_status` OS/push actions do NOT send an attempt ID.
  HTTP looks up a pending Java record at server receipt; "original record" above means
  that selected record, not proof of which old notification caused the client action.
  Cancellation captures its attempt at receipt, guarding concurrent replacement after
  that read. It CANNOT distinguish a completely delayed old packet arriving after a same-waitlist retry
  has already begun. A client-bound attempt protocol or an explicitly reviewed legacy
  policy is still required; that is a client/cutover gate, not solved by a mocked test.
- Lifelong call ownership must remain sticky during Node/Java cutover. Transfer to Node
  while a Java-owned call/clock is active is not an approved migration operation. Clock
  cleanup across arbitrary owner transfer, full carrier cleanup and old terminal delivery
  supersession, scheduled consultant reconnect/end handling, acceptance-record scoping,
  call-opening unknown-commit/push/timer recovery,
  failed-job operations, stale availability-toggle outbox epochs and existing pending-record
  TTL behavior remain review/test gates.

Verification for this section must be taken from the latest audit and summary JSON. Pure,
mocked, MVC and source-oracle tests do not prove real replica-set rollback, actual Socket.IO
or mobile delivery, running Node-versus-Java behavior, provider calls or load/soak success.
All execution defaults remain OFF. The full migration objective remains ACTIVE/NOT_CERTIFIED.

The pinned Node call/cron paths checked do not reference Java callOwner. Java-side guards
do not make old Node workers owner-aware. Isolate TEST data and review worker/drain/routing
before shared-data coexistence; PROCESS_ROLE=api can suppress Node background workers,
but no deployment configuration was changed or certified here.

Section 24 actual verification: **CLEAN BUILD SUCCESS, 7,078 local tests**, zero failures,
errors or skips, **231 suites**. This is 100 net additional checks above the preceding
6,978-test pass. Final log: `audit-20261112/maven-terminal-entry-verified-v2-20261113.log`.
The separate **53-method** replica-set/Redis source compiled, but Docker setup failed
before any method ran (one setup error). Log:
`audit-20261112/maven-terminal-entry-datastore-20261113.log`. No TEST-provider delivery,
running Node/Java HTTP/socket comparison or production-like load/soak has been proven.
See the canonical verification-summary JSON and latest audit for exact remaining gates.

## 25. Scheduled consultant forced terminal — 13 November 2026

Source: pinned Node `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, actual
`sockets/namespaces/app.js` cancel/end handlers and `call.js` settlement. The
consultant production incoming-call component supplies `isCallSessionType` and
uses `session_connect_again` for a rejoin; ordinary initiation is not a valid
replacement for that separate rejoin operation.

### Branch/contract inventory

| Socket event / actor | Existing source guard | Java action / source response |
|---|---|---|
| `cancel_call {roomId,isCallSessionType:true}` / consultant | Actor-scoped progress `used_for:session` | Original-snapshot `SESSION_CANCEL` terminal; log `completed` / `cons`; no callback |
| `cancel_call` / other | Existing null-by-role mapping | Existing ordinary cancellation entry |
| `end_call {waitlistId,elapsedTime}` / any | Actor-scoped progress row missing | `{success:false,message:'Waitlist not found'}` |
| `end_call` / consultant, session, strictly before booked time, first cancel | `isConsultantCancelled` false | Source rejoin request; `{success:false,message:'Consultant has cancelled the session'}`; **durable rejoin implementation remains open** |
| `end_call` / consultant, session, strictly before booked time, subsequent cancel | Courier not Exotel | Original-snapshot `SESSION_END` terminal; log `ended` / `consultant`; `{success:true,message:'Call ended'}` |
| `end_call` / remaining calls at/after booked boundary or other actor/type | Courier not Exotel | Existing ordinary accepted completion, not forced partial settlement |
| `end_call` / Exotel after first-retry branch | Original source ordering | `call_error {waitlistId,message:'Call cannot be ended!',error:'Call cannot be ended!'}` and false/message callback |

No end callback includes internal settlement `data`. The Java field remains
available internally but is excluded from JSON. The Exotel check does not move
ahead of first retry; Node's scheduled cancel event has no equivalent guard.

### Authority, money and durable effects

- `CallSocketBackend` has no unfenced status-write port. Scheduled endings carry
  the Mongo guard snapshot and authenticated consultant to the terminal entry.
- Only explicit Java owner, original attempt, original parties and progress
  session may submit these kinds. Fresh reread and transactional write fences
  repeat authority. Stale snapshots cannot target a replacement attempt.
- Existing Redis accepted/partially-accepted phase is reserved atomically; a
  missing, foreign or corrupt hash is not manufactured into a billable call.
- The shared mandatory Mongo transaction claims progress once, computes elapsed
  time from original Mongo start and applies the existing prepaid refund/earning
  and overtime rules. Start and prepayment are not reset/debited again. Both
  wallet/ledger writes, waitlist completion and required outbox must commit
  together. Duplicate, rejected or unknown outcomes never constitute new money.
- Only the missed-rejoin kind invokes the deferred missed helper/penalty after
  continuation. Explicit cancel/end retains normal offline-session settlement
  rules but invents no missed penalty.
- Clock cleanup, both leave events (mobile roomId=chat threadId), pending record
  cleanup and one checkpointed next-caller selection remain durable post-commit
  work. Cleanup is exact Java owner/attempt/parties/internal waitlist room and
  works when rejoin userPayload is null.

### Explicit compatibility differences and proof limits

Bound reservation and fail-closed missing/foreign state are reliability repairs
to Node's blind force-accept. Forced Java endings await their durable financial
decision before ACK; source Node starts asynchronous completion then ACKs.
Reply fields/messages are compared, but response latency and live mobile delivery
require TEST verification. Do not silently advertise identical ACK timing.

The 192-case oracle executes actual pinned Node handlers with fake dependencies
and compares Java routing/replies/errors. Its model deliberately excludes the
removed unsafe HSET; it does not execute Node settlement, Mongo or Redis.
Numerical adapter tests compare all three scheduled origins with existing
original-Node money fixtures. Command/fault and real-datastore-profile tests are
separate evidence categories; compilation is not rollback proof.

See `audit-20261112/scheduled-terminal-handover-20261113.md`, latest audit and
canonical summary for actual executed counts, commands, failure evidence and
release gates. Rejoin recovery, old acceptance jobs, scoped acceptance records,
ordinary completion cleanup, other migration concerns and live environment
verification remain open; all default-off flags remain unchanged.

## 26. First scheduled consultant rejoin — 13 November 2026

This supersedes section 25's first-rejoin implementation gap, not its release
verification gates. Source is the same pinned Node commit; the actual method
`initiateSessionCallToConsultant` is executed against fake dependencies by
`tools/generate-scheduled-rejoin-fixtures.cjs` (12 source payload/delivery/clock
plans). The consultant mobile incoming-call component navigates using threadId
and calls its accept API with `type:session_connect_again`.

### Existing input and public contract

No new public endpoint or mobile field. First early consultant `end_call` keeps
the actor-scoped progress/session guard and false/message ACK from section 25.
The backend port now passes the authenticated consultant explicitly. No ordinary
initiation fallback or new PSTN dial is permitted for an already-progressing row.

FCM is consultant-only: title Incoming Call; body `<callerName> is calling you`;
TTL up to 45 seconds, bounded by the original ring deadline on recovery. Payload:
`sentAt`, `type:incoming_call`, `callId:waitlistId`, callerName/image with source
fallbacks, `sessionId:waitlistId`, `roomId:threadId`, sessionMeta.mode or chat,
optional public userId, and `onJoinNavigate:'true'`. User payload is null and its
accepted flag true; consultant accepted starts false. No APNs VoIP or Exotel
redial is introduced (the source rejoin APNs block is commented out).

### Internal state, persistence and transaction boundaries

- Internal deterministic ID includes original waitlist, attempt and both parties.
  `session_info.scheduledRejoin` stores state, original timer generation/revision,
  deadlines and the public consultant payload, never device tokens or secrets.
- PENDING preparation is one Mongo transaction: guarded progress/session/Java
  claim, existing consultant-cancel flag, source initiated log, timer revisions,
  original pending record and required typed outbox. It does not move money,
  recreate booking or change original billing start/prepaid price.
- One Redis Lua step validates original owner/attempt/parties, no competing
  terminal, original phase and both timer revisions. A still-live duration clock
  gets +60 seconds ONCE; a 60-second missed clock is created. Replay returns
  original deadlines. The partial hash is internal ARMING until Mongo readiness.
- READY is one Mongo transaction with a fenced outbox lease: exact timer
  generations/revisions become pending at the original Redis deadlines; restore
  the exact consultant pending record if queue delay/TTL removed it. Its payload
  timestamp/createdAt are anchored ONCE to original ring start, not retry time.
  Failure of that required lookup restore aborts readiness. Redis only publishes
  READY after that transaction, then FCM is delivered/checkpointed by fingerprint.
- Watch the SAME outbox operation until accepted, expired or superseded. Expected
  waiting is claim-fenced and does not consume retry budget. Genuine rejoin
  failures use bounded backoff without abandoning the only recovery work after
  eight attempts. External delivery remains at-least-once, not exactly-once.
- Rejoin acceptance uses the same original attempt, leaves billing start alone
  and atomically stops only its original missed clock revision. The watchdog
  commits ACCEPTED, cancels only the original Mongo missed generation and marks
  the exact accepted participant's pending record even if no mobile retry comes.
- An expired duration clock is not recreated: EXPIRED releases original due
  timeout work for normal expiry. Missing/foreign/corrupt runtime and unknown
  outcomes are not promoted to proven reconnect success.

### Isolation from earlier and competing work

Original acceptance recovery yields to the later scheduled-rejoin marker. Redis
restore and rollback reject hashes carrying a rejoin ID, covering a stale Mongo
read before that marker committed. Initial-ring cancellation now needs original
attempt, callType=call and no rejoin ID. Old initial timeout reservation cannot
overwrite a newer rejoin timer; active ordinary extension after readiness still
uses existing timer revision fences. Acceptance records require a transactional
waitlist write fence plus room/owner/attempt/both-party scope, not actor alone.

ARMING excludes acceptance and terminal reservation. Once READY, acceptance and
terminal still use their atomic Redis policies and Mongo write guards. This is
not a distributed transaction: the durable outbox resumes interrupted stages,
and existing unknown-commit/no-blind-compensation rules remain in effect.

### Proof and unresolved gates

See latest audit, canonical summary and
`audit-20261112/scheduled-rejoin-handover-20261113.md` for the exact tests/logs,
file-by-file review and commands. Unit/source/command tests do not prove real
Lua, replica-set rollback, provider delivery, Socket.IO delivery or load.
The real datastore profile adds once-only extension, staged exclusion, watchdog
acceptance and required-outbox rollback cases; do not count compilation as passes.

This does not certify general completion cleanup, failed timer operations,
pending TTL policy, ambiguous opening recovery, stale availability jobs, carrier
supersession, old mobile packets without attempts or owner-aware Node cutover.
All wider payment/media/mobile/admin and live contract/provider/load requirements
remain active. No production access, execution gate change or deployment occurred.

## 27. Ordinary completion ownership and durable delivery — 13 November 2026

Source remains `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`. The existing Node
`handleCallTimeout` numerical policy and public socket/API fields are preserved.
This extends the earlier terminal/rejoin work to ordinary completion, its shared
timer/carrier financial adapter and post-commit delivery; it does not certify all
consultation execution or the full migration.

### Entry / quote / financial write

`end_call` actor-scoped progress guard -> server snapshot -> completion service.
Admin end retains its full server-resolved progress snapshot too. Accepted Redis
and Mongo must have explicit Java owner and the same original attempt. Missing
Mongo owner is not Java authority. A snapshot selected before replacement cannot
retarget a later room/attempt; this check precedes wallet reads.

Internal `CallCompletionEvidence` carries original room/actors/attempt, Mongo
start, fixed ordinary quote end and optional scheduled-rejoin identity. Dates
are copied, and identity is a stable hash of original room/parties/attempt, not
retry time. No evidence field is added to a public mobile request or reply.

Ordinary money CAS repeats owner, original attempt/parties/start/rejoin ID,
progress and pending guards. Its quote end becomes the written end. Shared
non-terminal timer/carrier claims also have original-snapshot owner/attempt/start
guards; their broader provider/timestamp/recovery verification remains a gate.
Existing prepaid refund/overtime, shortages, ledger amounts and calculator are
not changed. Scheduled terminal settlement remains in its existing parent
transaction and does not enqueue a second ordinary completion delivery.

All non-terminal shared financial claims record
`session_info.completionId` and `completionEffectsPending:true` and enqueue
`CALL_COMPLETION_EFFECTS` with that stable ID, original tuple and endedBy/replay
policy in the SAME Mongo transaction as state/wallet/ledger and existing
`CALL_POST_PROCESSING`. Required delivery failure must abort the financial claim.
There is no inline best-effort cleanup/notification/next-caller tail after commit.

### Delivery / continuation

The typed worker repeats committed completed-row owner/attempt/party/ID and job
lease checks before each uncompleted delivery step. Changed authority retires
known old work; missing/unproven receipt is not accepted as success. Checkpoints,
pending-record deletion and final pending=false are original-receipt fenced.

One Lua operation deletes only the original hash and matching consultant lease,
after checking owner/attempt/parties/rejoin and excluding reserved terminal/ARMING
state. Missing hash is not permission to delete a new lease. Timer cleanup uses
original attempt/revision. Pending deletion matches owner/attempt/room/parties
and works for a consultant-only record with null userPayload.

Ordinary leave payload stays `{roomId:threadId,waitlistId,callEndedBy,
isNeedToShowAgainFirstConsultation}` to both parties. Audio/video pushes retain
data-only `session_ended`, sessionId, timestamp, source title/body/roles. Failed
transports are not checkpointed as successful. The live-event namespace and
session-ended-chat payload stay separate and cannot advance the private queue.

Next selection is checkpointed once. Pending session cache has precedence and
only its observed value is compare-deleted. Otherwise system completion inserts
an original absolute end+30s callback once; retry cannot grant another window.
Non-system immediate and actual delayed callback both use source `callBy:system`.
Selection/initiation errors stay durable, not swallowed as completed delivery.
A read-only status check no longer deletes room data; receipt-aware workers own it.
Old unversioned cleanup/continuation helper entry points explicitly refuse work.

### Compatibility and proof limits

Money policies and payload fields are retained. Delivery is asynchronous and
recoverable, not a promise of identical order/latency versus Node. Independent
legacy post-call wallet notices/analytics may interleave. Submission/checkpoint
cannot provide exactly-once mobile or provider receipt; already-submitted packets
cannot be recalled. Live waitlist correlation and provider tests remain required.

The legacy client packet still lacks an original attempt: server snapshots guard
replacement AFTER receipt, not an old packet first received AFTER a new attempt
already began. Lifelong ownership/draining remains mandatory for Node cutover.
Opening recovery, older reward/analytics job authority, failed-job operations,
carrier supersession, pending TTL, model/index parity and all wider
payment/media/mobile/admin/contract/provider/load work remain in the full goal.

See `audit-20261112/completion-delivery-handover-20261113.md`, latest audit and
canonical verification JSON for actual counts/logs and real-datastore outcome.
Command/mocked/source tests and compilation are not replica-set rollback/Lua or
production certification. No production access, flag/index/TTL change or deployment.

### Ordinary completion busy-time accounting follow-up

Pinned Node `handleCallTimeout` calls consultant-online-time `trackBusy` after
the winning settlement claim on ALL call types. Java's scheduled-terminal path
already records this within its original settlement transaction. Ordinary/timer/
carrier completion delivery must also record it, but must never retry money to
repair reporting. The durable completion consumer therefore uses an independent
receipt/lease-fenced transaction for online history, IST daily busy minutes/count
and `session_info.completionBusyId` equal to the original completion ID. A retry
after metrics commit but before outbox checkpoint returns without duplicate
history/counts. An old marker cannot authorize skipping a new completion.

Use committed original start/end and financial duration (not retry time), source
mode mapping, positive two-decimal minutes and existing IST day slices. Missing
end or non-finite/negative duration is an error, not invented history. Reporting
runs after notification/continuation steps, and final effects completion requires
its marker; it cannot undo or rerun the settled wallet. The marker is internal
and excluded from the live-event row payload. Scheduled-terminal accounting is
not duplicated. Real Mongo rollback/idempotency tests remain a separate gate.

## 28. Post-call reward, financial receipt and delivery protocol

Current source is cached Node `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a
verified deployed SHA. Actual `business-logics.js` helper
`atCallEndSendNotificationAndSendCoins` credits `floor(callDuration / 60)` for ALL
session/booking types, writes its wallet-add ledger even at zero, and requests an
added-wallet notice (the transaction helper suppresses zero added notices).
Historical Java five/ten-coin special cases or type exclusions are incorrect for
this source. This section overrides any earlier post-call reward assumption.

After the winning settlement, parent post-call ID/pending marker and typed outbox
must be required writes inside the original financial transaction. The ID hashes
the canonical original quote, actor/attempt, source completion/terminal receipt
and policy `NODE_735a12d_POST_CALL_V1`; it is not an auth token. Every consumption
checks both stored/queued snapshots against that committed parent, including
original end and financial duration. Required fields/finite money/date types and
nonnegative duration/debit fail closed. No unbound helper may enqueue money work.

The separate reward transaction WRITE-fences job token and parent receipt, CASes
the reward step/verified amount BEFORE wallet/ledger writes, requires one matched
recipient and commits reward/ledger/marker together. A repeated verified marker
returns its receipt without moving money. Missing/changed authority or an old
room-only job requires reconciliation, not automatic credit/reversal or success.
The approved single scheduled cancellation refund is unaffected.

Outbound notice steps use receipt/lease checks and per-device hashed checkpoints;
false transport results stay pending. Notice history and final parent pending=false
are transactional. Wallet Firebase type stays empty, coupon type is user; source
spaces/emoji/templates and first-only coupon history are retained. Saved first/
second-completion eligibility does not re-select on retry. It is evaluated at the
first delivery attempt, not a certified reconstruction of original commit-time
eligibility under backlog. Original coupon/thread/financial timing data are fixed.
Unconfigured analytics and unconfirmed chat work are incomplete, not delivered.
Final ACK/retry uses the worker token; transient post-call work is not dropped
after eight attempts. Review-required cases remain explicit failed work for
operators. External submission/checkpoint is at-least-once, not exactly-once.

No HTTP/mobile input or logical-failure contract changes. Internal metadata is
filtered from live-event row payloads; full read-surface/server contract checks
remain required. Execution stays OFF and incompatible older Java workers must be
stopped/drained before these new jobs are enabled. Source/new guards cannot make
old Node or Java workers protocol-aware. No blind downgrade or job deletion.

See `audit-20261112/post-call-handover-20261113.md` for source oracle, file changes,
tests, reproduction and rollback, and canonical audit/JSON for executed counts.
Real rollback/concurrency and provider/load/contract verification remain release
gates; the full migration is not certified by passing local formula tests.

### Post-call inbox identity and independent history follow-up

The existing inbox mark-read service casts IDs to Mongo ObjectId; a raw job-key
string is not a compatible notice ID. New post-call history therefore uses a
deterministic opaque ObjectId derived from original job/notice/recipient/role.
Its display/event time remains the explicit createdAt. Notice namespace/audience
must match the original receipt and its reward must already be committed/verified.
History is saved independently before FCM attempts, retaining the source's
independence from asynchronous push; a bad device cannot suppress the inbox entry.
False sends remain incomplete transport steps. Retry cannot duplicate history.
The actual existing markRead composition is tested locally and included in the
real-datastore profile; execution of that profile is a separate evidence gate.
Other writers and legacy string-ID history require their own parity/reconciliation
review, not a silent bulk ID/data rewrite in this correction.

Post-call provider failures are isolated per device and across wallet/coupon,
analytics and summary work: a failed consultant push cannot suppress another
recipient's already-earned wallet history or independent summary. Only known
transport failures are collected; money, authority, lease and history-DB failures
still propagate immediately. Successfully submitted steps checkpoint, failed
steps do not, and any incomplete transport keeps the overall job pending.

## 29. Notification audience/date and admin sidecar contract (13 November follow-up)

Source remains cached `origin/production` commit
`735a12d3fe1001453d4e97cc58448fa77a7cd2f1`, not a verified deployed SHA.
`utils/models/index.js` maps `notification` to `notification.js` (the
`notifications` model), NOT `notification-model.js` (`notificationns`).

### Mobile reader

User screen `NotificationScreens/notificationAPI.js` uses list/mark-read/mark-all;
`HomeScreenAPI.js` uses `/v1/notification/count`. The consultant production
`constants/Networking.ts` references list/count/mark-read as well. These enter
`rest-apis/modules/notification.js` through either-role authorization, then
`Notification.listUser/countUser/markRead/markAllAsRead`, the `notifications`
collection, and the existing response envelope. Reads neither start Redis timers
nor send pushes; Redis participates upstream as the authentication cache.

Node auth returns Mongoose documents and its cache hydrates cached JSON. The
default virtual `user.id` exists; the actual notifications schema casts it to
ObjectId. Unread count MUST match the caller as receiver OR array recipient,
exclude notices the caller has read, and retain the source date window. An empty
`$or` branch is a Java defect, not Node compatibility. `createdAt` and legacy
`created_at` dates can be Date values or ISO strings after JSON caching. List
uses createdAt or yesterday; count falls back to created_at and raises a casting
error if the selected date is absent/invalid. It must not silently widen to epoch.
Calendar-day boundaries follow configured `NODE_SERVER_TIME_ZONE` (default UTC),
including JS's earlier-offset choice at daylight-saving overlaps.

The scoped count changes NO Mongo records or indexes. Mark-read still returns its
pre-image and uses `$push` (duplicate reader IDs on repeat are source behavior);
mark-all retains `$addToSet`. This pass does not approve the source mark-read
ownership weakness or claim complete mobile request-validation/serialization
parity. No history IDs or existing records are rewritten.

### Admin requests delegated to the existing sidecar

| Java suffix under `/v2/admin/notification` | Source action | Sidecar request |
| --- | --- | --- |
| POST `/send` | Validate SendNotificationSchema; create campaign; then send | POST `/notification/instant-send`, JSON `{notificationId,title,message,userType,activeUserType,notificationType}` |
| POST `/schedule` | Validate AddScheduledNotificationSchema; no local persistence | POST `/notification/schedule`, JSON `{title,message,scheduledAt,activeUserType,userType}` |
| DELETE `/scheduled/cancel` | Validate CancelScheduledNotificationSchema; use raw query | DELETE `/notification/scheduled/cancel`, JSON `{notificationId}` |

The endpoint response stays Node's outer HTTP-200 envelope. Sidecar response
objects are returned unchanged INSIDE result. Only schedule throws
`Failed to add scheduled notification!` on falsy sidecar success; send/cancel
retain the source's nested failure response behavior. HTTP transport failures
become existing logical failures rather than false delivery success.

The source Joi 17.13.3 descriptions are generated into
`src/main/resources/notification-joi-schema.json`. Validation merges body then
query and validates decrypted reqData when truthy, but does NOT mutate the raw
handler inputs (source middleware's observable behavior). Schema errors return
HTTP 400 `{code:400,success:false,error:false,message,result:[]}`; decryption/
validation exceptions return HTTP 500 with `error:true` and the source generic
message. Check field order, required/optional string types, empty strings, enums
and unknown fields before the newly wired admin transports. Other admin reader/
delete/read/count validation paths remain a separate audit, not implicitly proven.

Instant campaign storage uses source schema trimming/defaults and `__v:0`, but
the HTTP request must retain the ORIGINAL title/message whitespace: Node posts
the pre-Mongoose payload. Explicit null fields stay null rather than being
silently omitted. The raw instant-campaign userType is still required and its
userType/activeUserType/notificationType enums must pass the Mongoose model's
guards BEFORE insertion: validating a merged/decrypted copy does not waive
validation of the raw document. Scheduled/cancel operations leave storage/queueing to
the existing micro-services deployment; Java does not start a competing cron or
attempt to consume its BullMQ jobs.

### Safety and recovery

Both `MIGRATION_WRITES_ENABLED` AND new `ADMIN_NOTIFICATION_ENABLED` must be true;
both remain false. `ADMIN_NOTIFICATION_BASE_URL` has no production fallback.
Disabled/unconfigured instant transport is rejected BEFORE local campaign insert.
The configured URL must use TLS (HTTP only for loopback tests); no embedded
credentials/query/fragment, certificate bypass or automatic redirects/retries.
This intentionally improves on Node's `rejectUnauthorized:false` without altering
the enabled API payload. A Node sidecar with an invalid certificate needs proper
TLS repair, not a disabled certificate check.

Once insert has committed, an uncertain transport failure can leave a scheduled
campaign record, as in Node. Inspect its actual sidecar/queue/delivery state before
retrying; do not blindly call `/send` again. Provider idempotency, exactly-once
phone delivery and delayed sidecar worker operation are NOT proven here. Route
each request to one runtime, validate TEST sidecar behavior first, and disable the
new transport/route back to Node to roll back. Disabling the switch does not undo
an already-accepted/scheduled campaign; cancel it through its owning sidecar.

### Local evidence and outstanding release gate

`generate-notification-fixtures.cjs` executes selected pinned methods, real pinned
Mongoose 8.9.3 schemas and disconnected hydration/casting with synthetic actors.
It never loads Node Firebase credentials or connects to Mongo/Redis. The initial
18 reader cases exposed six failures in old Java. Additional source cases cover
calendar boundaries, all three admin HTTP requests, explicit null fields and
raw campaign enum/required validation via the actual disconnected Mongoose model.
The fake clock returns native Date instances so it cannot alter Mongoose's
observable cast-error type/message. The independent Joi
generator executes the actual pinned middleware/schemas with a fake decryptor.
These are source/command-level oracles, not a running Node-versus-Java comparison.

The datastore profile adds real audience/read-state cases; Docker execution,
TEST provider delivery, mobile request/JSON comparisons, full index/TTL parity,
and end-to-end campaign scheduling/cancellation remain release gates. Retain
NOT_CERTIFIED and every execution default OFF until independently verified.

## 30. Legacy encrypted support refund — observable failure, NOT a new money feature

Source: cached production `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`,
`utils/classes/support.js:refundAmountToUser/userWalletUpdate/consultantWalletUpdate/updateWalletTransaction`.
Both POST `/api/v1/support/refund/amount` and `/api/admin/support/refund/amount`
delegate to this same Node method. This is NOT the modern waitlist immediate
refund or the separately approved scheduled-cancellation refund. Consultant app
Networking.ts still lists the legacy path, but the inspected order-history
controller calls `/cons/session/refund_waitlist_request` and
`refund_waitlist_immediate`. Do not silently redirect those modern APIs here.

### Declared inputs and intended statements (not a successful runtime flow)

- Request: strings `requestFrom` (admin|consultant), `consultantformrequestId`,
  `refundReason`; `customerSupportId` required when requestFrom=admin, otherwise
  optional/empty. Node validates the merged/decrypted copy, then passes RAW body
  to the method. The original HTTP-200 handler envelopes/messages remain.
- Admin request checks that the referenced support query exists. Missing support
  -> INVALID_CUSTOMER_SUPPORT_ID; missing form -> INVALID_ORDER_HISTORY_ID;
  already-refunded form -> AMOUNT_ALREADY_REFUNDED.
- Source form collection is `consultantformrequests`, NOT `waitlists`.
  Read booked `totalAmountPayToConsultant` and `totalAmountPayToPlateform`;
  the later intended statements would credit user by their sum and debit
  consultant by consultant share only. They are unreachable in this snapshot.
- ONLY encrypted `wallets.coins` changes. Node does NOT also increment
  `users.wallet` or `consultants.wallet` in this method. Java's prior extra
  embedded-balance updates are a confirmed divergence and must be removed.
- Two `wallet_transactions` rows: refund, roles user/cons, totalAmountPayToPlateform
  zero, transactionType **0 for BOTH**, coins full refund / consultant share.
  Preserve that odd source ledger value; do not change it to a debit flag here.
- Form isAmountRefunded=true and refundDetail {refundAmount,refundDate,refundReason,
  refundedBy=requestFrom}; return updated form with actual model defaults.
  Form schema does NOT enable the id JSON virtual. Keep consultant negative
  balances possible on refund (source has no clamp).

### Discovery that changes the required correction

Both source wallet helpers call bare `dataEncryption(...)`, but this module
imports only the `Cryptography` object and never declares/imports that bare
function. No explicit matching global assignment was found in the pinned
JavaScript snapshot. Do NOT inject a made-up global into a source oracle.

The actual selected methods, actual Mongoose schemas/casting and actual CryptoJS
with synthetic encrypted wallets produce `dataEncryption is not defined` for
otherwise valid admin/consultant refunds, BEFORE any wallet/ledger/form write.
Ten captured cases produce ZERO writes. Earlier checks still produce missing
support/form, already-refunded, null-wallet and malformed-ID failures. Promise
error precedence on bad downstream data depends on query/crypto completion
timing; these local cases are not a claim about every live failure interleaving.

Java's working mobile refund and its admin transaction therefore invent a new
financial behavior, not merely a safer implementation of an existing success.
Remove those executable writes (including the invented embedded-wallet updates)
and share the observed read/precondition/failure path between both endpoints.
Preserve source validation and HTTP-200 error envelopes; do not return successful
refunds, create balances/ledgers, flag forms, start timers or send notifications.
Use the actual model collection/ID type; the Java-only waitlistId alias is not
part of this endpoint's source contract.

This is NOT approval to repair that Node defect. The user's approved ONE atomic
refund applies to scheduled-session cancellation, a different active flow, which
must remain unchanged. A future working LEGACY SUPPORT refund needs an explicit
product decision, authenticated owner/admin authorization (requestFrom is not
authority), atomic claim + both wallets + both ledgers + receipt, correct balance
ownership, reconciliation of any historic partial refunds, and real TEST rollback/
concurrency/contract tests. No new receipt collection or money operation is
introduced merely to make this broken source endpoint appear functional.

The Node admin influencer-reversal block follows the failing await and is
unreachable in these refund cases; it must NOT run after Java returns an invented
success. Re-audit that branch if the source/helper defect is deliberately repaired.
Both existing migration defaults remain OFF. This proves a failure/no-write
contract only, not a healthy refund product or complete support/admin parity.

## 31. Acceptance recovery ownership and terminal fencing (2026-11-13)

Source: cached origin/production 735a12d3, utils/classes/call.js acceptCall
(1579 onward). First progress records Mongo startTime, starts the requested
duration, and sends the phase-two join to the OTHER actor. A later accepted
client retry can join both. Preserve threadId as join roomId, waitlistId as
the session ID, channel/accessbilities spelling and the original billing start.

Java recovery is an internal durability improvement, not a new mobile contract.
Confirmed gaps: acceptance jobs read stale payload/checkpoint snapshots, use
room/job-only acknowledgements, and abandon transient clock repairs after eight
attempts. Redis restore accepts an absent hash, so a repair paused before a
committed terminal cleanup can recreate that retired attempt after deletion.

Required correction:
- Store a versioned acceptance recovery job ID/policy with progress and its
  outbox payload in the SAME Mongo transaction. Never infer authorization for
  older jobs lacking that original receipt; quarantine for manual review.
- Read current leased work; validate its type, ID, parties, attempt, original
  start and second actor against the parent receipt before effects. Require
  current claim before delivery; checkpoint and completion use the claim token.
- Keep transient recovery retryable with bounded backoff. Invalid evidence is
  a review-required failure, not an endlessly retried or fabricated success.
- Acceptance joins use a checked publisher, not the ordinary best-effort emit.
  Missing local transport, failed publish and worker-only zero/unknown Redis
  subscriber count must throw before checkpointing. This proves submission,
  NOT a mobile ACK or that a subscribed process actually has the target user.
  Node's per-client three-attempt ACK retry is NOT implemented by this checked
  send; it remains an explicit separate implementation/verification gate.
- Atomic terminal finalization/cleanup records an attempt-specific retirement
  marker before deleting its Redis hash. Restore must reject that marker even
  when the hash is absent; an old attempt must not block a DIFFERENT attempt.
  Markers intentionally do not expire automatically while old jobs may replay.
  Retention/compaction requires reconciliation, not a blanket TTL/delete.
- Re-read current Mongo authority after Redis/timer repair. A terminal,
  rejoined, pending-terminal or replaced attempt must not be returned for join.

This is not a cross-store or transport exactly-once guarantee. An already
in-flight socket send cannot be recalled on worker takeover or cancellation;
delivery remains at-least-once and clients must reconcile session state. Redis
loss/eviction also loses its fences: recovery after such an incident needs Mongo
reconciliation before workers resume. No automatic migration of old work or
enablement of execution switches. Opening/push durability is a separate gap.

Verify negative lease/receipt cases, failed repair retries, original deadline,
terminal-vs-restore in both orders, missing-hash cleanup, and new-attempt safety.
Real Mongo/Redis execution is required; script-string assertions are not proof.

## 32. Durable opening preparation — staged, NOT a runtime replacement yet

Cached source 735a12d3: call.js initiateCall (425 onward), incoming-call payloads
(699 onward), initiation persistence (734 onward), app/PSTN delivery (784 onward).
Current Java CallOpenService writes/deletes Redis before its Mongo claim, creates
the pending record separately and schedules consultant delay inside the JVM.
An initiated retry is a lifecycle no-op. A worker failure can strand initiation.

The replacement needs BOTH atomic preparation and recoverable delivery. This
section introduces only the first transaction; do not wire/activate it as though
delivery were already implemented. No route, existing opening, gate or provider
is changed by the preparation foundation. Its work is HELD, not claimable by the
current outbox worker (which does not yet understand CALL_OPEN_RECOVERY).

Preparation requirements:
- Validate canonical room/party IDs, mode, internal callBy and courier; Exotel is
  audio-only and needs both valid participant phones. This is not an HTTP auth
  substitute: the existing balance/availability/reachability gates must still run
  when wiring the replacement, with appropriate original guards at recovery.
- One Mongo transaction serializes competing preparations for BOTH parties,
  claims waiting/missed -> initiated with Java owner and a fresh immutable
  attempt, records the original source-shaped incoming payloads/audience
  fingerprints, and inserts the matching HELD recovery work.
- Reuse the existing private integration-outbox collection for per-party FENCE
  records (unclaimable by status), avoiding writes to public user/consultant
  documents or a new implicitly-created collection inside a transaction.
- Replays may reuse only an existing matching ORIGINAL preparation/HELD work.
  They must not create a new attempt, refresh sentAt, change courier, turn a
  pending/canceled/accepted call into a new ring, or infer an old missing receipt.
- Snapshot only device fingerprints, never duplicate real token values in the
  receipt or audit output. The later delivery plan must resolve only those
  original still-authorized devices, preserve source VoIP/FCM rules and source
  autoAccept strings. Source undefined consultant-payload userId is omitted,
  while explicit null remains null.
- The original immutable plan is digest-bound to its separately inserted work.
  Its parent snapshot includes thread, session kind, requested duration, price
  and coupon. An initiated replay cannot silently use a changed original quote.
  A fresh missed retry after fully reconciled prior work may capture a new quote.
  Do not append delivery progress/deadlines to that plan. The delivery phase must
  store mutable execution checkpoints separately, bound to the original ID.
- Do NOT create the short-lived callInitated record, Redis hash, lock, clock,
  push, dial or socket effect in preparation. The delivery/admission phase must
  atomically bind its pending record to the same receipt and original ring
  deadline, then recover without deleting accepted/replacement runtime state.

Activation remains incomplete: implement attempt-fenced Redis admission,
record/clock recovery, per-device checkpoints, durable 7-second delay, original
60-second app / carrier-phase deadlines, post-read authority checks and worker
dispatch/lease fencing before changing the entry. Preserve Exotel's existing
SUBMITTING/UNKNOWN no-blind-redial policy. Never arm HELD work by a manual bulk
status update. Stop/drain old opening workers before a reviewed TEST rollout.

Test preparation normal/replay/tamper/party conflict, held-work failure rollback,
concurrent two-party serialization and worker non-claimability. Local mocks prove
adapter contracts only; transaction/concurrency proof requires real Mongo.

## 33. Opening admission proof and private plan — delivery integration in progress

The staged v1 full plan in session_info.opening must NOT be exposed through
waitlist APIs. Replace it with a v2 minimal anchor (ID/policy/attempt/digest), and
store the immutable payload/audience/quote plan ONLY in private outbox work.
Older v1 HELD work must fail for review; do not infer or auto-upgrade receipts.

Before Redis admission, a current token-fenced worker must transactionally pin
one original admission ID/time/pending-record ID in its work and a digest in the
parent anchor. Every retry reuses that time and proof. A stale lease, changed
plan/parent quote or forged checkpoint must not get a new opening timestamp.

Atomic Redis admission uses this original proof, the consultant's lock and the
attempt-retirement marker. It must never DEL a hash, adopt an unknown same-room
lease, overwrite another attempt, restart accepted/rejoined/terminal state, or
refresh the four-hour runtime lifetime on replay. Return phase AND evidence from
one Lua execution. An accepted phase is a stop signal, not permission to re-ring.

The admission proof alone does not authorize notifications or start any billing
clock. Pending-record creation, original missed clock and carrier-phase recovery,
per-device delivery, source sentAt materialization at FIRST admission, durable
delay, worker dispatch and whole-entry replacement still need integration. HELD
work remains unclaimable; do not switch on execution or bulk-promote it.

The immutable plan's payload timestamp is a template only. Actual incoming-call
data is materialized with FIRST committed admission time and then reused exactly
on retries; an old queue-preparation timestamp must not make a newly delivered
ring look expired. Redis ACCEPTED with Mongo still initiated needs deferral or
proof-bound acceptance recovery, not re-ringing or a blind completed-work ACK.

Legitimate missed retries may encounter the prior terminal hash under the same
waitlist ID. Admission must refuse the foreign attempt. The coordinator still
needs original committed-terminal/retirement proof and party/attempt-scoped
predecessor cleanup before admitting the new attempt. Never solve this with an
unconditional DEL or by releasing a same-room lease whose attempt is unknown.

## 34. Recoverable opening delivery and entry replacement (implemented, local verification only)

Source 735a12d3 call.js: app sends user devices/VoIP first; consultant delivery
is immediate or scheduled seven seconds later. The ordinary missed timer starts
at the source scheduling point: after immediate sends, not queue preparation.
Exotel uses its separately receipted POST, user alert and initial 30-second phase;
a later carrier callback's clock must never be overwritten by an old opening.

Commit pending-record creation/checkpoint together; preserve original createdAt
and treat the short-lived record as a cache, not acceptance authority (both Node
and current Java ignore a missing record update after the parent/Redis guard).
Materialize payload sentAt at FIRST admission and preserve it across retries.
Checkpoint only successful sends or explicitly deauthorized original devices;
failed provider results remain retryable, not fabricated success. Complete the
first dispatch round and schedule the original ring clock even on false provider
results, as Node does; retries must not invent a fresh clock or seven-second delay.

Clock intent, original due time and first timer reservation belong to the same
parent/current-worker Mongo transaction. Redis arm/recovery uses remaining time
and a generation/revision fence. Keep carrier callback clock ownership intact.
Dispatch delay uses a durable due date and claim-fenced defer, never sleep or a
detached JVM timeout. Existing execution defaults stay OFF throughout.

The replacement entry must atomically create ready work ONLY for fresh v2 plans;
never bulk-promote earlier HELD records or combine the new preparation with the
legacy opener. Source guards remain before this entry. Legitimate retired prior
attempt cleanup requires a committed terminal receipt, completed effects, exact
parties/attempt and the Redis retirement marker in a compare-and-delete script.
UNKNOWN carrier submission never authorizes a new POST or lock release.

Runtime now uses prepareReady -> CALL_OPEN_RECOVERY -> CallOpeningDeliveryService.
The old deletion-based algorithm is a TEST-ONLY historical reference. The worker
uses original-claim completion/defer/retry; HELD work is not promoted. Private
opening anchors are filtered at HTTP Document and socket publishing boundaries,
without mutating their stored proofs. UNKNOWN carrier submission is explicitly
review-required. No source execution flag has been enabled.

See audit-20261112/opening-delivery-handover-20261113.md and the final actual test
reports/verification-summary.json. These local changes are not real datastore,
TEST provider, running Node/Java, mobile ACK or 100-user soak sign-off. The approved
single atomic scheduled cancellation refund remains unchanged.

## 35. Durable, bounded room ACK delivery (local implementation; release unproven)

Current source is cached Node 735a12d3 call.js:335-408,1740-1801. Each room
attempt collects client replies under a 2500-ms deadline. It succeeds only with
NO timeout/error and at least one object whose status equals 'ok'. Timeout or no
responses permits at most three attempts, with 250/500-ms backoffs. Completed
explicit non-OK responses stop without retries. One OK and another missing
client must retry. A Redis subscriber count is NOT an acknowledgement.

The payload remains exactly waitlistId, roomId (chat threadId), channel and the
source-spelled accessbilities list. No lease, protocol or attempt metadata is
added to the mobile event. Original progress/parties/attempt/start/payload and
current outbox token authorize each retry and each receiving Java peer's send.
Terminal/replaced/rejoined calls and stale leases cannot authorize another join.

CALL_JOIN_DELIVERY is an additive Java-owned outbox type. Normal rejoin invocations
get fresh jobs; initial acceptance recovery gets a deterministic child job and
JOIN_ENQUEUED checkpoint in ONE Mongo transaction, including the parent write
fence. An old JOIN_EMITTED marker is not ACK proof and requires protocol review.
The child remains RUNNING until the async ACK cycle's actual outcome is recorded;
queue admission is never labelled ACKED. Lost processes recover through a
30-second claim age for this job type; other outbox jobs retain five minutes.
Callbacks/checkpoints use original-claim fencing. Shutdown/executor failures
retry rather than falsely completing an interrupted cycle. External sends remain
at-least-once and may repeat after process loss.

Java-fleet transport uses separate request/reply Redis channels, per-round IDs,
peer-count aggregation and per-client native ACKs. Responses that arrive before
PUBLISH returns are retained; late/duplicate/wrong-round replies cannot finish
another attempt. A dedicated millisecond timer owns the source 2500-ms window;
the native library's 3-second timeout only releases its callback entry. The
bounded work pool is separate from timing threads; there are no worker sleeps or
one-thread-per-client loops. Local capacity limits fail closed, not via best-effort
fallback. Actual deployed fleet/device behavior still requires TEST proof.

The old Node socket:io:emit bridge cannot return Node client ACKs. Therefore
JAVA_JOIN_ACK_OWNERSHIP_APPROVED defaults FALSE. Java call startup and join enqueue/
consumption fail closed without explicit approval that call participants' /app
sockets and ACK listeners are on this Java protocol. This is NOT mixed Node/Java
Socket.IO adapter certification. Ordinary non-call fanout remains unchanged.
No flag/default or deployment has been enabled.

Node's already-accepted branch waits for its ACK helpers before returning; this
durable Java handoff does not wait for a phone ACK in the REST/socket handler.
Payload/status contracts remain the same, but timing and caller retry behavior
are an explicit running-contract gate, not claimed identical from mocks.

Required verification: deterministic Node decision/deadline/backoff cases,
multi-client/multi-peer aggregation, wrong/stale replies, lease and parent races,
Mongo enqueue/checkpoint rollback, graceful restart/claim recovery, actual
loopback Socket.IO event/ACK compatibility, then running Node-versus-Java and
TEST mobile/provider/load/soak checks. No wallet, refund or billing formula changes.

## 36. Internal payment-worker APIs (2026-11-14; disabled pending TEST validation)

Source: cached Node origin/production 735a12d3, payment-internal.js and index.js;
callers: cached micro-services origin/main 985e6edf, Paytm/PhonePe payment workers.
No deployed SHA or live provider response has been verified. Flow: mobile recharge
-> gateway SDK -> polling worker -> internal status -> internal confirmation ->
stored transaction -> shared atomic completion -> wallet/ledger/coupon transaction.
No Redis billing timer is changed by this adapter.

Node POST /api/payment/internal/{check-phonepe-status,check-paytm-status,confirm-payment}
and /api/api/wallet/{same} map to Java /v2/payment/internal/{same} and
/v2/api/wallet/{same}. Status bodies respectively require merchantOrderId/orderId;
confirm requires orderId,userId; paymentId falls back to orderId. Unknown extra
fields are ignored, including worker eventQueuedFired: Node drops it, so false is
passed to shared completion. No amount/coins from this request can authorize money.
Missing fields: HTTP400 {success:false,message:'<field> is required'} (confirmation:
'orderId and userId are required'). Valid status calls: HTTP200 {success,data},
with message on false. PhonePe success means payment completed; its data still
contains state on PENDING/FAILED. Paytm success means the status HTTP API succeeded,
not that payment succeeded; preserve resultInfo,txnId,txnAmount,orderId. Runtime
handler errors: HTTP500 {success:false,message}; successful confirmation: HTTP200
{success:true,message:'Payment confirmed successfully',data:{success:true,message}}.
No ApiResponse code field is added to these internal envelopes.

Additional request safety: identifiers must be strings, nonblank, at most 256
characters and contain no control characters. Wrong types/oversized identifiers
and malformed JSON return HTTP400; arbitrary objects are not passed to Mongo
filters or provider URL construction. This is deliberate tightening, not an
undocumented claim of matching Node's permissive coercion.

Explicit security/caller deviations: Node defines but never attaches an internal
key middleware, and workers currently send no key. Java requires either intended
key header (x-internal-api-key or internal-api-key), constant-time comparison and a
nonblank configured INTERNAL_API_KEY, with no fallback. Conflicting headers fail.
PAYMENT_INTERNAL_API_ENABLED and global migration writes both default OFF. Bad key
is HTTP401; missing/disabled configuration HTTP503; global disabled writes retain
the existing HTTP200 soft error. A trusted TEST worker/proxy must add authentication
before enabling. Do not modify Node, copy its fallback key, disable TLS verification,
or route public untrusted callers directly to wallet credit.

Confirmation additionally binds the stored payer, rejects missing/ambiguous orders,
and queries the configured PhonePe/Paytm status API independently for INITIATED
orders. Require a completed payment, exact stored paidAmount and INR currency.
PhonePe amount is paisa (integer); its provider orderId is NOT merchantOrderId.
Paytm txnAmount is decimal INR and its orderId must match; exposed merchant/currency
fields must agree. Caller paymentId is a reference, never proof. Completed/paid
duplicates are success/no-credit; other non-INITIATED statuses preserve Node's
success/no-credit behavior and cannot be reopened by this API.

Provider lookup occurs BEFORE Mongo transaction. Capture immutable stored financial
authority (_id/order/payer/gateway/amount/currency/coins/reward inputs). Revalidate
inside the shared confirmation transaction and include those fields and exact _id
in its atomic INITIATED->COMPLETED compare-and-update. Status, wallet, ledger and
reward writes share the existing Mongo transaction; provider HTTP is not held
inside it. A changed amount/payer/coupon cannot be credited from an old status
lookup. Generic callback/confirmation paths keep their existing implementation.
The internal order reader requires an existing full, unique ascending orderId
index (not a partial/sparse/compound substitute), otherwise confirmation fails
closed before lookup/credit. It also bounds ambiguity detection to two rows.
No index is created or changed against the shared database by this code. Schema
owners must audit duplicates and test an index migration separately; do not drop
the constraint while confirmations are enabled. Exceptions/provider payloads are
not echoed as diagnostics. Java transaction rollback does not repair Node's
separate side-effect chain; prove a single payment owner and cross-channel TEST
reconciliation before routing confirmations between implementations.

Tests required: both URL aliases, body/header/error contracts, global+local gates,
provider PENDING/FAILED/success wrappers, disabled/malformed/timeouts, exact request
signing/auth, payer/amount/currency/merchant mismatch, malformed identifiers/types,
duplicate/concurrent confirm, cross-channel completion, state change after probe,
transaction rollback on ledger/reward failure. Local mocks are not TEST-provider,
real replica-set transaction or Node-versus-Java runtime sign-off.

Primary provider references: https://developer.phonepe.com/payment-gateway/website-integration/standard-checkout/api-integration/api-reference/order-status
and https://www.paytmpayments.com/docs/api/v3/transaction-status-api/ .

## 37. Mobile support bot / catalog / system checks / tickets (14 November 2026)

Evidence: cached Node 735a12d3, support.js routes and SupportService:1841-2502,
support-query-master/customer-support-query schemas, mobile support-validation,
and all five support-checks handlers. User app CustomerSupport/customerSupportAPI.js
calls these exact paths. JWT authorization permits user/consultant; actor always
comes from validated JWT/account lookup, never an input userId. Java prefix is
/v2/v1/support (Node /api/v1/support). No money or call execution is authorized.

Endpoint inventory:
- GET /bot/categories -> role/language main categories; normal HTTP200 envelope
  {code:200,success:true,message:'Bot categories fetched successfully',result:[]}.
- GET /bot/subcategories?mainCategory= -> same result/message 'Bot subcategories
  fetched successfully'; missing mainCategory is HTTP400 with code400, result:{}.
- GET /bot/queries?mainCategory=&subCategory= -> selected queryCode/question/answer/
  systemCheck plus _id; missing either is HTTP400. Normal message 'Bot queries fetched successfully'.
- GET /bot/recent-consultations?mode= (type fallback) -> latest five waitlists for
  user_id=actor string; call/audio/voice includes audio/call/voice modes or Exotel/
  LiveKit courier, chat excludes both couriers. Requested seconds are rounded to
  minutes for this display only; not a settlement formula. Enrich consultant name/
  media URL and preserve source result/rawItem shape.
- GET /bot/recent-payments -> latest five wallet_transactions (NOT transactions)
  scoped to actor ObjectId; source credit/debit labels, reason priority, amount
  fallback and transactionId preserved. Recent-read failures are HTTP200 code500
  with result:[]; other simple reads use result:{} on failure.
- GET /catalog -> language header priority vm-user-language, app-language,
  app-device-language, en. Group active support_query_masters by role/lang, sorted
  order/queryCode, retaining insertion order. Top-level version/categories (NOT
  result) and 16-hex MD5 of JSON.stringify(categories). Matching weak or quoted
  If-None-Match -> HTTP304, quoted ETag, empty body. Other catalog failures HTTP500.
- POST /queries/{queryCode}/check -> decrypted/ordinary body with optional string
  consultationId/transactionId/waitlistId (empty allowed), optional object input,
  unknown fields allowed by Joi. Source passes the WHOLE body to the handler,
  not body.input. Query master missing -> HTTP404; static answer -> outcome ok,
  data:{}, canRaiseTicket:false. Missing/unsupported handlers do not run arbitrary
  code. Exact registry aliases/remapping/template selection preserved. Input
  selection produces input_required/no_data. Bounded five-second check execution;
  handler errors become source support escalation text, never a successful check.
- POST /bot/raise-ticket -> JSON/encrypted or multipart, required mainCategory,
  subCategory, selectedQuery, selectedQueryCode; optional nullable associated IDs,
  meta/checkSnapshot/checkInput (JSON strings accepted by source), comments/file.
  Joi rejects unknown top-level fields. Creates QUERY ticket/open/isResolved=false,
  actor userId or consultantId, source context and screenshot key. Dedupe actor:
  queryCode:(waitlistId||paymentId||general) for open/in_progress/pending returns
  isExisting=true and original ticket identity/date. New response has ticketId,
  ticketNumber,status,createdAt,screenshotUrl (no threadId). Chat-server support
  thread uses ticket ObjectId and system support participant; Node best-effort
  failure does not undo ticket. Model post-save admin entry tracking is a separate
  side effect that must not be silently omitted from the migration audit.

Read-only system checks:
- Duration: owned selected waitlist; strict older-than-seven-days dispute cutoff;
  ceil duration minutes, rounded deducted/rate billed minutes, positive mismatch;
  source fees/coupon/disconnect-reason summaries. No refund or settlement mutation.
- History: owned selected waitlist, persisted duration/amount/status and consultant;
  no seven-day rejection. Source options use older chat/Exotel filtering semantics,
  not the broader recent-consultations LiveKit filter.
- Payment: latest five owned transactions; source paidAmount/recharge/base amount,
  status interpretation and guidance. No gateway call or wallet credit.
- Refund: owned waitlist -> own request form refund flag -> own refund ledger since
  session.createdAt -> missed/canceled review -> ok. The source ledger fallback is
  not linked to one exact session: disclose that weakness, do not call it payment proof.
- Offers: own active/exhausted offer states + rules/variants, source labels/usage.
  No offer allocation, usage increment or coupon issue occurs.

Compatibility/safety decisions: preserve source result/envelope, display formulas,
304 behavior, registry whitelist and timeout outcomes. Never copy TLS-disable code.
Language-less persistent bot cache keys are an observed Node defect: Java bot cache
will be language-separated with a bounded TTL; catalog's role/lang ETag cache stays
wire-compatible. Scope query-master selection to caller role, using existing user/
cons normalization (Node runQueryCheck only filters queryCode/status). This is an
explicit isolation fix, not permission for a user to invoke consultant-only queries.
Raw client checkSnapshot is support context, NOT verified financial authority.

All new ticket writes require global migration-write and a separate default-OFF
support-ticket gate. Atomic open-ticket dedupe, sequence/display-number limitations,
upload cleanup/reconciliation, post-save tracking and chat-side effects must be
reviewed/tested before activation; do not disguise a missing transport as success.
Required tests cover exact route/header/auth/body/error/ETag contracts, Node oracle
fixtures, mixed string/ObjectId ownership, month/time/rounding boundaries, malformed
input, every registered check, no-data/timeouts, and concurrent duplicate tickets.
Real TEST Mongo/Redis/S3/chat and running Node/mobile contracts remain release gates.

Implementation notes and explicit deviations for section 37:
- Call-mode source options spread a second $or over the owner $or. Java combines
  owner and mode with $and, preventing cross-account option leakage. Selected
  session checks still bind the exact record and authenticated actor.
- Associated ticket record IDs are now owned-record checks, not blindly stored
  client references. Check snapshots remain untrusted context; the schema's nested
  defaults/casts are reproduced using cached Mongoose 8.9.3 comparison fixtures.
- Java-owned private java_support_ticket_claims (_id uniqueness) serializes open
  ticket admission and a bot display-number counter in one Mongo transaction.
  Old Node bot writers ignore this claim protocol: exclusive bot write ownership
  is mandatory. Other older ticket-number writers still need coordination/migration
  before claiming global #QUERY_ uniqueness. No shared production index is created.
- Known-aborted Mongo transactions retry at most three attempts with the same
  candidate/upload. Unknown commit is NOT blindly retried. Unused screenshot keys
  become REVIEW_REQUIRED reconciliation records; a database failure can also block
  that record, so no automatic S3 cleanup guarantee is claimed.
- Mongoose's post-save support-entry tracking is performed through the existing
  AdminCountTrackingService for the first active admin. Tracking and the chat POST
  are source-compatible best-effort AFTER ticket commit, not a fake transaction
  around HTTP. A process loss can still leave a ticket without these effects;
  recovery/operational policy must be exercised before activation. No FCM send is
  invented: the Node bot creation method does not send one.
- Display defaults are explicitly configurable (SUPPORT_DISPLAY_LOCALE=en-US,
  SUPPORT_DISPLAY_ZONE=UTC). These are pinned synthetic-fixture settings, NOT proof
  of the current deployed process locale. Explicit en-IN month/date text preserves
  Node's Sept abbreviation. TEST must verify actual process settings; JSON dates
  stay ISO UTC. Emoji catalog ETags hash literal JSON UTF-8, not escaped UTF-16.
- Simple URL-encoded forms as well as JSON are accepted for checks and tickets;
  tickets also accept multipart. Extended/nested qs parsing and all malformed
  MIME/root-body combinations are not certified by these component tests.
- Valid encrypted reqData is decoded consistently before Java bot execution.
  Node's validator decrypts a validation copy without replacing req.body, while
  its bot methods expect plain fields. The inspected mobile bot uses plain JSON/
  multipart. This coherent encrypted-body handling is an explicit compatibility
  improvement, not a claim to duplicate Node's broken encrypted-field behavior.
  Malformed cipher keeps the validator's HTTP500/error:true/array-result contract.
- Unexpected read/catalog/ticket errors use bounded generic messages instead of
  exposing infrastructure exceptions. Normal envelopes and source HTTP200 soft
  errors remain unchanged; invalid DTOs retain source Joi messages and HTTP400.

## 38. Provider-bound mobile/callback/reconciliation confirmation (14 November)

Evidence: cached Node 735a12d3, transaction.js /confirm and gateway callbacks,
TransactionService.confirmPayment; Java internal-worker authority from section 36.
Flow: mobile PaymentScreen/SDK -> authenticated /payment/confirm OR public provider
callback OR reconciliation -> unique stored order -> authenticated provider status
-> immutable financial snapshot -> transactional status CAS + wallet/ledger/rewards.
No mobile, Node, production data or routing changes are authorized by this section.

Confirmed defect: the ordinary Java confirmation callers checked at most ownership
or a coarse SUCCESS enum. They did not bind the provider's actual amount/currency
to the stored row or protect the row across external IO. Legacy Node also treats
client orderId/paymentId as enough for direct confirmation. Do NOT reproduce that
money vulnerability. This is an explicit security improvement with the existing
HTTP200 success/error envelopes, not a claim of exact insecure-behavior parity.

Implementation contract:
- Reuse the existing full unique orderId index prerequisite (no DDL). Check the
  authenticated payer for mobile requests; callbacks bind the expected gateway.
  All present paymentMethod/gateway/paymentGateway selectors must agree.
- Capture all financial fields BEFORE provider IO, including paymentGateway.
  Validate positive finite paidAmount with at most two decimals, nonnegative coins
  and stored INR. PhonePe COMPLETED uses integer minor units; Paytm TXN_SUCCESS
  uses decimal major units and binds orderId/merchant when present. Do not compare
  PhonePe native orderId with merchantOrderId. Keep caller reference semantics for
  PhonePe/Paytm; the reference is never proof of money.
- Razorpay direct confirmation fetches /v1/payments/{paymentId} with merchant API
  authentication; require matching id/order_id, captured status and boolean,
  exact integer minor-unit amount and INR. A present nonzero/invalid amount_refunded
  requires reconciliation rather than granting fresh coins. Missing configuration/error fails
  closed. New RAZORPAY_STATUS_ENABLED defaults false, URL/credentials blank.
  Official contract: https://razorpay.com/docs/api/payments/fetch-with-id/ .
- Provider IO finishes before the proxied Mongo transaction. The same captured
  authority must pass the verified atomic claim; never re-read a new authority
  after a successful old provider check. Mobile eventQueuedFired keeps its source
  flag; internal/callback/reconciliation keep false. Already completed/paid and
  other terminal states preserve the legacy no-credit result without provider IO.
- Public callback checksum/event verification stays in place. Its coarse probe
  does not substitute for the financial check. Reconciliation cannot downgrade
  a concurrently completed order or claim a Meta event for a non-completed row.
- Keep the old pure confirmation method for baseline source comparisons, but no
  production mobile/callback/reconciliation adapter may call it directly.

Verification: provider amount/type/status/order/gateway/owner negative matrices,
raw HTTP adapter fake transport (no real credentials/network), unchanged mobile
envelopes and gates, snapshot mutation across IO, event-flag preservation, duplicate
and concurrent confirmations through the shared CAS, then full clean default suite.
Real Mongo/Redis transaction rollback/concurrency and TEST providers/mobile remain
separate gates; a passing mock is not datastore or cutover proof. Signed Razorpay
webhook financial binding/invoice delivery and alternative webhook aliases remain
separate open traces. All execution switches remain off.

## 39. Razorpay signed-webhook financial authority and verification-only alias

Evidence: cached Node 735a12d3, TransactionService.confirmPaymentWithWebhook,
transaction.js /confirm/webhook, webhook.js /razorpay/confirm and its index mount.
Flow: mobile checkout -> Razorpay -> raw-body signature verification -> audit ->
unique stored order -> signed capture fields + authenticated current provider
lookup -> immutable financial snapshot -> Mongo transaction CAS/wallet/ledger/
coupon rewards -> invoice result. Existing Java ignored that invoice result;
delivery and its recovery remain separate open work, not solved by this section.

Implementation requirements:
- Main POST /v2/v1/payment/confirm/webhook retains HTTP200 {status:true} and the
  HTTP200 {code:500,success:false,message,result:{}} error contract. Keep its
  migration-write gate OFF. Validate raw-body HMAC before JSON parsing/audit.
  The existing NodeBodyParserFilter still performs structural JSON/size/encoding
  rejection first, as Express does, while preserving the decoded payload bytes.
  Valid UTF-8 whitespace/Unicode bytes are never parsed and reserialized for HMAC.
  Unexpected infrastructure failures use a bounded generic soft-error message;
  known business errors remain specific. Never echo a driver/provider exception.
- POST /v2/webhook/razorpay/confirm is the Node verification-only route: valid
  signature -> {status:true}; invalid -> {success:false,message:'Payment
  verification failed'}, HTTP200. It must NOT call the credit service, write an
  audit, send an invoice or require the money-write gate. Missing secret fails
  closed. It is not an alias for the crediting route despite similar names.
- Preserve Node's callback ownership switch: only the exact string 'true' for
  DISABLE_LEGACY_PAYMENT_WEBHOOKS disables Razorpay/PhonePe/Paytm money callbacks.
  With migration writes otherwise allowed, disabled callbacks return exactly
  {success:true,message:'Legacy payment webhook disabled; handled by payment-service'}
  before signature/provider/audit/money execution. Existing global OFF gates still
  take precedence for Java writes. The verification-only alias is unaffected.
  Paytm GET is read-only and acknowledges with the source success envelope and
  empty result; it must not verify a provider or credit. Other unusual verb/suffix
  behavior of Node router.use is not certified by this literal GET/POST adapter.
- For the money route audit verified payloads even on duplicate/unknown orders,
  before the financial transaction. This is a DB audit, never logging payloads,
  tokens, signatures or provider credentials. Audit metadata/schema timestamps
  must not overwrite signed fields. No production index/DDL is created.
- Only payment.captured/order.paid with a consistent captured payment entity may
  credit. Validate id/order_id strings, stored Razorpay gateway selectors, INR,
  exact positive paidAmount in integer minor units, captured boolean/status, and
  any present refund amount. Then independently ask the merchant API for current
  captured status/amount/order/currency before attempting a fresh credit. The
  RAZORPAY_STATUS_ENABLED flag is already OFF; no production defaults/credentials.
- Capture authority BEFORE provider IO; re-read/match inside Mongo transaction
  and claim using its financial filter, not just _id/status. If authority changed,
  fail without wallet/ledger/reward writes. Provider HTTP stays outside Mongo TX.
  A successful duplicate returns no invoice and no second credit/reward.
- Explicit payment.failed/status failed may retain the source INITIATED->FAILED
  transition, bound to the snapshot. Do NOT copy Node's broader bug that turns
  payment.authorized/unknown events into failed orders. Other signed event types
  are audit-only acknowledgments. Completed/paid cannot be downgraded. Failed or
  cancelled orders are not silently reopened: late-success/reconciliation policy
  remains an explicit open financial gate.
- Restore the raw Mongo webhook ledger's source Mongoose planDuration string,
  isPayout=false, payoutDate null defaults and createdAt/updatedAt timestamps.
  Atomic completion sets metaEventFired=false, as the Node webhook does (its Meta
  call is commented out), and a timestamp. Do not invent email/analytics delivery,
  a new invoice numbering policy, a different tax formula or cross-store timer
  atomicity in this pass.

Tests: strict signed/independent-provider amount and identity matrices, unsupported
and contradictory events, immutable-row races, duplicate captures/mixed-confirm
CAS, actual transaction rollback when possible, raw signature/verification-only
route contracts, Mongoose ledger fixture comparison, full clean local suite.
Existing source-derived happy-path/duplicate/failure tests must still assert
their financial effects with valid provider fixtures, not bypass the new checks.
Real Docker Mongo/Redis/provider/mobile/load/cutover remain distinct gates.

Primary references (checked 14 November 2026):
https://razorpay.com/docs/webhooks/validate-test/ (raw bytes, duplicates, ordering),
https://razorpay.com/docs/webhooks/best-practices/ (HTTP delivery/retries), and
https://razorpay.com/docs/api/payments/fetch-with-id/ (current payment fields).
Preserving Node's HTTP200 soft-error webhook contract means a DB/provider failure
does not itself request provider retries: an exercised reconciliation/recovery
path is mandatory before activation. This section does not claim that gate passed.

## 40. Ledger-bound durable in-call recharge clock handoff

Source: cached Node 735a12d3, creditAndDebitOnWallet ->
business-logics.extendOngoingSessionTime -> timer-queue.extendTimer. User credits
add base coins (not extraCoins) to holdAmount and coins*60/consultant.price.default
to requested_time. Before this pass the signed webhook omitted this; the shared
Java wallet path called Redis inside its Mongo transaction. A ledger failure
could therefore roll back money but leave a longer Redis clock. Both producers
now stage the same ledger-bound work; this is local code, not runtime certification.

Design before implementation:
- Allocate the credit ledger _id before insertion. Wallet credit, ledger and a
  private java_recharge_extensions receipt commit in ONE Mongo transaction. The
  extension stage requires that transaction and verifies the actual owned credit
  ledger. It never calls Redis or a provider. Receipts are keyed by ledger _id;
  even NO_ACTIVE_CALL is permanent so an old recharge cannot attach to a new call.
- Capture at most one progressing waitlist, Java owner, original attempt/parties/
  start/rejoin binding, current consultant price, and Java CALL_TIMEOUT timer.
  Preserve fractional source seconds in Mongo; round only to nearest millisecond
  for a Redis absolute deadline (never silently grant a whole extra second).
  Invalid/ambiguous/mixed-owner evidence becomes explicit review work, not an
  arbitrary call mutation. Active Java calls require the new default-OFF feature.
- In the financial transaction, CAS/increment waitlist requested_time/hold/log,
  and accumulate the durable timer's absolute dueAt plus a monotonic recharge
  sequence. State RECHARGE_PENDING and removal of its claimToken prevent the old
  timeout from settling before clock synchronization. Concurrent credits serialize
  through the timer/write conflicts; none overwrite another credit's duration.
- A separately gated worker claims receipts with leases, loads the latest bound
  pending plan, then runs one atomic Redis script. Verify Java accepted hash,
  attempt/parties/rejoin, no terminal reservation/retirement, known clock type and
  original timer revision. Use absolute SET PXAT plus monotonic sequence/group
  evidence. Older plans cannot shorten a newer clock. Replays must not add time.
  Missing/replaced/wrong-owner clocks without authoritative fencing fail closed.
  A naturally expired clock may recover only its unexpired committed absolute
  deadline; delayed work never gains a fresh duration from retry time.
- After Redis, a transaction fenced by the current receipt lease and exact timer
  plan marks the sequence applied and returns the timer to PENDING. If another
  recharge arrived, retry the latest accumulated plan. Terminal/new attempts retire
  the receipt without touching their clocks; transient errors retain retry work,
  ambiguous evidence retains REVIEW_REQUIRED. No automatic financial reversal.
- Preserve old timeout generation/claim checks and add a quoted requested_time /
  holdAmount CAS to settlement so a recharge committed after its quote cannot be
  settled using stale financial data. Never assume a pre-read is a money claim.
- PAYMENT_RECHARGE_EXTENSION_ENABLED=false; enabling requires migration writes,
  call execution and explicit Java call ownership. Worker code and stage are off
  for live Java-call extension unless this reviewed machinery is enabled. Payments
  without an active call still work. All existing execution defaults remain OFF.
- No new socket/FCM event is invented: the source helper silently updates the
  waitlist/clock. No production Mongo/Redis/provider access, shared-index DDL,
  automatic owner takeover, terminal reopening or invoice policy change.

Verification required: source arithmetic fixtures, ledger binding and no-call
replay; duplicate/parallel credits; failed ledger/transaction rollback; pending
timeout versus recharge; stale quote; crash after Redis before Mongo checkpoint;
old lease versus new; old sequence versus new; lost/expired/stopped clocks; ended,
replaced and accepted-rejoin calls; default-off/ownership gates; real Mongo/Redis
script and transaction tests where available, then full clean local suite. Docker
or provider failure remains unverified runtime coverage, never a passing result.
Receipts/revision fences require a reviewed retention policy; do not TTL/delete
them while delayed work or financial replay can still exist.

Implementation notes and deployment prerequisites:
- The crediting webhook explicitly allocates its ledger ObjectId and stages work
  inside its existing TransactionTemplate. The shared WalletService does the same
  after ledger insertion in its financial transaction. Its old two-argument
  Mongo extension seam fails closed; it cannot call Redis without a ledger ID.
- A worker rechecks actual credit ownership/amount, recorded base rate and duration,
  receipt lease and original call before producing Redis authority. Checkpointing
  writes the original waitlist parent as well as the timer, to conflict with an
  end/rejoin/ownership change. A changed financial settlement quote throws the
  bounded retryable StaleQuote exception; it is not acknowledged as a duplicate.
- The completion coordinator retries ONLY that changed-quote outcome up to three
  times, outside each rolled-back store transaction. It reloads financial data but
  pins the original attempt/start/rejoin and end instant; it must neither follow
  a new call nor charge extra elapsed retry time. Other database exceptions are
  not blindly replayed. Exhausted contention remains an explicit error/retry job,
  never a duplicate success. Scheduled terminal settlement stays in its mandatory
  outer transaction and retains that caller's durable recovery rather than
  attempting nested retries inside a failed transaction. If any caller supplies an
  ambient transaction, the coordinator propagates the conflict to that owner; it
  does not retry inside a rollback-only transaction.
- The worker distinguishes missing/corrupt call runtime (REVIEW_REQUIRED) from a
  known retired/replaced attempt (SUPERSEDED). Neither is a clock-application
  success. Review work can hold a timer in RECHARGE_PENDING; monitoring, a reviewed
  manual repair/drain procedure, and reconciliation are REQUIRED before enablement.
- Additive private collection java_recharge_extensions requires reviewed creation
  and claim-query indexes (owner/policy/status/nextAttemptAt and claimedAt) in TEST
  first. No production DDL is performed here. Existing ledger _id uniqueness is
  the receipt identity; do not treat a shared timer/ledger index as a new owner.
- Stage rejects nonfinite/unrepresentable financial/time authority. Invalid source
  state can be reviewed or rolled back rather than reproducing Node's swallowed
  exceptions. These fail-closed recovery semantics are deliberate safety changes,
  not proof that corrupt/mixed-owner data behaves identically to Node.
- Operators must drain PENDING/RETRY/RUNNING/REVIEW_REQUIRED work before disabling
  the feature, changing call ownership, or deleting receipts/revision fences.
  Do not disable a worker while leaving RECHARGE_PENDING timers without recovery.
  No automatic refund/recredit is introduced by this worker.

## 41. Razorpay receipt payload and durable email / CleverTap delivery

Discovery (cached production 735a12d3, not deployed-state certification):
- Only the crediting Razorpay webhook builds the receipt, invokes WALLET_RECHARGE
  with action/recharge_completed, timestamp, source/razorpay and the source-derived
  tax total, then sends HTML with subject "Vedic meet invoice" to details.email.
  Generic mobile/internal PhonePe/Paytm confirmation has no corresponding receipt
  or CleverTap call. Duplicate/failed/verification-only callbacks do not send it.
- PDF generation and S3 invoice uploads are COMMENTED OUT. Do not activate those
  old KT claims. Meta Purchase and the disabled Interakt block remain separate.
- Node uses paidAmount as the displayed amount and tax base, CGST/SGST 9+9 if state
  OR address contains Delhi, otherwise IGST18. The HTML column selection checks
  STATE only and its displayed total is PAID_AMOUNT, not TOTAL_AMOUNT. Preserve
  these source quirks; they are not a claim of correct tax accounting. Finance
  must review the source arithmetic/legal text before delivery is enabled.
- Source paidAmount/coins are Mongoose Number fields. Normalize valid stored Java
  numeric strings to that numeric behavior; do not reproduce accidental JS string
  concatenation. Add PAYMENT_DATE, INVOICE and PAID_AMOUNT_IN_WORD before delivery.
- getInvoiceId uses count(ALL wallet ledger rows)+1 and VM-INV + current two-digit
  year + serial. Parallel calls can share a number; failures/deletions can reuse
  it. Never port that read/count-then-decide allocator as a financial guarantee.

Implementation design BEFORE edits:
1. In the winning captured-payment transaction, persist an immutable receipt work
   item keyed by the original transaction ObjectId, bound to the actual owned
   credit ledger, payment/order/user IDs and a financial/source payload snapshot.
   This is required durable work, not SMTP/HTTP inside the wallet transaction.
   Roll back the financial claim if staging fails. Do not stage for a losing CAS,
   failed/unknown event or generic confirmation path. It cannot credit money again.
2. Receipt numbering is a separate atomic global serial (never auto-reset yearly),
   format compatible with Node. Require a pre-existing Java-owned, reviewed counter
   generation/seed in a private collection; do not invent a seed or inspect live
   data. The operator must reconcile already-issued numbers and exclusive Node/
   Java ownership before activation. Allocate once and persist the final payload
   transactionally; retry reuses it. Reserve each Java-issued number with an
   immutable NUMBER:<invoice> primary key in the private counter collection,
   preventing Java serial reuse even after an accidental counter reset. This does
   NOT establish historical Node-number uniqueness; legacy seed/import review is
   still mandatory. Both counter and number reservation are fenced at dispatch.
   The year is captured at credit time (UTC,
   to verify against deployed Node TZ), not whichever year a retry happens to run.
   A held/missing counter never silently marks a receipt delivered or recredits.
3. Separate leased EMAIL and CLEVERTAP states so one channel's failure cannot
   drop the other. Missing details.email/phone becomes an explicit no-recipient
   state. No fallback to another email identity. Recheck actual completed payment,
   original ledger and immutable snapshot before dispatch; changed financial,
   recipient or account/deletion evidence requires review. No raw webhook/card/
   provider/token/config secret is copied into this private work record or logs.
4. Render the actual source HTML template with source placeholders and conditionals,
   escaping untrusted customer fields in ONE substitution pass. Malformed nested
   customer/provider objects are not copied into receipt text. Preserve source
   static legal text/typos/amounts rather than silently redesigning the receipt.
   Use exact cached number-to-words 1.2.4 comparison fixtures for the amount text.
5. Immediately before external I/O, atomically reserve SENDING with its original
   lease and payment/ledger/reviewed-counter write fences. Counter approval, owner,
   generation and serial range are repeated at dispatch, not only allocation.
   Recipient contact/status/deletion is a write-fenced condition as well. Shared
   payment/ledger/user records bump ONLY the existing Mongoose __v metadata; no
   receipt-private key, changed balance or changed payment date leaks into raw
   admin/mobile document responses. Existing Node version/array writers still
   require mixed-writer TEST verification before activation.
   SMTP/HTTP runs only afterward,
   outside Mongo transactions, behind independent default-OFF delivery switches.
   Checkpoints are lease/binding fenced. A stale/abandoned SENDING or uncertain
   transport/checkpoint result goes to explicit REVIEW_REQUIRED, not blind resend.
   Exactly-once SMTP/CleverTap delivery is NOT claimed; manual reconciliation can
   authorize a reviewed replay if evidence shows it was not delivered. Pre-dispatch
   failures retain retry work. No email failure reverses/refunds/repeats the credit.
6. SMTP uses a dedicated bounded-timeout injected configuration, not auth-reset
   sender settings. CleverTap must validate success + processed1 + empty unprocessed
   (HTTP200 alone is not acknowledgment). A region-configured trusted HTTPS base
   must be injected/reviewed; no recipient-supplied URL or credential logging.
7. PAYMENT_RECEIPT_WORKER_ENABLED, PAYMENT_RECEIPT_MAIL_ENABLED and
   PAYMENT_RECEIPT_CLEVERTAP_ENABLED default false. Delivery also requires global
   writes, explicit Java receipt ownership, reviewed numbering/tax/legal/transport
   approval and the expected pre-seeded counter generation. All local QA forces
   switches OFF. No shared credentials, actual email or analytics call, production
   DDL, ownership switch or provider activation occurs during implementation.
   Receipt polling has its OWN executor/lifecycle, after the ownership guard, not
   Spring's shared call-timer scheduler. Bound poll interval and graceful shutdown;
   one failed poll must not silently suppress later scheduled polling. A slow
   SMTP/CleverTap call must not occupy a call billing callback thread.

Required verification: actual isolated Node payload/template/word fixtures;
numeric and missing-field boundaries; HTML injection/placeholder escaping;
one transaction/one ledger/one receipt with duplicate and concurrent captures;
staging/counter failure rollback and no recredit; number replay/year boundaries;
lease takeover, stale/corrupt payload, changed payment/recipient/ledger, channel
independence, provider application acknowledgments, dispatch/checkpoint crash
ambiguity and default-off gates; real Mongo profile then clean full local suite.
TEST SMTP/CleverTap, actual Node/mobile/provider/DB comparisons and load remain
separate gates. Missing Docker/provider access is not passing runtime evidence.

Deliberate deviations needing cutover review: durable post-commit delivery instead
of Node's unreliable callback/HTTP-side effect; reviewed atomic numbering instead
of count+1; HTML escaping; bounded/acknowledged transports; explicit ambiguous-send
review. These do not authorize a tax formula, failed-attempt policy, refund or
wallet rule change. Approved single atomic cancellation-refund behavior is unchanged.

Primary provider reference (reviewed during the 15–16 November 2026 receipt pass):
https://developer.clevertap.com/docs/upload-events-api (application acknowledgment).
Source dependency reference: https://github.com/marlun78/number-to-words (1.2.4).

## 42. Pending-payment reconciliation candidate fences (16 November)

Discovery BEFORE edits: cached production 735a12d3,
utils/functions/pending-meta-purchase-worker.js and jobs.js.

Source query: INITIATED, metaEventFired != true, metaEventRetryCount < 10; PhonePe,
Paytm or missing/empty paymentGateway with orderId NOT starting order_; oldest
createdAt first, at most 50. A missing retry count is not selected by the source
numeric comparison. Each selected row increments retry count before provider IO.
Known gateway checks only that provider; unknown legacy gateway tries PhonePe,
then Paytm only after PENDING/ERROR. FAILED remains terminal, with no auto-reopen.
SUCCESS calls shared confirm using paymentId || orderId. Fresh meta flag/atomic
claim precedes publication; Node intentionally does not revert that claim after
an unknown/failed Meta send. Thus this source protocol is NOT guaranteed delivery.
The actual distributed cron key is cron:lock:pending-meta-purchase-worker, not
Java's previous cron:lock:reconcilePendingPayments. Schedule remains five minutes.

Confirmed issues in current Java: unavailable PhonePe HTTP results can carry a
FAILED enum which the old enum-only bridge discarded availability from, incorrectly
terminalizing a transport error. Retry increment was unfenced by status/financial
fields/count, and failed/Meta writes were bound only to ID/status. Confirmation
recaptured a row after the first provider poll, losing the selected candidate's
identity/financial authority. Meta identity also added an email fallback absent
from source. These are not grounds to reopen existing terminal orders.

Bounded correction design: copy the candidate before IO; require one atomic
retry-CAS on its complete financial snapshot, pending eligibility and exact
observed integral retry count (0..9). A lost/stale claim cannot probe or write.
Failure updates require the same financial authority, INITIATED and that claim's
incremented count; never downgrade completed/changed/newer-poll work. Successful
confirmation retains candidate authority through unique-order lookup, new provider
proof and the existing transactional financial CAS. Meta claims require matching
financial fields and a completed status; preserve source claim-before-send without
claiming delivery guarantees. Only phone or user ID is the source Meta identity.
Unavailable/null provider detail is ERROR regardless of enum. Correct the cron
key; a shared Redis key is NOT proof of safe mixed-runtime ownership/TTL renewal.

Keep source batch/filter/fallback and terminal/no-reopen policy. Unknown legacy
gateway probes may be inconclusive, but financial confirmation must still fail
closed when stored gateway/amount/payer authority is ambiguous. No guessed gateway
backfill, extra Razorpay polling, completed/failed-order rescan or refund is added.
Malformed negative/fractional retry counts are held, not incremented as valid work.
This bounded pass does not finish ownership, lease renewal, scheduler isolation,
retry-budget exhaustion review, late-success policy or durable Meta recovery.

Tests required: actual isolated source query/dispatch/parse traces; unavailable
HTTP vs explicit provider failure; stale/duplicate retry-CAS; mutable candidate,
count boundaries, changed payment/owner/coins/row ID; completion-vs-failure race;
candidate authority retained across both status polls and transaction; Meta claim
financial/status binding and source identity; corrected lock key; real-datastore
predicate/concurrency checks and clean full local regression. All execution
switches stay OFF; external HTTP/Meta/datastores are synthetic or isolated TEST only.

Verification outcome: focused 97 tests passed, then final CLEAN **9,506 passed,
0 failures/errors/skips, 309 suites** (maven-reconciliation-final-verified-20261116.log,
2m52s, 16-Nov 10:57:58 IST). Expanded real-datastore class compiled its 141 methods,
but local Docker bootstrap failed before ANY method executed: one setup error,
zero skips (maven-reconciliation-final-datastore-20261116.log). This is not real
rollback/concurrency/provider coverage. Detailed file changes, source evidence,
run commands and remaining gates: audit-20261112/payment-reconciliation-handover-
20261116.md. No execution setting or terminal-order business policy was enabled.

## 43. Isolated reconciliation runtime, renewable lease and activation gate

Design BEFORE implementation, 16 November 2026. Cached Node 735a12d3 jobs.js /
classes/redis-lock.js: five-minute pending-meta-purchase-worker, same-name Redis
SET NX EX token lock, default 3600 seconds, compare-delete, NO renewal. Java's
shared @Scheduled HTTP sweep / 240-second lock can delay billing tasks or expire
mid-batch. No Node, production, secret, money-policy or API/DTO change is authorized.

Required flow: top-up -> pending transaction -> OWNED isolated cron worker ->
reviewed Java activation -> same-name renewable lease -> candidate retry CAS ->
PSP status/fresh proof -> financial transaction -> source Meta claim/send. Existing
money, ledger, idempotency and default-OFF gates remain in force.

Implementation requirements:
1. Remove payment polling from CronScheduler, not enqueue an unbounded async
   backlog. Worker-owned single-thread Spring scheduler with existing configurable
   five-minute CronTrigger, Asia/Kolkata. No shared @Scheduled/@EnableScheduling.
   Single local flight, skip overlapping ticks, failures cannot stop future runs.
   Create resources only after a startup guard; close them on failed startup too.
2. Require PAYMENT_RECONCILIATION_ENABLED, CRON_ENABLED, global writes, both cron
   and reconciliation Java owners, independent review approval, BOTH PhonePe/Paytm
   status configurations ready. All switches false; owners/settings blank. Readiness
   is configuration only, not credential/delivery proof or actual Node shutdown.
3. Exact source Redis key, new token per sweep, default TTL3600 with bounded
   override 30..3600 seconds. Independent heartbeat while PSP calls block. Atomic
   token + positive TTL + EXPIRE renewal: never recreate an expired/missing key,
   extend a successor or a persistent key. Release only the original token; do not
   change other cron locks or any Redis consultation billing clock.
4. Monotonic elapsed time starts BEFORE acquire/renew IO, with a safety margin.
   Slow reply beyond validity, interruption, stop, token loss, Redis/heartbeat
   failure permanently closes this sweep's admission. No resurrection; a future
   trigger must obtain a new lease. Heartbeats cannot share the blocking worker.
5. Check admission before each query/write/provider step and after blocking IO,
   including AFTER the verified facade's SECOND PSP lookup before the money TX.
   Stop exceptions escape per-row catch/continue and confirmation catch/return.
   No later row, fallback PSP, failure write, credit or new Meta after observed loss.
   Already-started external calls/transactions cannot be recalled. Preserve unknown
   Meta claim-before-send semantics; no interruption-driven refund or retry reset.
6. Shutdown rejects new steps, cancels ticks, waits boundedly, closes heartbeat
   resources; a timed-out in-flight task is NOT a drained owner. Reconcile unknown
   outcomes before handoff. Do not clear shared flags or blindly replay money.

Safety limits: a single Redis failover/pause or check-to-write gap can still permit
overlap. Lease admission is NOT a cross-database atomic financial fence. The
existing financial CAS prevents duplicate credit, not all split-brain behavior.
Stop/drain Node's older unfenced worker before activation; a Java flag cannot do
that. No global mutual-exclusion, exactly-once Meta or completed migration claim.

Tests: worker/gate/cron/lifecycle/overlap/failure recovery; independent heartbeat;
replacement/missing/persistent token, local expiry, slow acquire/renew, Redis error,
scheduler rejection, interruption/stop; all service/second-provider stop boundaries.
Real Redis Lua profile then clean full regression; source fixtures unchanged.
Actual TEST Node/provider/mixed-owner recovery/load/canary still gate rollout.

Primary reference: https://redis.io/docs/latest/develop/clients/patterns/distributed-locks/
(token-bound extension/release, bounded validity and failover limitations).

Verification: focused 147 passed; ten worker tests then passed including an ACTUAL
owned Spring scheduler blocked in synthetic provider code while its independent
heartbeat executes. Background exceptions and actual worker thread name are
explicitly asserted in JUnit. Final CLEAN **9,562 passed, 0 failures/errors/skips,
314 suites**, maven-reconciliation-runtime-verified-20261116.log (3m02s,
16-Nov 11:22:17 IST). Expanded 145-method datastore class compiled, then Docker
bootstrap failed BEFORE ANY method ran: one setup error, zero skips. Evidence:
maven-reconciliation-runtime-datastore-20261116.log. No real Redis/Mongo/provider
proof; no gate/owner/deployment activation. Handover: audit-20261112/
payment-reconciliation-runtime-handover-20261116.md. Full migration remains NO-GO.

## 44. Consultant document-request and order-follow-up history

Discovery/design BEFORE implementation (cached production 735a12d3, not deployed
certification). Consultant app 3f52b3b39bab6ed44c84fb33d78667feafa1057d uses
SideDrawer/BankRequestHistory.js and PanRequestHistory.js via Networking.ts.
User app a70b65fdb6ed8dd92293e4b95bc3da6326443c9b uses ConsultationHistory/
consultationHistoryAPI.js and controller/sessions.js for follow-ups.

- GET /api/v1/cons/bank_request_history -> consAuthMiddleware -> listSchema ->
  consultant-service.bankRequestHistory -> requests, own consultantId, requestType
  in BANK/BANK_EDIT, newest createdAt first, skip/limit + count. GET pan_request_history
  is identical for PANCARD/PAN_EDIT. Service defaults page1/limit20, decimal
  parseInt(value,10)||default. Joi permits optional nonempty STRING page/limit only,
  rejects unknown merged body/query fields. Encrypted reqData replaces validation
  input ONLY; actual handler still reads ORIGINAL req.query. Preserve that quirk.
- Response HTTP200 {code:200,success:true,message,result:{list,total,page,limit}};
  exact messages Bank/PAN request history fetched successfully. Service errors
  HTTP200 code500 successfalse result:null. Validation400 includes error:false,
  message + result:[]; decrypt/validation processing error500 includes error:true
  and Internal server error during validation. Do not omit explicit result:null.
- requests model request-model.js is NOT consultantRequestModel.js (the latter is
  consultantformrequests). requests.currentData/newData are String JSON; numeric
  approveStatus defaults1, review defaults empty. Serialize ONLY _id/requestType/
  approveStatus/review/createdAt/updatedAt/currentData/newData, then source helper
  bank-edit-access enrichment. Parse-invalid/missing payload -> null; status labels
  1 Pending/2 Approved/3 Rejected/else Unknown. Edit requests title Edit access
  request; submit titles distinguish current-data update vs first submission.
  Normalize both attachment aliases or PAN image aliases; nested path/uri/url/
  location, trim, doubled URL, local-path rejection and media prefix match source.
  No decrypt of BANK/PAN values and no remote media fetch/upload is involved.
- GET /api/v1/cons/order/follow_ups -> authorization (user OR consultant), NO Joi.
  Query page1/limit10, auto-radix parseInt then max1; search raw case-insensitive
  regex; listFor user by default. Source selects consultant when role consultant
  OR listFor cons, otherwise user; target ID ALWAYS authenticated actor._id.
  Source searches opposite party names/phone then queries consultant_daily_calls,
  newest first with count/pagination. Populates consultants (name/accountName/
  userName/image/price/sessionsStatus), users (name/image/details.phone/isDeleted),
  and waitlists (orderId/request_form/session_info). No status/day/time filter.
  Return source duration/rounding, recording aliases, party detail cards, fallback
  form/order ID, zero financial totals, audio/Follow Up Call labels; result only
  {total,list}, NOT bank/PAN page/limit. Missing populated refs are null/omitted as
  source; undefined optional fields omitted, explicit null retained. Source has
  NO response encryption. Error HTTP200 code500 successfalse result:null.

Java design: separate read-only controller/input/payload/store layers under /v2.
Use existing current-account/role middleware; never trust query owner IDs. Keep
Mongoose casts/defaults for request fields, lean semantics for calls. Bounded
Mongo requests, whitelisted joined projections and batched aggregation rather
than per-row lookups; source search semantics for stable data. Existing private
followUpHistory serves a DIFFERENT contract and cannot simply be returned here.
No new writes/transaction/provider/Redis/timer/notification, no DDL or activation.
Consultant /cons/order/follow_ups caller differs from the actual Node /v1 mount;
API_URL comes from a protected constants module. Do NOT invent a new /cons alias
or read its secrets: record unresolved client base/gateway behavior for TEST.

Explicit safety differences requiring review, not silent parity claims: reject
pages/limits outside supported integer range and limit>1000 rather than allocate
unbounded memory; no negative bank-history paging. Source's user listFor=cons
override is rejected (soft error), preventing cross-collection actor-ID collision
leaks; consultant remains consultant regardless of listFor. Raw search is bounded
to256 chars and Mongo execution5s; no promise that this alone prevents every ReDoS.
Unexpected storage/regex internals are redacted in errors. Read-only /v2 routing
still requires per-endpoint gateway/TEST review; global money flags stay OFF.

Verification: actual isolated cached Node methods/helpers/Joi/model casts and route
mapping fixtures, synthetic only. HTTP/auth/role/blocked/deleted/revoked accounts,
query/body/reqData/multivalue/null/unknown/type errors; owner/type predicates;
default/empty/zero/hex/prefix/bounds paging; request defaults/JSON/media/title/status;
follow-up search/both roles/projections/missing refs/rounding/recording/form/date/
private-field exclusion; no writes/provider IO. Actual Mongo predicates/joins in
the isolated datastore profile, then clean full regression and refreshed static
inventory. Source fixtures are NOT a running Node/mobile/datastore comparison.

Verified outcome, 16 November: five new focused suites passed **71 cases**,
including **39** isolated cached-source/Joi/Mongoose fixtures. The first focused
run exposed thirteen follow-up numeric JSON mismatches (1.0 vs Node 1); Java was
corrected and exact expectations retained. Final CLEAN compiled 495 main and 321
default-test sources, then **9,633 tests passed, zero failures/errors/skips, 319
suites** (maven-consultant-history-final-20261116.log, 3m00s, 11:50:17 IST). No
main/test/config/fixture edits after its 11:47:14 IST start. Seven added datastore
methods include owner/type/search/join checks and all three HTTP-to-Mongo reads;
the full 152-method class compiled but Docker bootstrap failed BEFORE ANY method
executed: one setup error, zero skips (maven-consultant-history-datastore-20261116.log).
Refreshed static discovery: 709 Java mappings / 785 Node declarations / 415 immutable
files, not a parity percentage; 69/69 consultation presence only. Source unchanged,
all execution defaults OFF, no DDL/production/provider/gateway/money changes. See
audit-20261112/consultant-history-handover-20261116.md for intentional differences,
real TEST gates, commands and read-route rollback. Overall remains NOT_CERTIFIED.

## 45. Consultant online-time dashboard and availability repair

Design BEFORE implementation, 16 November 2026, cached Node 735a12d3. Consultant
app Networking.ts:91 and controller/home.js:113 call GET /cons/availability/online-time
with range today/7d/30d/1m. Node mounts consAuthMiddleware then consultant/index.js
availability router. Java target GET /v2/cons/availability/online-time. No new /v1
alias, gateway change or legacy/mobile mutation is authorized.

Source availability.js returns HTTP200 {success:true,data,message:"Online time
fetched successfully"}; catch returns HTTP200 {success:false,message}. NO code,
result or response encryption. Range String(query.range||'') selects exactly
today/7d/30d/1m else today; unknown query keys ignored, no Joi. Current approved,
enabled consultant account required through existing HTTP middleware; actor ID is
never supplied by query/body.

Critical: consultant-online-time.getDashboard is NOT read-only. It loads persisted
sessionsStatus and reconciles five availability types before reading onlines:
CHAT=isChatLive, CALL=isVoiceLive, VIDEO=isVideoLive, BOTH=chat&&call,
ANY=chat||call||video, using JS truthiness. Live missing rows are started with
startTime/lastFlushedAt/dateKey/status and daily count; already-open row reused.
False modes close latest open _id row, flush unrecorded minutes across IST days,
set durationMinutes/lastFlushedAt/endTime/status and increment the daily minute
fields. APP and BUSY_* are NOT repaired. No backfill before restart detection.
Collection onlines and consultant_online_dailies; these are tracking, not wallets.

Dashboard reads own onlines where startTime<=end AND (endTime:null OR endTime>=start),
sorted newest startTime first, plus own progress waitlists projected session_info/
timeLap. IST range starts midnight today, six/29 days earlier, or previous calendar
month clamped date; end now. Source rounds EACH clipped overlap to two decimals,
counts only starts within range, sums ANY as nonduplicated total, subtracts BOTH
for chat/call-only (floor0), retains full unclipped live elapsed. Busy-now uses
waitlist mode video/audio|call|voice/else chat and startTime; no new billing clocks.
Daily rows are newest-first with endOf(day)=midnight minus1ms, goal480 minutes.
Usual hours use start-hour frequency, earliest peak tie and LINEAR rounded average
(not circular). Return exact totals/counts/averages/live/formatted/hour buckets,
timeline newest40 (known nine types), range/label/days/generatedAt. Never replace
this with old seven-day stats or cached zero placeholders.

Safe Java implementation: authenticate then @MigrationWrite, separate
CONSULTANT_ONLINE_TIME_ENABLED=false, CONSULTANT_ONLINE_TIME_REVIEW_APPROVED=false,
VEDICMEET_OWNERSHIP_CONSULTANT_AVAILABILITY blank; require global writes and exact
java owner. Disabled means explicit soft failure with NO Mongo work, not success
with incomplete repair. Isolate repair+tracking reads in one Mongo transaction.
FIRST atomic consultant account write-fence increments existing __v and returns
current persisted toggles; this serializes same-actor Java repair and conflicts
with overlapping consultant updates. Reuse latest open row, conditional close,
transactional daily $inc/upsert with source defaults and nonconflicting insert
fields. Roll back repair/counts if read/query/serialization prerequisites fail.
No Node distributed exclusion claim: stop/drain older tracking writers, audit
indexes/duplicates and prove TEST ownership before enabling. No DDL here.

Documented differences: one captured UTC instant for consistent IST response and
repair (Node samples wall-clock repeatedly); atomic rollback instead of partial
repair on errors; private-data projections and redacted unexpected errors; bounded
queries fail explicitly, never truncate totals; abnormal >10-year unflushed rows
held for review rather than unbounded day loops. These are not all-input parity
claims. Existing corrupt duplicate opens are not deleted or rewritten wholesale.
Payment/refund/call-state/Redis/timer/provider behavior is untouched.

Tests: actual isolated cached helper and route at frozen clock with synthetic
models, all nine types and live/busy states, day/month/year/leap boundaries,
rounding/goal/ties/count-start/40 timeline, mode/default/range handling; repair
type/count/close/daily defaults, duplicate reuse and write-fence loss; role/current
account/gates/body/query/status errors; real Mongo transaction rollback and
concurrent same-actor repair in datastore profile; final clean full regression.

Related unresolved native ingress: Node listening-for-silent-notification has NO
auth and can append logs/cancel a waitlist from caller-supplied sessionId/role.
Both native Android helpers post without JWT. User index.js rebuilds an explicit
callData whitelist, dropping unknown receipt fields, and native logs callData.
Therefore adding a signed capability to server payload alone is NOT proven
compatible. Do not port an unauthenticated cancel path or claim it completed;
coordinated client proof propagation/redaction and attempt-bound ingress remain.

Focused verification: **137 tests passed, zero failures/errors/skips, six suites**,
maven-online-time-focused-verified-20261116.log (2m54s, 16-Nov 12:36:34 IST). The
first run found TWO repair ordering differences: Java closed before source's daily
flush. Java now preserves flush-before-close inside the transaction. Exact source
golden expectations were not changed. The incorrect mock-only assumption that a
lost close could issue no earlier increment was replaced with source ordering and
exception-propagation assertions, plus an added REAL-Mongo rollback test forcing
close failure after daily flush. This does not claim that unexecuted rollback
proof passed. Nine added datastore methods now bring that class to161 methods.
Full clean/default and real-datastore execution are the next verification steps.

Final evidence: CLEAN build **9,770 passed, 0 failures/errors/skips, 325 suites**,
maven-online-time-final-20261116.log, 4m15s, finished12:41:51 IST. Compiled499 main
and327 default-test sources; no main/test/config/fixture edits after clean start
12:37:29 IST. Full161-method datastore class compiled; Docker bootstrap failed
BEFORE ANY method executed, one setup error, zero skips (maven-online-time-
datastore-20261116.log, finished12:42:30 IST). These are not actual Mongo rollback/
concurrency results. Generated XML summary remains overall NOT_CERTIFIED. Static
710 Java /785 Node /415 files /69 consultation presence, not a parity percentage.
See audit-20261112/online-time-handover-20261116.md for gates, differences, commands
and tracking-owner rollback; native-call-callback-findings-20261116.md records
the separate unsafe ingress/client-propagation gap. No execution/production
activation or money-policy change occurred. Full goal stays active and NO-GO.

## 46. E-commerce catalog, platform pricing and optional audience auth

Design BEFORE implementation, 16 November 2026, cached Node735a12d3. Active user
app a70b65fd StoreScreen/StoreAPI.js calls the full /v1/ecommerce family; this is
NOT an unused historical module. Current Java has no e-commerce controller. Plan
the WHOLE module: A catalog/pricing; B atomic cart and complete coupon/consultation
eligibility; C stock/coupon reservations, COD/wallet/provider checkout and immutable
payment proof; D order reads WITH consultant-share settlement, admin/shipping and
authenticated Shiprocket webhooks. Completing A does not complete B-D or migration.
Existing wallet/payment mechanisms cannot be blindly reused with a new purpose.

Current slice A: GET /api/v1/ecommerce/storefront -> optionalAuthorization ->
EcommerceService.storefront; GET /product/:id -> optionalAuthorization ->
productDetail. Java /v2/v1/ecommerce/{storefront,product/{id}}. Both are actual
read-only paths: Mongo catalog/offers/reviews only, no Shopify/Shiprocket/PSP/S3
HTTP, cart/stock/coupon/ledger write, queue, timer or notification. Source
getOrCreateCart/cartSummary DO write (creation/coupon save), orderList/orderDetail
call persistConsultantShareSettlement. Do NOT implement those as safe pure reads.

Headers: optional token Authorization else vm-user-auth; source Bearer/raw split.
Missing/invalid/unsupported role/unavailable account -> guest, not HTTP401.
Current user or consultant identity personalizes product and offer scope; never
trust body/query userId. Java also downgrades revoked/version-invalid tokens to
guest, requiring current account. Public catalog remains public on auth failure;
no targeted data may be exposed based on caller-supplied identity.

getPlatform precedence query.platform -> body.platform -> platform/app-os/
platform-type headers -> empty; then service platform||appPlatform||deviceType.
Normalize lowercase includes ios FIRST, then android, otherwise default. Product
query.id overrides path id in Node's params-then-query spread: preserve valid IDs
but do not accept selector objects. No Joi. Other query fields ignored unless
categoryId/search/platform/appPlatform/deviceType/id. Responses remain HTTP200,
{code:200,success:true,message,result}; messages Storefront/Product fetched
successfully. Failures HTTP200/code500/successfalse/result:{}; PRODUCT_NOT_FOUND
for missing/inactive/deleted/not-in-audience details. Unexpected storage/cast
internals redacted, not stack traces or raw database errors.

Storefront: categories status:true/isDeleted:false sort sortOrder1,title1;
banners same active flags with nullable inclusive starts/ends bounds sort
sortOrder1,createdAt-1; products active flags, actor audience (userScope !=
SPECIFIC_USERS OR userIds contains actor), optional valid categoryId, raw i-regex
title/shortDescription/tags search; sort sortOrder1,createdAt-1. Populate categoryId
title/slug/_id WITHOUT requiring category active/deleted flags. Active offers
status:true/isDeleted:false/startsAt<=now/endsAt>=now sort priority-1,createdAt-1.
No new stock>0 or featured filter. Return categories/banners/products.

Product detail: active product by _id, populated category; apply model-cast
audience check before returning. Reviews active by productId, sort sortOrder1,
reviewDate-1,createdAt-1, limit50. reviewSummary counts THESE returned reviews only;
average Number((sum(Number(rating||0))/count).toFixed(1)), zero when none.

Pricing: platform-specific price/compareAtPrice only if >0, else generic defaults;
add defaultPrice/defaultCompareAtPrice/pricingPlatform. Offers match ALL_PRODUCTS,
PRODUCT or CATEGORY plus optional SPECIFIC_USERS. Discount PERCENTAGE or flat,
cap only when maxDiscountAmount>0; JS Math.round, clamp0..price. Highest discount
wins, first source-sorted offer wins ties, INCLUDING zero-discount qualifying offer.
Emit source offer object or explicit null and finalPrice. No coupon or GST added
here. Absolute stored media paths are still PREFIXED as source does; do not
silently normalize source's doubled-URL quirk in these product virtuals.

Models: ecommerce_categories/products/banners/offers/reviews. Preserve Mongoose
read hydration defaults/casts, null versus missing, timestamps, arrays/addons,
populated selected category and toJSON virtual id/imageUrl/imageUrls/primaryImageUrl.
Generate auditable descriptor metadata from pinned schemas using synthetic media
and isolated Mongoose, not imports of real constants, env or credentials. Public
DTOs whitelist schema-owned fields: unknown ad-hoc back-office fields are removed
as an EXPLICIT privacy difference; include a source-versus-Java policy test, not
weakened normal goldens. No model/index DDL or provider activation.

Store uses bounded Mongo finds and batched category population, not N+1. Raw
regex search limited256 chars, per-query maxTime5s; explicit failure above10,000
catalog rows rather than silent truncation. One captured instant rather than
Node's several wall-clock samples. Malformed stored nonfinite prices/corrupt
types may be held/redacted; exhaustive corrupt-data/BSON-width parity is not
claimed. Review targeted userIds exposure (a known schema field in Node), unknown
field removal, bounded input and error differences on TEST before gateway canary.

Tests: actual isolated cached service helpers/routes + actual Mongoose models at
frozen clock; schema/default/virtual/projection, all platform and header precedence,
offers/scope/user/discount/tie/cap/rounding, missing refs, sorted filtered store
queries, search/row limits, optional expired/invalid/revoked/current identity,
source DTO and error wrappers. Real Mongo predicate/lookup tests and clean full
regression required. Local fixtures/annotations alone do not prove live Node/
mobile/provider/database parity. Global execution defaults and production untouched.

Final slice-A evidence: CLEAN9,868 passed, zero failures/errors/skips,331 suites;
maven-ecommerce-catalog-final-20261116.log,5m14s, finished13:18:55 IST. Compiled505
main/334 default-test sources. Six focused suites passed98 tests;40 source pricing/
model cases and22 source route/service cases use isolated cached Node plus actual
Mongoose models and synthetic selection/population. A separate test records the
unknown-field projection policy. Initial18 failures were a test-only media bucket
configuration mistake; fixture injection was corrected and the real AppConstants
constructor got its own test. Source goldens/production media logic were unchanged.

Expanded168-method datastore profile compiled; Docker bootstrap failed BEFORE ANY
method ran, one setup error/zero skips,13:21:10 IST (maven-ecommerce-catalog-
datastore-20261116.log). Seven added audience/time/sort/summary/projection/read-only
database cases are NOT executed integration proof. No main/test/config/resource/
fixture edits occurred after the13:13:34 IST full clean start. Static712 Java/785
Node declarations/415 files/69 consultation presence/81 heuristic unmatched are
presence-only evidence, not a parity percentage. Overall NOT_CERTIFIED/NO-GO.

Unresolved checkout issue, NOT changed: Node coupon quote at ecommerce.js:822
uses productWithOffer.finalPrice || product.price ||0 and cart line925 uses
product.finalPrice || normalPrice. A100%-off catalog price can therefore revert
to normal price later. Honoring zero throughout requires a reviewed free-order
path, stock/coupon/idempotency and taxes/addons tests; no zero-amount gateway call
or silent money-policy change is authorized. A separate product question is pending.
The user's answer approved only ONE atomic scheduled USER-cancellation refund
(booked minutes x stored session price), already implemented in section23; it
does not settle checkout pricing, failed-payment reopening, or refund reversal.
See audit-20261112/ecommerce-catalog-handover-20261116.md for remaining B-D scope,
compatibility differences, reproducible commands and read-routing rollback.

## 47. Atomic cart commands, coupon quotation and consultation eligibility

Design before implementation,16-Nov-2026, cached Node735a12d3. User StoreAPI calls
GET cart, POST cart/add, cart/update, cart/remove and coupon/validate on the same
/api/v1/ecommerce mount; Java uses /v2/v1/ecommerce. No Joi on these source routes.
Cart input: productId,quantity,addons (array or JSON string),couponCode,cartItemId,
screen,platform. Coupon input: code,items (array or JSON string),consultantId,
platform/appPlatform/deviceType,ignoreUsageLimit. Source route overwrites userId
with verified req.user for quote, but cart methods dangerously fall back to body
userId; guest cart lookup can also omit its owner. Java must NOT copy this leak:
cart requires a current verified user OR consultant, never a body-selected owner.
Guest coupon quotes remain possible, with no impersonated identity.

Every route returns HTTP200 {code,success,message,result}; successes code200 with
Cart fetched successfully/Added to cart/Cart updated/Removed from cart/Coupon
applied successfully. Errors code400/result:{}; coupon maps six named errors to
the exact friendly source text. Redact unexpected internals. These are ALL writes:
GET cart creates an active cart and can save coupon state; coupon validation
refreshes usedCount from non-CANCELLED orders by couponId OR current code when
usageLimit>0 and ignoreUsageLimit is falsy. A quote does NOT reserve/consume usage.

Cart schema: ecommerce_carts ObjectId userId UNIQUE,ACTIVE|ORDERED,items with
ObjectId _id/productId,quantity>=1,addons[{title,price}],priceSnapshot and
finalPriceSnapshot,couponCode,couponId,timestamps,__v. Add merges ONLY same product
and ordered normalized addon JSON; quantity is additive; snapshot is generic
product.price,not platform/offer. Update sets quantity max(1,finite Number else1);
remove deletes by owner-scoped item ID. Repeated adds are intentionally additive,
not idempotent. Do not automatically replay an unknown transaction commit.

Summary populates active visible product/category,uses platform best-offer price,
skips missing/deleted/inactive/hidden items,normalizes addons,calculates per-line
rounded GST,market/normal/offer subtotals,savings and totals. Coupon quote includes
GST and addons,scope/user/consultant/date/minimum/usage checks,JS-rounded discount
with cap. Source zero-finalPrice truthy fallback remains UNCHANGED pending separate
product decision. Coupon discount is distributed proportionally across ALL cart
lines with final-line remainder,even for product-scoped coupons. Invalid saved
coupon is cleared,while the same response retains the pre-clear couponCode as in
source. Do not silently fix that odd response or negative client addon prices.
Such quotes are not payment authority; checkout must independently revalidate.

Specific-consultant coupons require configured minutes (default25,zero disables)
with ANY eligible listed consultant or requested exact member. Completed waitlist
identity matching includes both String and ObjectId forms. Seconds precedence:
positive onCompletion.callDurationInSeconds,else positive onCompletion.duration,
else nonnegative timeLap difference in seconds. Sum by consultant; exact threshold
qualifies. Requested consultant override mismatch fails; absent requested ID
returns the FIRST configured consultant even if eligibility came from another,
as source does. No wallet/commission is credited by quotation.

Atomicity: first current-account write fence serializes per-actor commands; one
Mongo transaction includes creation/CAS item mutation,event insertion,coupon count
refresh and coupon cart-state changes. Coupon write fence precedes order count;
do not read/decide/write unfenced. Preserve unrelated BSON fields. Account/actor,
cart ID/status/version,limited coupon date/status/version and writes must still
match. Bounded retries ONLY on known-aborted transient transactions; unknown
commit outcome never replays an additive command. Node partial commits are not
preserved: required failure rolls all back. Never catch a database failure as an
invalid coupon. No payment,stock consumption,provider call,Redis billing or notify.

Independent default-OFF cart feature/review and blank Java concern-owner plus
global MIGRATION_WRITES_ENABLED gate both cart and quote,including direct-service
calls. An owner declaration cannot stop Node's cart,checkout or coupon writers;
review and drain all conflicting writers before activation. No index DDL here;
verify cart userId uniqueness,duplicates and reference query plans in TEST first.
Bounds on item/addon counts,quantities/query time are explicit safety differences.

Tests must compare actual isolated pinned Node service/routes and real Mongoose
cart/coupon/product schemas with synthetic DB seams; pricing/discount distribution,
usage synchronization and consultation pipeline; HTTP/auth/gates/error contracts;
CAS/read/write ordering,transient/unknown-commit behavior. Real Mongo transaction,
same-actor parallel add,no lost update,duplicate cart and event/coupon failure
rollback tests are required separately. No H2 substitution for MongoDB proof.
Full catalog/default regression and datastore attempt before handover. Checkout,
stock/reservation/payment/order/share/admin/shipping/tracking remain full-scope
work,not declared complete by this slice.

Adversarial verification additions before final sign-off:52 source cases now
include invalid/null/zero consultant minutes and existing numeric addon titles,
plus negative addon line totals. The first52-case run exposed TWO real Java
mismatches (maven-ecommerce-cart-adversarial-20261116.log),both corrected in Java
without changing source expectations. Without distributed coupon discount,
linePayable remains lineTotal even if negative; the overall total alone is floored
at0. Stored addon titles undergo source Mongoose-style String casting before
summary/merge; input quote/event titles are not silently pre-cast. Missing from a
failed threshold cast falls back25,whereas explicit null/0 disables eligibility.
Known-aborted transaction retries,unknown commit non-replay,capacity/negative-price
review and default-OFF gates remain mandatory. Earlier local9,951 green is a
superseded pre-adversarial baseline,NOT final verification of these corrections.

FINAL section47 evidence: CLEAN9,953 passed,0 failures/errors/skips,336 suites;
maven-ecommerce-cart-final-verified-20261116.log,4m06s,finished13:53:12 IST.
Compiled509 main/340 default-test sources,no source/config/fixture edits after
13:49:00 IST clean start. The52 source cases now all pass.85 local tests added
overall,including HTTP/auth/gates,CAS/order,known-abort/unknown-commit and engine
boundaries. No claim of running Node HTTP,Mongo population or provider proof.

Expanded177-method real-datastore class compiled; local Docker bootstrap failed
BEFORE ANY method ran,one setup error/zero skips,13:54:14 IST,31.347s
(maven-ecommerce-cart-datastore-20261116.log). All nine added actual Mongo journey,
actor fence/foreign item,count semantics,duration aggregation,parallel-add and
rollback cases remain unexecuted. verification-summary.json reflects XML truth.
Static717 Java/785 Node/415 files/69 consultation presence/76 heuristic unmatched
is not functional parity. Full objective remains NOT_CERTIFIED/NO-GO.

No new production,secret,provider,Node/git-state,index DDL,gateway or money-policy
change. Independent cart/review flags false,owner blank,global writes OFF. TEST
review must include source quote quirks,guest-login client impact and actual mixed
writer drain. No client command-id receipt exists; an ambiguous add is not proven
exactly-once and must not be blindly replayed. Checkout/reservation/payment/order/
share/admin/shipping/tracking and broader runtime gates remain. Handover contains
file map,commands,intentional differences and read/drain rollback instructions.

## 48. Checkout foundation and complete cash-on-delivery order commit

Design BEFORE implementation,16-Nov-2026,cached Node735a12d3. Full checkout work
includes COD,wallet and online intents/confirmation plus commissions and shipping;
this pass implements the shared order document/materialization and the COMPLETE
source COD path. It does not relabel wallet/PSP/orders/admin work as complete.

Source discovery corrections to prior general roadmap assumptions: checkout never
decrements/reserves product.stock. Shiprocket starts only from later admin calls,
not from createOrder. COD order is PENDING/PLACED and does not credit a consultant
or send a hold notification; held fields may be set on creation. PAID orders can
credit before delivery in Node,despite the hold-message text. Preserve actual code,
document these risks,and do not invent stock or delivery-release rules.

Mobile StoreAPI.createOrder posts /api/v1/ecommerce/orders; Java POST
/v2/v1/ecommerce/orders. Public route accepts ONLY exact paymentMethod="COD";
otherwise HTTP200/code400/successfalse/ONLINE_PAYMENT_REQUIRED/result:{}.
Success HTTP200/code200/successtrue/Order placed successfully/result:<full order>.
Errors remain HTTP200/code400/result:{},known source messages retained,unexpected
internals redacted. Cart owner must be a current verified user/consultant,not a
body userId. Separate guest-login client review remains required.

Request: paymentMethod,COD; shipping fullName,address,landmark,city,pincode,phone,
state either top-level or nested shipping (top-level truthy wins),couponCode and
platform precedence from query/body/platform/app-os/platform-type headers.
String conversion and JS trim happen BEFORE requiring fullName,address,city,
pincode. No invented phone/pincode regex. Source body-controlled internal flags
__paymentVerified/__couponUsageConsumed,paidAt/payment IDs and gateway fields must
NOT approve a payment or bypass coupon consumption. Java public COD uses only
trusted COD/PENDING fields; this is an explicit security difference.

Commit: first current-actor write fence; strict cart summary and coupon eligibility
(invalid saved coupon ABORTS rather than being cleared); CART_EMPTY when no items;
optional body coupon fallback only when summary has no coupon; atomic consume
coupon using source usedCount+reservedCount capacity predicate. Materialize the
complete actual ecommerce_orders schema,defaults,nested shipping/coupon/offer,
ObjectId references,Date BSON,timestamps and __v. total=max(0,subtotal-discount).
All source item allocations/summary fields are copied,not silently recalculated
when a fallback body coupon changes only order totals. Existing coupon plus a
different body couponCode retains Node's display-code versus coupon-ID behavior;
flag it for review. No stock or provider mutation.

After insert: COD commission helper is a no-op except creation's held fields.
Refresh coupon usedCount from actual non-CANCELLED orders; clear the SAME active
owner cart (keep ACTIVE,items[],couponCode="",couponId=null); execute empty-cart
summary checks as source does; persist the required order_place/checkout event.
Order,coupon,count,clear,event and actor fence share ONE Mongo transaction. Any
required failure rolls everything back instead of preserving Node partial commits
and compensation races. No user or consultant balance/ledger changes for COD.

Source orderNo is VED- plus final6 timestamp digits,which collides in the same ms
and wraps at1,000,000ms. Preserve first candidate/format,not duplicate insert
failure: verify actual non-partial/non-sparse UNIQUE orderNo index READ-ONLY before
admitting writes; known aborted orderNo-duplicate retries use a new six-digit
candidate. Other duplicate keys are not silently retried. Unknown commit NEVER
replays checkout. Actor serialization plus cart clear prevents two committed
orders from one unchanged cart; no client command-ID/return-previous-order
guarantee is invented. DDL remains a reviewed TEST/deployment step,not startup IO.

Source permits zero-total COD while wallet/online require positive payment.
Preserve existing COD behavior,including source negative-addon/display quirks;
this does not resolve the separate 100%-offer zero-price fallback policy. These
unsafe legacy pricing inputs require finance/product review before any activation.

Independent default-OFF checkout feature/review/Java owner,global writes AND
reviewed Java cart ownership are required before service/store work. Readiness
and index checks do not stop Node; actual cart/coupon/checkout/order/admin writer
handoff still mandatory. No provider keys or production environment is accessed.

Tests: actual isolated cached COD HTTP handler/createOrder plus real Mongoose
order schema over synthetic summaries/model seams; compare full request-to-order
JSON,insert payload,coupon-consume/count,cart-clear and event traces; nested model
defaults/BSON and explicit security deltas; shipping aliases/trim/missing fields,
coupon/scope/minimum errors,strict-vs-normal cart behavior,zero totals,held share,
unknown commit/no replay and selective duplicate retry. Real Mongo journey,
parallel same-cart/order-number uniqueness,coupon-limit competition and required
order/event/count/clear rollback proof are separate datastore gates. Final clean
full regression,profile attempt,updated audit and handover before reporting.

Verified caller clarification during implementation: cached user app a70b65fd
Checkout.js imports payStoreWithWallet/initiateStorePayment/confirmStorePayment/
failStorePayment; PAYMENT_OPTIONS contains WALLET,PHONEPE,RAZORPAY only. placeOrder
dispatches to those methods,NOT StoreAPI.createOrder. The latter is exported but
not imported/called by this current checkout screen. Therefore COD work completes
a legacy source REST surface and schema foundation,NOT the active mobile purchase
journey. The next priority is actual wallet and online checkout,not more cosmetic
route coverage. No full client parity or purchase recovery is claimed here.

Final48 evidence: clean10,020 tests/341suites passed,0fail/error/skip;514main/
346default-test sources,4m30s,14:30:38 IST,16-Nov2026. Log:
maven-ecommerce-cod-final-20261116.log.187-method datastore class compiled but
Docker bootstrap failed before any method ran,1setup error/0skips,14:33:01 IST.
Inventory718Java/785Node/415files,69/69consultation presence,75heuristic unmatched;
not a parity percentage. No source edits after final clean start14:26:03.
No Node/git-state/production/provider/gateway mutation. Full migration NO-GO.

##49. Active mobile store wallet checkout — specification before implementation

Source cached735a12d3 ecommerce.js payWithWallet/debitUserWalletForOrder/
createOrder/creditConsultantCouponShare; ecommerce.js router POST /payment/wallet;
cached user Checkout.js selects WALLET by default. Java path:
POST /v2/v1/ecommerce/payment/wallet. JSON shipping fields use source top-level/
nested truthy precedence;platform query/body/header precedence unchanged.
No body-selected userId,private proof,coupon override,client totals or ledger/
gateway identifiers may authorize payment. Verified,current,non-revoked USER only;
source consultant auth cannot spend a consultant wallet through User.findById.

HTTP200 always;success code200/success true/message "Paid with wallet coins.
Order placed successfully"/result complete source order plus walletBalance,
paymentMethod=WALLET,paymentGateway=WALLET. Known failure code400/success false;
insufficient message INSUFFICIENT_WALLET_BALANCE and result with errorCode,
walletBalance,requiredAmount,shortfall (two-decimal JS Math.round semantics).
Other known errors result:{};unexpected database/internal errors redacted.
Missing shipping,CART_EMPTY,strict saved-coupon errors,nonpositive or nonfinite
amount cannot spend. Source wallet charges positive amounts only;COD zero policy
and unresolved full-discount pricing remain separate.

Require existing global+cart+checkout review/ownership gates AND independent
default-OFF ECOMMERCE_WALLET_ENABLED/ECOMMERCE_WALLET_REVIEW_APPROVED. Read-only
unique orderNo index readiness before transaction;bounded known-abort-only retry;
unknown commit is returned explicitly without blind wallet replay. No new client
idempotency key exists;later retry after completed clear returns CART_EMPTY,
not a fabricated original-order receipt. Actual cross-service wallet writers must
drain/fence before Java ownership. A feature flag alone does not stop Node.

Transaction sequence:current USER write fence+strict server cart quote;finite
positive summary.total rounded as source;pre-read User.wallet for rich shortfall;
coupon capacity/observed-version CAS when present;conditional User update using
EXACT source Mongo $expr $round($toDouble($ifNull(wallet,0)),2)>=coins with pipeline
wallet=$round($subtract($toDouble($ifNull(wallet,0)),coins),2);user debit ledger;
full paid order with trusted wallet-ledger/merchant IDs;paid consultant coupon
share;coupon recount;same ACTIVE cart clear;order_place and payment_wallet events.
All mandatory writes in ONE Mongo transaction. Source compensation/reservation
partial writes are deliberately replaced,not copied. No stock/PSP/shipping/Redis
billing effect. No recharge bonus/session-extension path may be invoked.

User ledger:transactionFor=ecommerce,userType=user,transactionType1,coins rounded,
walletDeductReason="Store order <orderNo>",source=ecommerce_wallet_debit,merchant
id ECOM-WALLET-<timestamp>-<actorLast6>,amount/cartId/orderId/orderNo in meta.
Use actual wallet schema defaults/native ObjectId/Date fields,not ad-hoc JSON.
OrderMethod/Gateway WALLET,status PAID,paidAt current frozen command timestamp;
gateway order/transaction IDs are user ledger hex. Source return does not expose
an invented payment-intent or recharge record.

Paid consultant share is credited NOW,not after delivery:Math.round(share)>0
with valid consultantId/order notCANCELLED/RETURNED/RTO. Claim order uncredited;
insert ecommerce_coupon/cons/type0 ledger;consultant numeric-wallet $inc;
set heldfalse/creditedtrue/date. Source can leave a ledger without wallet credit;
Java must abort whole purchase on required settlement failure. Missing/corrupt
consultant wallet is a review error,not free credit or silent success.
Source creation can retain fractional positive held share below0.5 without credit.

Notification transport is AFTER commit via dedicated durable order-keyed outbox,
not a PSP/network call inside Mongo transaction. Source message "Coupon earning
credited",body/data/order/coupon/coins retained;current consultant device.fcmToken
truthy fallback to root fcmToken. Worker independently defaultOFF and requires
reviewed wallet/checkout ownership plus ready consultant FCM. Lease-token fencing,
bounded retries,per-token hashed acknowledgements;FCM is AT-LEAST-ONCE under
ambiguous delivery,not exactly once. No raw token logs/persisted request secrets.
Source saveNotification uses type=wallet but actual notification schema enum
excludes wallet,so it swallows validation failure and only FCM can succeed.
Do not silently insert schema-invalid history or change enum;document this
existing history gap explicitly. Outbox is migration operational data,not a
replacement claim that source notification history worked.

Evidence plan:isolated actual source payWithWallet+createOrder+wallet helpers+
commission decision+real order/wallet schemas with synthetic model/cart seams;
compare success/shortfall/order/ledger/event/notification decision outputs and
exact conditional-debit BSON. Separate explicit atomicity/security differences.
JUnit boundaries/amount rounding/role/bodyproof/gates/known-vs-unknown retries/
required failures/outbox claims/provider readiness. Actual Mongo journeys,
parallel balance/coupon/cart races and rollback written in datastore profile;
Docker required,not mocked proof. Clean full regression before handover;
Node/mobile/real provider/load/ownership validation still NO-GO gates.

Final49 evidence:clean10,087 tests/347suites passed,0fail/error/skip;520main/
352default-test sources compiled,4m04s,15:00:31 IST,16Nov2026.
maven-ecommerce-wallet-final-20261116.log. No source/config/resource/fixture edit
after14:56:25 IST clean log creation.106focused cases/8suites passed14:54:54 IST.
Initial13 failures were a new test Date representation issue;test conversion
corrected with native BSON assertions,not source-golden or storage weakening.
27 actual source wallet/HTTP/helper/order/commission/schema cases use synthetic
cart/database/updated-wallet/provider seams,NOT real Node HTTP or Mongo arithmetic.

The198-method datastore class compiled then failed Docker bootstrap before any
method ran:1setup error/0skips,27.750s,15:01:40 IST. Eleven new methods cover real
financial/rollback/concurrency/rounding and notice-lease scenarios but none has
executed. Full migration remains NOT_CERTIFIED/NO-GO. Inventory719Java/785Node/
415immutable files,69/69consultation presence,74heuristic unmatched,not a parity
percentage. Legacy tracked/staged state unchanged;no shared DB/provider/
production/gateway/index-DDL or git-state mutation. New execution defaults OFF.
The approved single scheduled cancellation refund is unchanged. Next required
work is actual store PHONEPE/RAZORPAY online checkout/intent reconciliation,
paid history/admin/shipping and real TEST/mobile/provider/load/handoff.

##50. Active store online checkout — source-driven design before coding

### Source, ownership and actual callers

Cached app-server735a12d3;user app a70b65fd StoreScreen Checkout/StoreAPI;
external payment-service origin/production78ccc1e6c82462d2607bc6500ad45b46d0948128.
These are cached refs,not live deployed SHA proof. No legacy repo is edited.
Checkout -> POST /api/v1/ecommerce/payment/initiate,confirm,fail -> EcommerceService
-> ecommerce_payment_intents/ecommerce_orders/carts/coupons -> separate
PaymentServiceClient -> /api/payment/internal/create-order,status,verify-razorpay.
Existing payment-service webhooks resolve transactions (RECHARGE),not store
intents. An app-killed store payment therefore needs explicit store reconciliation,
not a claim that recharge webhooks already create its order. No Redis billing
clock or session-time/recharge bonus is involved.

Java paths:POST /v2/v1/ecommerce/payment/initiate,/confirm,/fail. USER-only verified
current account,revocation/version checked;never body-selected userId. Require
global/cart/checkout/wallet admission plus independent ECOMMERCE_ONLINE_ENABLED
and ECOMMERCE_ONLINE_REVIEW_APPROVED (both defaultOFF). Separate provider transport
and reconciliation worker switches defaultOFF. Exact Java checkout ownership is
mandatory;flags do NOT drain Node/payment/history/admin writers. Legacy pending
intents without a Java authority record stay on Node/review,not silently adopted.

### Public contracts

All business responses HTTP200,code200/success true or code400/success false with
result:{} on error. Initiate message "Payment initiated successfully";confirm
"Payment confirmed and order placed successfully";fail "Payment failure recorded".
Malformed transport JSON remains framework400. Unexpected internals are redacted.

Initiate input:source shipping top/nested fields,platform aliases,screen,
gateway/paymentGateway (defaultPHONEPE,case normalized). WALLET ->
USE_WALLET_PAYMENT_ROUTE;anything exceptPHONEPE/RAZORPAY ->INVALID_PAYMENT_GATEWAY;
configured active-gateway filter ->PAYMENT_GATEWAY_DISABLED. Strict saved coupon,
nonemptycart,positive finite amount. Source store amountPaise=Math.round(total*100),
NOT recharge int truncation. Return native intent ID as hex,merchantOrderId,amount,
amountPaise,currencyINR plus source SDK payload. PHONEPE:gateway,merchantId,
environment,orderId,token,state,expireAt. RAZORPAY:gateway,key,orderId,amount,
amountPaise,currency,receipt,expireAt. No provider credentials/default merchant
values are invented. PhonePe SDK tokens only return to the verified owner;never
log them. Expiry default20min,provider expiry checked/bounded.

Confirm input:paymentIntentId plus Razorpay snake/camel aliases for order/payment/
signature. Stored gateway,amount,cart/shipping/actor are authoritative;submitted
gateway,merchantId,amount,userId,provider state/private flags cannot select proof.
Existing linked order returns the SAME complete source order without re-consuming
coupon/crediting shares. Known failures include PAYMENT_INTENT_NOT_FOUND,
PAYMENT_EXPIRED,PAYMENT_PENDING,PAYMENT_FAILED,PAYMENT_ALREADY_PROCESSING,
CART_EMPTY_AFTER_PAYMENT,CART_CHANGED_AFTER_PAYMENT_INIT and saved failure reason.
Terminal PAYMENT_FAILED/ORDER_FAILED never reopen or auto-refund.

Fail input:owned paymentIntentId,reason/message,screen. Only INITIATED/PAYMENT_PENDING
without order becomes PAYMENT_FAILED;others return {status:IGNORED}. Source
defaultreason "Payment failed or cancelled". Client gatewayResponse is untrusted
and must not become financial proof;persist bounded reason separately,not arbitrary
client secrets/card data. Emit source payment_failed event once. If paid proof
already exists,retain it and mark REVIEW;do not erase it or create a hidden refund.

### Schema and immutable authority

Use actual ecommerce_payment_intents schema/native BSON/defaults with
INITIATED,PAYMENT_PENDING,PAYMENT_SUCCESS,PAYMENT_FAILED,ORDER_CREATED,ORDER_FAILED.
Unique named nonpartial/nonsparse merchantOrderId index and source orderNo index
readiness checked outside transactions,READ ONLY;no startup DDL. New operational
collections:java_ecommerce_payment_commands (one per intent,creation/reconcile
state,authority binding,verified proof,lease token,attempts,next action/review),
java_ecommerce_checkout_claims (native cart ID primary key;owned active intent),
java_ecommerce_payment_receipts (gateway+payment ID primary key,purpose/intent).
No TTL on financial intent/order/receipt/evidence. Sensitive SDK response fields
cleared after terminal state;financial reconciliation history retained.

Authority binding captures immutable user/cart/merchant/gateway/major+minor amount/
INR/platform/cartHash/coupon/normalized shipping. Every attach/confirm/fail/
reconciliation checks it against current intent. Provider proof must bind native
order/payment,amount,currency,purpose;no generic recharge credit API is called.
Cart hash exactly matches source JS JSON.stringify field/key/array/number order;
use shortest-double serialization verified with real cached Node cases,including
scientific/subnormal numbers and string escaping. No arbitrary sorted-map hash.

### Creation and ambiguous outcomes

One Mongo transaction fences current USER,takes strict server quote,checks
positive amount/gateway/coupon capacity and active cart claim,creates INITIATED
intent plus immutable command READY and reserves coupon. Actual native
reservedCount is used atomically;source schema lacks its getter,so mixed writer
ownership is prohibited. Same cart+same binding/gateway/shipping resumes existing
command;conflicting active request is PAYMENT_ALREADY_PROCESSING,not a second
provider charge. Expired/terminal claims release only if still bound to that intent.

Atomic create claim READY ->DISPATCHING with opaque token BEFORE provider HTTP;
no network inside Mongo transaction. No retrying ambiguous create requests.
Store minimal validated create observation BEFORE attaching it to intent. Attach
transaction checks the token/authority,sets PAYMENT_PENDING/gateway ID/public SDK
response and emits payment_initiate. If connection/process/attachment fails,
durable command becomes or remains UNKNOWN/DISPATCHING;never pretend it is unpaid.
Recovery polls PhonePe by stored merchant ID and Razorpay by known order ID.
For unknown Razorpay ID,a separate READ-ONLY receipt lookup may recover exactly
one matching receipt+amount+currency order;zero/ambiguous results stay reviewable,
not permission to re-create. Unknown PhonePe SDK token cannot be invented from
status output;payment status evidence can still be recovered. No second create.

### Proof, confirmation and atomic paid order

Use configured authenticated payment-service transport with strict HTTPS
(explicit loopback only for local tests),no redirects/userinfo/query/fragment,
bounded response/timeouts,no logging credentials/body. It preserves existing
create/status/verify contracts;no insecure built-in shared-secret fallback.
Source external service's fallback-key risk requires rotation/configuration review.

Razorpay:submitted order must equal stored order BEFORE verification;verify
checkout signature through authenticated payment-service,then fetch fresh
status for STORED order. Require a captured payment entity with matching ID/
order/amount/currency,capturedtrue and no refund;order receipt must equal the
stored ecommerce merchant ID. Do not treat order.status=paid or a valid signature
alone as captured-payment evidence. One failed attempt is NOT a failed Razorpay
order. Reconciler uses authenticated provider status without a client signature,
never a client success assertion. PhonePe:require orderId=stored provider order,
amount=stored paise,stateCOMPLETED,nonempty transaction identity;check returned
merchant/currency/purpose when present. Transport/missing/incomplete data is
pending/unavailable,not final failure.

Persist minimal verified proof independently BEFORE order transaction,so a
subsequent technical rollback cannot erase externally paid evidence. Proof has
short freshness bound and immutable authority binding. Then ONE transaction
refences USER/intent/command,claims provider payment ID,checks terminal/expiry,
re-quotes with the intent's owned reservation,compares source hash+amount,creates
trusted PAID/UPI_NETBANKING order,settles consultant share atomically (same source
paid-not-delivered rule),finalizes coupon,recounts,clears SAME cart,emits required
order_place event and links ORDER_CREATED/orderId/command/claim. No user wallet
debit or recharge ledger;only applicable consultant ecommerce_coupon credit.
Default-OFF durable consultant push remains after commit,not inside it.

Expected business terminal decisions return an outcome from the transaction
before the service throws a soft error;do not throw inside @Transactional and
accidentally roll back the required failed-intent/expiry/release state.
Technical order/event/ledger errors abort all ORDER writes but retain previously
recorded external paid proof for retry. Never mark a partial financial success.
Only known-aborted transactions retry;unknown commit never blindly replays.
Exactly one linked order/receipt/coupon consumption/share credit under concurrent
confirm/fail/reconcile. Runtime unique indexes need actual TEST DB evidence.

### Reconciliation, expiry and client differences

Independent default-OFF worker takes token-fenced leases,renews before provider/
financial work,bounded attempts/backoff;stale create dispatch recovers status,
never dispatches create again. Handles killed app,lost confirm,technical order
failure and duplicate confirmation. Terminal failed/expired but paid ->REVIEW
with retained proof,NOT reopened/order/refund. Unknown create or exhausted
recovery ->persistent review state and operational warning,not silent deletion.
Expiry releases coupon/cart claim atomically only once;later captures stay
financially visible. Review backlog is a release monitoring/runbook requirement.

Current Razorpay mobile catch calls failStorePayment for some confirm errors too,
including an ambiguous network error. This can make a paid pending intent terminal
under existing source logic. Server must retain paid proof/review and not silently
change terminal policy;coordinated mobile/client review remains a release gate.
No claim that this server-only pass fixes that client behavior. No automatic
refund or scheduled-session refund-policy change is authorized here.

### Tests and remaining release evidence

Before/after code:actual isolated cached Node handlers+initiate/confirm/fail/
hash+intent/order schema cases over synthetic model/provider seams;test normal
gateway payloads,SDK aliases,active list,rounding/hash,duplicate/expiry/failure,
source events/order and intentionally protected differences. JUnit controller/
actor/gates,unknown create/no redispatch,receipt recovery,provider-bound proof,
terminal preservation,paid-proof persistence and required order/event/ledger
failure,lease/claim loss,amount/currency/order/replay/refund/timeout adversaries.
Actual Mongo replica-set tests for intent/coupon/cart/receipt/ledger concurrency
and rollback belong to datastore profile (Docker required;not mocked proof).
Final CLEAN full suite,real profile attempt,evidence summary/audit/ownership docs.
Real Node/mobile/TEST providers/load/soak/owner handoff and human financial review
remain mandatory;full migration is NOT_CERTIFIED until that evidence exists.

Primary provider references checked16Nov2026:
https://razorpay.com/docs/api/orders/fetch-all (receipt filter is CONTAINS,so Java
must exact-match and reject ambiguity);
https://developer.phonepe.com/payment-gateway/mobile-app-integration/standard-checkout-mobile/api-reference/check-order-status
(native orderId,state,minor amount,transaction details). These are docs checks,
not successful sandbox/provider calls.

Expiry review addendum (before final repair): cleanup is bounded and must not
become the sole authority for retrying one's own cart. In prepare's existing
Mongo transaction, release an expired owned pending intent and its reservation
before claiming a new intent; do not reopen that old intent or discard paid
evidence. Exclude already-terminal commands from the bounded expiry candidates,
and never return an expired SDK response. Cover this with synthetic state tests
and a separate real-replica-set reservation handoff test; the former cannot
prove transaction rollback or cross-thread serialization.

Final adversarial repair: global cleanup of a different intent is best-effort
per candidate. A malformed binding or failed expiry transition must retain that
record and emit a safe command-ID warning,but cannot deny an unrelated buyer's
own transactional prepare. Do not report the failed cleanup as successful or
move its money. The independent bounded reconciler/manual REVIEW remains needed;
this is failure isolation,not a complete poison-record quarantine facility.

Spec50 final local evidence16Nov2026:CLEAN10217tests/352suites,0fail/error/skip,
3m54s,16:26:16 IST (maven-ecommerce-online-final-isolated-20261116.log),527main/
358default-test source files,no edits during final clean.130 added local cases
since spec49;59 actual isolated Node/schema/hash/number cases over synthetic
model/provider seams,not live integration. The213-method real-Mongo/Redis class
compiled but Docker @BeforeAll failed:0methods executed,1setup error,0skips,
31.031s,16:27:02 IST (maven-ecommerce-online-datastore-final-20261116.log).
All15 added datastore methods remain unexecuted. See current verification-summary,
ecommerce-online-handover and AUDIT_REPORT;no whole-migration certification,
provider success,load guarantee,production activation or refund-policy expansion.

## 51. Owned order history and shared consultant-share settlement

16Nov2026,source-first design BEFORE implementation. Cached Node production
735a12d3fe1001453d4e97cc58448fa77a7cd2f1 remains the reference,not a deployed-SHA
claim. Previous goal turn was progress (spec50 implementation and actual local
verification);Docker is an integration-proof blocker,not an implementation stop.

### Source path and contracts

User-app order history -> optionalAuthorization -> rest-apis/modules/ecommerce.js
GET /api/v1/ecommerce/orders (query page,limit,userId) and GET /orders/:id ->
utils/classes/ecommerce.js:orderList2006/orderDetail2018 -> owned ecommerce_orders
-> persistConsultantShareSettlement1255 -> settleConsultantCouponShare1262 ->
consultant wallet,wallet_transactions,order flags and notification. Redis timers
are NOT involved;these are store orders,not consultation or recharge records.

Java paths /v2/v1/ecommerce/orders and /orders/{id}. HTTP200 throughout business
outcomes;list success {code:200,success:true,message:'Orders fetched successfully',
result:{list,total}};detail message 'Order fetched successfully',result full
source order JSON;failure {code:400,success:false,message,result:{}}. Source list
uses parseInt(default page1,limit20),Math.max1,createdAt descending,skip/limit and
countDocuments by authenticated userId. Missing/foreign detail ORDER_NOT_FOUND.
Request has no body or public financial proof. Preserve full order schema/default
JSON/date/ObjectId shapes,not a small projection DTO. Owner/body-id spoofing is
not allowed:verified current USER and token revocation/version/status checks.
Source guest query-selected owners are an explicit security difference needing
client/TEST review. Invalid IDs return bounded ORDER_NOT_FOUND,not CastError/PII.
Source unbounded pagination is protected with limit<=500 and offset<=10000000;
invalid/overflow parameters fail explicitly,never silent partial/clamped output.

### Exact share branches and money boundaries

getConsultantShareCoins1114 is Math.round(Number(share||0));hasShare needs a
consultant and positive rounded coins. Failures are uppercased orderStatus in
CANCELLED,RETURNED,RTO. Success is uppercased paymentStatus PAID and not failed.
No-share and pending unpaid orders do nothing (no invented hold creation).
Failed+credited reverses;failed+held+notcredited releases hold;paid+notcredited
credits;already credited successful orders remain unchanged. Source historical
read settles each order independently and catches settlement failures;it does
not make the list one all-or-nothing transaction.

Credit metadata,ledger fields and notification copy come from actual source
creditConsultantCouponShare1175;reverse from reverseConsultantCouponShare2166.
Credit uses userType cons,transactionFor ecommerce_coupon,transactionType0,
isConsTransfer false,meta.source ecommerce_coupon plus order/coupon/user IDs.
Reverse type1,reason 'Ecommerce order <stored orderStatus or cancelled> <orderNo>'
(trimmed),meta.source ecommerce_coupon_cancel. Coins are the rounded share.
Reverse uses $inc wallet:-coins;do not invent a zero-floor or change consultation
overdraft policy. Flags/timestamps match source credit/release/reverse fields.
No gateway refund,user-wallet refund,stock or billing-clock write belongs here.

Each mutating settlement must run in ONE Mongo transaction through a separately
proxied repository:current actor fence,owned order,exact state/private version
claim,ledger append,consultant $inc and required credit-push staging. No provider
HTTP in the transaction. Touch source flags only with conditional updates,not
full-document replacement. Preserve public __v;use hidden native finance version
and credit generation for Java fencing. Read failures are redacted;settlement
failure is logged safely by order ID and leaves the original financial state
on rollback,with the source-like readable order response. Unknown commit is
never blindly replayed. Retry only labelled known-aborted Mongo transactions.

Existing ledger evidence for an order must not be ignored:bounded lookup by
meta.orderId (native or historical string),matching consultant/user/coupon and
source/type/positive integral coins. Inconsistent/net-unbalanced evidence raises
financial review,not another credit/reversal. Consistent zero-net history can
start the next source-allowed credit cycle;one outstanding matching credit can
reverse. This does NOT prove or repair an old Node wallet/ledger partial write;
legacy opening balances still require reconciliation before ownership handoff.
Already-credited successful orders are not automatically rewritten or credited.

Reuse existing dedicated push outbox,not broken source notification history
(type wallet violates source enum). Credit notices are generation-bound so an
old notice cannot become valid again after reverse/recredit,even at the same
timestamp. New order credits must also set that private generation. At-least-once
transport ambiguity remains;no source notification enum broadening or delivery
claim. Source failed/released branches do not invent a reversal push.

### Admission,scope and tests

Default-OFF orders-enabled,orders-review-approved and exact orders owner=java,
plus existing reviewed global/cart/checkout/wallet ownership. GET routes are
@MigrationWrite because history can move money. The flag does NOT fence Node,
admin,cancellation or shipping writers;exclusive whole-concern handoff remains
required. Runtime no live index DDL. Review {userId,createdAt:-1} order index,
bounded per-order ledger lookup and all existing financial indexes in TEST.

Source catalog/admin list,shipping,webhook and cancellation use the same share
logic;this shared component must be reusable there. Their HTTP/transport port
remains subsequent work,NOT declared complete by these two history endpoints.
In particular source finalizeOrderCancelled2235 has separate one-time WALLET
refund and prepaid REFUND_PENDING messaging;the approved scheduled-consultation
refund does not authorize automatic external store refunds.

Generate isolated actual Node routes/orderList/detail/share/schema fixtures
BEFORE assertions. Test full JSON,owner filters,pagination/rounding/source branch
matrix,ledger metadata and schema,unknown/bad/foreign IDs,auth/gates/redaction,
required-write failure/idempotency/reverse-recredit cycles/stale notifications,
negative consultant balance and conflicting legacy evidence. Separate real
replica-set cases cover parallel history/confirm/cancel-like state changes,
one credit/reversal,required-write rollback and generation fencing. Synthetic
seams are NOT Mongo transaction proof. Final CLEAN + explicit datastore attempt
and updated audit/ownership/handover;keep entire migration NOT_CERTIFIED/NO-GO.

Spec51 implementation/evidence16Nov2026:reference34 scenarios,32 ordinary full
Node/Java JSON/ledger comparisons plus two explicit protected/error cases.
Initial195 focused cases had9 premise/reference-representation failures;
ecommerce-history-handover records why corrected JSON-wire numeric comparisons,
the LIST-only guest scenario and source NaN||0 expectation were necessary.
Rerun197 passed16:51:17 IST. Final three hardening checks (transfer evidence,
invalid notice generation,no-op transaction avoidance) are included in CLEAN
**10282/357suites,0fail/error/skip**,4m01s,16:57:05 IST;532main/364test sources,
0source/config/resource/fixture changes after16:53:02 start. Total65 new tests.
Log:maven-ecommerce-history-final-20261116.log. The221-method actual datastore
class compiled,but Docker setup failed:0methods executed,1setup error,0skips,
28.856s,16:58:21 IST;all8 additional DB cases remain unexecuted. See
maven-ecommerce-history-datastore-20261116.log and verification-summary.json.
No financial/provider/Node-mobile/load certification or production activation.
Next admin/provider scope must be separately authorized;the current financial
entry is USER-scoped,not an admin impersonation shortcut. Full goal stays open.

## 52. Admin store cancellation,refund and durable Shiprocket recovery

16Nov2026,source-first specification before code. Cached Node735a12d3 remains
the reference;not deployed-SHA proof. Previous goal turn made implementation/
verification progress;Docker blocks real integration proof,not remaining work.

Source:admin ecommerce UI -> POST /api/admin/ecommerce/order/cancel ->
adminAuthMiddleware -> rest-apis/modules/admin/ecommerce.js ->
EcommerceService.cancelOrder2295/finalizeOrderCancelled2235 -> ShiprocketService
cancelOrders107 -> ecommerce_orders,coupon usage,consultant/user wallet and
wallet_transactions. Java /v2/admin/ecommerce/order/cancel. Body id||orderId,
optional reason;first successful reason wins on retry. No client owner,amount,
refund flag or provider proof accepted. Source HTTP200 success code200/message
'Order cancelled successfully'/result full order;failure HTTP200 code500,
successfalse,message,result{}. Invalid ID is bounded ORDER_NOT_FOUND,not a
database CastError. Admin/sub-admin current identity,revocation/version/status
are checked;no USER impersonation. Native active-admin fencing creates durable
request authority. Background completion uses that committed authority and
binding,not a body-selected payer or a fabricated USER token. A blocked/deleted
customer may still receive their legitimate source refund;missing wallet
destination is review rather than a phantom successful credit.

Source returns already-CANCELLED orders unchanged. Block order statuses
SHIPPED,OUT_FOR_DELIVERY,DELIVERED,RETURNED,RTO or shipping statuses SHIPPED,
IN_TRANSIT,PICKED_UP,OUT_FOR_DELIVERY,DELIVERED,RTO,RETURNED (uppercase checks).
With shiprocketOrderId,source sends POST /orders/cancel {ids:[Number(id)]},
and treats 'already cancelled' variants as success. Java requires positive
safe integer IDs (source finite/fractional/zero allowance is a protected
difference) and fresh order/channel-bound authenticated provider state.

Finalization changes orderStatus/shippingStatus CANCELLED,cancelledAt,
cancelReason (trim/default Cancelled by admin),cancelledBy current native admin,
cancelSource ADMIN and one history entry. WALLET+PAID history suffix is
WALLET_REFUND_PROCESSED;other prepaid+PAID PREPAID_CANCELLED_REFUND_PENDING;
otherwise reason only. Source never sets paymentStatus REFUNDED here.
Reverse a credited consultant share or release its hold via the shared
source-rule transaction component. No reversal push is invented.

For an unpaid/unrefunded WALLET flag pair no user credit;for PAID WALLET and
not refunded,refund once using toWalletCoins(total) and exact source Mongo
$round([$add([$toDouble($ifNull(wallet,0)),coins]),2]) pipeline,then source
ecommerce/type0/user ledger. meta.source is ecommerce_cancel because the caller
overrides the helper's ecommerce_wallet_refund default;preserve this subtlety.
Check matching original debit/order/owner/amount evidence and no pre-existing
unacknowledged refund before moving money. Inconsistent old evidence is review,
not another credit or automatic balance repair. Order/refund flags,history,
coupon/commission effects,ledger and command completion form ONE transaction.
Required-write failure rolls everything back;unknown commit is never blindly
replayed. Zero total has no money movement;negative/nonfinite/corrupt amounts
are review. This is separate from scheduled-consultation refund approval and
does not authorize external payment refunds.

Source coupon recount runs before saving the cancelled order and can count
that order again. Java fences the coupon and recounts non-CANCELLED orders
AFTER the order state changes in the same transaction;no phantom coupon is
created if the old coupon was removed. This corrects a source partial-write/
ordering defect without changing the ordinary order response;document and test
the explicit side-effect difference rather than weakening source goldens.

Durable java_ecommerce_order_cancellations record keyed by orderId is written
before external action;native immutable order/financial/provider binding and
first admin/reason are stored. One dispatch claim;persist bounded provider
observation outside the financial transaction. Local orders need no shipping
credentials. Provider orders require explicit default-OFF transport config,
auth token in memory only,no fallback key or raw error/payload logging.
Known pre-dispatch auth/config failure may safely reset READY;an ambiguous
POST is not repeated blindly. Recovery polls GET /orders/show/{id},requires
matching provider ID/channel reference and fresh CANCELLED state,then finishes
the same transaction. PENDING/UNKNOWN survives restart with fenced leases,
bounded attempts and a manual REVIEW backlog. Shipping/local state advancing
after request produces review,not forced cancellation/refund of shipped goods.
Already in-flight authoritative commands can finish after the originating admin
is disabled;new requests cannot. No provider/network call is inside Mongo TX.

Default-OFF cancellation execution/review/worker and Shiprocket transport flags
supplement existing reviewed global/cart/checkout/wallet/orders ownership.
No production/shared DB/provider/index DDL. Separate trusted repository helper
performs share effects inside the caller's already-authorized transaction;
the USER history entry point is not weakened or used to forge admin authority.

Generate actual isolated pinned Node cancel route/helpers/order/ledger/schema
cases;synthetic DB/provider seams explicitly labelled. Test all blocked states,
already-cancelled/idempotency,COD/wallet/prepaid,full DTO/history/metadata,
coupon recount,commission reversal,refund evidence and pipeline,admin denial,
provider 204/ack/pending/unknown/binding/freshness/timeout,leases/recovery and
required-write failures. Real Mongo replica-set cases must prove concurrent
cancel once,whole-transaction rollback,blocked-customer refund and provider-
confirmed recovery. Final clean run + explicit datastore attempt;entire
migration remains NOT_CERTIFIED until real contracts/providers/load/cutover.

Primary protocol reference checked16Nov2026:https://apidocs.shiprocket.in/ and
Shiprocket's public Postman Cancel an Order example (HTTP204 with no body).
Order status5 is cancelled;status18 is a cancellation request,NOT final state.
No real Shiprocket account was accessed. Newer optional bulk/filter cancellation
fields are deliberately not sent;only the bound single-order ids array is used.

### Spec52 verification result —16 November2026

71 new local cases;201-case focused rerun passed after correcting Java's
pre-save consultant reversal ledger label against the unchanged actual source
golden. Final CLEAN10,353/362suites passed,0failures/errors/skips,539main/
370default-test files,no edits during the run. Log17:36:49 IST:
audit-20261112/maven-ecommerce-cancel-final-20261116.log (4m03s).
231-method datastore class compiled,then Docker setup failed before all
methods:0executed,1setup error,0skips. Ten added native transaction/concurrency/
rounding/recovery cases remain unexecuted. Log17:37:36 IST:
audit-20261112/maven-ecommerce-cancel-datastore-20261116.log (30.009s).
No source contract/provider/DB/load/cutover certification is inferred from
mock/reference-seam tests. Whole migration NOT_CERTIFIED;all gates stay OFF.

## 53. Admin store catalog/list/status/delete parity

Source:cached origin/production735a12d3,reverified16Nov2026;admin/ecommerce.js,
admin/ecommerce-validators.js,EcommerceService first489lines,six catalog schemas,
event schema and existing shared order/share rules. Not fetched/deployed proof.
Admin UI -> admin auth mount -> Joi validation -> source normalizer -> native
catalog model or list/population -> optional per-order share settlement. No
consultation timer changes;media uploads use the existing gated S3 adapter.

Inventory under /api/admin/ecommerce (Java /v2/admin/ecommerce):GET /list;
POST and PUT /category,/product,/banner,/offer,/coupon,/review;PUT /status;
DELETE /:type/:id. Source allows list types category/product/banner/offer/coupon/
review/order/tracking;only the first6 support status/delete. id/order/tracking
schema acceptance must not imply a writable order status. No generic arbitrary
collection/path writer. Existing /order/cancel remains separate spec52.

Upsert source Joi accepts listed string/enum/JSON-or-array fields,unknown(true)
and any-valued numeric/boolean-like fields. Schema validates body+query+params,
but DOES NOT replace handler body with coerced/decrypted validation input.
List/id/status schemas reject unknown keys;status requires Joi boolean;page and
limit are optional strings. Validation errors HTTP400:{code400,successfalse,
errorfalse,message:first Joi error,result:[]}. Handler business errors HTTP200
code500/successfalse/message/result:{};success HTTP200 code200/successtrue.
Success messages are route-specific source text;missing update returns result
null,not NOT_FOUND. Malformed JSON stays400. All mutations and list(GET can move
money) are globally write-gated plus default-OFF admin feature/review and exact
catalog-owner admission;native admin/sub-admin/status/token-version fence is
required for writes and per-order financial work. Never forge a USER identity.

Normalizers preserve source reset-vs-patch semantics:PUT supplies all normalizer
defaults even when omitted. Category/product slug trim/lowercase ASCII slugify.
Product platform prices/GST/stock finite Number coercion;addons parseJson,tags/
IDs toArray;userIds retained only SPECIFIC_USERS. Banner nullable refs/dates.
Offer/coupon scope,IDs,discount,min/usage/priority optional-presence rules;coupon
code trim uppercase and consultant fields conditional. ALL_CONSULTANTS maps
NO_CONSULTANT in normalizer:source create validates enum and FAILS for that
value,while source findOneAndUpdate runs without validators and persists it.
Do NOT silently invent a valid replacement. Review source clamps rating1..5,
date defaultsnow,trimmed reviewerName/images. Unknown client fields never become
stored fields (schema/normalizer allowlist);usedCount/reservedCount/financial
fields are not writable. Create applies real schema defaults/required/min/enum;
updates cast types without enabling validators or incrementing public __v.
Unique slug/category+product and coupon code indexes cover soft-deleted rows too.
No runtime index creation. Atomic Mongo update/transactions serialize edits
with coupon claims;never overwrite usage/reservations from a stale read.

Multipart/form/JSON accepted. Category/banner single image only changes when
uploaded;product/review create uses uploaded images,ignores existingImages;
update combines existingImages+new uploads only when field exists or uploads
exist,otherwise preserves prior images. File precedence images||image and
prefix ecommerce/category|product|banner|review. No S3 call in a DB transaction.
Upload/new-key DB ambiguity produces durable media review,no blind object delete.
All ownership/auth/namespace checks happen before upload;creation ID remains
stable across known-abort transaction retries. Never retry unknown commit.

List defaults page1,limit10,createdAt descending;source parseInt/string boolean,
status optional,isDeletedfalse except orders. Search OR(title,code,slug,sku,
orderNo,eventType,screen) raw case-insensitive regex;product category filter and
service review product filter. Project source schema fields,hydrate defaults/
virtuals,then batched selected source population (including nested coupon
consultants and items.productId). Removed refs null or skipped in arrays. Orders
settle source share branches via correctly admin-authorized per-order Mongo TX
and return the updated full DTO;failure defers that order's settlement safely.
No order refund/cancel/status mutation is smuggled into generic status/delete.

Tracking source pipeline match/search,createdAt descending,group by userId or
device:,first/last/sum metadata,latestActivityAt descending,page,count. Group
event reads use group identity,not initial search;preserve that source behavior.
Selected user/product/order populations and latestEvent/events must remain.
Bounded page/offset/search/result/time limits explicitly return review/errors
rather than silent truncation;private credential/token fields and implementation
metadata are excluded. No historical data is deleted or automatically repaired.

Generate actual isolated source route/Joi/normalizer/schema cases and update
cast plans;synthetic DB/population/aggregation/media seams explicitly labelled.
Test all6 creates/updates/status/delete,reset/images/null/defaults,source coupon
enum defect,full populated lists/tracking pipeline,auth/gates/role/body identity,
version/revocation,unique/required write failure and transaction retry safety.
Real Mongo profile covers uniqueness,coupon concurrency/usage protection,
authority and order/list financial rollback. Whole default clean suite plus
explicit DB attempt;flags OFF;real TEST/provider/mobile/load/cutover still gates.

### Reader-review clarifications and release evidence

Exact new flags:ECOMMERCE_ADMIN_ENABLED=false and
ECOMMERCE_ADMIN_REVIEW_APPROVED=false;owner
VEDICMEET_OWNERSHIP_ECOMMERCE_ADMIN defaultsblank and must equal java exactly.
Existing global writes + reviewed orders/cart/checkout/wallet ownership are also
required. ADMIN and SUB_ADMIN use the same source route authority;frontend
rights alone do not establish a finer server permission matrix. No additional
unverified per-right RBAC is invented. Controller checks current native admin,
role,revocation/version;write/settlement TX fences native status,isDeleted and
token version again. Denied auth never selects body identity. Business denials
keep HTTP200/code500;Joi failures remain400;global OFF uses existing disabled
write envelope. Gates do not stop overlapping Node writers.

Known aborted transactions retry at most5 times against the same creation ID
and already-uploaded keys. Unknown commit results return explicit unknown error,
are not retried automatically and must be checked against native records before
client resubmission. Source catalog creation has no public request-idempotency
key;do NOT claim client retries of banners/offers/reviews are exactly-once.
Order share settlement uses the existing private financial version/generation,
ledger evidence and required notice transaction. Failed settlement is deferred
with an order-ID-only warning;the list still returns the native state. A later
eligible list read may retry it;this is not a new independent reconciliation
worker or permission for old-balance repair.

Bounds:page1/defaultlimit10;maxlimit500,offset10million,search256chars;
native find/count/aggregate maxTime5seconds. Tracking per-group history max10000
records;excess returns ECOMMERCE_TRACKING_HISTORY_REVIEW_REQUIRED,never a partial
success. Unsafe/unknown sort fields are rejected. These are protected differences
from source unbounded reads. Mongo regex semantics remain;time bounds do not
promise a CPU-free query. TEST explain/index and realistic workload evidence are
still required. Service writes/status/delete accept only the six catalog types.

Public field/virtual/default and source-selected reference mappings are pinned
in ecommerce-admin-models-735a12d.json and EcommerceAdminService.refs. Unknown
model fields and javaEcommerce implementation state do not enter DTOs. Recursive
credential/password/secret/token-key removal is a security difference for Mixed
tracking/actor data,not a claim of identical unrestricted raw projection. Tracking
events/populated refs preserve source lean semantics (no hydration defaults or
virtuals). Real Node/Mongo population equivalence remains an integration gate.

Media uses existing default-OFF MEDIA_UPLOAD_ENABLED and byte/pixel safeguards;
at most20 product/review uploads,one category/banner image. New keys/failure
context go to JAVA_MEDIA_RECONCILIATION,REVIEW_REQUIRED;no automated deletion is
authorized. If an upload times out before returning its key,the review can have
no key and requires S3 prefix/inventory inspection. Never call this orphan-free
or treat missing review persistence as successful compensation. No real S3 call
is made in local tests. The database namespace must be pre-provisioned/reviewed.

Evidence inventory:71 isolated actual Node cases include normal CRUD/status/delete,
nullable updates,images,source create validation defects,list/validation and
tracking pipeline. Synthetic storage/population/aggregate/media are labelled.
HTTP tests cover dispatch/auth/gates/envelopes;native Mongo profile must cover
indexes/rollback/usage/admin-money scopes and real aggregation. Acceptance of
source enum defect/reset-on-PUT/validator-free updates requires explicit TEST
contract/product review before enabling,not a new silent business rule.
Approvals still required from service owner,QA and finance/product for the
whole overlapping order concern. Local tests alone are NOT human sign-off.

Operational clarification:catalog creation error responses preserve source
result:{} and return NO public correlation identifier. Unique slug/code can
assist reference checks;banner/offer/review creates need manual native record,
time/input and media-reference investigation. No automatic resolver or
exactly-once client-create guarantee is implemented or claimed. Backend owner
and on-call must resolve unknown outcomes before resubmission;unresolved cases
remain a release/runbook risk,not permission to delete records or retry blindly.

Pagination uses the existing parseInt-like helper:positive numeric prefixes
accepted,nonpositive values clamp to1,malformed/overflow/over-limit return
INVALID_ORDER_PAGINATION. Known schema sort fields only;bad sort returns
INVALID_CATALOG_SORT;overlong search INVALID_CATALOG_SEARCH;history excess
ECOMMERCE_TRACKING_HISTORY_REVIEW_REQUIRED. These business failures keep HTTP200,
code500,result:{};untrusted Mongo timeouts use the generic redacted controller
failure. Private fields are not valid sort selectors. Source unrestricted
pagination/sort behavior is not claimed for malformed/adversarial input.

If durable media-review persistence fails,the original operation error still
fails with redacted HTTP200/code500 and a generic reconciliation warning;there
is no successful compensation claim or automatic object deletion. Backend/on-
call must inspect the configured S3 prefix/inventory and native image references,
record the verified disposition and close the review only after excluding live
references and ambiguous commits. No automated cleanup/closure API exists here.

Coexistence gate:backend/release owner must identify and stop/drain every
overlapping Node admin,checkout,history,shipping/webhook and worker writer,
reconcile pending commands/notices and opening evidence,then prove single-owner
TEST behavior before exact Java ownership is enabled. A flag,route inventory or
green mock suite is not evidence that Node has stopped. No coexistence/cutover
evidence was produced by this local pass;finance/product/QA approval remains
human-owned. Returning ownership requires the same drain/reconciliation review.

### Spec53 verification result —16 November2026

98 local tests added:71 actual isolated pinned Node/Joi/schema/cast cases,
17 safety and10 HTTP. Focused153 passed18:13:46 IST before3final guard checks;
final CLEAN10,451/365suites passed,0failures/errors/skips,545main/374default-test
files,4m10s,18:19:19 IST. No source/config/resource/fixture edits after clean
began18:15:06 IST. Evidence:maven-ecommerce-admin-final-20261116.log.
243-method datastore class compiled,but Docker setup failed before all methods,
0executed,1setup error,0skips,54.849s,18:21:04 IST. Twelve added native cases
remain unexecuted. Evidence:maven-ecommerce-admin-datastore-20261116.log.
The verification summary retains NOT_CERTIFIED;real contracts/providers/Mongo/
mobile/load/cutover and remaining full-scope implementation remain mandatory.

## 54. Store shipments, provider notices and mobile event submission

Source reverified:cached Node origin/production735a12d3,not a fetched/deployed
claim. Admin UI -> /admin/ecommerce/shiprocket/{create,assign-awb,pickup,sync}
-> EcommerceService -> ShiprocketService -> provider -> order/history -> source
commission effects. Provider -> /webhook/shiprocket -> token check -> order
lookup/status/cancellation -> coupon/commission/wallet/ledger. Mobile storefront
-> optionalAuthorization -> /v1/ecommerce/track -> ecommerce_events -> admin
tracking aggregation. No consultation Redis clocks or scheduled refunds change.

Java inventory:POST /v2/admin/ecommerce/shiprocket/create,assign-awb,pickup,sync;
POST /v2/webhook/shiprocket;POST /v2/v1/ecommerce/track. Admin success retains
code200/successtrue/route-specific message/result:full order;business failure
HTTP200/code500/result:{}. Create includes source selected userId population,
including its existing-shipment/no-force return. Admin body id||orderId and
optional force/courierId;force must not be silently ignored. Pickup/AWB require
stored shipment ID;sync requires AWB. No generic USER/admin spoofing.

Webhook source success HTTP200 {success:true,result:order};business errors
HTTP200 {success:false,message};bad token401 {success:false,message:'Unauthorized
webhook'}. Node accepts x-shiprocket-token,query.token,body.token;configured blank
secret currently permits unauthenticated money writes. Java requires explicit
nonblank token and constant-time validation (plus official header compatibility
if configured),never stores/logs token aliases,then independently verifies fresh
provider order/shipment/AWB/channel binding. Conflicting IDs,ambiguous matches,
unbound/expired proof do not move money. Provider authority is not a forged admin.

Source payload:order_id=orderNo||_id,UTC yyyy-MM-dd HH:mm:ss,pickup/channel config;
shipping name/address/city/pincode/state,India,email/phone fallbacks;digits-only
phone last10;items name/sku,units>=1,selling_price from linePayable||lineTotal||
finalPrice||price,discount=sum offer+coupon,tax=gstAmount;COD vs Prepaid,total||
payableAmount and configured dimensions/weight. Preserve source item formulas,
including line price used with quantity;no silent unit-price/business correction.
Config values must be explicit,not copied from secret-bearing legacy constants.

Source operation/state details:CREATE stores raw response/provider/order/channel
IDs,AWB,CONFIRMED/SHIPROCKET_ORDER_CREATED and one history entry. Existing shipment
returns unchanged unless force. PICKUP sets pickupScheduledAt,PACKED/PICKUP_SCHEDULED
and history,not source share settlement. AWB extracts nested response/data,uses
AWB_ASSIGNED fallback,applies mapping,then source share settlement. SYNC applies
tracking mapping/history/share. applyShipmentUpdate never resurrects CANCELLED
from a noncancel status;first shippedAt/deliveredAt preserved. History has source
schema defaults,raw/location/activity/event date and Mongoose array __v increment.
Reversal ledger text uses the pre-save native status,as in spec52.

Source status mapping includes delivered/out-for-delivery,shipped/transit/picked
up/hub,packed/pickup,Cancelled,RTO/returned and unknown->CONFIRMED. Source extraction
accepts payload||data||root and field aliases. Native tracking_data/shipment_track
and separate order-vs-shipment status-code domains need a documented adapter;
do not mix order5(cancelled) with shipment8(cancelled). Native envelope handling
is a transparent protocol correction,not a changed source settlement formula.
Raw provider statuses/codes with contradictory identity/state require review.

Durable native shipping commands retain operation/admin/reason,immutable order
binding hash,original provider identifiers,force generation,dispatch token,
bounded response/proof and recovery lease. One active command per order;stable
draft ID/optional request key across retries. Native order writes serialize
shipping admission with cancellation admission;no read-decide-write skew.
Unknown external POST is never blindly repeated. Recovery reads exact provider
order/shipments or bounded channel-order lookup,excluding prior identifiers for
unknown forced creation. Ambiguous/zero results remain pending or manual REVIEW,
not evidence of failure or authority to resubmit. Known undispatched auth failure
may reset READY. No network inside a Mongo transaction. Repeated explicit force
after completed work is a new source operation;do not revive refunded/cancelled
orders. Record protected differences rather than claiming dangerous source bugs.

Authenticated webhook notices are durably ingested before lookup/provider work;
deduplicate by bounded token-free canonical event identity. Unknown-order/in-flight
shipments can be resolved by the worker after attachment instead of losing a
notice because HTTP200 was already returned. Receipt/lease/binding fences and
fresh provider verification precede native status/financial work. Required
history/order/share/coupon/refund/ledger/receipt writes are one financial TX;
replay cannot recredit/refund. Already authoritative cancellations can complete
pending admin cancellation records without forging their original authority.

Cancellation policy issue explicitly raised with the user:source SYNC may mark
CANCELLED without refund;subsequent source webhook then skips wallet refund.
Mode must distinguish exact legacy-sync behavior from unified single atomic
wallet refund on every provider-confirmed cancellation. Await product choice;
no silent new money policy or activation. Existing source webhook cancellation
uses the shared guarded refund/coupon/share effects;prepaid gateways remain
refund pending,not automatic Razorpay/PhonePe/Paytm refunds. No automatic old-
balance repair. Approval for scheduled consultation refund is not reused here.

Mobile event endpoint preserves optional user/consultant auth and guest activity,
eventType||action||event,screen/product/cart/order IDs,metadata,device_id/header
and platform fallbacks,source timestamps/defaults and HTTP200 code200/400. Guest
body userId is not trusted as identity;authenticated native identity wins. Bound
payload size/depth,redact credential-like metadata and do not use guest events
as payment/booking authority. No FCM/send/payment side effects from tracking.

All new execution/review/worker/provider/webhook gates defaultOFF;exact owners
and existing reviewed whole-order ownership required. Pre-provision reviewed
command/receipt namespaces/indexes;no production DDL,secret loading or provider
account calls. Actual-source reference fixtures plus adverse controller/transport/
lease/race/financial tests;real Mongo/Docker profile attempted separately.
Full migration stays NOT_CERTIFIED until remaining full scope,real Node/mobile/
providers/Mongo/load/cutover and human financial approval are proved.

Protocol references checked16Nov2026 (documentation only):
https://apidocs.shiprocket.in/ ; https://apidocs-test.shiprocket.in/api/v1/ ;
https://apidocs-test.shiprocket.in/releases/2026-10/ ; official Shiprocket Postman
workspace documentation. Readability varies;no live account/sandbox contacted.

### Spec54 current implementation boundary (PARTIAL, not shipping completion)

Only the event-submission endpoint and pure shipment payload/status/extract/history
translations are implemented by this increment. The four shipping endpoints,
provider webhook/inbox, native protocol adapter, command/recovery worker and
cross-cancellation financial finalization described above remain unwired. The
pure source extractor intentionally does NOT pretend to support tracking_data;
numeric status values are not financial proof. Existing admin cancellation is
separate prior work. All new events gates defaultOFF, ownerblank.

Events require exact java ownership, enabled+review flags and global write gate;
existing native ecommerce_events and visible/nonpartial/nonsparse/nonunique indexes
{userId:1,createdAt:-1}, {eventType:1,createdAt:-1}, {productId:1,createdAt:-1}.
No application DDL. Guest body.userId is ignored; authenticated current native
user/consultant ID wins. Invalid/revoked/blocked/unsupported identity or optional
account-lookup error becomes guest, matching source optionalAuthorization
fallthrough. Events never authorize money or booking. Retain source Mongoose
minimize-empty-plain-object behavior rather than adding metadata:{} to all DTOs.

Protected compatibility bounds:64KiB serialized JSON UTF-8 bytes;metadata depth12,
2048 visited values;eventType128,screen512,cartItemId256,deviceId512,platform64
characters. Reject operator/dotted/NUL metadata keys,drop credential-like keys
recursively,redact unexpected storage/cast errors. This is not a guarantee that
free-text values are anonymous or contain no secrets. Retention, edge rate/size
limits, client allowlist and mobile failure handling need TEST/release review.
Source HTTP200/code200 or400 envelopes remain;edge/parser failures are separate.

Separate requests intentionally create separate analytics events. No automatic
ambiguous-insert replay, exactly-once/eventual delivery or nonblocking UX claim.
Optional-auth dependency failure stores guest activity rather than a forged user.
Activation requires real target evidence and approval, not just flags or mocks.
Scheduled cancellation's approved atomic refund is unchanged; the separate store
SYNC refund-trigger decision remains pending. See event/shipment-plan handover.

### Spec54 partial verification —16 November2026

98 local cases added:65 actual isolated Node/Mongoose comparisons,17event safety,
10event HTTP,6pure-shipment safety. Focused97 passed18:49:54 IST before one final
index guard. Final CLEAN10,549/369suites,0fail/error/skip,550main/378default-test
files,4m32s,18:55:13 IST. Source/config/resource/fixture freeze began18:50:38 IST.
Log:maven-ecommerce-events-final-20261116.log. First test syntax error corrected;
no behavioral test weakened. Source empty-object minimization was implemented
after actual source comparison,not normalized out of expected results.
247-method datastore class compiled,but Docker setup failed before all methods:
0executed,1setup error,0skips,35.426s,18:56:17 IST. Four native event cases remain
UNEXECUTED. Log:maven-ecommerce-events-datastore-20261116.log. Static741Java/
785Node,415immutablefiles,69/69consultation presence,52heuristic unmatched;not
behavioral-parity percentages. Legacy Node/payment-service/both mobiles tracked/
staged checks0. DefaultgatesOFF/ownersblank. No live verification or human signoff;
full objective and remaining shipping work stay open,NOT_CERTIFIED.

## 55. Admin shipment execution and durable recovery

Implement all four source admin POST flows under `/v2/admin/ecommerce/shiprocket/`:
create,assign-awb,pickup,sync. Body id||orderId,source truthy force,courierId;
optional Idempotency-Key is additive and never replaces authenticated authority.
Current native admin/sub-admin,status,deleted/token-version fencing;no forged user.
Source success messages and HTTP200/code500 failures remain. Create retains selected
user population even on its existing-shipment/no-force return. No blanket CRUD
status write or client-provided provider identity is accepted.

Persist one active command pointer on the native order with a native-order version
CAS and a durable command row. Cancellation admission/dispatch/finalization writes
the SAME order and rejects active shipment work;shipment admission rejects pending
cancellation. This prevents cross-collection write skew. Command stores immutable
order binding,input,original provider IDs,dispatch token,attempts,lease and phase.
HTTP duplicate active work reuses the original command;conflicting work stays pending.
Optional keyed retries reuse a completed command;unkeyed new source operations
remain new operations. Explicit force is retained,but cannot revive a cancelled or
already-refunded order. Node/Java writer coexistence is not safe without handoff.

State:READY->DISPATCHING->UNKNOWN or VERIFIED->COMPLETED;ambiguous evidence->REVIEW.
Lease/token/binding fences are checked in every transaction. External HTTP NEVER
runs inside Mongo transactions. Auth/config failures before a mutation can return
READY;unknown POST outcome may only be reconciled through authenticated GETs,
never by another blind POST. Persist sanitized acknowledgement/candidate IDs before
verification;unknown CREATE uses bounded exact channel-order lookup,not first-row
selection,and forced creation excludes prior IDs. Fresh proof binds parent order,
merchant/channel reference,shipment and AWB. Pickup acknowledgement alone is not
proof. Distinguish order and shipment numeric status domains;unknown/contradictory
provider responses cannot move balances. No secrets/raw transport errors persisted.

Source CREATE and PICKUP append their exact histories and do not settle consultant
share. AWB and SYNC apply status/history and source share transitions atomically
with the command and native order. Native version plus source __v are preserved.
SYNC cancellation mode must be explicit:LEGACY_SYNC retains Node's no-wallet-refund
path;ATOMIC_ALL uses one guarded source-style provider cancellation/refund/coupon/
share transaction. Default blank refuses activation until product/finance reviews
the separate store trigger. Scheduled consultation refund approval is unrelated.
The provider-authorized cancellation helper is package-only under an existing
Mongo transaction;no public fake-admin permission or automatic old-balance repair.

All shipping execution/review/worker gates OFF,exact shipping ownerblank,existing
whole-order ownership/review required. Shiprocket provider separatelyOFF/configblank.
Review/provision native command namespace/recovery indexes on TEST only;no automatic
DDL. Test actual isolated Node routes/service/schema with synthetic provider/DB seams,
all operation state transitions,unknown POST recovery/force,proof identity/staleness,
authority and lease loss,cancellation races,financial rollback and native Mongo.
Local passing tests do not certify real provider/TEST/Mongo/mobile/load/cutover.
Provider webhook/inbox remains the next coupled concern,not completed by these APIs.

### Spec55 verified implementation/protected differences —16 November2026

Four admin routes and the durable command/recovery worker are now connected in
Java,not only pure transformations. Root authority is current native admin/sub-
admin;provider confirmation has separate parent/child/merchant/account/AWB binding.
Multiple children,unconfirmed parent cancellation or unknown/contradictory state
require review. Source unsafe forced resurrection/mutation of cancelled orders
and unknown-state confirmation are explicit protected reference cases. No public
request proof or fake USER/admin privilege. Applicable final money/order/history/
command writes are atomic;admission/acknowledgement/leases commit separately.

Actual Mongoose save middleware revealed child createdAt/updatedAt timestamps;
shipping and admin cancellation native persistence now stamp NEW history entries
only. The cancellation reference generator also executes actual save hooks rather
than a hand-written save plan. Source create AWB field semantics were restored
after comparison found extra verification-only data in Java. Synthetic no-change
save existence reads were completed in the reference port;no live DB was used.

129new local cases:32actual isolated source,36provider protocol,28state/retry,
25safety,8HTTP. Focused168(including40existing cancellation checks) passed19:44:49
before the final deadline guard. Final CLEAN10,678/374suites,0fail/error/skip,
557main/384default-test files,4m30s,19:50:32 IST. No source/config/resource/fixture
edits after clean began19:45:59 IST. Evidence:maven-ecommerce-shipping-final-20261116.log.
259-method datastore class compiled,but Docker setup failed before all methods:
0executed,1setup error,0skips,36.219s,19:53:07 IST. Twelve new native methods remain
UNEXECUTED. Log:maven-ecommerce-shipping-datastore-20261116.log. Static745Java/
785Node,415immutablefiles,69/69consultation presence,48heuristic unmatched;not
behavioral-parity percentages. Four legacy repositories' tracked/staged checks0.

Defaults remainOFF/ownersblank,shipping-refund-mode BLANK/unapproved. Scheduled
refund approval is separate. SourceWebhook/inbox and controlled recovery-only/
quiesce rollback remain unfinished;full implementation,actual Mongo/providers/
Node/mobile/load/ownership/cutover and human review gates stay open,NOT_CERTIFIED.

## 56. Shipping webhook inbox and controlled drain

Provider -> POST `/v2/webhook/shiprocket` (legacy path) or `/v2/webhook/delivery-events`
(provider-compatible alias) -> nonblank constant-time token validation -> sanitized,
bounded durable notice -> unique native-order lookup/lease -> independent fresh
provider read -> transactional status/history/share/coupon/refund + receipt.
Source success is HTTP200 {success:true,result:order};business error HTTP200
{success:false,message};bad token401 {success:false,message:'Unauthorized webhook'}.
Disabled/config/ingestion-storage failure returns protected503,not a false durable
acknowledgement. Provider retry policy is NOT assumed from that status.

Accept source x-shiprocket-token/query.token/body.token and official x-api-key.
All supplied nonblank credentials must match;blank config refuses activation.
Require reviewed key ID and >=32 UTF-8 token bytes;never persist/log credentials,
query token or their digest. Store auth kind/key ID only. Hash canonical sanitized
body for deduplication.64KiB/depth/node bounds. Every supplied recognized ID must
bind the SAME native order/fresh provider proof;do not keep Node's unsafe OR-first
match. Include official sr_order_id vs merchant order_id and account channel_id.
Unknown/in-flight order stays durable pending;ambiguous IDs require review.

Notices serialize on the same private native-order pointer/version as admin
shipping/cancellation. Fresh dispatch or live lease cannot be stolen. Expired
non-force dispatched/review work may be parked under the notice,with its original
authority and outcome retained,then completed if fulfilled/obsolete or restored
UNKNOWN for read recovery. READY work is not silently discarded. Forced/unbound
legacy work needs review. No provider HTTP inside Mongo transactions. Late/lost
claims cannot finalize or release another owner. Notice and financial completion
are atomic;remote proof is freshly bound,not inferred from callback status alone.

Webhook cancellation retains source's own single wallet refund branch for NEW
cancellations,independent of the unresolved SYNC-mode choice. Already-cancelled
missing-refund evidence is review,not automatic historical repair. A matching
pending admin cancellation can be completed by provider authority without forging
an admin;noncancel advanced states park contradictory cancellation work. Preserve
source pre-save reversal text and Mongoose child save timestamps. SQL-style source
event dates are interpreted in the pinned Node runtime's UTC,not silently in IST.

Separate admin admission and external-dispatch controls defaultOFF. Quiesce closes
new HTTP admission and excludes READY from recovery claims while retaining GET/
verification/finalization for already-dispatched commands and notices. Undispatched
READY work may be retired only under native admin authority and a transaction;
anything with a dispatch marker requires reconciliation,not guessed retirement.
Callback duplicate HTTP claims must obey the same nextAttemptAt backoff as the
worker,not exhaust the recovery budget via rapid redelivery. A refunded but
noncancelled native row requires review rather than new shipment state/credit.
Flags are instance-local,not instant fleet revocation:drain/upgrade all replicas,
retain uncertainty and do not return Node ownership before reconciliation.

All webhook/review/worker/global write/exact-owner gates remainOFF/blank. Whole-order
ownership and reviewed namespaces/indexes required,no production DDL/secret loading.
Verify actual source handler/service/save-hook contracts,token aliases/redaction,
early/replayed/conflicting notices,park/restore,lease loss,financial rollback and
drain behavior. Real Mongo/provider/Node/mobile/load/cutover evidence remains a gate.
Official protocol reference:https://apidocs-test.shiprocket.in/guides/webhooks/ .

Section56 verification:130new local tests,26actual isolated Node/Mongoose-save
comparisons. Final second CLEAN10,808passed/380suites,0fail/error/skip,563main/
391test files,20:39:08 IST16Nov2026. No source/config/resource/tool edits after
clean began20:35:15 IST.270-method native profile compiled,Docker setup failed
before methods,0executed/1setup error/0skip,20:39:52 IST. No transaction/provider
proof is inferred. See shipping-webhook handover and verification-summary.json;
all gatesOFF/ownersblank,full migration NOT_CERTIFIED,production unchanged.

## 57. Booking commit authority and expired-lock/write-skew protection

Source remains cached production735a12d3,user/session.js `/book`;mobile dual
mounts,request/response,pricing snapshots and delayed offer consumption remain
unchanged. Verified Java defect:SessionBookingService acquired two120-second
leases before chat HTTP,but MongoSessionBookingStore.persist received neither
token and only read active waitlists before inserting. Expired/replaced/deleted
claims therefore did not prevent an old request committing. A Mongo annotation
without a shared claim WRITE is not protection from snapshot-isolation write skew.

Capture a private server-only commit authority BEFORE external chat work,after
pricing/FCM normalization. Bind original user/consultant lease keys+tokens,party
IDs,and the wallet/subscription/consultant-rate/live-mode/boost inputs used to
build the waitlist. Do not accept authority from HTTP input or expose/persist its
tokens in waitlist/DTO/logs. Native commit requires an actual Spring Mongo TX;
touch BOTH matching unexpired claims in that transaction before mutable reads,
slot/wallet/ledger/waitlist/outbox writes. A replaced/expired claim fails closed.
Reclaimer/release races then conflict on the same native documents;token-scoped
release cannot delete a replacement holder. Keep short leases,not an arbitrary
longer timeout or Redis billing-clock change.

Within that snapshot re-read current active/nondeleted user and approved active
consultant,relationship block and active waitlist/queue. Compare bound booking
inputs,not unrelated FCM/profile-update metadata;changed wallet/rate/live flags
require a safe retry,not silently repriced persisted data. Preserve the source
price/offer/coupon snapshot and DO NOT consume offers at booking. Add
partially_accepted to both active-user and active-queue checks as an explicit
protected source difference:the source omits it despite supporting that state.
Scheduled slot,wallet debit,ledger and all booking outbox writes remain one TX;
no refund formula,calendar/order-number format or call-opening protocol change.

Only known aborted Mongo transactions may retry,using the SAME waitlist ID,
authority and outbox IDs;re-check lease time each attempt. Unknown commit outcome
must not blindly replay a new booking or report success;return a safe pending-
verification error. External chat thread creation remains outside the transaction;
failed/stale/uncertain bookings can leave a chat thread and it must not be guessed
deleted/replayed. This increment does not claim cross-provider exactly-once or
cover every other waitlist writer merely because `/book` is fenced.

SESSION_BOOKING_ENABLED remainsfalse;add separate defaultfalse
SESSION_BOOKING_REVIEW_APPROVED. Service/startup require both,global writes and
exact VEDICMEET_OWNERSHIP_CALL=java. Enabled startup verifies reviewed namespaces,
including java_booking_claims,whose shared fixed/query idempotency records must
NOT be expired by a TTL index. No auto-DDL. Gateway-only per-request routing does
not prove whole-consultation owner exclusivity;drain Node/old Java booking and
call writers before TEST activation/rollback. No production/legacy/mobile/Git
writes. Confirm normal/scheduled DTOs,lease replacement/deadline/release,blocked/
deleted/changed-party guards,partial state,known-abort/unknown-commit behavior,
native concurrent admissions and rollback with actual Mongo when Docker exists.

Pinned Node FCM normalization also revealed Java converted numeric/object token
values into strings and could leave dirty arrays unpersisted. Match source string-
only/nonblank filtering,JS trim whitespace,deduplication,newest-token-last/latest3
semantics. Preserve valid token bytes. Normalization still occurs before booking
TX as in the source;it is not claimed atomic with a later rejected booking. A
no-change normalization may avoid Node's redundant write. Actual extracted Node
block fixtures assert outcome parity,not whole-route/provider/transaction parity.
Best-effort token-scoped release attempts BOTH locks and must not mask the primary
booking outcome. If cleanup fails,the original short lease expiry still applies.

Section57 verification: FINAL CLEAN **10,894 tests passed/385suites**,zero
failures/errors/skips;565main/397default-test files compiled. BUILD SUCCESS,
3m45s,21:11:43 IST16Nov2026. No source/config/resource/fixture/tool edits after
clean began21:07:57 IST.86added local cases include25actual extracted-Node FCM
outcomes and5actual-Spring/mock-driver session-binding checks. Separate282-method
datastore class compiled;Docker setup failed before any method,0executed/1setup
error/0skip,25.411s,21:15:03 IST.12new native cases remain unexecuted. Static
747Java/785Node declarations,415immutable files,69/69consultation presence do not
prove parity. See booking-commit handover and verification-summary.json for logs,
protected differences,retention/owner/review gates and remaining limits. Approved
single scheduled cancellation refund is unchanged;production/legacy/Git untouched.
All execution defaults remainOFF,full migration NOT_CERTIFIED / NO-GO.

## 58. Atomic booking intake staging and non-replayable chat append

Pinned app production735a12d3 destructures raw `form` separately from booking
controls,stores an account-phone-enriched request_form,but sends RAW form to
chat. Pinned chat production367678b2 `/feed-first-message-form` allocates a fresh
sequence and inserts a new HTML message on EVERY request;no idempotency key.
Java's inline post-commit append plus fallback enqueue had a process-loss gap
and forwarded the server-enriched phone. Correct the confirmed deviations.

Capture raw form defensively in private booking authority before thread HTTP.
Stage version1 BOOKING_CHAT_FORM in the SAME Mongo transaction as waitlist,
scheduled debit/slot/ledger and existing call/post jobs. No inline append or
separate fallback enqueue. Preserve public DTOs and enriched waitlist intake.
Consumer must use fresh claimed native payload and exact waitlist/actors/thread/
form/hash/version,not stale job snapshots. Persist a claim+payload-fenced atomic
DISPATCHING marker BEFORE HTTP,OUTSIDE any database transaction. Only exact
success:true plus valid saved-message ObjectId proves ACKED;redact duplicate raw
form after ACK while retaining receipt/hash. ACK recovery must not POST again.
Any uncertain send/response/ack,legacy job or changed authority is review,not a
blind retry or fake completion. No direct writes to chat data or legacy changes.

BOOKING_CHAT_FORM_DELIVERY_ENABLED defaultsfalse;require booking review,global
writes and exact whole-call owner. Booking admission requires delivery enabled,
but admission may stop while committed delivery drains. Pausing must not exhaust
retry budgets. Startup checks existing namespaces and no TTL on shared outbox;
no auto-DDL. Review privacy/retention and exact evidence before TEST activation.
No provider/form/phone bodies in worker diagnostics. Unknown dispatch can mean a
process stopped before sending as well as an unacknowledged save. Safe automatic
redelivery requires a coordinated receiver-idempotency/read-proof contract not
present in Node;do not invent it or silently reproduce duplicate messages.

Delivery becomes eventual;existing independent call initiation is not blocked by
this job. Prior Node inline ordering/mobile presentation and other thread-creation
uncertainty remain explicit release-review gaps. Scheduled atomic refund,Redis
clocks and price logic unchanged. See booking-intake handover for verification,
rollback and limits. Full migration is not certified by this increment.

Section58 verification: FINAL CLEAN **10,956 passed/387suites**,zero failures/
errors/skips;566main/399default-test files,3m26s,21:39:58 IST16Nov2026. Source/
config/resource/fixture/tool freeze held after21:36:31 IST.62added local cases
include8actual-Node raw-form comparisons and4real Java/synthetic loopback HTTP
cases. Synthetic chat-handler observations do not prove native save/numerology.
First focus found malformed dispatch receipt acceptance; implementation fixed,
tests retained.289-method native class compiled; Docker setup failed before any
method:0executed/1setup error/0skip,20.133s,21:40:44 IST. Seven new native methods
remain UNEXECUTED. Static747Java/785Node/415files/69of69consultation presence is
not parity. See booking-intake handover/current verification JSON. All defaults
OFF/ownersblank,approved scheduled refund unchanged,production/legacy/Git untouched.
Full migration remains NOT_CERTIFIED / NO-GO.

## 59. Intake HTTP-return ordering before call initiation

New booking transactions also register a binding/hash-only durable origin under
BOOKING_INTAKE:<waitlistId> in java_booking_claims. No raw form/phone,token or TTL.
New work declares that policy; missing origin or missing all outbox work cannot be
mistaken for a different origin. Retain these receipts across outbox cleanup and
review the existing no-TTL shared-claims policy. No auto-DDL or public field added.

Cached production735a12d3 awaits `/feed-first-message-form` BEFORE responding and
before its detached initiation branch. It does NOT inspect _firstMessageResponse.
Thus HTTP fulfillment (including success:false/non-object body) and confirmed form
delivery are DIFFERENT facts. Preserve that behavior without replaying an append.
ChatServerClient intake-only POST treats fulfilled2xx non-object/malformed bodies
as an empty map;other client operations remain strict. Non2xx/transport rejection
still throws. Persist a claim-bound httpReturned/httpReturnedAt marker BEFORE form
ACK validation. A negative response may require intake review AND release call
ordering. No HTTP receipt may claim a saved message or authorize repeat delivery.

BookingIntakeOrder validates tracked form/call/post jobs, native waitlist/actors/
thread, version/hash, canonical dispatch and time evidence. Exact prior saved-
message ACK is accepted as proof of prior2xx. Missing/foreign/corrupt evidence is
review,not a missing-message guess. Pending work defers2seconds without consuming
attempt budget; exactly120seconds since original intake creation becomes explicit
review,not infinite wait, cancellation, wallet movement or a new ringing clock.
This operational bound is not a claim of tested capacity/SLO. Other origins with
NONE of these booking jobs retain their own protocol; deleting all private work
is not an authorized migration/recovery procedure.

All lifecycle origins check intake before party/reachability/opening effects.
Opening preparation AND admission repeat proof inside Mongo transactions and
WRITE-fence the exact source intake payload/receipt, preventing stale-read-only
authorization. Booking's CALL_INITIATE uses a fresh claim payload and fenced
completion. Outbox and next-user timer workers defer expected waits; timer deferral
must not alter dueAt/revision/generation or any Redis billing key. Failed/expired
evidence is retained with safe review codes,not raw intake/provider diagnostics.

Keep all existing execution/review/exact-owner gates defaultOFF;no new opt-out.
No receiver,Node,mobile,Git or production changes. Do not reset/replay unknown form
work. Real Node/mobile/DB/provider/load/restore/cutover and human review remain
required; full migration is not certified by isolated tests.

Section59 verification: final CLEAN **11,031 passed/390suites**,zero failures/
errors/skips;567main/402default-test files,3m44s,22:10:47 IST16Nov2026. Freeze
held after22:06:59 IST.75new cases include11extracted-Node await versus actual
Java/synthetic HTTP+lifecycle observations, not a running whole-service diff.
Nine new native cases compiled in a298-method class but NONE executed: Docker
setup failed,1setup error/0skips,30.805s,22:11:40 IST. Static747Java/785Node/
415files/69of69presence is not parity. See intake-call-order handover/current
verification JSON. Default gatesOFF/ownersblank; no legacy/Git/production change.
Earlier Java response timing and scheduled/PSTN opening-mode paths still need
source/composed-path fixes. Full migration NOT_CERTIFIED / NO-GO.

## 60. Scheduled and Exotel opening-mode authority — 16 November 2026

Source: cached app origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
user/session.js booking-mode expression and call.js initiateCall/open payloads/
post-call pending-session branch. No fetch or deployed-version claim. Screens:
booking/queued consultation -> booking or continuation -> lifecycle guard ->
opening preparation transaction -> private outbox -> admission transaction -> Redis/pending cache -> FCM/
VoIP or Exotel. Stored waitlist mode is NOT always the initiation/wire mode.

Confirmed defects: Java rejected `session` supplied by its scheduled continuation;
audio/Exotel bookings store chat but preparation required exact audio equality;
pending scheduled continuation used user callBy instead of Node system callBy.
Do not solve by globally normalizing all modes to chat or by changing billing.

Required behavior: scheduled continuation retains initiation AND wire mode=session and callBy=system
(neither participant auto-accepts); it requires a scheduled used_for=session row,
stored chat, app courier. Exotel audio preserves request mode=audio, provider
courier=exotel and wire mode=chat; stored chat requires explicit exotel metadata.
Historical stored audio may still use Exotel when its metadata is absent/exotel;
contradictory courier metadata must fail closed. Ordinary app modes still match
stored mode and cannot silently consume an Exotel row. Invalid PSTN phones keep
the existing explicit review policy, not a claimed VoIP fallback. No new flag.

Bind stored/requested/courier values into the private parent snapshot and fence
them in preparation and admission Mongo writes. Use preparation policy v3 instead of v2 so
old receipts missing mode evidence require review, not automatic upgrade/replay.
Reject mutations between preparation/admission/effect checkpoints. Preserve the
existing same-attempt recovery, 4h runtime expiry, source 60s app/30s initial PSTN
missed timer, callback-owned later timer, prices, prepaid settlement/refunds and
booking-intake barrier. The scheduled rejoin watchdog is a separate protocol.

Verification plan: isolated extraction of pinned Node mode/payload expressions;
composed Java continuation/lifecycle/open/preparation/admission/pending/timer/
delivery tests with synthetic datastores and mocked transports; malformed/binding/
changed-mode/claim-loss cases; native Mongo transaction/Redis tests when Docker
is available. Then immutable-source CLEAN full suite and separate native gate.
Local mocks/source fragments do NOT prove real Mongo/Redis/provider/mobile parity.
All execution/review gates stay OFF, owners blank; full migration NOT_CERTIFIED.

Receipt upgrade/rollback: v3 refuses v2 receipts; v2 refuses v3 work. Drain
staged/active work with its version-compatible consumers before changing fleet
ownership. Unknown provider work stays with its original attempt and owner until
reconciled; no approved generic receipt conversion/review-resolution tool exists.
Do not delete receipts, reset Redis, or restart the ring to bypass this boundary.
See OWNERSHIP_AND_FLAGS section15 for named gate/rollout constraints. Existing
MIGRATION_WRITES_ENABLED, CALL_EXECUTION_ENABLED, SESSION_BOOKING_ENABLED,
SESSION_BOOKING_REVIEW_APPROVED, BOOKING_CHAT_FORM_DELIVERY_ENABLED and independent
socket/FCM/PSTN/timer/outbox review/runtime switches remain OFF, with call/related
owner selectors blank. The existing payout owner defaultsnode, unchanged; this
statement does not mean every owner in application.yml is blank.

Section60 verification: FINAL CLEAN11,085passed/391suites,0failures/errors/skips,
568main/403test files;3m43s,22:33:29 IST16Nov2026. Freeze held after22:29:42 IST.
54new local cases comprise39composed/adversarial (including15isolated Node mode
observations) and15scheduled payload goldens. Focus356passed. Native304-method
class compiled;Docker setup failed before methods:0executed/1setup error/0skips,
30.679s,22:34:31 IST;all six new native methods unexecuted. Static747Java/785Node,
415files,69of69consultation presence and47heuristic unmatched routes are not
functional parity. All five legacy tracked/staged diff checks0; no Git or
production mutation. See opening-mode handover/current JSON. Full NO-GO.

## 61. Booking HTTP response waits for intake —16 November2026

Source: cached origin/production735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
rest-apis/modules/user/session.js /book. The request-form and quick-connect mobile
screens await this route and branch on success/message/data and the ready flag.
Node commits booking (and scheduled debit), awaits feed-first-message-form HTTP,
then res.json success and launches its detached call continuation. It ignores the
HTTP response body; rejected HTTP/transport reaches the generic HTTP200 business
error with success=false,message=Internal server error,code=500,error=<message>.
Neither that failure nor a lost response reverses an already committed booking.

Before this increment, Java domain booking already committed intake work durably
but its HTTP controller returned before that work ran. Add a controller response barrier,
not another unrecorded POST or another booking transaction. Outside every Mongo
transaction and after booking leases release, inspect the persisted row, exact
intake/origin/related job binding and prior HTTP-return receipt. A valid returned
2xx HTTP, including an unusable/success:false body, permits the unchanged success
envelope while saved-message delivery may remain REVIEW. No return evidence means
no booking-success response. Require the same default-off consumer/write/review/
exact Java owner gates; no new opt-out or live activation.

Foreground may atomically claim ONLY its own fresh due Java BOOKING_CHAT_FORM
record (exact payload/creation and actor binding), never broad claimNextDue,
another actor's job or an active/stale RUNNING lease. Deliver with the existing
durable pre-send protocol; mark completion/review with its exact claim token.
If a worker owns it, observe boundedly without stealing, resetting or redelivering.
Use monotonic20s contention wait with bounded polling; the existing chat client
already has15s request timeout. These are operational limits requiring TEST
capacity review, not a claim of exact Node timing or a tested100-user SLO. The
polling budget is checked between operations; blocking Mongo calls and the chat
client timeout are separate. Do not claim a hard20s overall controller deadline.

Keep Node's generic HTTP200 failure envelope for post-commit intake failure;
redact its diagnostic error to CHAT_SERVER_CALL_FAILED instead of forwarding
arbitrary provider/DB text. This explicit security difference does not change
mobile success/message/data behavior, but must be included in contract review.
Do not claim a saved message from HTTP2xx, refund/debit again, cancel a live call,
create new timers, clear unknown append evidence, or discard committed jobs.
Other pre-commit validation remains unchanged. Tracing found the existing Java
offlineHTTP400/null-data assertion was wrong: pinned Node res.json returnsHTTP200
with success=false,message,code400,error=message and no data. Correct that mapping
and the accidental double-space message typo; compare to the actual extracted
source branch, not the old Java golden. Java still rejects before orphan booking
insertion, an existing documented safety difference from Node.

Tests: pinned Node await/success/error expressions with controlled promises;
actual Java controller/MVC and loopback HTTP with held/rejected/false/unusable
responses; targeted claims versus background workers; corrupt/missing receipts,
foreign users, claim loss, timeout/interruption and review; no repeat append or
duplicate booking/debit; native claims/transactions when Docker is available.
Then CLEAN full local suite and separate native profile. No code/fixture/tool
edits during Maven. Gate/legacy/Git/production boundaries stay unchanged.

Separate remaining timing boundary: current call guard proves intake HTTP return,
not completion of servlet response serialization/flush. This increment must NOT
claim exact Node response-before-detached-call ordering or receipt delivery to a
mobile device. Whole-runtime/mobile/Node/provider/load/restore/financial review
and any response-release protocol remain release gates. Full NOT_CERTIFIED.

Section61 verification: FINAL CLEAN11,141passed/393suites,0failures/errors/skips,
569main/405default-test files,3m46s,22:58:29 IST16Nov2026. Source/config/resource/
fixture/tool freeze held after22:54:39 IST.56new local cases include33policy/
service and23source-expression/Java MVC/loopback cases; booking/auth storage is
mocked in the wire suite, so this is NOT a native whole-booking E2E diff. Initial
focus491/one mutable-receipt alias failure; detach production snapshots, retain
assertion and add native validator test. Focus493passed. Native314-method class
compiled but Docker setup failed before any method:0executed/1error/0skip,
30.653s,22:59:25 IST. Ten new native methods unexecuted. Read-only local Docker
checks found installed client but absent engine pipe. No host configuration or
production connection changes. Static747Java/785Node/415files/69of69presence/
47heuristic unmatched is not behavioral parity; five legacy tracked/staged diffs0.
See booking-http-response handover/current JSON; full migration NO-GO.

## 62. Booking response-end-before-own-call publication —16–17 November2026

Pinned Node735a12d3 /book calls res.json(success) BEFORE starting its detached
initiation. This is a server serialization/write boundary, NOT a mobile ACK.
Spec61 waits for chat2xx but permits the booking CALL_INITIATE worker to race
response conversion. Fix the booking-originated job, not every independent queue/
consultant/retry call origin. Existing intake-before-call authority remains.

In the booking Mongo TX, durable origin receives a server-generated response ID,
policy and planned-call binding. Only a planned initial CALL_INITIATE carrying
that policy starts HELD; existing intake/post jobs remain unchanged. Scheduled/
queued bookings without their own initial call have no publication job. No public
waitlist fields, TTL, price/ledger/slot changes or client-supplied release flags.

Controller prepares an opaque server-only ticket AFTER intake proof. Successful
instant booking is represented as a Map envelope with identical public JSON and
private non-entry ticket. A dedicated converter delegates to the configured
Jackson converter, explicitly closes the output stream (server response end), and
publishes only AFTER serialization+flush+close return. Flush alone leaves chunked
HTTP framing unfinished and is NOT sufficient. Serialization/write/flush/close
failure cannot release it. No alternate response bytes
or money repair after a publication error: log a safe code and retain original
authority. Reject unsupported streaming rather than publish when setBody only
registers a deferred callback. Ordinary converters/routes stay unchanged.

Publication is one Mongo transaction: original origin ID/actors/thread/form hash/
policy/response ID and exact call payload/creation must agree; revalidate intake
proof and write-fence it; write a serialized-response receipt and HELD->PENDING
atomically. Retry observes the SAME receipt, not a fresh call/timestamp/clock.
The private field serializedAt is sampled after successful stream close inside
publication; it is neither device-receipt time nor a billing/ringing clock.
The booking call consumer independently verifies published authority from current
origin and current claimed payload before lifecycle effects, even if someone
incorrectly exposes new HELD work as PENDING. Old unversioned jobs retain their
existing protocol; no automatic conversion or publication of old uncertain work.

Use existing review/write/delivery/exact-owner gates, independent of new booking
admission so committed work can drain. Defaults stayOFF/call-ownerblank; payout
ownernode unchanged. After-process-stop missing response proof stays HELD/review;
do not infer remote success or require device ACK. Stop admission before rollback,
retain compatible consumers and original receipt/owner, reconcile unknown work
before handoff; old API binaries cannot publish new held jobs. No generic operator
repair tool or fleet drain is claimed. No Node/Git/production changes.

Test source ordering via isolated pinned res.json/continuation expressions;
real MVC/configured converter/held or failing output against modeled stores;
transactional origin/job binding, corruption/replay/worker bypass, privacy,
scheduled/queued and old jobs, native rollback/concurrency when Docker exists.
Run CLEAN full suite under source freeze and separate native gate. No local
fixture/static count can certify whole-service/provider/mobile/load parity.

Publication recovery distinctions: confirmed PUBLISHED+matching receipt can
resume/verify the same call, with no new serialization time. An unknown Mongo
commit may have committed BOTH origin receipt and runnable job, or NEITHER;
observe authoritative state and never rewrite a mixed/corrupt state. In-process
retry may reuse the same still-held server ticket ONLY AFTER known successful
serialization, flush AND stream close/server-end; a failed or unknown close is
not eligible. No automatic retry/reconstruction is implemented. After restart, an
AWAITING_HTTP_RESPONSE+HELD record with no receipt cannot prove the earlier
write, even if the mobile actually received bytes. It stays held for review.
There is no separate literal REVIEW state transition or generic repair tool.

Legacy compatibility requires absence of publication markers in BOTH current
origin and current claimed payload. Any surviving responsePolicy/responseId/
responseState requires full validation; partial/corrupt markers cannot opt out.
Deleting all origin AND job markers is not an authorized cleanup/migration and
cannot be forensically certified by absence. Preserve this durable authority.
Compatible consumers drain proven runnable work, not every committed record.
Unresolved HELD/unknown work prevents declaring the family drained or handing its
ownership away; reconcile/retire it with approved evidence/procedure first.

Real local Tomcat10.1.30/MVC/HTTP1.1 regression deliberately blocks mocked
publication. With flush-only production code the client timed out waiting for
the complete body (red run08:03:27 IST17Nov); the test is retained while the
implementation closes the booking stream before publication. This is a real
servlet/framing test with MODELED publication, not real Mongo/Redis/auth/provider
or production proxy/compression/HTTP2 proof. It does not require a device ACK.

The full app-context test also caught Spring Data prepending its projecting
Jackson writer ahead of the ordinary WebMvcConfigurer registration. A late
SmartInitializingSingleton installer reorders the SAME shared converter list
before lifecycle startup; tests retain first-writer selection and transactional
proxy checks. Ordinary response writers remain unchanged. Partial focused green
results are not a final CLEAN suite or full migration sign-off.

Final executed evidence17Nov2026: fresh CLEAN11,199passed/397suites,
0fail/error/skip,BUILD SUCCESS3m14s,08:16:06 IST;574main/409default-test files.
No implementation/config/resource/fixture/tool/pom edit after08:12:50.627 IST.
58net added local cases (55in four new classes+3context assertions). First full
run's10web-slice setup errors were fixed by mocking its new service dependency;
no production optional dependency or contract-assertion weakening. Ordinary
responses must have no publication interaction. Focused30passed before CLEAN.

Native324-method class compiled;Docker failed setup before any methods:
0executed/1setup error/0skips,22.546s,08:16:46 IST. Ten new native methods remain
UNEXECUTED. Static747/785/415files/69of69consultation presence/47heuristic unmatched
is not parity. Five legacy tracked/staged diffs0. Source gatesOFF/call-ownerblank,
existing payout ownernode unchanged. See booking-response-publication handover/
verification-summary.json and actual logs; full migration NOT_CERTIFIED/NO-GO.

## 63. OTA bundle and theme route family —17 November2026

Source: cached production735a12d3,rest-apis/modules/app-updates.js (14routes),
utils/classes/bundle-storage.js and cache.js. Java previously implemented ONLY
GET /updates/manifest.json;13routes absent. API maps /api/updates/* -> /v2/updates/*.
Flow: app update/theme client or release operator -> HTTP -> OTA service -> local
update-bundles directory and optional S3 -> Redis JSON cache. No Mongo models,
wallet/ledger, call timers, notifications or background jobs belong to this flow.
Actual use of these OTA routes by the pinned mobile clients is not yet proven.

| Method/path below /updates | Source contract |
|---|---|
| GET /manifest.json | platform||all cache app:manifest:<platform>,3600s;S3-first manifest with local fallback;CDN rewrites bundle URLs;raw JSON,404 missing |
| GET /index.android.bundle,/index.ios.bundle | S3-first bytes/local fallback;application/javascript,Cache-Control:no-cache;404 platform-specific missing message |
| GET /checksum/:platform | only android/ios else400;MD5+SHA256 of served bytes;length/formatted size;local-first stat timestamp then S3 head;404 missing |
| GET /status | raw local manifest+local bundle stats,source server/directories/endpoint fields in success/data;NOT S3 inventory |
| GET /health | unwrapped healthy/timestamp/server/bundles/directories;local existence only,writable:true is source assumption,not a readiness probe |
| GET /theme/manifest.json | local themes/manifest.json (NOT helper's unused theme-manifest.json);replace themeUrl with current baseUrl/api/updates/theme/theme.json;raw JSON,404 missing |
| GET /theme/theme.json | version||latest;theme:config:<version>,21600s;local JSON only,raw result,404 missing |
| GET /theme/status | local manifest/config existence,raw manifest and JS-truthy config hasData,success/manifest/themeConfig envelope |
| POST /generate-manifest | body version required by JS truthiness;minVersionSupported||1.0.0,description||source default;timestamp/runtime metadata;Android served-byte MD5 or null;write local then optional S3 then invalidate app:manifest:*;success/message/manifest |
| POST /upload-android-bundle,/upload-ios-bundle | multipart bundle required,nonempty,<=50MiB;save fixed local filename ONLY;success/message/fileInfo{name,size,path};no S3 upload or cache invalidation |
| POST /theme/upload | truthy themeConfig and version required;write local theme.json then themes/manifest.json;minVersionSupported from config||1.0.0;invalidate theme:config:*;success/message/manifest;no S3 write |
| DELETE /clear | source removes top-level files sequentially,does NOT invalidate cache/delete S3;directory entry causes500 after possible partial deletion |

Missing data/validation errors are HTTP400/404 as above; success200. Source failures
use500/success:false/message/error (health uses status:unhealthy/timestamp/error).
Preserve envelopes and messages; redact arbitrary internal diagnostics to
OTA_OPERATION_FAILED,an explicit security difference. JS truthiness,zero-byte
Buffer truthiness,hashes,rounding,cache hits/TTL,local-vs-S3 precedence and theme
manifest filename need source-derived tests. Runtime fields remain named
nodeVersion/platform/arch for tooling compatibility but nodeVersion must honestly
identify Java,not impersonate a Node process. Dynamic timestamps,filesystem paths
and runtime values are environment-dependent,not byte-parity claims.

All writes DEFAULT OFF. Enablement requires existing migration writes=true plus
OTA_EXECUTION_ENABLED=true,OTA_REVIEW_APPROVED=true and exact
VEDICMEET_OWNERSHIP_OTA=java. Both OTA flags defaultfalse and the owner defaultsblank.
DELETE /clear additionally requires OTA_CLEAR_ENABLED=true (defaultfalse). Admin authentication
is REQUIRED on these five source-public write routes;this is deliberate security
hardening that requires release-tooling header verification before canary.
It is NOT claimed compatible with anonymous source write clients. Sub-admin is
not implicitly granted code-bundle release permission. Read endpoints stay public.
No gate is enabled here. Service guards repeat requirements;startup refuses an
enabled but unreviewed/unowned configuration. No filesystem startup mkdir or
provider call. Existing local OTA directory must be deliberately provisioned for
reads. Writes constrain the namespace to a dedicated update-bundles directory,
fixed filenames and non-symlink paths;no arbitrary upload filename/path traversal.
No financial/storage cleanup outside that namespace is authorized.

The previous servlet multipart cap10MiB would reject valid source OTA bundles
before their50MiB check. Transport caps become50MiB/file,52MiB/request using
MULTIPART_MAX_FILE_BYTES/MULTIPART_MAX_REQUEST_BYTES. MediaUploadService retains
its separate existing10MiB domain cap (MEDIA_UPLOAD_MAX_BYTES). Deployment must
review reverse-proxy/request-rate/size limits before exposing release uploads.
Explicit old MEDIA_UPLOAD_MAX_BYTES/MEDIA_UPLOAD_MAX_REQUEST_BYTES overrides are
still honored unless the corresponding new MULTIPART_MAX_* override is provided;
do not silently discard an operator's existing lower cap. Defaults allow50MiB.
Bounded OTA file reads reject resources over50MiB rather than allocate unbounded
memory;this is explicit defensive error handling,not arbitrary-size read parity.

Preserve source partial-write behavior on provider/cache failure rather than
silently replaying a code release. Bundle uploads are local-only even with S3:
older S3 objects may shadow new local bytes. Clear is a test utility and its known
directory failure is NOT an approved recursive delete. Stage/test release files,
drain ONE writer,review shared volume/S3/cache/CDN/gateway ownership before enable.
Rollback stops write admission,retains files and restores previous reviewed
artifact/cache/gateway routing;do not use destructive clear as rollback. Production
device update,signing/rollback/version policy and real S3/CDN tests remain gates.

Verification plan: execute actual pinned Node handlers/helper with synthetic FS,
cache,S3,clock/runtime ports;compare complete JSON/bytes/status/headers and effects
to Java;unit validation,missing/corrupt files,cache hit/failure,storage fallback,
wrong platform,hash/boundary and write gates;real @TempDir filesystem and loopback
SDK/MVC transport checks;full default-OFF app context and fresh CLEAN suite. Native
Mongo/Redis profile stays a separate honest gate,not a substitute for OTA tests.

Additional confirmed HTTP mismatch: Node res.json(null),res.json("hello") and
res.json("") produced empty/unquoted bodies through the ACTUAL Java application
converter chain. Three retained tests failed11:56:24 IST17Nov (3m14s). Direct
handler-to-JSON comparisons alone had missed this. OTA-only OtaJsonBody represents
null/string results as Jackson NullNode/TextNode to preserve literal JSON without
changing global string/plain-text behavior. Test both the configured application
chain and a standard StringHttpMessageConverter-before-Jackson chain;retain
exact body AND application/json assertions,including both manifest/theme routes.
Full HTTP framework behavior (including conditional headers) remains separate
from synthetic Node-handler proof;do not infer whole-server parity from fixtures.

Executed checkpoint:CLEAN11,340passed/401suites,0fail/error/skip,6m08s,
12:06:45 IST17Nov2026;577main/413test files.141net added cases.88source handlers+
8formatting cases remain actual pinned-source observations,not real Node HTTP.
Local wire fix passed154focused cases before final legacy-cap compatibility check.

CURRENT TREE NOT REVALIDATED: concurrent offer/session/call/notification edits
arrived after the passing snapshot. Follow-up MAIN compilation failed on unresolved
OfferTimeWindow in MongoSessionOfferStore12:08:52 IST (1m11s),before datastore setup.
0native methods executed;324written methods remain unverified. Do not call this
a Docker setup failure or reuse partially rebuilt classes for deployment. Other
edits were preserved;coordinate writers before fresh build/integration work.
See OTA handover/current JSON. Full NOT_CERTIFIED/NO-GO,all relevant gatesOFF.

## 64. Current consultant-list shared read contract (17 November 2026)

Authoritative cached Node SHA remains `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`;
method `UserService.consultantList`, not an older Ranking/Redis-based snapshot.
Full source-derived specification, confirmed starting discrepancies, HTTP boundary
distinctions, test limits and public-field release concerns are recorded in
`audit-20261112/consultant-discovery-parity-20261117.md`.

The implementation uses progress-session busy prefetch, mode-specific availability/
integer ranking, exact ordered language/problem/customer/weekly-time sorting,
page-batched approved reviews, source extra-review coercions, and three root fields
only. It has no Mongo writes, Redis billing/timer operations or provider calls.
Source-derived fixtures evaluate only the pinned method with synthetic read ports.
They are not live Mongo, Node middleware or deployed-environment evidence.

Main user consultant_list/top_consultant_list handlers retain the pinned real
HTTP500 catch, while nested user/cons keeps its distinct HTTP200/body500 contract.
Standalone MVC checks cover main list serialization/decryption/membership delegation,
not end-to-end authorization/Joi middleware. Optional Node MONGO_READ_URI replica
routing is not claimed by the primary-only Java MongoTemplate.

The missing public website alias is not added without a reviewed public-field
contract: the source aggregate has no projection, as does an existing website-top
adapter. Copying private consultant data into another public API is not a safe
parity fix. Full migration/release remains NOT_CERTIFIED; gates remain OFF.

Spec64 verification receipt:isolated corrected snapshot11,549passed/408suites,
0fail/error/skip,12:59:45 IST17Nov2026. Shared-method171cases (170actual observations
+provenance),8main-handler MVC checks and4optional-envelope/query-null guards.
The full run caught4cross-surface regressions;targeted application fixes preserve
all prior assertions. Fixes are applied to shared Java,but9other writer's inputs
differ from that snapshot. Native compiled,then Docker BeforeAll failed:0business
methods ran,329written methods unverified. No full-parity or release sign-off.
See consultant-discovery-parity-20261117.md and current verification-summary.json.

## 65. Daily/weekly consultant ranking-statistics jobs (17 November 2026)

Baseline gap:the daily scheduler only flushed online sessions and did not execute
Node's runDailyConsultantStats;the weekly aggregation/schedule was missing. Source
is pinned utils/cron/updateConsultantStats.js plus jobs.js at735a12d3fe1001453d4e97cc58448fa77a7cd2f1.
The specification,source formulas,tests and safety boundaries are in
audit-20261112/consultant-statistics-parity-20261117.md. Verified isolated code was
merged at13:44:17 IST. Focused266tests and full isolated11,782tests/414suites passed;
1139source/tool/test inputs stayed unchanged in the full run. Post-merge combined
verification is running separately;this is not full current-tree or release approval.

Daily uses yesterday's closed IST day,all-history document numbers2/3 and first
query-to-private-call conversion within24hours. Weekly uses7closed IST days,
loyal user threshold>4calls,stored busy seconds/60 and stored CHAT/CALL online
duration minutes. Source literal Sunday21:30UTC is Monday03:00IST. Preserve the
literal trigger rather than the stale Sunday-IST source comment.

Publish reset+all derived per-consultant values atomically;use a Java-only monotonic
period fence so an old window cannot replace a newer one. Native rollback/fencing
is not proven by mocks. Each job needs its own default-OFF flag,global writes,
review and exact java statistics ownership. Daily also requires online flush
authority. No public maintenance route or money/provider write is added.

Spec65 final local receipt:42actual-source observations/3pipelines,focused266passed,
frozen CLEAN11,782passed/414suites (1139stable inputs),merged17files13:44:17 IST.
Post-merge CLEAN compiled snapshot11,793passed/419suites,0fail/error/skip,13:52:22 IST.
Five unrelated input files changed during that latter run;NOT whole-current-tree
certification. Native compiled but Docker setup failed:0business methods executed,
334written unverified. Installed engine is stopped;startup approval is pending.
No production/traffic/Git/legacy changes. Full migration remains NOT_CERTIFIED.

## 66. Availability / online-time transaction consistency (17 November 2026)

Baseline: the availability request had an outer Mongo transaction, but tracking
used REQUIRES_NEW and swallowed failure. A later outbox failure could roll back
availability while leaving tracking committed. Reconciliation also trusted the
passed status instead of claiming the consultant document used by the dashboard.
See audit-20261112/availability-atomicity-20261117.md for source anchors, exact
scope, files and actual verification receipts.

Preserve successful request/response contracts and CHAT/CALL/VIDEO/BOTH/ANY
calculations. Join the caller's Mongo transaction, write-fence the persisted actor
before tracking, and publish the existing availability outbox intent in that same
transaction. Use collision-resistant identities for separate requests; this does
not invent an HTTP idempotency-key contract or exactly-once notification delivery.

Explicit Node deviation: enabled tracking storage failure now fails/rolls back the
entire request instead of allowing Node's partial success. The existing HTTP 200
failure envelope stays unchanged; tracking errors use a generic safe message.
This requires TEST validation and owner review before enabling; no flags change.

The user explicitly declined Docker startup. Native replica-set/Redis tests may
be compiled but must not be reported as passed or run against a substitute shared
database. Full migration and production cutover remain NOT_CERTIFIED / NO-GO.

Spec66 actual receipt:focused352passed;complete frozen default11,874passed/
421suites,0failures/errors/skips14:45:20 IST,1153stable inputs. The overfiltered
ResourceSecretScanTest was restored unchanged before that final rerun. Native
compile-only success14:46:32 IST,340written methods/0executed. Five implementation/
test files merged14:50:32 IST,5of5byte-identical to the tested copy. Eight separate
recording/wallet-read/LiveKit edits were preserved and are not certified by this
snapshot. See spec66 report and JSON receipt. No production/legacy/Git changes.

## 69. Consultant wallet and payout history (17 November 2026)

Source: cached Node origin/production 735a12d3fe1001453d4e97cc58448fa77a7cd2f1,
consultant-service.js walletHistory and consultant router payout-history callback;
mobile consultant wallet.js calls wallet-history and payout-history. Java retains
the `/v2` prefix over the source `/api` paths. Both are consultant-authenticated
GET requests; the wallet history passes the original month query without a new
Joi-style rejection. Success/failure remain HTTP 200 and history failures have
`result: {}`, not null. Source/model/callback hashes and 298 offline
observations are in audit-20261112/consultant-wallet-history-parity-20261117.md.

Wallet history: preserve seven IST month buckets, optional day-wise results,
source loose split/parseInt month handling and exact ECMAScript numeric whitespace;
read master rates before ledger rows. Numeric transactionType 0/1 is strict;
wallet_refund/payout matching and other case-folded buckets must not be conflated.
Keep source truthy order-ID deduplication, Number(coins) fallback, numeric-zero
versus String-zero fee defaults, and each binary-double two-decimal rounding stage.
Use actual model collections masters, wallet_transactions and consultant-payouts.

Payout history: preserve first truthy payout/end/start date, runtime-timezone
six-month cutoff, stable descending full-instant ordering and future rows. Remove
the temporary __sortableDate from response copies only. Deployment runtime zones
must be aligned before enabling. Every implementation-dependent JavaScript
freeform Date.parse spelling is not certified by this scoped reference.

These are read-only transformations: no wallet, ledger, payout, timer, notification
or outbox mutation. Four isolated native tests are written; executing them needs
an approved local datastore runtime. Docker remains stopped by user decision.

## 70. Recharge schema boundary, exact GST and PhonePe tracking (17 November 2026)

Source: the same cached Node transaction.js orderInitiate/makePayment methods,
PhonePe initiation router callback, and actual cached Mongoose 8.9.3 models.
No Node constants/bootstrap or real datastore/provider is imported by the oracle.
The reference contains 16 successful initial cases, five exact limit errors, one
final BSON-versus-plain-response case and ten PhonePe callback cases.

Initial order: source model casts coins/GST metadata to Strings, rechargeAmount
and finalGst to Numbers, applies defaults and a response-only virtual id. Keep
binary-double Number.toFixed(2) stages: exclusive GST for 50.25 at 18% is 9.04,
with final paidAmount 59.29. Numeric-zero limits/rate use the source truthy fallback;
String-zero does not. Tax metadata is commission-guarded, but first-recharge
bonuses read raw Extra independently. isGstInclusive uses nullish-default-true
then JavaScript truthiness, not a Java Boolean cast.

Final order: numeric paidAmount/coins/baseAmount BSON, meta-event defaults and
schema-cast provider timestamp belong to persistence, not the encrypted response.
Preserve the source numeric-Date millisecond quirk; do not silently multiply the
timestamp. The response is the original pre-Mongoose projection, not the stored
document. No callback, confirmation or wallet-credit calculation changes here.

PhonePe successful initiation: perform the source one-shot best-effort sidecar
handoff, with a ten-second deadline and source transaction lookup only when
tracking identity is absent. Preserve parseFloat coercion and JSON null for
nonfinite values. Lookup/handoff failure must not replace a successful initiation
envelope. Tracking is not confirmation and cannot credit a wallet.

All migration-write, payment-service and PhonePe gates must be enabled before
tracking lookup/network; they stay default-OFF. MICRO_SERVICE_URL has no fallback.
Deliberate security exception: no Node TLS bypass; require verified HTTPS except
explicit loopback HTTP, reject userinfo/query/fragment endpoints, and never log
customer data, credentials, provider tokens, URLs or downstream error text.

Deliberate existing safety exception: invalid initial data is validated before
deleting the previous snapshot in Java, rather than reproducing Node's destructive
delete-before-validation. Transaction rollback and stored types have three new
isolated native tests, written but not yet run. Local regression results are not
real Mongo/Redis/provider, financial, gateway or production sign-off. Current
verification/delivery receipts are in history-payment-combined-20261117.md.

Specs69–70 local receipt: full default12,514passed/438suites,zero failures/errors/
skips;1183inputs/path set unchanged. Native351methods compiled,ZEROexecuted.
JAR built/targeted archive checks passed. All22files delivered18November00:04:57
IST;whole shared input set exactly matched at00:05:03 IST. Ten originals backed
up;no files deleted,no legacy/Git/activation/production changes. Full migration
remains NOT_CERTIFIED / NO-GO;the detailed JSON/report lists every remaining gate.
## 71. LiveKit recording protocol and SDK transport (18 November 2026)

This is a disabled migration increment, not provider or production sign-off.
Cached Node735a12d consultant session start/stop recording callbacks and LiveKit
wrapper are authoritative for the scoped contracts. Consultant app3f52b3b calls
the start-recording route; the inspected screen cleanup only resets local refs.
Do not infer actual provider recording lifetime or invent automatic stop behavior.

Docker uses npm ci, so package-lock SDK2.15.4/protocol1.46.6, not the older pnpm
lock, is the primary reference. Exact public package versions/integrities are
checked against that lock. Local reference Node26.13.1 is not a deployed-runtime
claim; source Docker specifies Node20. Runtime/deployed SHA is still to verify.

Preserve public protobuf JSON defaults, precision-sensitive int64 Strings,
non-secret request/result variants and enum values. Raw JavaSDK0.13.0 has299
reachable schema signatures versus Node305;17 explicit metadata-key differences
are tested. Bridge known fields by semantic name across changed AudioConfig
numbers; decode newer retained unknown bytes with the source descriptor, drop
fields unknown to Node and reject ambiguous mixed payloads. Do not blindly parse
old SDK bytes using only the new descriptor, which loses old audio routes.

Source URL lookup is first-result-only, then deprecated result, then modern
request fileOutputs, preserving percent double encoding and source S3 regex.
Public JSON uses flattened oneofs; private SDK getter aliases are only for URL
derivation. Legacy request.file is actually nested under output.value and is not
read by Node: retain that outcome rather than making a silent contract improvement.
isVideo remains strict true. Existing HTTP envelopes and _id-only metadata writes
are preserved; billing clocks, wallet/settlement and notifications are unchanged.

Actual SDK start request must send fileOutputs only (EncodedOutputs overload),
not both legacy file and fileOutputs. Preserve whitespace session/room strings.
Stop null/empty IDs returns null only after the independent Java provider gate;
HTTP412, exact failed_precondition or the three source case-sensitive completion
markers return exactly egressId/status. JSON Content-Type exactness and JavaScript
object/array message coercion matter. Malformed/trailing JSON remains failure;
ordinary stop failures still produce the existing route's success/null envelope.
One client is created lazily under synchronization, reused and closed at shutdown.
The 60-second total deadline follows Node; opaque POST connection retries are
disabled as an explicit safety policy. Error parsing is capped at16KiB, failing
closed above it; Retrofit has already buffered that body, so this is not a full
transport-memory bound. Do not log bodies, transport authorization or JWTs.

Explicit privacy exception: remove structured S3/GCP/Azure/AliOSS/proxy/webhook
credentials, private S3 metadata and stream publishing URLs before public JSON;
retain recording results/paths. Source raw SDK JSON is NOT copied verbatim for
these fields. Free-text redaction is not certified. Source room/waitlist ownership,
duplicate recording admission on list failure and first-listed active selection
remain separate retained risks requiring owner/privacy review before activation.

Oracle coverage:284 actual Node protocol/callback observations;34 real Node SDK
HTTP/error observations. SDK HTTP is intercepted before DNS/sockets. Golden data
is synthetic; no application bootstrap/constants/provider/datastore is loaded.
Focused1202passed,0failures/errors/skips,01:22:29 IST. Current1191inputs frozen at
287066A60DA032BF097034BCB0FE4A4523A6911E0DA5F5595A615D9DA823B41D.
Full default13695passed/440suites,0failures/errors/skips,01:25:56 IST; native353
methods compiled,ZEROexecuted. JAR packaged/targeted checks passed. Eleven files
delivered01:30:00 IST; whole1191shared input set matches tested copy. Docker stayed
stopped. These are local execution/delivery receipts, not provider/runtime parity.
See audit-20261112/livekit-egress-wire-parity-20261118.md for current receipts.

## 72. Offer statistics, segments, display windows and eligible DTO (18 November 2026)

Source: cached735a12d offer user-segment/engine/time-window/controller/validator,
user app a70b65fd services/offer.service.js/useOfferEngine. No fresh/deployed SHA
claim. Node POST /api/v1/offers/eligible maps to Java /v2/v1/offers/eligible, existing
user/consultant roles. It remains read-only and deliberately not @MigrationWrite.
Success200 {success,message,data,count}, validation400 {success:false,message},
service500 {success:false,message,error}; preserve exact eligible-only contracts.

Read user once; one waitlist facet yields nine source statistics. Failed24h uses
String user_id, topup reads use BSON ObjectId userId. Phone/private-call and latest
device counts are distinct; source missing/falsy phone omits its predicate. Keep
cancelled spelling and lower-bound-only future-date inclusion. Reuse loaded user/
stats when calculating eligible segments; no repeated seven countDocuments calls.
Latest topup sort/fields and no-user/no-result defaults follow source. Shared read
objects are not a Mongo transaction/snapshot or a parallel-latency guarantee.

Preserve segment order/thresholds, nullish/Number coercion, partial results after
late log errors and invalid-date NaN comparisons (not epoch). Runtime-local day
start is separate from Asia/Kolkata display windows. Verify native BSON/covered
ISO/numeric/wrapped-log forms; arbitrary V8 freeform Date.parse spellings and
historical mixed timestamp data remain uncertified, requiring additional review.

Daily windows parse Number-compatible integer hour/minute values, including
decimal/exponent/radix spellings and ECMAScript whitespace; preserve ranges,
inclusive start/exclusive end, overnight/equal/invalid behavior. Shared helper
semantics affect existing offer callers but no counter/state mutation is rewritten.

Eligible DTO follows actual Joi17.13.3 declaration order: required nonempty String
userId, optional mode CHAT/CALL, String consultantId, safe nonnegative integer
consultationCount, consultantStatus ONLINE/OFFLINE, any device_info/device_id;
unknowns rejected after known rules. Validate optional context even when engine
ignores it, use stored trigger counts and preserve safe-number conversion quirks
(including unsafe -.0 String). Whitespace IDs reach source constructor500 rather
than an invented400. Framework malformed-root-JSON body equality is not certified
by MVC400/no-storage tests. Other offer mutation validators/handlers are unchanged.

225actual Node/controller/Joi observations capture output and query types/context;
HTTP regressions exercise actual JWT/filter/role/MVC/Jackson with mocked account/
Mongo I/O. Fewer round trips do NOT prove query performance: first-stage facet may
still scan broadly. No wallet/ledger, timer, notification, index or provider writes.

Local receipt: focused561pass;full14232pass/443suites,0failures/errors/skips,
02:11:43 IST;1199stable inputs/hash2F3EF3E92BA76D117C041066AFBBD65908A7EB2532BBF96C090C78A48B67B1C8.
Native356methods compiled,ZEROexecuted;Docker stayed stopped. JAR/targeted package
checks passed.15files delivered02:15:52 IST with7original backups;whole1199shared
inputs match tested copy. No Git/legacy/activation/deployment changes. All broader
native/provider/performance/E2E/load/restore/authority/human gates remain NO-GO.
Detailed audit: audit-20261112/offer-stats-parity-20261118.md and its verification JSON.

## 73. Active-offer response, reload and failure parity (local verified; native execution open)

Source: cached Node production735a12d3; no fresh deployment claim. User mobile
splash/call/cancel refresh -> syncOfferState -> POST /api/v1/offers/active ->
getActiveOffer -> users/waitlists, user_offer_states/user_coupon_states,
offer_rules/offer_variants/v2_coupons. It is NOT read-only: existing source can
deactivate stale state and call consumeOffer. Keep Java's MigrationWrite gate,
all flags OFF, no timer, wallet, provider, notification or booking writer changes.

Repair confirmed projection differences: manual coupon includes pricingType with
PER_MINUTE fallback, fixedPrice, applicableModes with [] fallback, duration;
active system lookup joins offer.variants, not state.variantId. After best-offer
selection, reject a false/missing consume success with source OFFER_CONSUME_ERROR;
never claim BEST after lock/conflict/failure. Both BEST and raced ACTIVE paths
reload the full rule with populated active variants. Restore original reference
order, duplicates and omission of dangling references as Mongoose populate does.
If rule vanishes, retain source eligibleOffers[0] fallback, even if it was outside
the daily window. Wrap internal failures with the source sentinel; HTTP500 uses
{success:false,message:'Internal server error.',error:'OFFER_CONSUME_ERROR'}, NOT
the nested consume code409/410. Do not leak raw DB text. Preserve full-rule fields.

Applied-coupon Joi input is required nonempty String userId plus any device_info/
device_id; reject unknown fields in source order. Whitespace/invalid ObjectIds
reach source500, not invented DTO400. Test actual cached Node/controller/Joi with
synthetic storage, the exact aggregate shapes, reference populate ordering and
real Java JWT/filter/role/MVC/serialization. Native Mongo tests are compile-only
while Docker remains stopped; default mocks cannot certify native aggregation,
cross-collection atomicity, provider, mobile or concurrent-writer behavior.

Scope boundary: do not wire side-effecting getActiveOffer into booking; section57
explicitly preserves side-effect-free price selection and delayed usage at call
completion. The old stale-state _id-only update, consume/apply lock lease and
multi-document mutation hardening, remove-offer coupon parity, phone-count query
casting, and all other mutation validators remain OPEN, not silently certified.
The object-body HTTP corpus does not certify absent/null/array root payloads or
Express parser error-envelope equivalence; retain that separate verification gate.
This increment introduces no new state writes or activation path. Full migration
remains NOT_CERTIFIED / NO-GO pending those and broader integration gates.

Local verification: full14372passed/446suites,0failures/errors/skips,02:44:28 IST,
2m47s; final focused601passed.358native methods compiled,ZEROexecuted;Docker
stayed stopped. JAR built/targeted package checks passed. Nine files delivered
02:47:09 IST:three originals backed up/hash-checked,six additions. Whole1205input
set matches tested copy:907A9FD804F1B3D098907CF881590584450898374B18F85EE24B822DA2590B67.
No Git/legacy/flag/owner/routing/deployment or shared data changes. Full migration
NOT_CERTIFIED / NO-GO. Report:audit-20261112/active-offer-parity-20261118.md;
receipt:active-offer-verification-20261118.json.

## 74. Discount cancellation and delayed-usage preservation (local verified; native execution open)

Cached source735a12d remains authority. Mobile notification cancel button -> /app
user_cancel_session -> Waitlist.removeFromWaitlist -> cancelOfferFromWaitlist.
Source helper now does NOT decrement/reactivate offer or coupon usage: usage is
finalized only for completed consultations. Delete Java's obsolete restoration
read/modify/write from waiting/missed cancellation; preserve actual cancellation
claim, approved ONE atomic scheduled refund and notification/outbox behavior.
Rejected/duplicate/wrong-user cancellations must not touch counters or money.

Separately mobile removeOffer -> POST /api/v1/offers/remove -> cancelActiveOffer.
Java /v2/v1/offers/remove must accept source removeSchema: required nonempty
String userId, optional nonempty String offerRuleId/variantId, any device fields,
unknowns rejected in declaration order. Optional IDs restrict ONLY offer states;
all active coupon states for that user are deactivated. Neither branch changes
timesUsed/isExhausted. Source404 only when BOTH modifiedCounts are zero, otherwise
200, using current offer/coupon messages and data:null HTTP envelope.

Intentional safety improvement: both updateMany operations execute in one actual
Spring Mongo transaction, fail closed without the bound Mongo resource, and
propagate infrastructure/unknown-commit errors without blind retry. Cast IDs
before either update; unlike source Promise.all, an invalid offer ID cannot still
deactivate coupons. Verify supported cast-error messages against pinned Mongoose.
This is rollback atomicity, NOT proof that all consume/apply/completion writers
share a global per-user fence or serialize with removal. Those remain OPEN.

Waiting/missed and fixed-session cancellation similarly require a bound native
Mongo transaction before the claim/refund. No provider call inside it. Preserve
existing source-specific callback/role/flag behavior and approved refund formula;
do not rewire booking or increment counters at cancellation. All migration/call/
socket/provider gates remainOFF, ownersblank. No DDL, shared-data or legacy writes.

Tests: demonstrate defects before changes; actual cached source/Joi/Mongoose
update query observations with synthetic storage; Java validation/controller and
native-boundary guard/adversarial cases; duplicate and concurrent cancellation,
wallet/ledger/outbox rollback and untouched discount histories in native tests.
Docker stays stopped: compile native tests only, count executed asZERO. Full local
suite/package/input-fingerprint/delivery proof required, not production sign-off.

Local verification:14482passed/449suites,0failures/errors/skips,03:11:10 IST,
2m53s;focused268passed.363native methods compiled,ZEROexecuted;Docker stopped.
JAR/targeted class/config/archive checks passed.13files delivered03:13:36 IST,
6originals backed up/hash-checked,7additions. Whole1212shared inputs match tested
copy:F348B15D17EDE2D28BD0A40355E94F3B2E76F3535A0D918A0310EE5E2BDB46C1.
No Git/legacy/flag/owner/routing/deployment/shared-data changes. Full migration
NOT_CERTIFIED / NO-GO. Detail:audit-20261112/discount-cancel-parity-20261118.md;
receipt:discount-cancel-verification-20261118.json.

## 75. Owned Windows Mongo-only verification without Docker

Docker remains stopped. Explicit opt-in QA mode for selected existing Mongo-only
cases, not an emulator or replacement for the full MongoDB+Redis suite. No main
Java, pom, application resource, API, schema/index, production owner or gate change.

Use official MongoDB8.0.38 Windows ZIP, vendor-published SHA256 matched locally and
detached PGP verified with the TLS-published8.0 key in a separate QA keyring. The
EXE is NotSigned under Windows Authenticode; no OS policy/firewall/service/PATH or
global trust-store changes. Stop if local security blocks execution. No installer.

Pinned EXE hash; owned hidden process; 127.0.0.1 ephemeral listener; fresh nonce
data directory and single-member replica set. No URI/credential/existing-data-path
override. Check listening owner, PID/start time, executable hash/path, dbpath/bind
and replica identity before initiate/write, each test and test-database drop.
Only synthetic audit_* databases. Refuse unsafe/partial control or unknown/broad/
duplicate method selections. Clean/smoke/Docker modes cannot combine with owned
mode. Stop only the identity-checked child; retain local artifacts and receipts.
Ordinary full datastore mode stays Docker-backed and fails, not skips, without it.

Reviewed selection: five cancellation/refund/rollback and five offer-statistics/
eligibility/active-query cases. No Redis initialization or emulation. Correct the
native coupon fixture to supply source-required dates, GENERAL type, and Mongoose
usageLimit:null default. Preserve existing assertions and additionally execute
the actual captured Node query on the same native rows for missing/date/usage/
projection/default cases. Production query already matches source and is unchanged.
Ownership validation uses actual parsed replication.replSet, retaining negative
identity checks. Failed/interrupted/wrong-profile runs are not successful tests.

Verified18November2026:20pure guards passed09:14:18 IST. Ten distinct native
business methods passed09:16:47 and again09:18:13 on separate owned databases.
This is10of363,NOT20;353remain unexecuted. Concurrent single refund and covered
transaction rollback now have real Mongo evidence. All four attempted owned
processes stopped, including unsuccessful setup/fixture attempts. Docker stayed
stopped. No provider/shared datastore, legacy code, Git state or activation changes.

Full default14482passed/449suites,0failures/errors/skips/stale reports,09:23:10 IST,
4m48s. Package passed09:24:02;913application entries byte-identical to spec74;
native helpers/test dependency and actual local/prod YAML absent. JAR SHA256:
249BB533AD8ACEBE2E69E68CCE15A7F255FF2F74CE9AA07FA67156E2C3114850.
Five tooling/test inputs plus guide delivered09:25:25 IST;two originals backed up.
All1215scoped inputs match tested copy:
2DA77F684A512E8F849F684B5130161D687A82BAFB3ED3B0C5B4CB04E0D42B5B.

See OWNED_MONGO_QA.md and audit-20261112/owned-mongo-parity-20261118.md for source,
commands, supply chain and test limits. Single-node Windows is not Linux/Atlas HA,
Redis clocks, failover/unknown commit, full Node/Java HTTP/socket/mobile contracts,
TEST providers,100-user load/soak,restore,global discount-writer coordination or
human financial/release approval. Full migration remains NOT_CERTIFIED / NO-GO.

## 76. Native payment transactions and adversarial verification

Read-only cached source: Node735a12d3 and user app a70b65fd origin/production;
no fresh fetch/deployed-SHA claim. Trace: MyWallet/TopUp/PaymentScreen initiation
and checkout -> callback/mobile/internal/polling confirmation -> atomic order
claim -> wallet/ledger/rewards -> extension/receipt work. Native verification
executes service/store/facade portions, not the complete mobile or HTTP journey.
Keep source envelopes, single INITIATED->COMPLETED winner and completed/paid
no-credit replay. Direct source confirmation lacks webhook-only invoice effects;
do not silently change that side-effect ownership. Prior Java transaction/provider
proof/receipt safety improvements remain intentional, not Node partial failures.

Add31 reviewed existing Mongo-only payment methods to the explicit QA allowlist:
9 confirmation/webhook,13 receipt,6 reconciliation,3 order schema/GST. Add6 native
adversarial methods: Paytm replay across facade entries; failed/wrong-code/order/
amount/currency/merchant proof; changed stored money during provider I/O; payer/
gateway/missing-or-unsafe-unique-index admission before provider calls; concurrent
Razorpay webhook/mobile claims; failed/captured event ordering without reopening.
Paytm merchant comparison runs the real configured adapter, only statusDetails
is stubbed and its disabled/mock transport cannot perform HTTP. Preserve malformed
identifier rejection plus valid-ID terminal ordering assertions. Do not broaden
production visibility or weaken validation to repair test scaffolding.

Native calls use real MongoDB transactions/CAS/data, synthetic user balances and
indexes/counters only. Status DTOs, coupon reward collaborators and transports
remain mocked; no raw callback checksum/signature or external provider proof.
Known aborted conflicts may lose a race; explicit replays are tested. Unknown
commit is not a safe retry signal. Synthetic unique order indexes/reviewed invoice
counters do not authorize shared DDL or legacy numbering cutover. Ordinary full
datastore mode remains Docker-backed, with missing Docker a failure, not skip.

Owned QA groups now all47, payments37, adversarial6, cancellation5, offers5.
Their literal arrays match Java's exact allowlist and actual executed names.
Add a pure reflection guard requiring every allowed name to be an actual @Test,
never a lifecycle hook. Selection alone or OwnedProcessStopped alone is not pass:
require complete Maven success, correct counts,zero failures/errors/skips, receipt
StatusPASSED/exactSelection and independent child cleanup. Docker remains stopped;
no shared datastore/provider,Git/legacy,flag/owner/routing/deployment changes.

Evidence18November2026:existing31passed09:35:54;final21guards09:45:07;new6native
methods09:46:12. All47passed10:00:50 and10:02:44,zero failures/errors/skips,
87.77s/86.10s test time.369native business methods compiled,47distinct executed,
322not run. Failed compile/fixture and an incomplete47-method attempt are retained,
not passed. Verify process absence/cleanup before new nonce reruns;do not guess
the interruption cause. All six attempted owned Mongo processes stopped.

Full default14482passed/449suites,0failures/errors/skips/stale,10:07:11 IST,4m15s.
Package passed10:08:34;all913application entries byte-identical to spec75;native/
test helpers and actual local/prod YAML absent. JAR SHA256:
3F6FE750AE950542AB51BE17FDF922918C9DDE92E87CE26376FB8F868276005A.
Four test/tool inputs plus guide delivered10:09:48;originals and six project docs
backed up/hash-checked. All1215scoped inputs match tested source:
337ED00373AE620F8487F2200B51EE9225D209658EB507ADAB111D17DF26D52B.
No main Java,pom,application resource,route/model/index or runtime policy change.

Guide:OWNED_MONGO_QA.md. Audit:audit-20261112/native-payment-parity-20261118.md;
receipt:native-payment-verification-20261118.json;exact cases:native-payment-selected-cases-20261118.json.
The full native/Redis,provider/status/checksum/signature/receipt transport,
HTTP/socket/mobile contract,HA/unknown-commit,load/soak/restore,global discount
writer,authority/financial and human release gates remain open. Local green is
not release certification. Full migration remains NOT_CERTIFIED / NO-GO.

## 77. Offer consume persistence and recharge-follow-up parity (verified increment)

Writer-coordination discovery exposed a functional prerequisite: current Java
first-use upsert assigns isExhausted under both $set and $setOnInsert. Source
735a12d3 consumeOffer with pinned Mongoose8.14.1 does not. Limited rules default
isExhausted on insertion only; unlimited rules explicitly clear it. Switching
variants must not clear limited-rule exhaustion or reset existing usage. Preserve
source schema __v:0 insertion and response-only defaults for missing fields.

Current source also checks exactly consultationCount===1, then a completed private
waitlist for this user_id with logs.callStatus added_to_wallet. If present it writes
isExhausted:true,isActive:false,timesUsed:1. The returned pre-update document remains
unchanged; response may still report timesUsed0/isExhaustedfalse. Preserve this
storage/response distinction, not a silent new response or changed offer ladder.
No new increment at selection, booking, cancellation or retry. Timer/wallet/ledger
policy and HTTP/status/message/migration gates stay unchanged.

Use actual extracted source function, actual source state schemas/time-window
helper, pinned ODM casting/defaults/timestamps and synthetic collection transports
to capture ten deterministic scenarios. Independently replay its compiled writes
on owned native MongoDB, then compare Java response and native stored state. Native
reference collections are synthetic in the same owned audit_* DB, not shared data.
Timestamps compare presence/type, not identical clock instants; generated row _id
is excluded from state comparison. Foreign IDs/defaults/counters/flags are checked.

Corrected RED baseline on unchanged Java:22 default cases/11 failures;ten native
cases/six failures. Five proved native Mongo error40;one proved the missing
recharge exhaustion write. Test wrapper/Date-loader setup mistakes were corrected
separately before counting this baseline. Repair only these confirmed parity
discrepancies and ODM shape/default mismatches; unchanged assertions then passed.
No Docker startup or Node/Git metadata/provider/shared data writes. Redis locking
is mocked, NOT distributed lease proof.

Verified18November2026: full default14,504 passed/450suites,0failures/errors/skips/
stale reports,15:02:14 IST.22focused source cases,tennative consume and21guards
passed;57/379native business methods passed twice,322unexecuted. Package built:
913application entries,912unchanged vs spec76;only OfferConsumeService.class differs.
Allfiveattempted owned Mongochildren stopped. Nine input/guidepaths delivered
15:03:30;12originals backed up/hash-checked. All1,218scoped inputs match tested
source:704F806994043793DB0E895CD4ADFEFD11A5A12DDD41D2E2B2C17493A36BD121.
JAR:CA0A083F5BDFFB0255B4B4BDADA7F874D87B58E70882381B73D9AB67DCF05B19.
No HTTP/status/message/owner/gate,production resource/index/collection DDL,
wallet/refund/timer policy or production activation change. Zero additional full
HTTP endpoints certified. Audit:audit-20261112/offer-consume-parity-20261118.md;
receipt:offer-consume-verification-20261118.json;rerun:OWNED_MONGO_QA.md.

Full per-user/rule coordination across consume/apply/shown/stale/removal/call
completion/recharge/admin writers remains OPEN. Do not claim correcting one upsert
or adding one Redis lock solves it. Existing partial-write behavior, dirty-phone
counts, authority, native Redis/provider/full E2E/load/restore and human release
gates are not certified by this increment. Full migration remains NO-GO.

## 78. Cross-writer discount transactions and actor fence

The spec77 consume function now matches source persistence, but activation still
does several independent writes. A later failure can erase the previous active
discount. Manual apply does not acquire the consume Redis lock; starting from no
state, both families can become active. Reproduce these with real owned MongoDB
before changing runtime code: failed consume upsert, failed manual activation,
failed first-recharge exhaustion, and a controlled consume/manual interleaving.
These tests are financial-integrity hardening, not a claim Node is already atomic.

Intended safety difference: failed activation rolls back deactivation and all
other writes in that operation. HTTP response/status/message contracts, price,
usage increments, refund arithmetic and Redis billing clocks do not change.
Preserve source403/410 business outcomes, including the fully-consumed410 branch
which deliberately clears active discounts. Do not roll back that source cleanup.
Caught infrastructure/conflict failures must explicitly mark rollback-only instead
of committing a500/409 after partial writes. Keep the legacy source assertions.

Use Spring mongoTransactionManager on consume, active-offer stale cleanup/best
activation, impressions and manual apply, including both public overloads. The
existing cancellation, call-completion and recharge transactions must participate
in the same per-user coordination, as must the otherwise-unused booking consume
helper (booking must still not call that helper or increment usage at selection).

Additive Java-only namespace: java_discount_write_fences. One document per actor:
_id is canonical lower-case ObjectId hex, version is a BSON long incremented in
the same Mongo transaction, createdAt/updatedAt are BSON dates. Never put fence
metadata on legacy users, offers, coupons or response objects. No TTL: this is a
transaction conflict point, NOT a Redis lock/billing clock/lease or expiry claim.
The built-in _id uniqueness supplies actor identity. No startup DDL or production
data/index action is authorized here. Namespace/ownership/preflight must be reviewed
and provisioned before enabling any of the participating Java write routes/jobs.

Require an actual transaction bound to this MongoTemplate's database factory
before touching a fence or discount state. No non-transactional fallback. A native
write conflict must abort the whole operation, never commit half a switch. Do not
automatically retry an outer payment/settlement transaction or UnknownTransaction-
CommitResult. Explicit retry after a known abort must be safe. String and ObjectId
representations of the same actor must touch the same document. All Java writers
must participate; Node writers do not honor this namespace, so mixed ownership is
not certified and production stays gated OFF.

Unit tests may explicitly stub ONLY this new coordination dependency while
retaining their source-query/response assertions. That is not transaction proof.
Separate guard tests must exercise the real rejection rules; native tests must
run actual Spring transaction proxies and real Mongo fences/rollback/interleaving.
No Docker startup, Redis/provider/Atlas access, legacy or Git metadata changes.

This per-user fence does not settle concurrent admin policy/influencer edits,
rule/coupon eligibility quoted outside the transaction, dirty-phone identity,
invoice/order authority or global Node/Java cutover ownership. Those remain
separate gates; do not relabel this as complete global discount serialization.
Full migration remains NOT_CERTIFIED / NO-GO until all original gates are proved.

Verified18November2026: finalR4 full default14,510 passed/451suites,zero failures,
errors,skips or stale reports (16:05:41 IST);focused288 passed;package BUILD SUCCESS
16:06:12 IST. Two all67 nativeR3 runs passed;67/389 distinct native business methods,
322 unexecuted;21 owned-process guards separate. All757 native-profile inputs are
byte-identical R3->R4;only two default synthetic HTTP fixture declarations changed.
Those fixtures stub only the new coordination dependency;real guards/native tests
remain un-stubbed and all prior source/auth/response assertions remain unchanged.
Both original and real-server original-writer controls failed all four defect cases.

Delivered22 code/test/tool/guide paths16:13:05 IST;25 originals (including six
tracking docs) backed up/hash-checked. All1,221 scoped inputs match the tested copy:
0D3E7E6FFC7FFE8356C85BDC306E183878F2DA48BDD4E391BDACCA6CDD87F20E.
JAR SHA256:DF4B600AB6F3A5F6ACD24D3DD1D757DF9E290F9A15F8C9C01670E13C428D36AC.
Application entries914:906 unchanged,seven changed,one new fence class. Extra
Reward record change is debug line numbers only;bytecode/signatures and remaining
verbose attributes match. The original failed six-change expectation is retained.
Actual local/prod YAML and test helpers absent. All eight attempted owned Mongo
children stopped;Docker stayed stopped. No shared namespace was provisioned or
production activated;actual external namespace existence remains unverified.

This certifies zero additional full HTTP endpoints or globally serialized policy.
Shared namespace/Java-only ownership,admin/outside-transaction eligibility,
account/financial authority,322 native cases,real Redis/providers/full HTTP/socket/
mobile E2E,failover/unknown commits,100-user load/soak,restore and human gates remain.
Full migration NOT_CERTIFIED / NO-GO. Audit:
audit-20261112/discount-fence-parity-20261118.md;receipt:
audit-20261112/discount-fence-verification-20261118.json;rerun:OWNED_MONGO_QA.md.

## 79. Native consultation persistence verification

Keep Docker stopped and use only the existing pinned runner-owned loopback
replica set. Expand the exact Mongo-only allowlist by twelve reviewed booking
commit tests and thirteen call-persistence tests; no wildcard/full-profile
execution, Redis emulator, production URI or existing server adoption.

Trace: user consultation booking screen -> Node /v1/user/session/book ->
session.js / call.js -> users/consultants/waitlists, slot and ledger rows ->
call state/timers -> chat/push/opposite app. Java counterparts are
UserSessionController / SessionBookingService / MongoSessionBookingStore and
MongoRedisCallRuntimeStore / MongoRedisCallCompletionStore / MongoCallTerminalStore.
Node origin/production remains735a12d3fe1001453d4e97cc58448fa77a7cd2f1.
Native proof here is service/storage proof, not complete mobile/HTTP/socket or
provider interoperability. Session-aware transaction and source-contract rules
from previous sections remain binding, including the approved single refund.

Booking cases cover both commit leases, exact expiry, successor owners, duplicate
requests, shared-consultant serialization, partially-accepted states, wallet/rate
changes during chat lookup, scheduled-ledger/outbox rollback and replay. Call
cases cover ordinary/carrier settlement replay and rollback, stale owner/SID/
attempt rejection, atomic open claim, terminal/outbox atomicity, pending-record
rollback and eligible zero-refund carrier healing.

The test named oneHundredOpenClaims submits100 claim operations through12 worker
threads against one synthetic row; it is NOT100 concurrent connected mobile
users, a whole-service benchmark or production load proof. Prices, authorities,
responses, flags, clocks and production ownership must not be changed simply
to make tests pass. Retain assertions; require actual validator121 failures
where failure injection is intended, so unrelated setup errors cannot count.

Selection92 is planned coverage, not passing execution: the prior67 plus25 new
native methods out of389 written.297 would remain unexecuted only after all92
actually pass. Native Redis/timer tests stay excluded. Capture terminal XML,
exact case selections, child cleanup, frozen-source/package comparisons and
full default tests before delivery. Full migration remains NOT_CERTIFIED / NO-GO.

Verified18 November2026: strengthened consultation25 and two complete92-case
native runs passed with zero failures/errors/skips;21 guards separate. Native
coverage92/389 distinct methods,297 unexecuted. R1 original assertions passed;
R2 was interrupted without a terminal result and is NOT counted as a pass. Its
launcher/Java/owned Mongo process and port were independently confirmed absent;
recovery evidence is separate from the retained incomplete record. R3 uses the
same1,221 input hashes as R2 and checks fresh XML timestamps at every stage.
Five failure tests now require native validator121;three add zero-ledger checks.
No assertions were removed and no application change was needed to pass.

Final full default14,510 passed/451 suites,zero failures/errors/skips/stale,
17:05:37 IST receipt. Package BUILD SUCCESS17:06:50 IST. All914 application
entries byte-identical to spec78;test helpers,actual local/prod YAML and Mongo
datastore test artifacts are absent from the package. Final scoped input digest:
5FE943FCD304AF275DB27C36BB447AA3AD356A4C3360D52299583E3FB979E43A.
JAR SHA256:0B6918FAA9235DB39C36E66BD045B2B10B98DD945D7C12550CFEFC48700BA6E9.
The outer ZIP need not be byte-identical;uncompressed application-entry bytes are.
Zero extra full HTTP endpoints or100-user capacity certified. Docker stayed
stopped;no production/shared service/provider/legacy/Git/flag/owner changes.
Audit:audit-20261112/native-consultation-parity-20261118.md;receipt:
audit-20261112/native-consultation-verification-20261118.json.
All original authority,real Redis/provider/full E2E/HA/load/restore/cutover/human
release gates remain open. Full migration remains NOT_CERTIFIED / NO-GO.

## 80. Booking entry, intake and real HTTP publication verification (verified increment)

Trace the cached production booking screen/controller to Node's
rest-apis/modules/user/session.js at735a12d3fe1001453d4e97cc58448fa77a7cd2f1:
thread/form append is awaited before response; detached call continuation follows.
Java must keep source response envelopes, booked money/slot identity and original
intake ownership while persisting durable continuation authority. The internal
HELD->PENDING publication protocol is Java hardening, not a Node data-model claim.

Review the existing intake/delivery/admission/publication native cases. Keep the
scheduled-mode case that requires AtomicCallOpeningRepository/Redis EXCLUDED.
Do not replace Redis clocks with a mock and call that native Redis proof. The
remaining41 reviewed methods use real Mongo transactions and synthetic chat/
auth/provider collaborators; source/current-state assertions must remain intact.
Strengthen injected write-failure cases to require actual Mongo validator121,
not just an unrelated RuntimeException. No application edit without a confirmed
discrepancy and failing regression. No legacy or Git metadata change.

Add two combined wire/datastore cases: start a newly owned loopback-only Tomcat
instance with only the real booking controller, JSON/converter configuration and
synthetic principal resolution. Use real booking stores, real Mongo transactions
and a blocking publication bridge that delegates to the actual transactional
BookingResponsePublication service after release. Real authentication, real chat,
Redis, provider delivery and a running Node HTTP server remain outside this fixture.
The bridge must not replace Mongo publication with a success stub.

Case1: HTTP/1.1 client finishes body200/success while publication is blocked;
stored call remains HELD until release; then real transaction commits receipt,
intake fence and PENDING together. No ticket/internal publication fields leak in
the response; one original booking and one form append, no wallet debit for chat.
Case2: reject PUBLISHED using an actual Mongo validator. The already-written
HTTP response stays unchanged; after release the transaction aborts with121,
call stays HELD, origin awaits response publication, intake fence is absent;
one booking/form and no debit/ledger or accidental duplicate continuation.

Review/count exact method names before expanding the allowlist. Expected coverage
is135 of391 native methods only AFTER43 new and all135 pass, with two new wire
methods included.256 would remain unexecuted. Run safety guards, focused native
groups, exact combined native selection twice, full default suite and packaged
application-entry comparison from frozen inputs. Docker stays stopped; use only
runner-owned synthetic Mongo, own ephemeral loopback HTTP listeners, and retained
test artifacts. No production/shared services, actual secret configuration,
runtime gates/owners or financial authority transfer. Full migration remains
NOT_CERTIFIED / NO-GO; these wire cases are not full Node/Java or auth certification.

Initial R1:22 guards and all43 entry cases passed,including both combined wire
tests. The135-case selection is8,526 characters; mvn.cmd failed before starting
that test selection with "The command line is too long." This is a harness
failure,not135 failed business tests. Preserve its FAILED receipt and clean
owned-child shutdown. A harmless same-length synthetic-property -v probe
reproduced batch exit1 and succeeded via the same vendor Maven3.9.16 Java launcher.
For long owned-Mongo commands only,invoke that exact vendor launcher directly
with the same arguments/control/selection and isolation overrides. No wildcard,
subset or skip. Reject custom Maven JVM/CLI configuration rather than silently
dropping it; cap the direct command below the OS bound. Ordinary/default and
short native paths retain their existing command. Re-freeze and re-run the
entire selection and full default/package checks before delivery.

R2:the43-case rerun and first135-case run passed. The second135-case run reported
zero assertion failures and one error in BeforeEach newDatabase/createCollection;
that business method never started. Preserve its failed XML/logs and clean child
shutdown. Windows power events show sleep17:42:58.3267 to wake17:48:11.1121,
overlapping the299.5-second failed fixture interval. This is strong local-host
correlation,not evidence of a production application defect. Do not increase
driver timeouts,remove assertions,skip the case or relabel the run as passing.

R3 must use identical frozen inputs and fresh owned replicas. An external QA-only
wrapper may request ES_SYSTEM_REQUIRED|ES_CONTINUOUS on a dedicated thread only
while AC power is verified and battery saver is off;release on normal exit,
AC/battery-saver change or35-minute bound. No display/away-mode flag,no global
power-plan/screen-lock setting,no prevention of manual sleep. Record acquisition
and release for focused/full phases separately. This is local QA execution
support,not production code or a new deployed configuration. All tests and
timeouts remain unchanged;rerun the complete repeatability/default/package gates.
All original authority,real Redis/provider/full E2E/HA/load/restore/cutover/human
release gates remain open. Full migration remains NOT_CERTIFIED / NO-GO.

Native result for spec80: the22 guard tests,entry43 and both exact135-case runs
passed in R3,with zero failures/errors/skips. Coverage is135 of391 distinct
datastore business methods;256 remain unexecuted. Repeats are not new distinct
coverage. The focused temporary idle request was acquired and released normally.
Full default14,510 passed/451 suites,zero failures/errors/skips/stale reports,
18:16:00 IST. Package BUILD SUCCESS;all914 application class/resource entries
are byte-identical to spec79. No main application,default test or pom change.
Scoped1,221-input digest:
0721C842892FBABB23B5DEB6346181ADE1C5BCB8236D7887CDE7EC70EC8E2A1D.
JAR SHA256:9587C990070B1A24EFD3FCFD5CECAF400188CB5AE0260651FDCFA44DCB887D00.
Both temporary QA idle requests were released;all eight attempted owned Mongo
children stopped. R1 launch failure and R2 fixture error remain FAILED evidence.
Delivery requires guarded backups and a matching whole-source manifest;the
terminal receipt records the actual delivered files and backup hashes:
audit-20261112/native-booking-entry-verification-20261118.json.

Guarded delivery completed18:18:06 IST: six tested input/guide paths transferred,
12 original files backed up and hash-checked;all1,221 scoped inputs match the
tested snapshot. Backup:native-booking-entry-20261118-f58efe3539 under the external
delivery-backups folder. Six tracking documents are updated separately;the final
receipt records their hashes. No production or shared infrastructure was changed.

## 81. Expanded Mongo-only persistence verification (spec81, 19 November 2026)

Status:local increment verified;full migration NOT_CERTIFIED / NO-GO. Current corrected selection
is324=135 prior+189 additional,with67 explicitly excluded out of391 written native
methods. The326/191 plan below is retained as an initial hypothesis,not current
scope or passing evidence. R4's44 focused unit cases,23 separate safety guards,
17 native review cases and both exact324-case runs have passed. Full default
14,520 cases/451 suites passed with no failures,errors,skips or stale reports.
Package verification passed:914 application entries,910 unchanged and only four
intended ecommerce classes changed. Source inputs remain frozen at1,221 paths.

Preserve the full migration scope and production Node contracts. Source refs
remain cached Node735a12d3fe1001453d4e97cc58448fa77a7cd2f1 and user app
a70b65fdb6ed8dd92293e4b95bc3da6326443c9b;no new deployed/fetch assertion.
The current Node snapshot includes /v1/ecommerce,unlike the older July baseline.

Review and execute remaining Mongo-only tests across durable call opening/ACK/
timer/reward work,consultant history/availability/statistics,profile/payout admin,
notifications/support,discovery/wallet reads,commerce and recording metadata.
Existing earlier sections specify the individual routes,store logic,source bugs,
response envelopes and deliberate fail-closed migration deviations. This pass
does not silently rewrite those contracts or activate any provider/financial owner.

The test class has391 business methods. Dependency triage initially flags87 via
a conservative parse-only fixture call graph;it is not symbol-resolved safety
proof. Fifteen flagged paths already passed in spec80. Initial inspection of
seven more paths incorrectly classified two timer methods as Mongo-only;R1
exposed a Redis read before the fence. The five reviewed post-call paths remain
selected. The two timer methods are unchanged and excluded from this mode;
their broad error assertions cannot substitute for real Redis execution.

Original plan (superseded after R1):326 methods=135 previously executed+191 additional.
Pin both the selected set and remaining65 names with a pure partition guard;
new native tests require renewed review. Real Redis-dependent setup,execution
and assertions remain excluded. Preserve the complete unselected Docker profile;
unavailable Docker must still fail that profile rather than produce a green skip.
That full Mongo-plus-Redis profile is not executed by this pass. The separate
default local suite is src/test;it is not a Docker/datastore coverage claim.

R1 ran the191 originally planned additional cases unchanged and retained failures. Verify
confirmed defects against current production Node before repairing Java. Do not
weaken tests,change money formulas or mistake an infrastructure/fixture failure
for an app defect. After changes,freeze all inputs and run the exact326 twice,
the full default suite and package checks using the corrected324 selection. Report distinct methods separately
from repeated executions,guard cases and parameterized default-case totals.

Only runner-owned loopback Mongo replica sets and synthetic audit_* databases
may be used. Providers,chat,media and principal seams remain synthetic where the
fixtures say so;stored URLs/metadata are not real S3/LiveKit delivery proof.
Use per-stage temporary AC-only QA idle requests with verified release,not global
power-plan changes. Docker,shared infrastructure,secrets,legacy/Git,default-OFF
gates and production owners stay untouched. Back up and hash-check before delivery.

Full migration remains NOT_CERTIFIED / NO-GO. Real Redis/workers,complete Node/
Java HTTP/socket/mobile/security contracts,actual TEST providers,shared preflight,
financial/privacy/admin/mixed ownership,HA/unknown commits,100-user load/soak,
restore,canary/cutover and human financial/release sign-off remain required.

The exact planned partition is recorded in the external native-expanded-
selection-plan-20261118.json and pinned in the helper/guard/runner. Terminal
reports must name every selected method and be newer than their stage start.
The previous135 passes and initial seven-path inspection do not certify other
branches;the two timer paths were subsequently excluded after their dependency
error was exposed. Actual deployed-source/version reconciliation remains a release gate.

R1 terminal evidence:23 guards passed;191 business methods ran with3 failures,
4 errors and no skips. Retain all XML/logs. Dependency correction:claimTimerAndApply
does read Redis before the native generation fence;move both related timer tests
unchanged back to the complete Redis suite. Correct partition324=135+189,with67
excluded. This corrects the review mistake;it is not permission to mock Redis,
delete tests or change application ordering merely to make Mongo-only tests pass.

Confirmed repairs implemented:retain a minimal nonsecret completed gateway-order pin
in the same order transaction before deleting SDK metadata;validate that pin
only against matching ORDER_CREATED/COMPLETED linked-order authority. Unknown or
corrupt old rows still require review. Preserve active creation-proof checks.
Add bounded delay after known aborted COD and online transactions,keeping the existing
five-attempt limit and no retry on unknown commits/unrelated duplicate keys.

Three fixture repairs preserve their original outcome assertions:role-aware
account lookup after principal resolution,owned empty-cart collection absence
as a read-test precondition,and separate shipping setup-readiness verification
before testing a notice path's no-provider-interaction guarantee. Do not relax
the real resolver,activation guards or response/financial assertions.

The six new binding regressions reproduced two old-code failures,zero errors
and no skips before any application edit. Eleven validator-origin assertions are
strengthened;all final changes require frozen-input reruns. Power
requests are optional local execution support:if on battery,leave normal host
power/sleep policy untouched and record that no idle request was used. Actual
sleep/interruption is not passing evidence and requires investigation/rerun.

Final R4 verification:44 focused default cases,23 separate safety guards and17
focused native cases passed. Both exact324-case runs passed with zero failures,
errors and skips,564.803 and561.287 seconds. Full default14,520 passed/451 suites,
zero failures/errors/skips/stale reports,finished15:29:46 IST. Eleven validator
checks were strengthened;no native business method was deleted. Both misclassified
timer methods were attempted without valid Redis prerequisites in R1;their
attempts are not part of the324 verified methods. The67-method remainder means
without valid required-environment proof,not necessarily never attempted.

Package built successfully:914 application class/resource entries,910 unchanged,
only EcommerceCodService,EcommerceOnlinePlan,EcommerceOnlineService and
EcommerceOnlineStore changed. No test helpers,actual local/prod YAML or test-only
libraries shipped. JAR SHA256:
43EFDB798BD70A8508B2BD0508EA7247BA9ED6A97B291A72934BBB6837D3ABE6.
All1,221 scoped inputs match frozen digest:
AF2C118D2CE2F5E4F2D2E1A6FDCD31C3654A9A8FCA9016C2CEABE1E890698177.
Six owned Mongo attempts stopped,including all failed attempts;all seven current
stage AC-only idle requests released. No global power-plan change or Docker start.

Guarded shared-project transfer completed15:32:00 IST,19 November2026:11 tested
input/guide paths delivered;17 original files backed up/hash-checked in
USERPROFILE/vedicmeet-build/delivery-backups/native-expanded-20261119-eb1c0eb48d.
The six tracking documents are updated separately and hashed in the final receipt.
No shared DB/Redis/provider,legacy/Git,routing,execution/ownership flag or production
resource was changed. Remaining full-migration gates above are still open.
Detail:audit-20261112/native-expanded-parity-20261119.md. Terminal evidence:
audit-20261112/native-expanded-verification-20261119.json. Full migration NO-GO.



