package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Synthetic concurrency is a CAS regression check, NOT proof of Mongo transaction execution. */
class VerifiedPaymentConfirmServiceTest {
    private Document row() {
        return new Document("_id", new ObjectId()).append("orderId", "O").append("userId", new ObjectId())
                .append("status", "INITIATED").append("paidAmount", "100.00").append("coins", 84.75)
                .append("currency", "INR").append("paymentMethod", "phonepe");
    }
    @ParameterizedTest @ValueSource(strings = {"_id", "orderId", "userId", "coins", "paidAmount", "currency", "baseAmount", "gstAmount", "couponCode", "couponId", "extraCoins", "paymentMethod", "gateway", "paymentGateway"})
    void changedFinancialAuthorityFailsBeforeClaim(String field) {
        Document tx = row(); PaymentConfirmationSnapshot authority = PaymentConfirmationSnapshot.capture(tx);
        tx.put(field, "changed"); PaymentConfirmStore store = mock(PaymentConfirmStore.class);
        when(store.findTransactionByOrderId("O")).thenReturn(tx);
        assertThrows(IllegalStateException.class, () -> new PaymentConfirmService(store).confirmVerifiedPayment(authority, "P"));
        verify(store, never()).atomicCompleteVerified(any(), anyString(), anyBoolean(), anyBoolean());
        verify(store, never()).creditUserForConfirm(any(), anyString());
    }
    @Test void snapshotDeepCopiesRewardsAndDistinguishesAbsentFromExplicitNull() {
        Document tx = row().append("extraCoins", new ArrayList<>(List.of(new Document("coins", 10))));
        var snapshot = PaymentConfirmationSnapshot.capture(tx);
        tx.getList("extraCoins", Document.class).get(0).put("coins", 999);
        assertFalse(snapshot.matches(tx));
        Document clean = row(); snapshot = PaymentConfirmationSnapshot.capture(clean); clean.put("couponCode", null);
        assertFalse(snapshot.matches(clean));
        assertEquals(new Document("$exists", false), snapshot.claimFilter().get("couponCode"));
        snapshot = PaymentConfirmationSnapshot.capture(clean);
        assertEquals(new Document("$eq", null).append("$exists", true), snapshot.claimFilter().get("couponCode"));
    }
    @Test void atomicFilterBindsOriginalIdAndEveryStoredFinancialInput() {
        Document tx = row(); var snapshot = PaymentConfirmationSnapshot.capture(tx);
        Document filter = snapshot.claimFilter();
        assertEquals("INITIATED", filter.get("status"));
        for (String field : new String[]{"_id", "orderId", "userId", "coins", "paidAmount", "currency", "paymentMethod"}) {
            assertEquals(new Document("$eq", tx.get(field)).append("$exists", true), filter.get(field));
        }
        filter.put("_id", "attacker");
        assertNotEquals(filter, snapshot.claimFilter(), "returned filter must not mutate the authority");
    }
    @Test void verifiedWinnerUsesSharedWalletAndRewardsAndDropsWorkerEventFlag() {
        Document tx = row(), updated = new Document(tx).append("status", "COMPLETED");
        var authority = PaymentConfirmationSnapshot.capture(tx); PaymentConfirmStore store = mock(PaymentConfirmStore.class);
        when(store.findTransactionByOrderId("O")).thenReturn(tx);
        when(store.atomicCompleteVerified(authority, "P", true, false)).thenReturn(updated);
        assertTrue(new PaymentConfirmService(store).confirmVerifiedPayment(authority, "P").success);
        verify(store).creditUserForConfirm(updated, "P"); verify(store).handleRechargeCouponRewards(updated);
        verify(store, never()).atomicComplete(anyString(), anyString(), anyBoolean(), anyBoolean());
    }
    @Test void mobileVerifiedWinnerPreservesEventFlagInsideTransactionalClaim() throws Exception {
        Document tx = row(), updated = new Document(tx).append("status", "COMPLETED");
        var authority = PaymentConfirmationSnapshot.capture(tx); PaymentConfirmStore store = mock(PaymentConfirmStore.class);
        when(store.findTransactionByOrderId("O")).thenReturn(tx);
        when(store.atomicCompleteVerified(authority, "P", true, true)).thenReturn(updated);
        assertTrue(new PaymentConfirmService(store).confirmVerifiedPayment(authority, "P", true).success);
        verify(store).creditUserForConfirm(updated, "P"); verify(store).handleRechargeCouponRewards(updated);
        assertEquals("mongoTransactionManager", PaymentConfirmService.class.getMethod("confirmVerifiedPayment",
                PaymentConfirmationSnapshot.class, String.class, boolean.class).getAnnotation(Transactional.class).transactionManager());
    }
    @ParameterizedTest @ValueSource(strings = {"COMPLETED", "paid"})
    void racingCompletedDeliveryIsSuccessWithoutSecondCredit(String status) {
        Document tx = row(); var authority = PaymentConfirmationSnapshot.capture(tx); tx.put("status", status);
        PaymentConfirmStore store = mock(PaymentConfirmStore.class); when(store.findTransactionByOrderId("O")).thenReturn(tx);
        assertTrue(new PaymentConfirmService(store).confirmVerifiedPayment(authority, "P").success);
        verify(store, never()).atomicCompleteVerified(any(), anyString(), anyBoolean(), anyBoolean());
        verify(store, never()).creditUserForConfirm(any(), anyString());
    }
    @Test void authorityCapturedForCompletedRowCannotAuthorizeReopenedOrder() {
        Document tx = row().append("status", "COMPLETED"); var authority = PaymentConfirmationSnapshot.capture(tx);
        tx.put("status", "INITIATED"); assertFalse(authority.matches(tx));
    }
    @Test void financialChangeDuringAtomicClaimIsNotReportedAsVerified() {
        Document tx = row(); var authority = PaymentConfirmationSnapshot.capture(tx); PaymentConfirmStore store = mock(PaymentConfirmStore.class);
        when(store.findTransactionByOrderId("O")).thenAnswer(call -> new Document(tx));
        when(store.atomicCompleteVerified(any(), anyString(), anyBoolean(), anyBoolean())).thenAnswer(call -> { tx.put("coins", 9999); return null; });
        assertThrows(IllegalStateException.class, () -> new PaymentConfirmService(store).confirmVerifiedPayment(authority, "P"));
        verify(store, never()).creditUserForConfirm(any(), anyString());
    }
    @Test void sharedCoreAndVerifiedEntrypointHaveRealTransactionAnnotations() throws Exception {
        for (String method : new String[]{"confirmPayment", "confirmVerifiedPayment"}) {
            var found = java.util.Arrays.stream(PaymentConfirmService.class.getMethods()).filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
            assertEquals("mongoTransactionManager", found.getAnnotation(Transactional.class).transactionManager());
        }
    }
    @ParameterizedTest @ValueSource(strings = {"ledger", "coupon"})
    void walletOrRewardFailureEscapesForEnclosingTransactionRollback(String stage) {
        Document tx = row(); var authority = PaymentConfirmationSnapshot.capture(tx); PaymentConfirmStore store = mock(PaymentConfirmStore.class);
        when(store.findTransactionByOrderId("O")).thenReturn(tx);
        when(store.atomicCompleteVerified(any(), anyString(), anyBoolean(), anyBoolean())).thenReturn(new Document(tx).append("status", "COMPLETED"));
        if (stage.equals("ledger")) doThrow(new IllegalStateException("test-ledger-failure")).when(store).creditUserForConfirm(any(), anyString());
        else doThrow(new IllegalStateException("test-reward-failure")).when(store).handleRechargeCouponRewards(any());
        assertThrows(IllegalStateException.class, () -> new PaymentConfirmService(store).confirmVerifiedPayment(authority, "P"));
    }
    @Test void duplicateVerifiedAndOrdinaryConfirmersShareOneAtomicWinnerInSyntheticStore() throws Exception {
        Document tx = row(); var authority = PaymentConfirmationSnapshot.capture(tx);
        AtomicInteger credits = new AtomicInteger(), rewards = new AtomicInteger();
        PaymentConfirmStore store = new PaymentConfirmStore() {
            @Override public synchronized Document findTransactionByOrderId(String orderId) { return new Document(tx); }
            @Override public long countPreviousPaid(Object userId) { return 0; }
            @Override public synchronized Document atomicComplete(String id, String paymentId, boolean meta, boolean event) {
                if (!"INITIATED".equals(tx.get("status"))) return null;
                tx.put("status", "COMPLETED"); return new Document(tx);
            }
            @Override public synchronized Document atomicCompleteVerified(PaymentConfirmationSnapshot s, String p, boolean m, boolean e) {
                return s.matches(tx) ? atomicComplete(s.orderId(), p, m, e) : null;
            }
            @Override public void creditUserForConfirm(Document updated, String p) { credits.incrementAndGet(); }
            @Override public void handleRechargeCouponRewards(Document updated) { rewards.incrementAndGet(); }
        };
        PaymentConfirmService confirms = new PaymentConfirmService(store);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch start = new CountDownLatch(1); List<Future<?>> jobs = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                boolean verified = i % 2 == 0;
                jobs.add(pool.submit(() -> { start.await(); assertTrue((verified ? confirms.confirmVerifiedPayment(authority, "P")
                        : confirms.confirmPayment("O", "P", false)).success); return null; }));
            }
            start.countDown(); for (Future<?> job : jobs) job.get(5, TimeUnit.SECONDS);
            assertEquals(1, credits.get()); assertEquals(1, rewards.get());
        } finally { pool.shutdownNow(); }
    }
}
