package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VerifiedPaymentConfirmationServiceTest {
    private InternalPaymentOrderReader orders;
    private PhonePeGatewayClient phone;
    private PaytmGatewayClient paytm;
    private RazorpayPaymentStatusClient razor;
    private PaymentConfirmService core;
    private VerifiedPaymentConfirmationService service;
    private Document row;
    private ObjectId user;

    @BeforeEach void setup() {
        orders = mock(InternalPaymentOrderReader.class); phone = mock(PhonePeGatewayClient.class);
        paytm = mock(PaytmGatewayClient.class); razor = mock(RazorpayPaymentStatusClient.class);
        core = mock(PaymentConfirmService.class); user = new ObjectId();
        row = new Document("_id", new ObjectId()).append("orderId", "ORDER").append("userId", user)
                .append("status", "INITIATED").append("paymentMethod", "phonepe")
                .append("paidAmount", "100.00").append("coins", 84.75).append("currency", "INR");
        when(orders.unique("ORDER")).thenReturn(row);
        when(phone.statusDetails("ORDER")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS,
                Map.of("state", "COMPLETED", "amount", 10000, "orderId", "NATIVE")));
        when(core.confirmVerifiedPayment(any(), anyString(), anyBoolean())).thenReturn(new GatewayStore.ConfirmResult(true, "Payment confirmed successfully"));
        service = new VerifiedPaymentConfirmationService(orders, new PaymentProviderVerifier(phone, paytm, razor), core);
    }
    @Test void mobileOwnerAndFlagAreBoundBeforeSharedClaim() {
        assertTrue(service.mobile("ORDER", user, "REFERENCE", true).success);
        ArgumentCaptor<PaymentConfirmationSnapshot> proof = ArgumentCaptor.forClass(PaymentConfirmationSnapshot.class);
        verify(core).confirmVerifiedPayment(proof.capture(), eq("REFERENCE"), eq(true));
        assertTrue(proof.getValue().matches(row)); verify(phone).statusDetails("ORDER");
    }
    @Test void wrongOwnerOrMissingOwnerCannotProbeOrCredit() {
        assertThrows(InternalPaymentService.Rejected.class, () -> service.mobile("ORDER", new ObjectId(), "P", false));
        assertThrows(InternalPaymentService.Rejected.class, () -> service.mobile("ORDER", null, "P", false));
        assertThrows(InternalPaymentService.Rejected.class, () -> service.reconciliation("ORDER", null, "P"));
        verifyNoInteractions(phone, paytm, razor, core);
    }
    @ParameterizedTest @ValueSource(strings = {"mobile", "callback", "reconciliation"})
    void everyEntryRejectsUnderpaymentEvenWhenProviderReportsSuccess(String channel) {
        when(phone.statusDetails("ORDER")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS,
                Map.of("state", "COMPLETED", "amount", 1)));
        assertThrows(InternalPaymentService.Rejected.class, () -> invoke(channel)); verifyNoInteractions(core);
    }
    @ParameterizedTest @ValueSource(strings = {"mobile", "callback", "reconciliation"})
    void timeoutOrUnpaidProviderCannotReachClaim(String channel) {
        when(phone.statusDetails("ORDER")).thenReturn(ProviderPaymentStatus.unavailable(PaymentReconciliationService.ReconStatus.ERROR));
        assertThrows(InternalPaymentService.Rejected.class, () -> invoke(channel)); verifyNoInteractions(core);
    }
    @ParameterizedTest @ValueSource(strings = {"COMPLETED", "paid", "FAILED", "CANCELLED"})
    void terminalOrderPreservesLegacyNoCreditResultWithoutProviderCall(String state) {
        row.put("status", state); assertTrue(service.mobile("ORDER", user, "REFERENCE", false).success);
        verifyNoInteractions(phone, paytm, razor); verify(core).confirmVerifiedPayment(any(), eq("REFERENCE"), eq(false));
    }
    @ParameterizedTest @ValueSource(strings = {"phonepe", "paytm"})
    void callbacksCannotConfirmAnotherGatewaysOrder(String gateway) {
        row.put("paymentMethod", "razorpay");
        assertThrows(InternalPaymentService.Rejected.class, () -> service.callback("ORDER", "P", gateway));
        verifyNoInteractions(core, razor, phone, paytm);
    }
    @Test void unsupportedCallbackAndAmbiguousOrderFailClosed() {
        assertThrows(InternalPaymentService.Rejected.class, () -> service.callback("ORDER", "P", "razorpay"));
        when(orders.unique("ORDER")).thenThrow(new InternalPaymentService.Rejected("Payment order is missing or ambiguous"));
        assertThrows(InternalPaymentService.Rejected.class, () -> service.mobile("ORDER", user, "P", false));
        verifyNoInteractions(core, razor, phone, paytm);
    }
    @Test void callbackAndReconciliationKeepReferenceFallbackAndAnalyticsFalse() {
        service.callback("ORDER", null, "phonepe"); service.reconciliation("ORDER", user.toHexString(), "");
        verify(core, times(2)).confirmVerifiedPayment(any(), eq("ORDER"), eq(false));
    }
    @Test void snapshotCannotBeRecapturedAfterProviderMutatesFinancialRow() {
        when(phone.statusDetails("ORDER")).thenAnswer(call -> {
            row.put("coins", 99999); return new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS,
                    Map.of("state", "COMPLETED", "amount", 10000));
        });
        service.mobile("ORDER", user, "P", false);
        ArgumentCaptor<PaymentConfirmationSnapshot> proof = ArgumentCaptor.forClass(PaymentConfirmationSnapshot.class);
        verify(core).confirmVerifiedPayment(proof.capture(), eq("P"), eq(false));
        assertFalse(proof.getValue().matches(row));
    }
    @Test void realCoreRejectsMutationAfterProviderSuccessWithoutWalletWrite() {
        PaymentConfirmStore store = mock(PaymentConfirmStore.class);
        when(store.findTransactionByOrderId("ORDER")).thenReturn(row);
        when(phone.statusDetails("ORDER")).thenAnswer(call -> {
            row.put("paymentGateway", "paytm"); return new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS,
                    Map.of("state", "COMPLETED", "amount", 10000));
        });
        service = new VerifiedPaymentConfirmationService(orders, new PaymentProviderVerifier(phone, paytm, razor), new PaymentConfirmService(store));
        assertThrows(IllegalStateException.class, () -> service.mobile("ORDER", user, "P", false));
        verify(store, never()).creditUserForConfirm(any(), any());
        verify(store, never()).atomicCompleteVerified(any(), any(), anyBoolean(), anyBoolean());
    }
    @Test void mixedEntryConcurrencyHasOneCreditAndRewardWinnerInSyntheticCas() throws Exception {
        AtomicInteger credits = new AtomicInteger(), rewards = new AtomicInteger();
        PaymentConfirmStore store = new PaymentConfirmStore() {
            public synchronized Document findTransactionByOrderId(String id) { return new Document(row); }
            public long countPreviousPaid(Object id) { return 0; }
            public Document atomicComplete(String o, String p, boolean m, boolean e) { throw new AssertionError("unverified path"); }
            public synchronized Document atomicCompleteVerified(PaymentConfirmationSnapshot proof, String p, boolean m, boolean e) {
                if (!proof.matches(row) || !"INITIATED".equals(row.get("status"))) return null;
                row.put("status", "COMPLETED"); return new Document(row);
            }
            public void creditUserForConfirm(Document tx, String p) { credits.incrementAndGet(); }
            public void handleRechargeCouponRewards(Document tx) { rewards.incrementAndGet(); }
        };
        when(orders.unique("ORDER")).thenAnswer(call -> store.findTransactionByOrderId("ORDER"));
        service = new VerifiedPaymentConfirmationService(orders, new PaymentProviderVerifier(phone, paytm, razor), new PaymentConfirmService(store));
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch start = new CountDownLatch(1); List<Future<?>> jobs = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                String channel = new String[]{"mobile", "callback", "reconciliation"}[i % 3];
                jobs.add(pool.submit(() -> { start.await(); assertTrue(invoke(channel).success); return null; }));
            }
            start.countDown(); for (Future<?> job : jobs) job.get(5, TimeUnit.SECONDS);
            assertEquals(1, credits.get()); assertEquals(1, rewards.get());
        } finally { pool.shutdownNow(); }
    }
    private GatewayStore.ConfirmResult invoke(String channel) {
        return switch (channel) {
            case "mobile" -> service.mobile("ORDER", user, "REFERENCE", true);
            case "callback" -> service.callback("ORDER", "REFERENCE", "phonepe");
            default -> service.reconciliation("ORDER", user.toHexString(), "REFERENCE");
        };
    }

    @Test void pollingCandidateSurvivesBothProviderChecksWithoutRecapture(){
        Document candidate=new Document(row);
        when(phone.statusDetails("ORDER")).thenAnswer(c->{row.put("coins",999);return new ProviderPaymentStatus(true,PaymentReconciliationService.ReconStatus.SUCCESS,Map.of("state","COMPLETED","amount",10000));});
        service.reconciliation(candidate);var proof=ArgumentCaptor.forClass(PaymentConfirmationSnapshot.class);verify(core).confirmVerifiedPayment(proof.capture(),eq("ORDER"),eq(false));assertFalse(proof.getValue().matches(row));
    }
    @ParameterizedTest @ValueSource(strings={"_id","userId","coins","paidAmount","paymentMethod","currency"})
    void changedSelectedFinancialCandidateCannotReachSecondProviderOrMoney(String field){
        Document candidate=new Document(row);row.put(field,field.endsWith("Id")||field.equals("_id")?new ObjectId():"changed");
        assertThrows(InternalPaymentService.Rejected.class,()->service.reconciliation(candidate));verifyNoInteractions(phone,paytm,razor,core);
    }
    @Test void completedConcurrentCandidateIsIdempotentAndFailedCandidateNeverReopens(){
        Document candidate=new Document(row);row.put("status","COMPLETED");assertTrue(service.reconciliation(candidate).success);verifyNoInteractions(phone,paytm,razor);
        candidate.put("status","FAILED");assertThrows(InternalPaymentService.Rejected.class,()->service.reconciliation(candidate));
    }
}
