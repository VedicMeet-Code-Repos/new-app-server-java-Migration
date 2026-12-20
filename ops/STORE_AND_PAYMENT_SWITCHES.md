# Store (cart / e-commerce / Remedy Studio) and recharge — switches for the TEST server

Read from the code (`application.yml` and the `Ecommerce*Service` classes), not yet exercised end to end.
Put the values in your own `.env.local` / the test server's env file. Never commit real keys.
Payments themselves run in the separate `payment-service`; the app-server only needs to be able to talk to it.

## Why cart and store payment fail by default

Every e-commerce feature defaults to **off**, and a feature only works when ALL of these hold:

1. its `*_ENABLED` switch is true
2. its `*_REVIEW_APPROVED` switch is true
3. `MIGRATION_WRITES_ENABLED=true`
4. for cart, checkout, orders and events: `VEDICMEET_OWNERSHIP_ECOMMERCE_<NAME>=java`

If (1) is set without the others the app refuses to start (`ECOMMERCE_CART_OWNERSHIP_REVIEW_REQUIRED`).
`java` ownership means Java is the only writer for that area: do not run the Node app-server against the same
database for the same features at the same time.

## Store without online payment (cart, COD, wallet, orders)

```
MIGRATION_WRITES_ENABLED=true
ECOMMERCE_CART_ENABLED=true            ECOMMERCE_CART_REVIEW_APPROVED=true      VEDICMEET_OWNERSHIP_ECOMMERCE_CART=java
ECOMMERCE_CHECKOUT_ENABLED=true        ECOMMERCE_CHECKOUT_REVIEW_APPROVED=true  VEDICMEET_OWNERSHIP_ECOMMERCE_CHECKOUT=java
ECOMMERCE_WALLET_ENABLED=true          ECOMMERCE_WALLET_REVIEW_APPROVED=true
ECOMMERCE_ORDERS_ENABLED=true          ECOMMERCE_ORDERS_REVIEW_APPROVED=true    VEDICMEET_OWNERSHIP_ECOMMERCE_ORDERS=java
ECOMMERCE_EVENTS_ENABLED=true          ECOMMERCE_EVENTS_REVIEW_APPROVED=true    VEDICMEET_OWNERSHIP_ECOMMERCE_EVENTS=java
```

## Store online payment (Razorpay etc. through payment-service)

Adds to the block above:

```
ECOMMERCE_ONLINE_ENABLED=true          ECOMMERCE_ONLINE_REVIEW_APPROVED=true
ECOMMERCE_PAYMENT_PROVIDER_ENABLED=true
ECOMMERCE_PAYMENT_SERVICE_URL=<https URL of the payment-service, or http://localhost:<port>>
ECOMMERCE_PAYMENT_SERVICE_API_KEY=<same value as INTERNAL_API_KEY in payment-service>
```

## Wallet recharge (coins)

The recharge screen calls `POST /v1/payment/init` on the app-server, then `POST /api/payment/create` and
`/api/payment/confirm` on the payment-service directly from the phone (`MICRO_PAYMENT_SERVICE_URI`).
So for recharge to work:

- `MICRO_PAYMENT_SERVICE_URI` in the app must point at a payment-service that uses the **same JWT secret and the
  same database** as this Java test server. If it still points at production it will reject the test token.
- `PHONEPE_ENABLED=true` only if you test PhonePe (`/v1/payment/phonepe-initiate`).
- Java's own recharge-order route (`/v1/payment/create`, not used by the current app) needs
  `PAYMENT_SERVICE_ENABLED=true`, `PAYMENT_SERVICE_URL`, `PAYMENT_SERVICE_API_KEY`.

## Remedy Studio

```
REMEDY_OUTBOUND_ENABLED=true           # chat-server thread/message calls, push, notification rows, socket events
REMEDY_ONLINE_PAYMENT_ENABLED=true     # only for paying online; wallet and free orders do not need it
REMEDY_PAYMENT_SERVICE_URL=<payment-service URL>
INTERNAL_API_KEY=<same internal key as payment-service>   # only for admin order-sync
```

Not ported in Java: remedy call initiate (`REMEDY_CALL_NOT_PORTED`), remedy call logs, the
`get-remedy-session-details` socket event, `POST /v1/ecommerce/cart/coupon`, `POST /v1/ecommerce/booking/quote`.
