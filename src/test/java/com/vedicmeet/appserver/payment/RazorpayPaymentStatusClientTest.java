package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RazorpayPaymentStatusClientTest {
    private final PaymentHttpTransport http = mock(PaymentHttpTransport.class);
    private RazorpayPaymentStatusClient client(boolean enabled, String url, String key, String secret) {
        return new RazorpayPaymentStatusClient(http, new ObjectMapper(), enabled, url, key, secret);
    }
    private RazorpayPaymentStatusClient client() { return client(true, "https://razorpay.invalid/", "fake-key", "fake-secret"); }

    @Test void disabledOrMissingSettingsNeverCallProvider() {
        assertFalse(client(false, "https://razorpay.invalid", "fake", "fake").statusDetails("pay_TEST").available());
        assertFalse(client(true, "", "fake", "fake").statusDetails("pay_TEST").available());
        assertFalse(client(true, "https://razorpay.invalid", "", "fake").statusDetails("pay_TEST").available());
        assertFalse(client(true, "https://razorpay.invalid", "fake", "").statusDetails("pay_TEST").available());
        verifyNoInteractions(http);
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings = {"../pay_X", "pay_X?other=1", "pay_X/other", "not-a-payment", "pay_", "pay_A B"})
    void untrustedPaymentIdCannotEscapePath(String id) { assertFalse(client().statusDetails(id).available()); verifyNoInteractions(http); }
    @ParameterizedTest @ValueSource(strings = {"http://razorpay.invalid", "https://user@razorpay.invalid", "https://razorpay.invalid?x=1", "https://razorpay.invalid/#x", "not a url"})
    void unsafeConfiguredUrlDoesNotSendCredentials(String url) {
        assertFalse(client(true, url, "fake", "fake").statusDetails("pay_TEST").available()); verifyNoInteractions(http);
    }
    @Test void paymentIsFetchedReadOnlyWithMerchantAuthentication() {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), isNull())).thenReturn(new PaymentHttpTransport.Response(200,
                "{\"id\":\"pay_TEST\",\"order_id\":\"ORDER\",\"amount\":10000,\"currency\":\"INR\",\"captured\":true,\"status\":\"captured\"}"));
        ProviderPaymentStatus result = client().statusDetails("pay_TEST");
        assertTrue(result.available()); assertEquals(PaymentReconciliationService.ReconStatus.SUCCESS, result.status());
        assertEquals(10000, result.data().get("amount"));
        String basic = Base64.getEncoder().encodeToString("fake-key:fake-secret".getBytes(StandardCharsets.UTF_8));
        verify(http).exchange("GET", "https://razorpay.invalid/v1/payments/pay_TEST", Map.of("Authorization", "Basic " + basic), "application/json", null);
    }
    @ParameterizedTest @ValueSource(strings = {"{}", "{\"status\":\"authorized\",\"captured\":false}", "{\"status\":\"captured\",\"captured\":\"true\"}"})
    void nonCapturedOrContradictoryStateIsNotSuccess(String json) {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), isNull())).thenReturn(new PaymentHttpTransport.Response(200, json));
        assertNotEquals(PaymentReconciliationService.ReconStatus.SUCCESS, client().statusDetails("pay_TEST").status());
    }
    @ParameterizedTest @ValueSource(strings = {"null", "[]", "not-json", "{\"broken\":"})
    void malformedResponsesFailClosed(String json) {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), isNull())).thenReturn(new PaymentHttpTransport.Response(200, json));
        assertFalse(client().statusDetails("pay_TEST").available());
    }
    @ParameterizedTest @ValueSource(ints = {301, 401, 404, 429, 500})
    void nonSuccessHttpNeverConfirms(int status) {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), isNull())).thenReturn(new PaymentHttpTransport.Response(status, "private detail"));
        assertFalse(client().statusDetails("pay_TEST").available());
    }
    @Test void transportExceptionCannotExposeProviderBodyAsMessage() {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), isNull())).thenThrow(new IllegalStateException("private detail"));
        assertFalse(client().statusDetails("pay_TEST").available());
    }
}
