# Contract-test results (PROMPT 7 step 1)

Golden-vs-Java diff status for every fixture under `contract-tests/fixtures/`.

```
NODE_BASE_URL=https://<test-node> USER_JWT=<t> CONS_JWT=<t> CONSULTANT_ID=<id> node contract-tests/record.js
JAVA_BASE_URL=http://<java>       USER_JWT=<t> CONS_JWT=<t> CONSULTANT_ID=<id> node contract-tests/run.js
```

Status legend: **DIFF-CLEAN** (golden captured, Java matches after `normalize.js` ignores) /
**DIFF-FAIL** (captured, mismatch to fix in Java — never edit the golden) / **NOT-RECORDED**
(no golden captured yet).

> **Today every endpoint is `NOT-RECORDED`.** No golden has been captured because that
> requires a running TEST Node server + TEST Mongo/Redis + valid user/consultant tokens, none
> of which exist on this build machine. Per `COPILOT_USER_CONSULTANT_GAPS.md` ("Today 0 routes
> are diff-verified"), **diff-verified = 0** and nothing is eligible for the gateway allow-list.

## Per-fixture status (116 endpoints across 27 files)

| Fixture file | Endpoints | Status | Kind |
|---|---:|---|---|
| `crypto.json` | 3 | NOT-RECORDED | read (AES parity) |
| `master.json` | 4 | NOT-RECORDED | read |
| `category.json` | 2 | NOT-RECORDED | read |
| `cms.json` | 2 | NOT-RECORDED | read |
| `gallery.json` | 2 | NOT-RECORDED | 1 read + 1 **write** (`gallery_add_mobile`, multipart — manual only) |
| `explore.json` | 1 | NOT-RECORDED | read |
| `explore-reads.json` | 5 | NOT-RECORDED | read |
| `banner.json` | 2 | NOT-RECORDED | read (cons mount also writes `consultant_boosts`) |
| `updates.json` | 2 | NOT-RECORDED | read |
| `offer-analytics.json` | 3 | NOT-RECORDED | read |
| `discovery.json` | 5 | NOT-RECORDED | read |
| `user-reads.json` | 9 | NOT-RECORDED | read |
| `user-cons.json` | 5 | NOT-RECORDED | read |
| `user-seed.json` | 3 | NOT-RECORDED | seed/read |
| `wallet-reads.json` | 1 | NOT-RECORDED | read (encrypted `coins`) |
| `support.json` | 12 | NOT-RECORDED | 10 read + 2 **write** (`costomer_query_init`, `refund/amount`) |
| `week3.json` | 7 | NOT-RECORDED | read |
| `user-cons-write.json` | 2 | NOT-RECORDED | **write** (`@MigrationWrite`) |
| `wallet-writes.json` | 2 | NOT-RECORDED | **write/money** (`WALLET_EXECUTION_ENABLED`) |
| `writes.json` | 8 | NOT-RECORDED | **write** (`@MigrationWrite`) |
| `auth.json` | 6 | NOT-RECORDED | 2 read + 4 **write** (send-otp/verify-otp×2/register — SMS + mints JWT) |
| `user-session.json` | 8 | NOT-RECORDED | 6 read + 2 **write** (`book` APP-CRITICAL call/socket/timer gated, `block-chats-to-consultant`) |
| `cons-session.json` | 12 | NOT-RECORDED | 3 read + 9 **write** (`init`, live-event + waitlist ops; `refund_waitlist_immediate` MONEY) |
| `cons-availability.json` | 2 | NOT-RECORDED | **write** (`@MigrationWrite` sessions-status, time-slots) |
| `cons-feedback.json` | 3 | NOT-RECORDED | 1 read + 2 **write** (submit-flag, submit-reply) |
| `cons-seed.json` | 1 | NOT-RECORDED | **write** (`@MigrationWrite` seed/device) |
| `user-app-critical.json` | 4 | NOT-RECORDED | 1 read + 3 **write** (seed/device, relation-action, feedback — all APP-CRITICAL) |

The last 7 files (PROMPT 11) close the app-critical gap routes from PROMPT 8 that previously had
no fixture — auth, user/consultant session, availability, feedback, device-seed, and the four
exact-path app-critical routes (`book`, `seed/device`, `relation-action`, `available_balance`).
Already-covered routes (`get-list`, `get-single`, `wallet/create-order`) were **not** duplicated.

## App-critical routes (PROMPT 8) — fixture coverage

Every exact path the **user app** and **consultant app** call (PROMPT 8). The *Java path* column is
the path the fixture replays (the app-facing prefix); most of these also answer the dual
`/v2/v1/...` or `/v2/...` prefix — see `MigratedRoutesRegistrationTest`. **`Golden status` is
`NOT-RECORDED` for every row**: no golden has been captured on this build machine (no TEST
Node + Mongo/Redis + tokens), so **nothing in this table is diff-verified.** Do not read it as
verification.

**Coverage: 41 / 41 app-critical routes have a fixture — 0 MISSING** (so no new fixtures were
created for this table; the homes already existed from PROMPT 11).

### User app (20)

| Route (app calls, after `/v2`) | Java path | Fixture | Golden status |
|---|---|---|---|
| `/auth/send-otp` | `/v2/auth/send-otp` | `auth.json` | NOT-RECORDED |
| `/auth/user/verify-otp` | `/v2/auth/user/verify-otp` | `auth.json` | NOT-RECORDED |
| `/auth/user/register` | `/v2/auth/user/register` | `auth.json` | NOT-RECORDED |
| `/auth/verify` | `/v2/auth/verify` | `auth.json` | NOT-RECORDED |
| `/auth/details` | `/v2/auth/details` | `auth.json` | NOT-RECORDED |
| `/user/cons/get-list` | `/v2/user/cons/get-list` | `discovery.json` | NOT-RECORDED |
| `/user/cons/get-single` | `/v2/user/cons/get-single` | `user-cons.json` | NOT-RECORDED |
| `/user/cons/relation-action` | `/v2/user/cons/relation-action` | `user-app-critical.json` | NOT-RECORDED |
| `/user/cons/feedback` | `/v2/user/cons/feedback` | `user-app-critical.json` | NOT-RECORDED |
| `/user/seed/device` | `/v2/user/seed/device` | `user-app-critical.json` | NOT-RECORDED |
| `/user/session/book` | `/v2/user/session/book` | `user-session.json` | NOT-RECORDED |
| `/user/session/waitlist-status` | `/v2/user/session/waitlist-status` | `user-session.json` | NOT-RECORDED |
| `/user/session/waitlist-history` | `/v2/user/session/waitlist-history` | `user-session.json` | NOT-RECORDED |
| `/user/session/request-forms` | `/v2/user/session/request-forms` | `user-session.json` | NOT-RECORDED |
| `/user/session/coupon-status` | `/v2/user/session/coupon-status` | `user-session.json` | NOT-RECORDED |
| `/user/session/generate_token_1to1` | `/v2/user/session/generate_token_1to1` | `user-session.json` | NOT-RECORDED |
| `/user/session/block-chats-to-consultant` | `/v2/user/session/block-chats-to-consultant` | `user-session.json` | NOT-RECORDED |
| `/user/session/get_live_events` | `/v2/user/session/get_live_events` | `user-session.json` | NOT-RECORDED |
| `/user/wallet/create-order` | `/v2/v1/user/wallet/create-order` | `wallet-writes.json` | NOT-RECORDED |
| `/v1/user/available_balance` | `/v2/v1/user/available_balance` | `user-app-critical.json` | NOT-RECORDED |

### Consultant app (21)

| Route (app calls, after `/v2`) | Java path | Fixture | Golden status |
|---|---|---|---|
| `/auth/send-otp` | `/v2/auth/send-otp` | `auth.json` | NOT-RECORDED |
| `/auth/cons/verify-otp` | `/v2/auth/cons/verify-otp` | `auth.json` | NOT-RECORDED |
| `/auth/verify` | `/v2/auth/verify` | `auth.json` | NOT-RECORDED |
| `/cons/session/init` | `/v2/cons/session/init` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/active_waitlist` | `/v2/cons/session/active_waitlist` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/block_waitlist` | `/v2/cons/session/block_waitlist` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/refund_waitlist_request` | `/v2/cons/session/refund_waitlist_request` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/refund_waitlist_immediate` | `/v2/cons/session/refund_waitlist_immediate` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/waitlist_history` | `/v2/cons/session/waitlist_history` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/notify_user_to_connect` | `/v2/cons/session/notify_user_to_connect` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/take_offline_session` | `/v2/cons/session/take_offline_session` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/generate_token_1to1` | `/v2/cons/session/generate_token_1to1` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/create_live_event` | `/v2/cons/session/create_live_event` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/get_live_event` | `/v2/cons/session/get_live_event` | `cons-session.json` | NOT-RECORDED |
| `/cons/session/close_live_event` | `/v2/cons/session/close_live_event` | `cons-session.json` | NOT-RECORDED |
| `/cons/availability/sessions-status` | `/v2/cons/availability/sessions-status` | `cons-availability.json` | NOT-RECORDED |
| `/cons/availability/time-slots` | `/v2/cons/availability/time-slots` | `cons-availability.json` | NOT-RECORDED |
| `/cons/seed/device` | `/v2/cons/seed/device` | `cons-seed.json` | NOT-RECORDED |
| `/cons/feedback/all` | `/v2/cons/feedback/all` | `cons-feedback.json` | NOT-RECORDED |
| `/cons/feedback/submit-flag` | `/v2/cons/feedback/submit-flag` | `cons-feedback.json` | NOT-RECORDED |
| `/cons/feedback/submit-reply` | `/v2/cons/feedback/submit-reply` | `cons-feedback.json` | NOT-RECORDED |

`/auth/send-otp` and `/auth/verify` are shared by both apps (one fixture case each in `auth.json`).
To move any row off `NOT-RECORDED`, follow "To advance an endpoint to DIFF-CLEAN" below — capturing
a golden on a TEST target is the only thing that changes a golden status; this table must never be
hand-edited to `DIFF-CLEAN`.

## Write-gating (RUN_WRITES)

`record.js` and `run.js` now skip any case marked `"write": true` unless `RUN_WRITES=1`, so a
default run touches read-only parity only and never fires a mutation, SMS, FCM push, or refund.
Legacy fixtures that predate the `write` flag are unaffected. Replay writes only on a disposable
TEST target:

```
RUN_WRITES=1 NODE_BASE_URL=https://<test-node> USER_JWT=<t> CONS_JWT=<t> node contract-tests/record.js
RUN_WRITES=1 JAVA_BASE_URL=http://<java>        USER_JWT=<t> CONS_JWT=<t> node contract-tests/run.js
```

## Socket parity harness (`contract-tests/socket/`)

`socket/app-parity.js` (socket.io-client) replays the `SOCKET_PARITY.md` event sequence against
the Node and Java `/app` namespaces and diffs received events after normalizing ids/timestamps/
tokens. It is **NOT-RECORDED/UNVERIFIED** here: Java keeps `SOCKET_ENABLED=false` and there is no
TEST Node socket server or token on this machine. The handshake/probe runs by default; the
`user_join_waitlist` / `accept_call` / `end_call` write steps need `RUN_WRITES=1`. See
`socket/README.md`.


## Write/money fixtures — extra gate

These must NOT be auto-recorded against production and only diffed on TEST with the relevant
kill-switch flipped on a canary, because capturing a golden performs the mutation:

- `gallery.json` → `gallery_add_mobile` — multipart S3 upload + Mongo insert, `@MigrationWrite`.
- `support.json` → `support_costomer_query_init` (`@MigrationWrite`), `support_refund_amount`
  (MONEY, `SUPPORT_REFUND_EXECUTION_ENABLED`, human review).
- `user-cons-write.json`, `writes.json` — `@MigrationWrite` user/consultant mutations.
- `wallet-writes.json` — Razorpay order creation + call-time grant (`WALLET_EXECUTION_ENABLED`),
  confirmed by Node `confirm-payment` on TEST (see `PARITY_SIGNOFF.md`).
- `auth.json` — `send-otp` sends a real MSG91 SMS; `user/verify-otp`, `cons/verify-otp`,
  `user/register` mint/update accounts and return a fresh JWT. Record on a throwaway number.
- `user-session.json` → `user_session_book` — APP-CRITICAL, `@MigrationWrite` **and** gated by
  `CALL_EXECUTION`/`SOCKET`/timer; returns the disabled envelope unless all three are on.
- `cons-session.json` — `init` + live-event/waitlist mutations; `refund_waitlist_immediate` is
  MONEY (double-gated). `init` diffs vs Node while `SESSION_EXECUTION` is OFF — expected.
- `cons-availability.json`, `cons-feedback.json`, `cons-seed.json` — `@MigrationWrite` consultant
  mutations (availability flags/slots, feedback flag/reply, device/FCM token).
- `user-app-critical.json` — `seed/device`, `relation-action`, `feedback` are `@MigrationWrite`;
  `feedback` keeps the faithful Node NPE-on-unknown-waitlist quirk.

All of the above carry `"write": true`, so they are skipped unless `RUN_WRITES=1` (see above).

## To advance an endpoint to DIFF-CLEAN

1. Stand up the TEST Node server + point `record.js` at it; capture the golden (read routes
   only, or writes on a disposable TEST account with the switch on).
2. Run `run.js` against Java; add genuinely volatile fields (timestamps, freshly-minted `_id`,
   tokens, Redis-clock remaining-time) to the `normalize.js` ignore list — **never** edit the
   golden to pass.
3. Flip the row to DIFF-CLEAN here, tick the matching `PARITY_SIGNOFF.md` box, and only then is
   the route eligible for `gateway/nginx-allowlist.conf`.
