package com.vedicmeet.appserver.payment;

import org.bson.Document;

import java.util.List;

/**
 * Port seam for {@link PaymentReconciliationService}. The gateway status calls
 * ({@code checkStatusPhonePaymentOrder} / {@code verifyPaytmTransaction}), the Meta purchase event, and
 * the wallet-crediting {@code confirmPayment} live behind here, so reconciliation is unit-testable and
 * fires nothing until wired + reviewed. {@code getPendingPayments} mirrors the Node batch query
 * (status INITIATED, meta not fired, under the retry limit, PhonePe/Paytm/legacy).
 */
public interface ReconciliationStore {

    List<Document> getPendingPayments();

    /** Atomic retry claim on the selected immutable financial candidate and observed retry count. */
    boolean claimPoll(Document candidate);

    PaymentReconciliationService.ReconStatus phonePeStatus(String orderId);

    PaymentReconciliationService.ReconStatus paytmStatus(String orderId);

    void markTransactionFailed(Document candidate);

    /** TransactionService.confirmPayment({orderId, userId, paymentId||orderId}). */
    void confirmPayment(Document candidate);

    default void confirmPayment(Document candidate,ReconciliationExecution execution){execution.check();confirmPayment(candidate);execution.check();}

    /** freshTx.metaEventFired === true. */
    boolean isMetaEventFired(Object transactionId);

    /** Atomic markMetaEventFired(metaEventFired:false→true); false if another process claimed it. */
    boolean claimMetaEvent(Document candidate);

    /** False keeps the transaction unclaimed until a real provider is configured. */
    default boolean isMetaPublisherReady() { return true; }

    void fireMetaPurchaseEvent(Document transaction);
}
