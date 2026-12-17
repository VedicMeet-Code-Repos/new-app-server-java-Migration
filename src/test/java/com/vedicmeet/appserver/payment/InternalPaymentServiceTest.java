package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InternalPaymentServiceTest {
    private InternalPaymentOrderReader orders;
    private PhonePeGatewayClient phone;
    private PaytmGatewayClient paytm;
    private PaymentConfirmService confirms;
    private InternalPaymentService service;
    private Document tx;
    private final ObjectId user = new ObjectId();

    @BeforeEach void setup() {
        orders = mock(InternalPaymentOrderReader.class); phone = mock(PhonePeGatewayClient.class);
        paytm = mock(PaytmGatewayClient.class); confirms = mock(PaymentConfirmService.class);
        service = new InternalPaymentService(orders, phone, paytm, confirms);
        tx = new Document("_id", new ObjectId()).append("orderId", "O1").append("userId", user)
                .append("status", "INITIATED").append("paymentMethod", "phonepe").append("paidAmount", "100.00")
                .append("currency", "INR").append("coins", 84.75);
        when(orders.unique("O1")).thenReturn(tx);
        when(confirms.confirmVerifiedPayment(any(), anyString())).thenReturn(new GatewayStore.ConfirmResult(true, "Payment confirmed successfully"));
        when(phone.statusDetails("O1")).thenReturn(status("COMPLETED", 10000));
    }
    private ProviderPaymentStatus status(String state, Object amount) {
        return new ProviderPaymentStatus(true, switch (state) {
            case "COMPLETED" -> PaymentReconciliationService.ReconStatus.SUCCESS;
            case "FAILED" -> PaymentReconciliationService.ReconStatus.FAILED;
            default -> PaymentReconciliationService.ReconStatus.PENDING;
        }, Map.of("state", state, "amount", amount, "orderId", "PHONEPE-GENERATED-ID"));
    }

    @ParameterizedTest @ValueSource(strings = {"PENDING", "FAILED", "COMPLETED"})
    void phonePeWorkerGetsStateEvenWhenSuccessIsFalse(String state) {
        when(phone.statusDetails("O1")).thenReturn(status(state, 10000));
        Map<String, Object> response = service.phonePeStatus("O1");
        assertEquals("COMPLETED".equals(state), response.get("success"));
        assertEquals(state, ((Map<?, ?>) response.get("data")).get("state"));
        assertEquals("PHONEPE-GENERATED-ID", ((Map<?, ?>) response.get("data")).get("orderId"));
        assertEquals("", ((Map<?, ?>) response.get("data")).get("transactionId"));
        assertEquals(!"COMPLETED".equals(state), response.containsKey("message"));
        verifyNoInteractions(confirms, orders);
    }
    @ParameterizedTest @ValueSource(strings = {"TXN_SUCCESS", "PENDING", "TXN_FAILURE"})
    void paytmTransportSuccessPreservesRawBodyRegardlessOfPaymentState(String state) {
        Map<String, Object> body = Map.of("resultInfo", Map.of("resultStatus", state), "txnId", "T1", "txnAmount", "100.00");
        when(paytm.statusDetails("O1")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.PENDING, body));
        assertEquals(Map.of("success", true, "data", body), service.paytmStatus("O1"));
        verifyNoInteractions(confirms, orders);
    }
    @Test void unavailableStatusesAreSafeRetryableFailureWrappers() {
        when(phone.statusDetails("O1")).thenReturn(ProviderPaymentStatus.unavailable(PaymentReconciliationService.ReconStatus.ERROR));
        when(paytm.statusDetails("O1")).thenReturn(ProviderPaymentStatus.unavailable(PaymentReconciliationService.ReconStatus.ERROR));
        assertEquals(false, service.phonePeStatus("O1").get("success"));
        assertEquals("Status check failed", service.paytmStatus("O1").get("message"));
    }
    @Test void phonePeNativeOrderIdMayDifferAndMissingPaymentIdFallsBack() {
        assertTrue(service.confirm("O1", user.toHexString(), null).success);
        ArgumentCaptor<PaymentConfirmationSnapshot> captured = ArgumentCaptor.forClass(PaymentConfirmationSnapshot.class);
        verify(confirms).confirmVerifiedPayment(captured.capture(), eq("O1"));
        assertTrue(captured.getValue().matches(tx));
        verify(phone).statusDetails("O1");
        verifyNoInteractions(paytm);
    }
    @Test void workerReferenceIsPreservedButNeverUsedAsProof() {
        service.confirm("O1", user.toHexString(), "PHONEPE-GENERATED-ID");
        verify(phone).statusDetails("O1");
        verify(confirms).confirmVerifiedPayment(any(), eq("PHONEPE-GENERATED-ID"));
    }
    @Test void wrongPayerAndAmbiguousOrderCannotProbeOrCredit() {
        assertThrows(InternalPaymentService.Rejected.class, () -> service.confirm("O1", new ObjectId().toHexString(), "P"));
        when(orders.unique("O1")).thenThrow(new InternalPaymentService.Rejected("Payment order is missing or ambiguous"));
        assertThrows(InternalPaymentService.Rejected.class, () -> service.confirm("O1", user.toHexString(), "P"));
        verifyNoInteractions(phone, paytm, confirms);
    }
    @ParameterizedTest @ValueSource(strings = {"COMPLETED", "paid", "FAILED", "CANCELLED"})
    void nonInitiatedOrdersOnlyUseIdempotentCoreWithoutProviderCall(String state) {
        tx.put("status", state);
        assertTrue(service.confirm("O1", user.toHexString(), "P").success);
        verifyNoInteractions(phone, paytm);
        verify(confirms).confirmVerifiedPayment(any(), eq("P"));
    }
    @ParameterizedTest @ValueSource(strings = {"PENDING", "FAILED"})
    void unpaidProviderResultCannotCredit(String state) {
        when(phone.statusDetails("O1")).thenReturn(status(state, 10000));
        assertRejected();
    }
    @ParameterizedTest @ValueSource(strings = {"0", "9999", "10001", "10000.01", "NaN", "Infinity", "not-money"})
    void wrongPhonePeMinorUnitAmountCannotCredit(String amount) {
        when(phone.statusDetails("O1")).thenReturn(status("COMPLETED", amount));
        assertRejected();
    }
    @ParameterizedTest @ValueSource(strings = {"-1", "0", "NaN", "Infinity", "100.001", "1e100000"})
    void invalidStoredAmountCannotProbeOrCredit(String amount) {
        tx.put("paidAmount", amount); assertRejected(); verifyNoInteractions(phone, paytm);
    }
    @Test void missingAmountCoinsAndCurrencyCannotProbeOrCredit() {
        for (String key : new String[]{"paidAmount", "coins", "currency"}) {
            Object old = tx.remove(key); assertRejected(); tx.put(key, old);
        }
        verifyNoInteractions(phone, paytm);
    }
    @Test void mismatchCurrencyMerchantOrderOrUnsupportedGatewayCannotCredit() {
        tx.put("currency", "USD"); assertRejected(); tx.put("currency", "INR");
        tx.put("gateway", "razorpay"); assertRejected(); tx.remove("gateway");
        Map<String, Object> data = new LinkedHashMap<>(status("COMPLETED", 10000).data());
        data.put("currency", "USD"); when(phone.statusDetails("O1")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS, data)); assertRejected();
        data.put("currency", "INR"); data.put("merchantOrderId", "OTHER");
        when(phone.statusDetails("O1")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS, data)); assertRejected();
    }
    @Test void phonePeTransportErrorOrContradictoryStatusDoesNotCredit() {
        when(phone.statusDetails("O1")).thenReturn(ProviderPaymentStatus.unavailable(PaymentReconciliationService.ReconStatus.ERROR)); assertRejected();
        when(phone.statusDetails("O1")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS, Map.of("state", "FAILED", "amount", 10000))); assertRejected();
    }
    private Map<String, Object> paytmData() {
        return new LinkedHashMap<>(Map.of("orderId", "O1", "txnAmount", "100.00", "mid", "TEST-MID", "txnId", "TEST-TXN",
                "resultInfo", Map.of("resultStatus", "TXN_SUCCESS", "resultCode", "01")));
    }
    private void setPaytm(Map<String, Object> data) {
        tx.put("paymentMethod", "paytm"); when(paytm.matchesMerchant("TEST-MID")).thenReturn(true);
        when(paytm.statusDetails("O1")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS, data));
    }
    @Test void paytmVerifiesMajorAmountOrderAndMerchantBeforeCrediting() {
        setPaytm(paytmData()); assertTrue(service.confirm("O1", user.toHexString(), "TEST-TXN").success);
        verify(confirms).confirmVerifiedPayment(any(), eq("TEST-TXN")); verifyNoInteractions(phone);
    }
    @ParameterizedTest @ValueSource(strings = {"orderId", "txnAmount", "mid", "currency", "resultInfo"})
    void paytmMismatchesCannotCredit(String field) {
        Map<String, Object> data = paytmData(); data.put(field, "different"); setPaytm(data); assertRejected();
    }
    @Test void paytmMissingAmountOrContradictoryCodeCannotCredit() {
        Map<String, Object> data = paytmData(); data.remove("txnAmount"); setPaytm(data); assertRejected();
        data = paytmData(); data.put("resultInfo", Map.of("resultStatus", "TXN_FAILURE", "resultCode", "01")); setPaytm(data); assertRejected();
    }
    @Test void storedFinancialAuthorityIsCapturedBeforeProviderCanMutateTheReadCopy() {
        when(phone.statusDetails("O1")).thenAnswer(call -> { tx.put("coins", 99999); return status("COMPLETED", 10000); });
        service.confirm("O1", user.toHexString(), "P");
        ArgumentCaptor<PaymentConfirmationSnapshot> captured = ArgumentCaptor.forClass(PaymentConfirmationSnapshot.class);
        verify(confirms).confirmVerifiedPayment(captured.capture(), eq("P"));
        assertFalse(captured.getValue().matches(tx), "core must reject a mutated financial row rather than trusting the probe");
    }
    private void assertRejected() {
        assertThrows(InternalPaymentService.Rejected.class, () -> service.confirm("O1", user.toHexString(), "P"));
        verifyNoInteractions(confirms);
    }
}
