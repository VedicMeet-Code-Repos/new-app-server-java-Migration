package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentProviderVerifierTest {
    private PhonePeGatewayClient phone;
    private PaytmGatewayClient paytm;
    private RazorpayPaymentStatusClient razor;
    private PaymentProviderVerifier verifier;
    private Document row;
    private Map<String, Object> data;

    @BeforeEach void setup() {
        phone = mock(PhonePeGatewayClient.class); paytm = mock(PaytmGatewayClient.class);
        razor = mock(RazorpayPaymentStatusClient.class); verifier = new PaymentProviderVerifier(phone, paytm, razor);
        row = new Document("paymentMethod", "razorpay").append("paidAmount", "100.00").append("coins", 84.75).append("currency", "INR");
        data = new LinkedHashMap<>(Map.of("id", "pay_TEST", "order_id", "ORDER", "amount", 10000,
                "currency", "INR", "status", "captured", "captured", true));
        when(razor.statusDetails("pay_TEST")).thenAnswer(call -> new ProviderPaymentStatus(true,
                PaymentReconciliationService.ReconStatus.SUCCESS, data));
    }

    @Test void capturedRazorpayPaymentRequiresAllFinancialProof() {
        verifier.verify(row, "ORDER", "pay_TEST", true); verify(razor).statusDetails("pay_TEST"); verifyNoInteractions(phone, paytm);
    }
    @ParameterizedTest @ValueSource(strings = {"id", "order_id", "currency", "status", "captured"})
    void wrongRazorpayFieldRejectsEvenWithSuccessEnum(String field) {
        data.put(field, "wrong"); reject();
    }
    @ParameterizedTest @ValueSource(strings = {"id", "order_id", "amount", "currency", "status", "captured"})
    void missingRazorpayFieldRejects(String field) { data.remove(field); reject(); }
    @ParameterizedTest @ValueSource(strings = {"9999", "10001", "-1", "0", "NaN", "Infinity", "10000.001", "1e99999"})
    void incorrectOrNonFiniteMinorAmountRejects(String value) { data.put("amount", value); reject(); }
    @ParameterizedTest @ValueSource(strings = {"10000", "10000.00", "1e4"})
    void equivalentExactMinorUnitsAccepted(String value) { data.put("amount", value); verifier.verify(row, "ORDER", "pay_TEST", true); }
    @ParameterizedTest @ValueSource(strings = {"paymentMethod", "gateway", "paymentGateway"})
    void conflictingOrUnknownGatewayCannotProbe(String field) {
        row.put(field, "other"); reject(); verifyNoInteractions(razor, phone, paytm);
    }
    @Test void matchingGatewaySelectorsAreCaseInsensitive() {
        row.put("gateway", "Razorpay"); row.put("paymentGateway", "RAZORPAY");
        verifier.verify(row, "ORDER", "pay_TEST", true);
    }
    @Test void internalWorkersStillCannotSelectRazorpay() {
        assertThrows(InternalPaymentService.Rejected.class, () -> verifier.verify(row, "ORDER", "pay_TEST", false));
        verifyNoInteractions(razor);
    }
    @ParameterizedTest @ValueSource(strings = {"paidAmount", "coins", "currency"})
    void missingStoredAuthorityDoesNotProbe(String field) { row.remove(field); reject(); verifyNoInteractions(razor); }
    @ParameterizedTest @ValueSource(strings = {"-1", "NaN", "Infinity", "100.001", "1e10000"})
    void invalidStoredAmountDoesNotProbe(String value) { row.put("paidAmount", value); reject(); verifyNoInteractions(razor); }
    @Test void unavailableOrPendingProviderCannotCredit() {
        when(razor.statusDetails("pay_TEST")).thenReturn(ProviderPaymentStatus.unavailable(PaymentReconciliationService.ReconStatus.ERROR)); reject();
        when(razor.statusDetails("pay_TEST")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.PENDING, data)); reject();
    }
    @Test void phonePeMerchantAndNativeIdsAreNotConflated() {
        row.put("paymentMethod", "phonepe");
        when(phone.statusDetails("ORDER")).thenReturn(new ProviderPaymentStatus(true, PaymentReconciliationService.ReconStatus.SUCCESS,
                Map.of("state", "COMPLETED", "amount", 10000, "orderId", "NATIVE", "merchantOrderId", "ORDER")));
        verifier.verify(row, "ORDER", "REFERENCE", true); verifyNoInteractions(razor, paytm);
    }
    @ParameterizedTest @ValueSource(strings = {"1", "10000", "-1", "NaN", "not-money"})
    void refundedOrInvalidRefundAmountCannotGrantFreshCoins(String value) { data.put("amount_refunded", value); reject(); }
    @Test void explicitZeroRefundRemainsConfirmable() {
        data.put("amount_refunded", 0); verifier.verify(row, "ORDER", "pay_TEST", true);
    }
    private void reject() { assertThrows(InternalPaymentService.Rejected.class, () -> verifier.verify(row, "ORDER", "pay_TEST", true)); }
}
