package com.vedicmeet.appserver.remedystudio;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RemedyResponsesAndInternalTest {
    @Test
    void userFailKeepsHttp200EnvelopeAndRewritesInsufficientWallet() {
        Map<String, Object> result = Map.of("walletBalance", 5);
        Map<String, Object> body = RemedyResponses.userFail(
                new RemedyFailure("INSUFFICIENT_WALLET_BALANCE", "INSUFFICIENT_WALLET_BALANCE", result, null));
        assertEquals(400, body.get("code"));
        assertEquals(false, body.get("success"));
        assertEquals("INSUFFICIENT_WALLET_BALANCE", body.get("message"));
        assertEquals("INSUFFICIENT_WALLET_BALANCE", body.get("errorCode"));
        assertEquals(result, body.get("result"));

        Map<String, Object> plain = RemedyResponses.userFail(new RemedyFailure("SERVICE_ORDER_NOT_FOUND"));
        assertEquals("SERVICE_ORDER_NOT_FOUND", plain.get("message"));
        assertEquals("", plain.get("errorCode"));
        assertEquals(new LinkedHashMap<>(), plain.get("result"));
    }

    @Test
    void unexpectedExceptionsNeverLeakInternalMessages() {
        Map<String, Object> body = RemedyResponses.userFail(new IllegalStateException("mongodb://secret@host"));
        assertEquals("Request failed", body.get("message"));
    }

    @Test
    void consultantMin15IsTheOnlyHttp403AndCarriesEligibility() {
        Map<String, Object> eligibility = Map.of("remainingSeconds", 120);
        ResponseEntity<Map<String, Object>> res = RemedyResponses.consultantFail(new RemedyFailure(
                "Minimum 15 minutes consultation required. 2 minute(s) remaining.", "MIN_15_MINUTES_REQUIRED", null, eligibility));
        assertEquals(403, res.getStatusCode().value());
        assertEquals(403, res.getBody().get("code"));
        assertEquals(Map.of("eligibility", eligibility), res.getBody().get("result"));

        ResponseEntity<Map<String, Object>> other = RemedyResponses.consultantFail(new RemedyFailure("SERVICE_ORDER_NOT_FOUND"));
        assertEquals(200, other.getStatusCode().value());
        assertEquals(400, other.getBody().get("code"));
        assertEquals(false, other.getBody().get("success"));
    }

    @Test
    void consultantOkMirrorsResultIntoData() {
        Map<String, Object> body = RemedyResponses.ok("m", Map.of("a", 1), true);
        assertEquals(body.get("result"), body.get("data"));
        assertFalse(RemedyResponses.ok("m", Map.of("a", 1), false).containsKey("data"));
    }

    private MockHttpServletRequest request(String header, String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (header != null) request.addHeader(header, value);
        return request;
    }

    @Test
    void internalOrderSyncRequiresTheConfiguredKey() {
        RemedyOrderService orders = mock(RemedyOrderService.class);
        when(orders.syncOrderStateFromAdmin(any())).thenReturn(Map.of("synced", true));

        assertEquals(503, new RemedyInternalController(orders, "")
                .orderSync(request("x-internal-api-key", "k"), Map.of()).getStatusCode().value());
        RemedyInternalController controller = new RemedyInternalController(orders, "s3cret");
        assertEquals(401, controller.orderSync(request(null, null), Map.of()).getStatusCode().value());
        assertEquals(401, controller.orderSync(request("x-internal-api-key", "wrong"), Map.of()).getStatusCode().value());
        verify(orders, never()).syncOrderStateFromAdmin(any());

        ResponseEntity<Map<String, Object>> ok = controller.orderSync(request("internal-api-key", "s3cret"), Map.of("orderId", "x"));
        assertEquals(200, ok.getStatusCode().value());
        assertEquals("Remedy order sync processed", ok.getBody().get("message"));
        assertEquals(Map.of("synced", true), ok.getBody().get("result"));
        assertEquals(200, controller.orderSync(request("x-internal-api-key", "s3cret"), null).getStatusCode().value());
    }

    @Test
    void internalOrderSyncFailureIs500WithoutLeakingTheCause() {
        RemedyOrderService orders = mock(RemedyOrderService.class);
        when(orders.syncOrderStateFromAdmin(any())).thenThrow(new IllegalStateException("secret detail"));
        ResponseEntity<Map<String, Object>> res = new RemedyInternalController(orders, "k")
                .orderSync(request("x-internal-api-key", "k"), Map.of());
        assertEquals(500, res.getStatusCode().value());
        assertEquals("Remedy order sync failed", res.getBody().get("message"));
    }

    @Test
    void tokenIsTheSecondPartOfABearerHeaderOrTheRawValue() {
        assertEquals("abc", RemedyStudioController.token(request("vm-user-auth", "Bearer abc")));
        assertEquals("raw", RemedyStudioController.token(request("authorization", "raw")));
        assertEquals("", RemedyStudioController.token(request(null, null)));
    }
}
