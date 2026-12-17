package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.springframework.stereotype.Service;

import java.util.Objects;

/** Shared production entry boundary. Provider IO is deliberately OUTSIDE the financial transaction. */
@Service
public class VerifiedPaymentConfirmationService {
    private final InternalPaymentOrderReader orders;
    private final PaymentProviderVerifier providers;
    private final PaymentConfirmService confirms;

    public VerifiedPaymentConfirmationService(InternalPaymentOrderReader orders, PaymentProviderVerifier providers,
                                               PaymentConfirmService confirms) {
        this.orders = orders; this.providers = providers; this.confirms = confirms;
    }

    public GatewayStore.ConfirmResult mobile(String orderId, Object actorId, String paymentId, boolean eventQueuedFired) {
        if (actorId == null) throw new InternalPaymentService.Rejected("Payment payer does not match");
        return confirm(orderId, actorId, null, paymentId, eventQueuedFired);
    }

    public GatewayStore.ConfirmResult callback(String orderId, String paymentId, String expectedGateway) {
        if (!java.util.List.of("phonepe", "paytm").contains(expectedGateway == null ? "" : expectedGateway)) {
            throw new InternalPaymentService.Rejected("Unsupported callback payment gateway");
        }
        return confirm(orderId, null, expectedGateway, paymentId, false);
    }

    public GatewayStore.ConfirmResult reconciliation(String orderId, String userId, String paymentId) {
        if (userId == null) throw new InternalPaymentService.Rejected("Payment payer does not match");
        return confirm(orderId, userId, null, paymentId, false);
    }

    /** Selected polling authority predates BOTH provider lookups; never recapture a changed row. */
    public GatewayStore.ConfirmResult reconciliation(Document candidate) {
        return reconciliation(candidate,ReconciliationExecution.UNMANAGED);
    }
    public GatewayStore.ConfirmResult reconciliation(Document candidate,ReconciliationExecution execution) {
        execution.check();
        if(candidate==null||!"INITIATED".equals(candidate.get("status")))throw new InternalPaymentService.Rejected("Payment candidate is not pending");
        PaymentConfirmationSnapshot authority=PaymentConfirmationSnapshot.capture(candidate);
        Document current=orders.unique(authority.orderId());
        if(!authority.matches(current))throw new InternalPaymentService.Rejected("Stored payment changed; retry status verification");
        String paymentId=candidate.get("paymentId") instanceof String s&&!s.isBlank()?s:authority.orderId();
        providers.gateway(current); // Unknown legacy gateway remains fail-closed; no guessed backfill.
        execution.check();
        if("INITIATED".equals(current.get("status")))providers.verify(current,authority.orderId(),paymentId,true);
        execution.check();
        return confirms.confirmVerifiedPayment(authority,paymentId,false);
    }

    private GatewayStore.ConfirmResult confirm(String orderId, Object actorId, String expectedGateway,
                                               String paymentId, boolean eventQueuedFired) {
        if (orderId == null || orderId.isBlank()) throw new InternalPaymentService.Rejected("Payment order ID is missing");
        Document tx = orders.unique(orderId);
        if (actorId != null && !Objects.toString(actorId).equals(Objects.toString(tx.get("userId"), null))) {
            throw new InternalPaymentService.Rejected("Payment payer does not match");
        }
        String gateway = providers.gateway(tx);
        if (expectedGateway != null && !expectedGateway.equals(gateway)) throw new InternalPaymentService.Rejected("Payment gateway does not match");
        PaymentConfirmationSnapshot authority = PaymentConfirmationSnapshot.capture(tx);
        if ("INITIATED".equals(tx.get("status"))) providers.verify(tx, orderId, paymentId, true);
        return confirms.confirmVerifiedPayment(authority,
                paymentId == null || paymentId.isBlank() ? orderId : paymentId, eventQueuedFired);
    }
}
