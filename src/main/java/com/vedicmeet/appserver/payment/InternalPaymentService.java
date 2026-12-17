package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.springframework.stereotype.Service;

import org.springframework.beans.factory.annotation.Autowired;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Internal polling adapters; callback fields and the worker's own success assertion are not proof. */
@Service
public class InternalPaymentService {
    private final InternalPaymentOrderReader orders;
    private final PhonePeGatewayClient phonepe;
    private final PaytmGatewayClient paytm;
    private final PaymentConfirmService confirms;
    private final PaymentProviderVerifier providers;

    @Autowired
    public InternalPaymentService(InternalPaymentOrderReader orders, PhonePeGatewayClient phonepe,
                                  PaytmGatewayClient paytm, PaymentConfirmService confirms,
                                  PaymentProviderVerifier providers) {
        this.orders = orders; this.phonepe = phonepe; this.paytm = paytm; this.confirms = confirms;
        this.providers = providers;
    }

    /** Offline source-comparison constructor. Internal workers cannot select Razorpay. */
    public InternalPaymentService(InternalPaymentOrderReader orders, PhonePeGatewayClient phonepe,
                                  PaytmGatewayClient paytm, PaymentConfirmService confirms) {
        this(orders, phonepe, paytm, confirms, new PaymentProviderVerifier(phonepe, paytm, null));
    }

    public Map<String, Object> phonePeStatus(String orderId) {
        ProviderPaymentStatus result = phonepe.statusDetails(orderId);
        if (!result.available()) return failure("Failed to check payment status", "Failed to check payment status");
        Map<String, Object> data = new LinkedHashMap<>(result.data());
        data.putIfAbsent("state", "PENDING");
        data.putIfAbsent("transactionId", "");
        boolean completed = result.status() == PaymentReconciliationService.ReconStatus.SUCCESS;
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", completed);
        if (!completed) response.put("message", data.get("message") instanceof String message && !message.isBlank()
                ? message : "Failed to check payment status");
        response.put("data", data);
        return response;
    }

    public Map<String, Object> paytmStatus(String orderId) {
        ProviderPaymentStatus result = paytm.statusDetails(orderId);
        return result.available() ? Map.of("success", true, "data", result.data())
                : failure("Status check failed", "Status check failed");
    }

    public GatewayStore.ConfirmResult confirm(String orderId, String userId, String paymentId) {
        Document tx = orders.unique(orderId);
        if (!userId.equals(Objects.toString(tx.get("userId"), null))) throw new Rejected("Payment payer does not match");
        PaymentConfirmationSnapshot authority = PaymentConfirmationSnapshot.capture(tx);
        if ("INITIATED".equals(tx.get("status"))) providers.verify(tx, orderId, paymentId, false);
        // Node ignores eventQueuedFired on this route, even though workers send it.
        return confirms.confirmVerifiedPayment(authority, paymentId == null || paymentId.isEmpty() ? orderId : paymentId);
    }

    private static Map<String, Object> failure(String message, String detail) {
        return Map.of("success", false, "message", message, "data", Map.of("message", detail));
    }

    /** Only these bounded messages are safe to return. Never echo a downstream exception/body. */
    public static final class Rejected extends RuntimeException {
        public Rejected(String message) { super(message); }
    }
}
