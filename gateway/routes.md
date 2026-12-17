# Gateway route list

Routes the gateway may send to the Java service. `tools/gen_allowlist.py` turns the ticked
rows into the allow-list in `gateway/nginx-allowlist.conf`. Tick *Diff clean* only after the
Java response matches Node on the TEST server.

| Endpoint | Diff clean |
|---|---|
| `GET /master` | ☐ |
| `GET /cons/availability/online-time` | ☐ |
| `GET /v1/category` | ☐ |
| `GET /v1/cms/details` | ☐ |
| `GET /v1/gallery` | ☐ |
| `GET /v1/explore` | ☐ |
| `GET /updates/manifest.json` | ☐ |
| `GET /v1/membership-discount` (+ `/details`) | ☐ |
| `GET /v1/notification` (+ `/count`) | ☐ |
| `GET /v1/support/i18n` (+ list) | ☐ |
| `GET /user/available_balance` | ☐ |
| `GET /v1/banner` (user) | ☐ |
| `GET /v1/banner` (cons) | ☐ + **write check** |
| `GET /guide_me` | ☐ |
| `GET /strings_per_service` | ☐ |
| `GET /membership` | ☐ |
| `GET /coupon` | ☐ |
| `GET /user/cons/get-single` | ☐ |
| `GET /user/cons/available-coupon` | ☐ |
| `POST /user/cons/consultant_list` | ☐ |
| `GET /v1/explore/comments` | ☐ |
| `GET /v1/explore/bookmark_list` | ☐ |
| `GET /v1/explore/counts` | ☐ |
| `GET /user/cons/consultant_leave_a_message` | ☐ + **write check** |
| `GET /user/wallet/pending-purchase` | ☐ + **write check** |
| `POST /user/wallet/create-order` | ☐ + **money** |
| `POST /user/wallet/playstore-review-added` | ☐ + **write check** |
| `GET /v1/offers/analytics/coupon-offer` | ☐ |
| `GET /v1/offers/analytics/consultant-coupon` | ☐ |
| `GET /v1/offers/consultant/coupons` | ☐ |
| `POST /v1/offers/eligible` | ☐ |
| `POST /v1/offers/consume` | ☐ + **write check** |
| `POST /v1/offers/shown` | ☐ + **write check** |
| `POST /v1/offers/remove` | ☐ + **write check** |
| `POST /v1/offers/active` | ☐ + **write check** |
| `POST /v1/offers/v2/validate-coupon` | ☐ + **write check** |
| `POST /user/applied_coupon` | ☐ + **write check** |
| `PUT /user/save_amount_membership` | ☐ |
| `POST /v1/crypto/encrypt` | ☐ |
| `POST /v1/crypto/decrypt` | ☐ |
| `GET /master/getCategory` | ☐ |
| `GET /v1/support/query` | ☐ |
| `GET /v1/support/support-number` | ☐ |
| `GET /v1/support/chat` | ☐ |
| `GET /v1/support/costomer_message_count` | ☐ |
| `GET /v1/support/consultant/support_queries` | ☐ |
| `GET /v1/support/consultant/read_list` | ☐ + **write check** |
| `GET /v1/support/costomer_query` | ☐ |
| `GET /v1/support/admin_query` | ☐ |
| `POST /v1/support/costomer_query_init` | ☐ + **write check** |
| `POST /v1/support/refund/amount` | ☐ source failure + gate |
| `POST /v1/gallery/add` (mobile) | ☐ + **write check** |
