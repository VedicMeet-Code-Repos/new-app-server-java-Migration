package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real service + verifier; synthetic database/HTTP. Does not claim transaction rollback proof. */
class VerifiedRazorpayWebhookTest {
    private PaymentWebhookServiceTest.FakeWalletGateway gateway;
    private InternalPaymentOrderReader orders;
    private RazorpayPaymentStatusClient api;
    private PaymentWebhookService service;
    private Map<String, Object> body, entity, provider;
    private Document tx;
    private ObjectId user;

    @BeforeEach void setup() {
        gateway = new PaymentWebhookServiceTest.FakeWalletGateway(); user = new ObjectId();
        gateway.seedUser(user, 10, "test@example.invalid", "Haryana"); gateway.seedTransaction("order_W1", user, 84.75, 100);
        tx = gateway.txByOrder("order_W1");
        orders = mock(InternalPaymentOrderReader.class); api = mock(RazorpayPaymentStatusClient.class);
        when(orders.unique(anyString())).thenAnswer(call -> gateway.findTransactionByOrderId(call.getArgument(0)));
        entity = new LinkedHashMap<>(Map.of("id", "pay_W1", "order_id", "order_W1", "amount", 10000,
                "currency", "INR", "status", "captured", "captured", true, "method", "upi", "amount_refunded", 0));
        provider = new LinkedHashMap<>(entity);
        body = new LinkedHashMap<>(Map.of("event", "payment.captured", "payload", Map.of("payment", Map.of("entity", entity))));
        when(api.statusDetails("pay_W1")).thenAnswer(call -> new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS, provider));
        service = new PaymentWebhookService(gateway, orders, new PaymentProviderVerifier(null, null, api));
    }

    @Test void verifiedCaptureAuditsCreditsAndKeepsSourceMetaAndLedgerSchema() {
        assertEquals(WebhookResult.Kind.CREDITED, service.confirmPaymentWithWebhook(body).kind());
        assertEquals(94.75, gateway.walletOf(user)); assertEquals(1, gateway.ledgers.size()); assertEquals(1, gateway.audits.size());
        Document ledger = gateway.ledgers.get(0);
        assertInstanceOf(ObjectId.class,ledger.get("_id"));assertEquals(List.of(ledger.get("_id")),gateway.extensionLedgers);
        assertEquals(List.of(ledger.get("_id")),gateway.receiptLedgers);
        assertEquals("1", ledger.get("planDuration")); assertEquals(false, ledger.get("isPayout"));
        assertEquals(new Document("startDate", null).append("endDate", null), ledger.get("payoutDate"));
        assertInstanceOf(Date.class, ledger.get("createdAt")); assertInstanceOf(Date.class, ledger.get("updatedAt"));
        assertEquals(false, tx.get("metaEventFired")); assertInstanceOf(Date.class, tx.get("updatedAt"));
        verify(api).statusDetails("pay_W1");
    }
    @ParameterizedTest @ValueSource(strings = {"amount", "currency", "captured", "status", "amount_refunded"})
    void invalidSignedCaptureCannotEvenReachProvider(String field) {
        entity.put(field, "wrong"); rejected(); verifyNoInteractions(api);
    }
    @ParameterizedTest @ValueSource(strings = {"amount", "currency", "captured"})
    void missingSignedCaptureFieldsCannotEvenReachProvider(String field) {
        entity.remove(field); rejected(); verifyNoInteractions(api);
    }
    @ParameterizedTest @ValueSource(strings = {"id", "order_id"})
    void signedIdentifiersMustBeStringsNotNumbersOrObjects(String field) {
        for (Object bad : List.of(10, List.of("pay_W1"), Map.of("id", "pay_W1"), "../pay_W1", "pay_bad?x=1")) {
            entity.put(field, bad); assertThrows(IllegalArgumentException.class, () -> service.confirmPaymentWithWebhook(body));
        }
        assertUntouched(); verifyNoInteractions(api);
    }
    @ParameterizedTest @ValueSource(strings = {"id", "order_id", "amount", "currency", "captured", "status", "amount_refunded"})
    void independentlyFetchedProviderContradictionCannotCredit(String field) { provider.put(field, "wrong"); rejected(); }
    @ParameterizedTest @ValueSource(strings = {"1", "9999", "10001", "10000.1", "NaN", "Infinity", "-1", "1e99999"})
    void providerMinorUnitAmountMustMatchExactly(String value) { provider.put("amount", value); rejected(); }
    @ParameterizedTest @ValueSource(strings = {"paidAmount", "coins", "currency", "paymentMethod", "gateway", "paymentGateway"})
    void invalidStoredFinancialFieldsCannotProbeOrCredit(String field) {
        tx.put(field, "wrong"); rejected(); verifyNoInteractions(api);
    }
    @ParameterizedTest @ValueSource(strings = {"COMPLETED", "paid", "FAILED", "CANCELLED"})
    void terminalOrdersNeverRecreditOrProbe(String state) {
        tx.put("status", state); assertEquals(WebhookResult.Kind.ALREADY_PROCESSED, service.confirmPaymentWithWebhook(body).kind());
        assertEquals(10, gateway.walletOf(user)); assertTrue(gateway.ledgers.isEmpty()); verifyNoInteractions(api);
    }
    @ParameterizedTest @ValueSource(strings = {"payment.authorized", "refund.created", "refund.processed", "something.unknown", ""})
    void unrelatedSignedEventsAreAuditedButCannotPoisonAnOrder(String event) {
        body.put("event", event); assertEquals(WebhookResult.Kind.IGNORED, service.confirmPaymentWithWebhook(body).kind());
        assertUntouched(); assertEquals(1, gateway.audits.size()); verifyNoInteractions(orders, api);
    }
    @Test void orderPaidEventWithCapturedPaymentUsesSameVerifiedClaim() {
        body.put("event", "order.paid"); assertEquals(WebhookResult.Kind.CREDITED, service.confirmPaymentWithWebhook(body).kind());
        assertEquals(94.75, gateway.walletOf(user));
    }
    @Test void providerOutageCannotCreditEvenWithGenuinelySignedCapture() {
        when(api.statusDetails("pay_W1")).thenReturn(ProviderPaymentStatus.unavailable(PaymentReconciliationService.ReconStatus.ERROR)); rejected();
    }
    @Test void unknownOrAmbiguousOrderIsAuditedButCannotProbe() {
        when(orders.unique("order_W1")).thenThrow(new InternalPaymentService.Rejected("Payment order is missing or ambiguous"));
        rejected(); verifyNoInteractions(api); assertEquals(1, gateway.audits.size());
    }
    @Test void financialMutationDuringProviderIoCannotUseRecapturedAuthority() {
        when(api.statusDetails("pay_W1")).thenAnswer(call -> {
            tx.put("coins", 99999); return new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS, provider);
        });
        rejected(); assertEquals(1, gateway.audits.size());
    }
    @Test void explicitFailureStillUsesSourceTerminalTransitionWithoutCrediting() {
        body.put("event", "payment.failed"); entity.put("status", "failed"); entity.put("captured", false);
        assertEquals(WebhookResult.Kind.FAILED, service.confirmPaymentWithWebhook(body).kind());
        assertEquals("FAILED", tx.get("status")); assertEquals(10, gateway.walletOf(user)); assertTrue(gateway.ledgers.isEmpty());
        verifyNoInteractions(api);
    }
    @Test void completedPaymentCannotBeDowngradedByLateFailure() {
        service.confirmPaymentWithWebhook(body); body.put("event", "payment.failed"); entity.put("status", "failed");
        assertEquals(WebhookResult.Kind.ALREADY_PROCESSED, service.confirmPaymentWithWebhook(body).kind());
        assertEquals("COMPLETED", tx.get("status")); assertEquals(94.75, gateway.walletOf(user)); assertEquals(1, gateway.ledgers.size());
    }
    @Test void repeatedEventIdsAndDifferentEventIdsHaveNoSecondCreditOrInvoice() {
        body.put("razorpayEventId", "event_TEST1"); service.confirmPaymentWithWebhook(body);
        assertNull(service.confirmPaymentWithWebhook(body).email()); body.put("razorpayEventId", "event_TEST2");
        assertNull(service.confirmPaymentWithWebhook(body).invoicePayload());
        assertEquals(3, gateway.audits.size()); assertEquals(1, gateway.ledgers.size()); assertEquals(94.75, gateway.walletOf(user));
        verify(api, times(1)).statusDetails("pay_W1");
    }
    @Test void unimplementedVerifiedStoreCannotFallBackToOldIdOnlyClaim() {
        WalletGateway unsafe = mock(WalletGateway.class, CALLS_REAL_METHODS);
        when(unsafe.findTransactionByOrderId("order_W1")).thenReturn(tx);
        PaymentWebhookService hardened = new PaymentWebhookService(unsafe, orders, new PaymentProviderVerifier(null, null, api));
        assertThrows(UnsupportedOperationException.class, () -> hardened.confirmPaymentWithWebhook(body));
        verify(unsafe, never()).atomicCompleteInitiated(any(), any()); verify(unsafe, never()).creditUserWallet(any(), anyDouble());
    }
    @Test void simultaneousWebhookAndMobileCoreHaveOneSyntheticCasWinner() throws Exception {
        Object lock = new Object();
        WalletGateway concurrent = new WalletGateway() {
            public void saveWebhookAudit(Map<String, Object> b) { gateway.audits.add(b); }
            public Document findTransactionByOrderId(String id) { synchronized(lock) { return new Document(tx); } }
            public Document atomicCompleteInitiated(Object id, String pay) { throw new AssertionError("unverified claim"); }
            public boolean atomicFailInitiated(Object id, String pay) { throw new AssertionError("unverified failure"); }
            public Document atomicCompleteVerified(PaymentConfirmationSnapshot proof, String pay) {
                synchronized(lock) {
                    if (!proof.matches(tx) || !"INITIATED".equals(tx.get("status"))) return null;
                    tx.put("status", "COMPLETED"); return new Document(tx);
                }
            }
            public Document findUser(Object id) { return gateway.findUser(id); }
            public double creditUserWallet(Object id, double coins) { synchronized(lock) { return gateway.creditUserWallet(id, coins); } }
            public void insertWalletLedger(Document row) { gateway.insertWalletLedger(row); }
            public void stageRechargeExtension(Object userId,double coins,Object ledgerId) { gateway.stageRechargeExtension(userId,coins,ledgerId); }
            public void stagePaymentReceipt(Document tx,Document account,Map<String,Object> entity,Object ledgerId){gateway.stagePaymentReceipt(tx,account,entity,ledgerId);}
        };
        when(orders.unique("order_W1")).thenAnswer(call -> concurrent.findTransactionByOrderId("order_W1"));
        PaymentWebhookService webhook = new PaymentWebhookService(concurrent, orders, new PaymentProviderVerifier(null, null, api));
        PaymentConfirmStore store = new PaymentConfirmStore() {
            public Document findTransactionByOrderId(String id) { return concurrent.findTransactionByOrderId(id); }
            public long countPreviousPaid(Object id) { return 0; }
            public Document atomicComplete(String o, String p, boolean m, boolean e) { throw new AssertionError("unverified claim"); }
            public Document atomicCompleteVerified(PaymentConfirmationSnapshot a, String p, boolean m, boolean e) { return concurrent.atomicCompleteVerified(a, p); }
            public void creditUserForConfirm(Document r, String p) { concurrent.creditUserWallet(user, 84.75); concurrent.insertWalletLedger(new Document("coins", 84.75)); }
            public void handleRechargeCouponRewards(Document r) { }
        };
        PaymentConfirmService core = new PaymentConfirmService(store);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch start = new CountDownLatch(1); List<Future<?>> jobs = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                boolean isWebhook = i % 2 == 0;
                jobs.add(pool.submit(() -> { start.await();
                    if (isWebhook) webhook.confirmPaymentWithWebhook(body);
                    else core.confirmVerifiedPayment(PaymentConfirmationSnapshot.capture(concurrent.findTransactionByOrderId("order_W1")), "pay_W1");
                    return null;
                }));
            }
            start.countDown(); for (Future<?> job : jobs) job.get(5, TimeUnit.SECONDS);
            assertEquals(94.75, gateway.walletOf(user)); assertEquals(1, gateway.ledgers.size());
        } finally { pool.shutdownNow(); }
    }
    private void rejected() {
        assertThrows(RuntimeException.class, () -> service.confirmPaymentWithWebhook(body)); assertUntouched();
    }
    private void assertUntouched() {
        assertEquals("INITIATED", tx.get("status")); assertEquals(10, gateway.walletOf(user)); assertTrue(gateway.ledgers.isEmpty());
    }
}
