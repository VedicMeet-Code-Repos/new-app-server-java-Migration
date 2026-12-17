package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProviderPaymentStatusDetailsTest {
    private PhonePeGatewayClient phone(PaymentHttpTransport http, boolean enabled) {
        return new PhonePeGatewayClient(http, new ObjectMapper(), enabled, "TEST-CLIENT", "test-only-client-secret",
                "https://phonepe.test/oauth", "https://phonepe.test/order");
    }
    private PaytmGatewayClient paytm(PaymentHttpTransport http, boolean enabled) {
        return new PaytmGatewayClient(http, new ObjectMapper(), enabled, "TEST_MID", "testmerchantkey1",
                "https://paytm.test", "https://callback.test/paytm", "WEBSTAGING");
    }
    @Test void phonePePreservesNativeAmountOrderAndAttemptsWithOneStatusCall() {
        List<String> urls = new ArrayList<>();
        PaymentHttpTransport http = (method, url, headers, type, body) -> {
            urls.add(url);
            return new PaymentHttpTransport.Response(200, method.equals("POST") ? "{\"access_token\":\"test-token\"}"
                    : "{\"orderId\":\"PROVIDER-ID\",\"state\":\"COMPLETED\",\"amount\":10000,\"paymentDetails\":[{\"transactionId\":\"TEST-PAYMENT\"}]}");
        };
        var result = phone(http, true).statusDetails("MERCHANT/1");
        assertTrue(result.available()); assertEquals(10000, result.data().get("amount"));
        assertEquals("PROVIDER-ID", result.data().get("orderId")); assertEquals(1, ((List<?>) result.data().get("paymentDetails")).size());
        assertEquals(2, urls.size()); assertTrue(urls.get(1).endsWith("MERCHANT%2F1/status"));
    }
    @ParameterizedTest @ValueSource(strings = {"TXN_SUCCESS", "TXN_FAILURE", "PENDING"})
    void paytmStatusTransportSuccessPreservesExactBody(String state) {
        List<String> bodies = new ArrayList<>();
        PaymentHttpTransport http = (method, url, headers, type, body) -> {
            bodies.add(body); assertTrue(url.endsWith("/v3/order/status"));
            return new PaymentHttpTransport.Response(200, "{\"body\":{\"orderId\":\"O1\",\"txnAmount\":\"100.00\",\"txnId\":\"T1\",\"resultInfo\":{\"resultStatus\":\"" + state + "\"}}}");
        };
        var result = paytm(http, true).statusDetails("O1");
        assertTrue(result.available()); assertEquals("100.00", result.data().get("txnAmount"));
        assertEquals(state, ((Map<?, ?>) result.data().get("resultInfo")).get("resultStatus"));
        assertEquals(1, bodies.size()); assertTrue(bodies.get(0).contains("\"signature\""));
    }
    @ParameterizedTest @ValueSource(strings = {"{", "null", "[]"})
    void malformedPhonePeProviderResponseFailsClosed(String raw) {
        PaymentHttpTransport http = (m, u, h, t, b) -> new PaymentHttpTransport.Response(200,
                m.equals("POST") ? "{\"access_token\":\"test-token\"}" : raw);
        assertFalse(phone(http, true).statusDetails("O1").available());
    }
    @Test void disabledAndThrowingTransportsNeverProduceSuccessOrLeakDetails() {
        PaymentHttpTransport forbidden = (m, u, h, t, b) -> { throw new AssertionError("No real network permitted"); };
        assertFalse(phone(forbidden, false).statusDetails("O1").available());
        assertFalse(paytm(forbidden, false).statusDetails("O1").available());
        PaymentHttpTransport failing = (m, u, h, t, b) -> { throw new IllegalStateException("test-sensitive-body"); };
        assertEquals(Map.of(), phone(failing, true).statusDetails("O1").data());
        assertEquals(Map.of(), paytm(failing, true).statusDetails("O1").data());
    }
}
