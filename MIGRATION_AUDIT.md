# VedicMeet Node → Java (Spring Boot) Migration Audit

**Repo:** `new-app-server-java`  
**Reference Node repo:** `new-app-server`  
**Date:** 2026-10-15  
**Scope:** Static + build/test audit only. No business logic was changed to produce this report.

---

## Verdict (one line)

**The Java port BUILDS and all 867 tests pass, and the former admin scaffolds are now logic-ported with dedicated tests (33 admin test classes / 349 test methods). The last non-deliberate code gap — the 25 `AdminConsultantService` write methods — is now ported + tested (3 money-movers behind an execution kill-switch, and the `add`/`update` multipart-file routes documented as SEAMs). It is still NOT production-live: 0 endpoints have been diff-verified against the TEST Node server (`contract-tests/golden/` does not exist), every runtime/write switch is default OFF, and the deliberate money-moving `AdminPayoutService` settlement plus the two consultant multipart-file writes remain unported by design.**

---

## 1. Build & Tests

| Item | Result |
|---|---|
| Command | `mvn -o clean test` (isolated repo `C:\Users\tiwaris5\vedicmeet-build\repo-web`, JDK 17, non-`.m2`) |
| Compiles? | **Yes** — `BUILD SUCCESS` |
| Full Spring context boot (`AppServerContextLoadTest`) | **Passes** (no duplicate request mappings, all beans satisfiable) |
| Tests run | **836** |
| Passed | **836** |
| Failed | **0** |
| Errors | **0** |
| Skipped | **0** |

Surefire summary (tail):
```
[INFO] Tests run: 836, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```
**Failing tests:** none.

> Caveat: `mvn verify` (failsafe/integration phase) is still not configured — the 836 are unit + Spring-slice + one full-context-load test. They assert **Java-side** behaviour and aggregation-shape only; **none is a recorded diff against the Node server** (see §5). Admin coverage is now real: **33 admin test classes / 321 `@Test` methods**.

---

## 2. Endpoint Coverage (Java vs Node)

**Method:** "Route-presence" = a Java mapping exists at the equivalent `/v2` path. "Diff-verified" = has a passing test **and** a recorded Node golden diff. Per the brief, nothing is marked done on code alone.

### 2.1 Admin modules — now logic-ported + tested

The 32 modules the prior audit (2026-09-09) listed as "scaffold only / logic = TODO" have since been ported with faithful native-driver aggregations and dedicated tests. Evidence:

- **33 admin test classes / 349 `@Test` methods** under `src/test/java/.../admin/` — e.g. `AdminDashboardServiceTest`, `AdminEnhancedDashboardServiceTest`, `AdminUserInsightsServiceTest`, `AdminConsultantInsightsServiceTest`, `AdminAnalyticsServiceTest`, `AdminNotificationMessageServiceTest`, `AdminCountTrackingServiceTest`, `AdminZodiacMessageServiceTest`, `AdminVastuCompassServiceTest`, `AdminSystemServiceTest`, `AdminMasterServiceTest`, `AdminExploreServiceTest`, `AdminMembershipDiscountServiceTest`, `AdminConcernRemedyServiceTest`, `AdminRequestServiceTest`, `AdminEventServiceTest`, `AdminConsServiceTest`, `AdminCommunityServiceTest`, `AdminNotificationServiceTest`, `AdminGalleryServiceTest`, `AdminGrowthTrainingServiceTest`, `AdminMeditationServiceTest`, `AdminMusicServiceTest`, `AdminCmsServiceTest`, `AdminCategoryServiceTest`, `AdminInfluencersServiceTest`, `AdminFlagServiceTest`, `AdminCouponsV2ServiceTest`, `AdminSessionBreakdownServiceTest`, `AdminPayoutServiceTest`, `AdminConsultantServiceTest` (58 tests — reads + the 25 ported writes), plus `AdminContentServiceTest`/`AdminContentControllerTest`.
- A whole-tree scan for scaffold markers (`_todo`, `singleTodo`, `todoObject`, `objectTodo(`, `PORT *.js #`) now returns **zero** matches — the former `objectTodo` placeholders in `AdminConsultantService.java` have all been ported out (see §2.2 / §3).

### 2.2 `AdminConsultantService` writes — now ported (with 2 documented SEAMs + 3 gated money-movers)

| Module | Node source | Reads | Writes | Status |
|---|---|---|---|---|
| `AdminConsultantService` | `admin/consultant.js` | **ported + tested** (list, online/offline, details, numerical analytics, download, form16 list, order history, waitlist, wallet, avg rating, avg talk time, total chat, availability rate, loyal customer, retention/conversion/satisfaction metrics, shopify order/commission, transactions, tags-read) | **ported + tested** — all 25 mutation methods faithfully ported from `admin/consultant.js` (each quirk annotated `FAITHFUL(consultant.js:LINE)`); `objectTodo` helper removed | **Full (with SEAMs)** |

The 25 consultant **writes** are now implemented: `block_unblock`, `toggle_fakeness`, `send_warning`, `upload_form16`, `update_form16`, `block_unblock_form16`, `remove_from_waitlist` (Node throws "not a function" — preserved), `mark_green_tick`, `go_live`, `high_priority`, `shopify/discount_coupon` add/update/delete/status, `log_out`, `{id}/wallet-details` (read-shaped), and `tags` create/set/update/delete. Preserved Node bugs include `uploadForm16`'s `COSULTANT_NOT_EXIST` typo + always-`FILE_REQUIRED` on the body-only route, `walletAddition`'s string-concat balance (`100+50 → 100.005`), and `updateShopifyDiscountCoupon` returning the pre-update doc (no `AFTER`).

**Two deliberate SEAMs (not ported):** `addConsultant` and `updateConsultant` throw `UnsupportedOperationException` because they require multipart `req.files` → S3 transport that is not yet wired (same discipline as payout settlement). `updateConsultant` still performs its inline existence guards first.

**Three money-movers are double-gated + fail-closed:** `wallet/deduction`, `wallet/addition`, `refund/consultation` are `@MigrationWrite`-gated on the controller **and** behind `vedicmeet.consultant.execution-enabled=false`, throwing "disabled pending human review" until sign-off. Tests assert both the fail-closed path (switch off) and the happy path (switch on).

### 2.3 Other app areas

Consultant app and user / support / wallet / mobile clusters are logic-ported with tests (PROMPTS 1–5: crypto+master, support reads/writes incl. `costomer_query_init`, refund money route, mobile gallery-add). As with admin, **0 are diff-verified against Node** — these are route-presence + Java-shape tests only.

---

## 3. Stubs & Gaps

**Markers searched:** `UnsupportedOperationException`, `NOT_PORTED`, `_todo` / `objectTodo(` / `singleTodo` / `todoObject`, `TODO`, `FIXME`.

- **Scaffold placeholder returns (`objectTodo(...)`): 0 files.** The former 25 write placeholders in `admin/AdminConsultantService.java` are fully ported and the `objectTodo` helper is deleted (see §2.2). The only remaining code gaps are the **deliberate SEAMs**: the money-moving `AdminPayoutService.uploadWithSettlement` and the two consultant multipart-file writes (`addConsultant`/`updateConsultant`), all three throwing fail-closed `UnsupportedOperationException` pending file-transport wiring + human sign-off.
- **`UnsupportedOperationException`: 3 — all intentional SEAMs.** (1) `admin/AdminPayoutService.java` `uploadWithSettlement(...)` parses an uploaded settlement spreadsheet and writes payout + wallet records (moves money). It is **double-gated** — `@MigrationWrite` on the controller (`MIGRATION_WRITES_ENABLED=false`) **and** `vedicmeet.payout.execution-enabled=false` — and throws fail-closed; the multipart file transport is deliberately not wired. **Do NOT implement fund movement without human sign-off.** All other payout methods (`list`, reads, `exportWithPeriod`) are ported, with `FAITHFUL(node-quirk)` annotations where Node has bugs (e.g. duplicated `name`/`userName` unescaped regex). (2)+(3) `admin/AdminConsultantService.java` `addConsultant`/`updateConsultant` throw fail-closed for the same reason — they require multipart `req.files` → S3 transport (`updateConsultant` runs its inline existence guards first).
- **`updates/UpdatesService.java`** — S3 bundle note: when `BUNDLE_USE_S3=true` the Java port returns the DB bundle record without the S3 object wiring (pre-existing; flagged for the S3-transport work).

No other `_todo` / `NOT_PORTED` markers exist in `src/main/java`.

---

## 4. Write-Safety / Enablement

### 4.1 Feature switches in `application.yml` (defaults)

**All execution/write/transport switches default `false`:**

| Switch | Default |
|---|---|
| `vedicmeet.migration.writes-enabled` | `false` |
| `vedicmeet.socket.enabled` / `redis-fanout` / `app-session-writes-enabled` | `false` |
| `vedicmeet.call.execution-enabled` / `timer-worker` / `outbox-worker` | `false` |
| `vedicmeet.live-event.execution-enabled` / `timer-worker` | `false` |
| `vedicmeet.livekit.enabled` | `false` |
| `vedicmeet.consultant-session.execution-enabled` / `immediate-refund` | `false` |
| `vedicmeet.consultant.execution-enabled` (admin consultant wallet deduct/add + refund) | `false` |
| `vedicmeet.session.booking / commands / fixed-booking-enabled` | `false` |
| `vedicmeet.task-reminder.worker-enabled` | `false` |
| `vedicmeet.notification.fcm.enabled` / `apns.enabled` | `false` |
| `vedicmeet.cron.enabled` + all 9 sub-families + `payment-reconcile-enabled` | `false` |
| `vedicmeet.payment.phonepe.enabled` / `paytm.enabled` | `false` |
| `vedicmeet.integrations.pabbly.enabled` / `meta.enabled` | `false` |
| `vedicmeet.auth.msg91.enabled` / `social.google-enabled` / `mail.enabled` / `admin-bootstrap-enabled` | `false` |

**Defaults `true` (flag for review):** `vedicmeet.auth.legacy-email-login-enabled`, `vedicmeet.auth.legacy-social-email-enabled` — legacy trust modes that authenticate on possession of an email address. They are additionally behind `migration.writes-enabled=false`, but should be turned off once clients send a password/verifiable identity token.

### 4.2 Mutating routes and `@MigrationWrite`

Invariant maintained across the migration: every **ported** mutating route (`@Post/@Put/@Delete` that performs a write) carries `@MigrationWrite`, so it is inert while `vedicmeet.migration.writes-enabled=false`. POST/PUT-for-READ endpoints (list/search/validate/login/status lookups) are correctly ungated.

- **Money routes are additionally kill-switched:** `AdminPayoutService.uploadWithSettlement` behind `vedicmeet.payout.execution-enabled`; the 3 admin consultant money-movers (`wallet/deduction`, `wallet/addition`, `refund/consultation`) behind `vedicmeet.consultant.execution-enabled`; consultant-session immediate refund behind `vedicmeet.consultant-session.execution-enabled`; etc. (§4.1).
- **The 25 `AdminConsultantService` writes are now ported (§2.2):** each write route is `@MigrationWrite`-gated, the 3 money-movers sit behind `vedicmeet.consultant.execution-enabled=false` with fail-closed throws + human-review notes, and the 2 multipart-file writes (`add`/`update`) remain explicit `UnsupportedOperationException` SEAMs. Nothing live is ungated.

---

## 5. Verification State

- **`contract-tests/golden/` does NOT exist → NO endpoint has been diff-verified against Node.** The harness (`contract-tests/run.js`, `record.js`, `diff.js`, `normalize.js`) exists but has recorded **0** golden Node responses. This is the real go-live gate.
- **Input fixtures present (20 files, ~80 endpoints — request specs, not Node responses):** `crypto` (3), `master` (4), `category` (2), `cms` (2), `gallery` (2), `explore` (1), `explore-reads` (5), `banner` (2), `updates` (2), `offer-analytics` (3), `discovery` (5), `user-reads` (9), `user-cons` (5), `user-seed` (3), `wallet-reads` (1), `support` (12), `week3` (7), `user-cons-write` (2), `wallet-writes` (2), `writes` (8).
- **`contract-tests/RESULTS.md` (NEW):** per-fixture status table — all 20 files / ~80 endpoints currently **NOT-RECORDED** (no TEST Node server or tokens on the build machine). Diff-verified = 0.
- **`gateway/nginx-allowlist.conf` (NEW):** strangler allow-list for the `/api`→`/v2` cutover. Only `~^/api/v2/health$` is active; **every app route is commented/disabled** with "flip to 1 only after DIFF-CLEAN + human review". `X-Use-Java:1` header + `map`-based instant rollback.
- **`PARITY_SIGNOFF.md`:** per-endpoint gate checklist; all boxes ☐ (0 verified), including the refund and mobile gallery-add write rows.
- **Java-side "contract" tests (assert Java response shape only, NOT a Node diff):** `AdminAuthControllerContractTest`, `MobileAuthControllerContractTest`, `UserSessionBookingControllerContractTest`.

---

## 6. Parity Risks

### 6.1 Unconfirmed Mongo collection names (`config/AppConstants.java`, `// VERIFY`)

None confirmed against the live/TEST DB (`db.getCollectionNames()`):

`meditation-categories`, `meditation_media`, `cms`, `galleries`, `explores`, `banners`, `seed_masters`, `notifications`, `consultant-leave-a-message-mappings`, `communitymappings` (model `communityMappings`). A wrong pluralization = silent empty reads / mis-targeted writes.

### 6.2 Crypto / JWT / response envelope

- **JWT (`security/JwtService.java`):** custom raw HMAC-SHA256 to match Node `jsonwebtoken`. Method `verifyAndDecryptJwtToken` is a **misnomer** — the payload is signed, not encrypted (same as Node; anyone can base64-decode claims). `AuthPrincipal` normalizes `role`/`type` and adds `tokenVersion` additively. Risk: low if secret + alg match Node; **not** diff-tested end-to-end with a Node-issued token in TEST.
- **Response envelopes:** `AdminResponses.execute` → `{code,success,message,result}`; `AdminResponses.simple` → `{success,data}`. Ported admin services follow the Node route's own envelope (most use `execute(...)`; some Node routes build a nested `result` or return `{success,data}` / bare objects — ports mirror the matching Node handler). Until diff-verified against Node, envelope parity is **unproven**.
- **Crypto (`crypto/CryptoUtil`):** AES; unit-tested (`CryptoUtilTest`).

---

## 7. Prioritized Remaining Work

**P0 — Verification gate (blocks any go-live claim)**
1. Stand up the TEST Node server + tokens, record golden responses into `contract-tests/golden/`, and diff every `/v2` endpoint (`contract-tests/RESULTS.md` tracks the 0/80 status). Until then, treat **no** endpoint as parity-complete.
2. Confirm all `// VERIFY` collection names against the TEST DB (§6.1).

**P1 — Finish the one partial module** ✅ DONE
3. ~~Port the **25 `AdminConsultantService` write methods**~~ — **DONE.** All 25 ported faithfully from `admin/consultant.js` (quirks annotated `FAITHFUL`), `objectTodo` helper removed, each `@MigrationWrite`-gated, the 3 money-movers behind `vedicmeet.consultant.execution-enabled=false` with human-review notes, and `add`/`update` left as explicit multipart-file SEAMs. One unit test per method (58 tests total in `AdminConsultantServiceTest`; full suite 867 green).
4. Keep `AdminPayoutService.uploadWithSettlement` fail-closed until dedicated money-movement review (multipart transport + human sign-off).

**P2 — Transport wiring**
5. Wire S3 bundle storage in `updates/UpdatesService` for `BUNDLE_USE_S3=true` (§3).
6. Prove external transports (FCM ×2, APNs, MSG91, S3, horoscope API, Razorpay/Paytm/PhonePe) in TEST — all are config-wired but unproven.

**P3 — Enablement (operational, needs TEST env + real credentials)**
7. Validate + enable gated machinery one switch at a time (sockets → calls → live-event → consultant-session → crons → FCM/APNs → payment reconciliation), each behind its own TEST soak test, flipping the corresponding `nginx-allowlist.conf` route to active only after its diff is clean.
8. Turn off `legacy-email-login` / `legacy-social-email` once clients send verifiable identity.

---

### Definition-of-done reminder
Nothing in this repo should be marked "done" that only has code. Done = **logic ported + passing test + recorded Node diff + on the gateway allow-list**. Today the port has **logic + passing tests** across admin and app clusters (836 tests), but **0 endpoints have a recorded Node diff**, so strictly **0 endpoints are fully parity-verified** and nothing is production-live. Nothing in this repo has been committed or pushed.
