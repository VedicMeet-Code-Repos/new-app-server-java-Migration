# APP_CALLS_PARITY.md — request-validation parity (apps ↔ Node ↔ Java)

Behaviour parity, not just path parity, for **every route the mobile apps actually call**.
Inventory produced by `tools/app_calls_gap.py` against the two app repos:

- **user app** `new-vm-user-app-main` — 99 app-server calls (89 present in Java, 10 intentionally on Node).
- **cons app** `new-vedicmeet-app-main` — 22 app-server calls (21 present, 1 on Node).

Raw inventories: `session files/app_calls_user.txt`, `app_calls_cons.txt`.
The 10 + 1 app calls not served by Java are listed in `tools/app_calls_allowed.txt` (PROMPT 16),
each with a reason — legacy `/v1/*` client paths, test-only endpoints, a dead call, and calls
routed to another server via `BASE_URL` (server unconfirmed). They are **out of scope** here, and
`tools/app_calls_gap.py` fails if an app call is in neither Java nor that allow-list.

> Constraints honoured: no business logic changed, **no flag enabled**, no commit. Only
> request-validation guards were added so a bad request fails the **same way** as Node.

---

## 1. Two validation styles in Node (this is the key to the table)

Node validates in **two** different ways, and only one of them is a declarative layer that can
be reproduced field-for-field:

| Style | Where | Node behaviour on bad input | Reproduced by |
|-------|-------|------------------------------|---------------|
| **Joi `validateRequest(schema)`** | legacy `/v1/*` modules + `/user` writes + `/support` | deterministic **HTTP 400**, first failing field only, Joi message text | **`JoiValidation` guards** in Java (this prompt) |
| **Inline handler checks** | auth OTP/register, newer `/user/session/*`, `/cons/*` execution routes, `checkNumber`, `community_member`, `new_community/*` | interleaved with business logic → mostly HTTP 200 `{success:false}` or a thrown 500 | the broader service port + gated soak tests (PROMPTs 11–14), **not** a validation layer |

`validateRequest` (utils/validators/index.js): builds `input = {…body, …query, …params}`; if
`input.reqData` present it is replaced by `decrypt(reqData)`; then Joi runs `abortEarly:true`
(declaration order, first failure wins).

- Joi failure → **HTTP 400** `{code:400, success:false, message:<details[0].message>, result:[]}`
- `decrypt(reqData)` failure → **HTTP 500** `"Internal server error during validation"`

## 2. Status codes & envelope (Java reproduction)

| Situation | HTTP | Body |
|-----------|------|------|
| Joi validation fail | **400** | `{code:400, success:false, message:"<Joi msg>", result:[]}` |
| `reqData` decrypt fail (encrypted routes only) | **500** | `message:"Internal server error during validation"` |
| Auth logical fail (missing token / wrong role / not found) | **200** | `{success:false, message}` |
| Malformed / expired JWT | **401** | `{success:false, message:"Invalid token"}` |

Java path: each `JoiValidation.require*` runs **as the first statement, before the `try`/`call()`
wrapper**, so a `ValidationException` propagates to `GlobalExceptionHandler` → 400. Guarded body
routes use `@RequestBody(required=false)` so a null body is seen by the guard
(`"<firstField>" is required`). Encrypted writes decode in their own try that returns the 500
text on failure, then guard, then run the service.

Joi message formats reproduced verbatim by `JoiValidation` (double-quoted field name):

| Rule | Message |
|------|---------|
| missing | `"<f>" is required` |
| empty string | `"<f>" is not allowed to be empty` |
| enum | `"<f>" must be one of [a, b, c]` |
| type | `"<f>" must be a string` / `a number` / `an integer` / `a boolean` |
| max len | `"<f>" length must be less than or equal to N characters long` |

## 3. Legend

`YES` match · `PARTIAL` see note · `GATED` execution behind an OFF flag (not live; soak-tested
separately) · `DEAD` validator-then-500 stub (Node validates then hits an undefined symbol) ·
`INLINE` business-logic validation, §1 style 2 · `AUTH-ONLY` no request validator, auth
middleware only · `MISSING` intentionally not served by Java (`tools/app_calls_allowed.txt`).

---

## 4. User app — Joi `validateRequest` routes (the fixable surface)

Middleware order in Node for all of these: `authorization` → (`checkUserHaveMembership` where
noted) → `validateRequest(schema)` → handler. Java: `RoleInterceptor` (+ `MigrationWriteInterceptor`
for writes) → controller; `JoiValidation` guard is the controller's first statement.

| Method | Path | Node schema | Required / allowed | First-fail message example | Java |
|--------|------|-------------|--------------------|-----------------------------|------|
| GET | /v1/music | listSchema | all optional | — | YES (reference impl) |
| GET | /v1/music/media | listMediaSchema | all optional | — | YES |
| GET | /v1/music/fav_list | listSchema | all optional | — | YES |
| GET | /v1/music/mood_list | MoodListSchema | all optional | — | YES |
| POST | /v1/music/fav_add | AddFavSchema | `musicMediaId` req | `"musicMediaId" is required` | YES |
| POST | /v1/music/recent_add | AddFavSchema | `musicMediaId` req | `"musicMediaId" is required` | YES |
| POST | /v1/music/mood_set | MoodSetSchema | `moodType` valid req | `"moodType" must be one of [...]` | YES |
| GET | /v1/meditation | listSchema | all optional | — | YES |
| GET | /v1/meditation/dashboard | — (auth) | — | — | AUTH-ONLY |
| POST | /v1/meditation/play_stop | AddRecentSchema | `meditationMediaId` req; `playType` ∈ [play,stop] req; `timeDuration` number req **when** stop | `"playType" must be one of [play, stop]` | **YES (fixed)** |
| GET | /v1/explore/bookmark_list | bookmarkListSchema | `page`/`limit` optional | — | YES |
| GET | /v1/explore/comments | listSchema | `exploreId` req | `"exploreId" is required` | YES |
| GET | /v1/explore/counts | countSchema | `exploreId` req | `"exploreId" is required` | YES |
| PUT | /v1/explore/action | actionSchema (**encrypted** `reqData`) | `actionType` ∈ [like,notIntrest,notRecommand,bookmark,comments,reply,commentLike] req; `exploreId` req; `comment` when comments; `commentId` when reply\|commentLike; `innerComment` when reply | `"actionType" must be one of [...]` | **YES (fixed)** — PARTIAL on decrypt text, see §8 |
| POST | /v1/feedback/add | actionSchema | `rating` int req; `review` string req | `"rating" must be an integer` | **YES (fixed)** |
| GET | /v1/vastu-compass | listSchema | all optional | — | YES |
| GET | /v1/vastu-compass/report | getReport (after `checkUserHaveMembership`) | `type` ∈ [capture,report] req; `titleId` req **when** report; `direction` req; `vastuTitle` req | `"type" must be one of [capture, report]` | **YES (fixed)** — membership-order note §8 |
| GET | /v1/vastu-compass/report_list | listSchema | all optional | — | YES |
| PUT | /v1/vastu-compass/bookmark | BokmarkSchema | `vastuRecordId` req; `status` boolean req | `"vastuRecordId" is required` | **YES (fixed)** |
| POST | /v1/task/add | addTaskSchema | `title` str max100 req; `typeOfReminder` ∈ [task,remedy] req; `dates` req; `timings` req; `orderNotesRemedyId` req **when** remedy | `"title" is required` | **YES (fixed)** |
| PUT | /v1/task/update | editTaskSchema | `taskRemedyId` req | `"taskRemedyId" is required` | **YES (fixed)** |
| PUT | /v1/task/check_uncheck | checkUncheckRemedyIdSchema | `taskRemedyId` req; `timeId` req; `status` number req | `"status" must be a number` | **YES (fixed)** |
| DELETE | /v1/task/delete | taskRemedyIdSchema | `taskRemedyId` req | `"taskRemedyId" is required` | **YES (fixed)** |
| GET | /v1/task/order_task_remedy | orderRemedyNotesListSchema | `type` ∈ [NOTES,REMEDY] req; `consultantRequestFormId` req (allow null) | `"type" must be one of [NOTES, REMEDY]` | **YES (fixed)** — empty-string edge §8 |
| GET | /v1/task/list | — (auth) | — | — | AUTH-ONLY |
| GET | /v1/task/details | — (auth) | — | — | AUTH-ONLY |
| POST | /v1/user/follow | followSchema | `type` ∈ [FOLLOW,COUNT,FOLLOWLIST] req | `"type" must be one of [FOLLOW, COUNT, FOLLOWLIST]` | **YES (fixed)** |
| GET | /v1/user/coupon | couponListSchema | `couponType` ∈ [COUPON,PROMOCODE,OFFERS] req | `"couponType" must be one of [COUPON, PROMOCODE, OFFERS]` | **YES (fixed)** |
| PUT | /v1/user/update | updateSchema | **all optional**; custom regex on `name`/`email` | `Name must contain at least one letter or number.` / `Email must be in the format "user@example.com".` | **PARTIAL** — custom regex messages not reproduced, §8 |
| POST | /v1/user/save/community/message | communityMessageSaveSchema | `chatMessageId` str req; `isSaved` boolean req | `"chatMessageId" is required` | **DEAD (fixed)** — validate→400, valid→500 like Node |
| PUT | /v1/user/save_amount_membership | saveAmountSchema | `savedAmount` int req | `"savedAmount" must be an integer` | **DEAD (fixed)** |
| GET | /v1/support | ListSchema (list) | `supportType` valid req *(on `/initiate_query`; `GET /support` list uses ListSchema)* | — | YES (list) |
| GET | /v1/support/query | QueryListSchema | all optional | — | YES |
| GET | /v1/support/chat | QueryChatListSchema | `customerSupportQueryId` req | `"customerSupportQueryId" is required` | **YES (fixed)** |
| GET | /v1/support/consultant/read_list | UserCustomerQuerySchema | `consultantId` req | `"consultantId" is required` | **YES (fixed)** — `@MigrationWrite` gated |
| GET | /v1/support/costomer_message_count | UserCustomerQuerySchema | `consultantId` req | `"consultantId" is required` | **YES (fixed)** |
| POST | /v1/support/initiate_query | InitiateQuerySchema (**encrypted**) | `supportType` valid req; `title` req; `description` req | `"supportType" must be one of [...]` | **PARTIAL** — gated encrypted write, §8 |
| POST | /v1/support/chat_send | ChatInitSchema (**encrypted**) | `customerSupportQueryId` req; `messageType` ∈ ["0","1","2"] req; `message` when "0" | `"customerSupportQueryId" is required` | **PARTIAL** — gated encrypted write, §8 |
| POST | /v1/support/costomer_query_init | CustomerQuerySendSchema (**encrypted**) | `consultantId` req; `userId` req; `messageType` req | `"consultantId" is required` | **PARTIAL** — gated encrypted write, §8 |
| GET | /v1/kundali/match_making | ListSchema | all optional | — | YES |
| POST | /v1/kundali/match_making_add | AddKundaliSchema | per schema | `"name" is required` | YES |
| GET | /v1/horoscope | listSchema | per schema | — | YES |
| GET | /v1/horoscope/details | detailsSchema | per schema | — | YES |
| GET | /v1/banner | ListSchema | per schema | — | YES |
| GET | /v1/cms/details | DetaisSchema | per schema | — | YES |
| GET | /v1/notification | ListNotificationSchema | all optional | — | YES |
| GET | /v1/notification/mark_read | NotificationSchema | per schema | — | YES |
| POST | /v1/payment/init | orderInitiateSchema (**encrypted**) | per schema | — | **GATED** (payment, §8) |
| POST | /v1/payment/create | orderCreateSchema (**encrypted**) | per schema | — | **GATED** |
| POST | /v1/payment/confirm | orderConfirmSchema (**encrypted**) | per schema | — | **GATED** |
| POST | /v1/payment/via_wallet | walletDeductSchema (**encrypted**) | per schema | — | **GATED** |
| POST | /v1/payment/membership_purchase | membershipSchema (**encrypted**) | per schema | — | **GATED** |
| GET | /v1/payment/transaction_list | — (auth) | — | — | AUTH-ONLY |

## 5. User app — inline / auth-only / read routes (not a Joi layer)

| Method | Path | Node | Java |
|--------|------|------|------|
| GET | /auth/details | GetDetailsSchema (Joi) | YES |
| GET | /auth/verify | inline token verify | INLINE (ported in auth) |
| POST | /auth/user/register | **inline** | INLINE (ported in auth) |
| POST | /auth/user/verify-otp | **inline** | INLINE (ported in auth) |
| GET | /master | public | AUTH-ONLY |
| GET | /v1/notification/count | auth | AUTH-ONLY |
| GET | /v1/user/available_balance | auth | AUTH-ONLY |
| GET | /v1/user/membership | auth + `checkUserHaveMembership` | AUTH-ONLY (membership-gated) |
| POST | /v1/user/checkNumber | **inline** (auth only) | INLINE |
| POST | /v1/user/community_member | **inline** (auth only) | INLINE |
| POST | /v1/crypto/encrypt · /v1/crypto/decrypt | auth, no validator | AUTH-ONLY |
| GET | /v1/cons/order/history · /order/live/history | auth, no validator | AUTH-ONLY |
| POST | /v1/user/new_community/accept · PUT /request · GET /get-all-requests · GET /get-list · POST /horoscope_personal | separate `new-community` module (inline) | INLINE (§8) |
| POST | /user/cons/feedback · GET /get-list · GET /get-single · PUT /relation-action | **inline** | INLINE |
| PUT | /user/seed/device | **inline** | INLINE |
| POST | /user/session/book · /coupon-status · /generate_token_1to1 · /block-chats-to-consultant | **inline**, session execution | **GATED** (`CONSULTANT_SESSION_EXECUTION_ENABLED`) |
| GET | /user/session/get_live_events · /request-forms · /waitlist-history · /waitlist-status | **inline** reads | INLINE / GATED |
| POST | /user/wallet/create-order | **inline**, payment | **GATED** |

## 6. Cons app — 22 routes

The cons app calls **only** auth routes and newer `/cons/*` execution routes; none use Joi
`validateRequest`. Validation is inline and most routes are gated execution.

| Method | Path | Node | Java |
|--------|------|------|------|
| POST | /auth/send-otp | inline | INLINE (ported in auth) |
| POST | /auth/cons/verify-otp | inline | INLINE |
| GET | /auth/verify | inline | INLINE |
| PUT | /cons/availability/sessions-status | inline | **GATED** |
| PUT | /cons/availability/time-slots | inline | **GATED** |
| GET | /cons/feedback/all | inline read | INLINE |
| POST | /cons/feedback/submit-flag | inline | INLINE |
| POST | /cons/feedback/submit-reply | inline | INLINE |
| PUT | /cons/seed/device | inline | INLINE |
| GET | /cons/session/init · /active_waitlist · /waitlist_history | inline reads | INLINE |
| POST | /cons/session/create_live_event · /close_live_event · /get_live_event | inline | **GATED** (`LIVE_EVENT_EXECUTION_ENABLED`) |
| POST | /cons/session/generate_token_1to1 · /notify_user_to_connect · /take_offline_session | inline | **GATED** (`CONSULTANT_SESSION_EXECUTION_ENABLED`) |
| POST | /cons/session/block_waitlist · /refund_waitlist_immediate · /refund_waitlist_request | inline | **GATED** |
| GET | /cons/sessions/call_status | — | **MISSING** — dead call, allow-listed in `app_calls_allowed.txt` |

## 7. Routes fixed in this prompt

JoiValidation guards added (first statement, before try; `@RequestBody(required=false)`):

- `MeditationController.playStop`, `VastuCompassController.report` + `bookmark`,
  `FeedbackController.add`, `TaskRemedyController` (add/update/check_uncheck/delete/order_task_remedy),
  `SocialController.follow`, `UserReadsController.coupon`, `ExploreController.action`.
- `SupportController` GET guards: `chat` (customerSupportQueryId), `consultantReadList`
  (consultantId), `customerMessageCount` (consultantId).
- `UserWriteController` dead stubs `save/community/message` + `save_amount_membership`: now
  validate **before** returning the undefined-symbol 500 — matching Node (bad→400, valid→500).

Each is covered by a unit test (`src/test/java/.../web/*ParityTest.java`): 1 valid + 2 invalid,
asserting the exact `ValidationException` message; plus `GlobalExceptionHandlerTest` for the 400
envelope.

## 8. Honest PARTIAL / GATED register (not "fixed" — and why)

1. **Encrypted writes** (`explore/action`, `support/initiate_query`, `chat_send`,
   `costomer_query_init`, `social live_like`): the Joi field guards are reproduced, but the
   `reqData` decrypt path + exact 500 text depend on live crypto parity, which cannot be proven
   with flags OFF. Field-level 400s match; decrypt-failure parity is marked PARTIAL.
2. **`PUT /v1/user/update`**: schema is entirely optional with two **custom** regex messages.
   Reproducing arbitrary regex + custom message text in Java is high-risk, low-value and would
   touch message strings the apps don't assert on. Left PARTIAL, documented.
3. **`order_task_remedy` `consultantRequestFormId`**: Node `allow(null)` permits literal `null`
   only; the Java guard requires presence. Empty-string edge differs; PARTIAL.
4. **Payment routes** (`/v1/payment/*`, `/user/wallet/*`): behind payment reconciliation; must
   not be enabled. GATED — validation parity deferred to the reconciliation soak (PROMPT 3/4).
5. **Session / live-event / availability execution** (`/user/session/*`, `/cons/session/*`,
   `/cons/availability/*`): inline business-logic validation behind `*_EXECUTION_ENABLED`. GATED;
   behaviour parity is a runtime/soak concern (SOCKET_PARITY + contract-tests), not a 400 layer.
6. **`new_community/*`**: a separate Node module with its own inline checks; not part of the Joi
   surface. INLINE, not audited field-by-field here.
7. **`vastu-compass/report` middleware order**: Node runs `checkUserHaveMembership` **before**
   the validator, so a non-member with bad input gets the membership error, not the 400. Java
   enforces the membership gate in the service; if a non-member sends bad input, Java may return
   the 400 first. Message-for-good-input is unaffected. Noted as an ordering PARTIAL.

Nothing above is a correctness regression for a **valid** request — all valid requests behave
exactly as before. The changes only make **invalid** requests fail the same way Node does.
