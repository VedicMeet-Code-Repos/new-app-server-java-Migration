package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ⚠⚠ HIGH-RISK / SHADOW-ONLY — HUMAN REVIEW REQUIRED BEFORE ENABLING ⚠⚠
 *
 * Faithful port of Node {@code TransactionService.confirmPaymentWithWebhook} + the credit half of
 * {@code creditAndDebitOnWallet} (utils/classes/transaction.js) — the Razorpay
 * {@code POST /confirm/webhook} money path. Its route exists but execution defaults OFF. Per
 * COPILOT_HANDOFF.md Prompt D it must run in shadow and be reconciled against Node before it can
 * become a source of truth. Do NOT cut over.
 *
 * Idempotency contract (mirrored from tests-integration/payment/payment-webhook.test.js):
 *   1. captured + tx INITIATED  → credit user.wallet ONCE, write ONE ledger row, mark COMPLETED,
 *      return the invoice email/payload. The credit is guarded by the ATOMIC
 *      INITIATED→COMPLETED financial-snapshot transition; only one
 *      concurrent/duplicate webhook can win it.
 *   2. duplicate delivery (tx already COMPLETED/paid, or the atomic update returns null)
 *      → NO wallet credit, NO ledger row, but the webhook IS still audited, and no email.
 *   3. explicit payment.failed -> guarded FAILED, no credit; other events are audit-only.
 *   4. unknown order → throw "Order is not present or this order id and user" (audit already written).
 *
 * The webhook audit row is written FIRST, unconditionally, exactly like Node.
 *
 * NOTE: the credited wallet here is the PLAIN `user.wallet` number (what the Node webhook path and
 * the Jest test use) — NOT the AES-encrypted `coins` wallet used by the consultation-billing path.
 */
@Service
public class PaymentWebhookService {

    private final WalletGateway gateway;
    private final TransactionTemplate transactionTemplate;
    private final RechargeCouponRewardService couponRewards;
    private final InternalPaymentOrderReader orders;
    private final PaymentProviderVerifier providers;

    @Autowired
    public PaymentWebhookService(WalletGateway gateway, MongoTransactionManager transactionManager,
                                 RechargeCouponRewardService couponRewards, InternalPaymentOrderReader orders,
                                 PaymentProviderVerifier providers) {
        this.gateway = gateway;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.couponRewards = couponRewards;
        this.orders = orders; this.providers = providers;
    }

    /** Unit-test constructor: production always uses the transactional constructor above. */
    PaymentWebhookService(WalletGateway gateway, InternalPaymentOrderReader orders, PaymentProviderVerifier providers) {
        this.gateway = gateway;
        this.transactionTemplate = null;
        this.couponRewards = null;
        this.orders = orders; this.providers = providers;
    }

    @SuppressWarnings("unchecked")
    public WebhookResult confirmPaymentWithWebhook(Map<String, Object> requestData) {
        // (1) always audit the raw webhook first — even for unknown orders / duplicates.
        gateway.saveWebhookAudit(requestData);
        String event = requestData.get("event") instanceof String value ? value : "";
        boolean capture = "payment.captured".equals(event) || "order.paid".equals(event);
        if (!capture && !"payment.failed".equals(event)) return WebhookResult.ignored();
        Map<String, Object> entity = paymentEntity(requestData);
        String orderId = identifier(entity.get("order_id"), "order_"), paymentId = identifier(entity.get("id"), "pay_");
        if (!(capture ? "captured" : "failed").equals(entity.get("status"))) {
            throw new IllegalArgumentException("Payment event and state do not match");
        }
        // Index verification / provider HTTP must not run inside a Mongo transaction.
        Document tx = orders.unique(orderId);
        if (tx == null) throw new RuntimeException("Order is not present or this order id and user");
        if (!"razorpay".equals(providers.gateway(tx))) throw new IllegalArgumentException("Payment gateway does not match");
        PaymentConfirmationSnapshot authority = PaymentConfirmationSnapshot.capture(tx);
        if (!"INITIATED".equals(tx.get("status"))) return WebhookResult.alreadyProcessed();
        if (capture) {
            providers.verifySignedRazorpayCapture(tx, orderId, paymentId, entity);
            providers.verify(tx, orderId, paymentId, true);
        }
        return transactionTemplate == null ? processPayment(authority, paymentId, capture, entity)
                : transactionTemplate.execute(status -> processPayment(authority, paymentId, capture, entity));
    }

    private WebhookResult processPayment(PaymentConfirmationSnapshot authority, String paymentId,
                                         boolean capture, Map<String, Object> entity) {
        requireUnchanged(authority);
        if (capture) {
            // (2) atomic INITIATED -> COMPLETED. Losers of the race get null and must not credit.
            Document updated = gateway.atomicCompleteVerified(authority, paymentId);
            if (updated == null) { requireUnchanged(authority); return WebhookResult.alreadyProcessed(); }

            double coins = num(updated.get("coins"));
            gateway.creditUserWallet(updated.get("userId"), coins);
            Document ledger=buildLedger(updated,coins).append("_id",new org.bson.types.ObjectId());
            gateway.insertWalletLedger(ledger);
            gateway.stageRechargeExtension(updated.get("userId"),coins,ledger.get("_id"));
            if (couponRewards != null) couponRewards.process(updated);

            Document user = gateway.findUser(updated.get("userId"));
            String email = userEmail(user);
            Document payload=PaymentReceiptPayloads.body(updated,user,entity);
            gateway.stagePaymentReceipt(updated,user,entity,ledger.get("_id"));
            // The durable worker assigns the reviewed serial before external delivery. Returning
            // this internal result does not send mail or leak it in the provider acknowledgment.
            return WebhookResult.credited(email,payload);
        } else {
            boolean failed = gateway.atomicFailVerified(authority, paymentId);
            if (!failed) requireUnchanged(authority);
            return failed ? WebhookResult.failed() : WebhookResult.alreadyProcessed();
        }
    }

    private void requireUnchanged(PaymentConfirmationSnapshot authority) {
        if (!authority.matches(gateway.findTransactionByOrderId(authority.orderId()))) {
            throw new IllegalStateException("Stored payment changed; retry status verification");
        }
    }

    private String identifier(Object value, String prefix) {
        if (!(value instanceof String text) || !text.matches(prefix + "[a-zA-Z0-9]{1,128}")) {
            throw new IllegalArgumentException("Invalid payment event identifier");
        }
        return text;
    }

    /** payloadForWallet for the credit branch (transactionType 0). coins = coins + extraCoins(0). */
    private Document buildLedger(Document tx, double coins) {
        return new Document("userId", tx.get("userId"))
                .append("consultantId", null)
                .append("transactionId", tx.get("_id"))
                .append("walletDeductReason", "")
                .append("transactionFor", "topup")
                .append("userType", "user")
                .append("coins", coins)
                .append("totalAmountPayToPlateform", 0)
                .append("startDate", new Date())
                .append("endDate", new Date())
                .append("planDuration", "1")
                .append("discountPercentage", 0)
                .append("transactionType", 0)
                .append("isConsTransfer", false)
                .append("isPayout", false)
                .append("payoutDate", new Document("startDate", null).append("endDate", null))
                .append("invoiceURI", null)
                .append("meta", null)
                .append("createdAt", new Date()).append("updatedAt", new Date()).append("__v", 0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> paymentEntity(Map<String, Object> requestData) {
        Object payload = requestData.get("payload");
        if (payload instanceof Map) {
            Object payment = ((Map<String, Object>) payload).get("payment");
            if (payment instanceof Map) {
                Object entity = ((Map<String, Object>) payment).get("entity");
                if (entity instanceof Map) return (Map<String, Object>) entity;
            }
        }
        return new LinkedHashMap<>();
    }

    private String userEmail(Document user) {
        if (user != null && user.get("details") instanceof Document) {
            Object email = ((Document) user.get("details")).get("email");
            return email == null || "".equals(email) ? null : String.valueOf(email);
        }
        return null;
    }

    private double num(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return v == null ? 0 : Double.parseDouble(String.valueOf(v)); } catch (Exception e) { return 0; }
    }

    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
