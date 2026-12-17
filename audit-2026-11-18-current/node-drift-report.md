# Node drift since the Java port snapshot

Snapshot: `C:\Users\tiwaris5\vedicmeet-build\snapshots\parity-final-20261117-1332\node-bf308ee`  ->  production: `C:\Users\tiwaris5\vedicmeet-build\snapshots\parity-final-20261117-1332\node-735a12d`

Node routes: 785 (snapshot 731). NEW 54, CHANGED 156, SAME 575.

## App calls vs Node drift

| Group | Count | Meaning |
|---|---:|---|
| A. In Java, Node CHANGED since snapshot | 29 | Java copy is stale: re-port from production |
| B. In Java, Node route NEW since snapshot | 0 | Java path exists but was written without the production source |
| C. NOT in Java, Node has it | 3 | Port needed before the app can use Java |
| D. Not in Node either | 8 | Other server, dead call, or path form mismatch |
| E. In Java, Node unchanged | 77 | Port is based on current logic |

### A. In Java but Node changed after the snapshot

| Method | Path | Apps | Node file | What changed |
|---|---|---|---|---|
| POST | `/auth/cons/verify-otp` | consultant | rest-apis\modules\auths.js | verifyOTP() changed +0/-3 |
| POST | `/auth/send-otp` | consultant | rest-apis\modules\auths.js | route +0/-1; sendOTP() changed +2/-3 |
| POST | `/auth/user/verify-otp` | user | rest-apis\modules\auths.js | verifyOTP() changed +0/-3 |
| PUT | `/cons/availability/sessions-status` | consultant | rest-apis\modules\consultant\availability.js | route +22/-1; cancelOfferFromWaitlist() changed +5/-28; getActiveOffer() changed +75/-16; calculateSessionPriceAndDuration() changed +13/-128; consultantCancelledCall() changed +3/-0; cancelCall() changed +18/-4; initiateCall() changed +100/-82; +4 more |
| GET | `/cons/session/active_waitlist` | consultant | rest-apis\modules\consultant\session.js | route +10/-0 |
| POST | `/cons/session/generate_token_1to1` | consultant | rest-apis\modules\consultant\session.js | route +3/-3; generateToken() changed +6/-5 |
| GET | `/cons/session/init` | consultant | rest-apis\modules\consultant\session.js | route +47/-1; getActiveOffer() changed +75/-16; calculateSessionPriceAndDuration() changed +13/-128; initiateCall() changed +100/-82; send() changed +52/-13; getConsultantWaitlist() changed +19/-1; throwError() new |
| POST | `/cons/session/notify_user_to_connect` | consultant | rest-apis\modules\consultant\session.js | getActiveOffer() changed +75/-16; calculateSessionPriceAndDuration() changed +13/-128; initiateCall() changed +100/-82; send() changed +52/-13; throwError() new |
| POST | `/cons/session/refund_waitlist_immediate` | consultant | rest-apis\modules\consultant\session.js | send() changed +52/-13 |
| POST | `/cons/session/take_offline_session` | consultant | rest-apis\modules\consultant\session.js | getActiveOffer() changed +75/-16; calculateSessionPriceAndDuration() changed +13/-128; initiateCall() changed +100/-82; send() changed +52/-13; throwError() new |
| GET | `/cons/session/waitlist_history` | consultant | rest-apis\modules\consultant\session.js | route +116/-5 |
| GET | `/user/cons/get-single` | user | rest-apis\modules\user\cons.js | _emptyConsultantStatusResponse() new; _normalizeConsultantId() new; getConsultantStatus() changed +5/-76; getConsultantStatusBatch() new |
| PUT | `/user/seed/device` | user | rest-apis\modules\user\seed.js | route +6/-2 |
| POST | `/user/session/book` | user | rest-apis\modules\user\session.js | route +153/-82; getActiveOffer() changed +75/-16; getUserSegments() changed +24/-43; isWithinDailyTimeWindow() new; calculateSessionPriceAndDuration() changed +13/-128; callMissedCallingNextConsultant() changed +6/-2; initiateCall() changed +100/-82; +4 more |
| POST | `/user/session/coupon-status` | user | rest-apis\modules\user\session.js | route +20/-2; validateCouponForConsultation() changed +37/-13; validateCouponForRecharge() changed +37/-4 |
| POST | `/user/session/generate_token_1to1` | user | rest-apis\modules\user\session.js | route +3/-4; generateToken() changed +6/-5 |
| GET | `/user/session/waitlist-history` | user | rest-apis\modules\user\session.js | route +10/-0 |
| GET | `/user/session/waitlist-status` | user | rest-apis\modules\user\session.js | route +65/-44 |
| POST | `/user/wallet/create-order` | user | rest-apis\modules\user\wallet.js | createOrder() new; createOrder() changed +12/-5 |
| GET | `/v1/banner` | user | rest-apis\modules\banner.js | _fetchBannerHome() changed +23/-249 |
| GET | `/v1/cons/order/history` | user | rest-apis\modules\consultant\consultant.js | route +1/-1 |
| PUT | `/v1/explore/action` | user | rest-apis\modules\explore.js | action() changed +23/-0 |
| POST | `/v1/feedback/add` | user | rest-apis\modules\feedback.js | addFeedback() changed +2/-2 |
| POST | `/v1/payment/create` | user | rest-apis\modules\transaction.js | createOrder() changed +13/-6 |
| POST | `/v1/payment/init` | user | rest-apis\modules\transaction.js | orderInitiate() changed +9/-2 |
| POST | `/v1/payment/via_wallet` | user | rest-apis\modules\transaction.js | paymentFromWallet() changed +4/-0 |
| POST | `/v1/support/chat_send` | user | rest-apis\modules\support.js | route +1/-1; awsUpload() changed +14/-3; supportChat() changed +1/-1 |
| POST | `/v1/support/costomer_query_init` | user | rest-apis\modules\support.js | awsUpload() changed +14/-3; consultQuerysupportChatInit() changed +1/-1 |
| PUT | `/v1/user/update` | user | rest-apis\modules\user\index.js | awsUpload() changed +14/-3 |

### B. In Java but Node route is newer than the snapshot

| Method | Path | Apps | Node file | What changed |
|---|---|---|---|---|

### C. Missing in Java, present in Node production

| Method | Path | Apps | Node file | What changed |
|---|---|---|---|---|
| PUT | `/user/test/update-subscription` | user | rest-apis\modules\user\test.js |  |
| PUT | `/user/test/update-wallet` | user | rest-apis\modules\user\test.js |  |
| POST | `/user/wallet/test-verify-payment` | user | rest-apis\modules\user\wallet.js |  |

### D. Not found in Node production

| Method | Path | Apps | Node file | What changed |
|---|---|---|---|---|
| GET | `/cons/sessions/call_status` | consultant | - |  |
| DELETE | `/v1/delete` | user | - |  |
| PUT | `/v1/log_out` | user | - |  |
| GET | `/v1/user/bonus_consultancy` | user | - |  |
| GET | `/v1/user/savemessage/list` | user | - |  |
| PUT | `/v1/user/streakupdate` | user | - |  |
| PUT | `/v1/user/update_poll_message` | user | - |  |
| POST | `/v2/auth/send-otp` | user | - |  |
