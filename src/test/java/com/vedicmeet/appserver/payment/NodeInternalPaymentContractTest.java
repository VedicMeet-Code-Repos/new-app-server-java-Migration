package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Real cached Node handlers, synthetic dependencies; NOT a running Node/provider comparison. */
class NodeInternalPaymentContractTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @TestFactory Stream<DynamicTest> actualNodeHandlerFixtures() throws Exception {
        JsonNode fixtures = mapper.readTree(getClass().getResourceAsStream("/internal-payment-node-735a12d.json"));
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", fixtures.get("sourceCommit").asText());
        return StreamSupport.stream(fixtures.get("cases").spliterator(), false).flatMap(row -> Stream.of(
                DynamicTest.dynamicTest(row.get("name").asText() + " canonical", () -> compare(row, "/v2/payment/internal")),
                DynamicTest.dynamicTest(row.get("name").asText() + " alias", () -> compare(row, "/v2/api/wallet"))));
    }
    @SuppressWarnings("unchecked") private void compare(JsonNode fixture, String base) throws Exception {
        PhonePeGatewayClient phone = mock(PhonePeGatewayClient.class); PaytmGatewayClient paytm = mock(PaytmGatewayClient.class);
        InternalPaymentOrderReader orders = mock(InternalPaymentOrderReader.class);
        PaymentConfirmService confirms = mock(PaymentConfirmService.class);
        String route = fixture.get("route").asText(); JsonNode result = fixture.get("result");
        if (result != null) {
            Map<String, Object> data = mapper.convertValue(result.get("data"), LinkedHashMap.class);
            String state = String.valueOf(data.get("state"));
            var outcome = result.get("success").asBoolean() ? PaymentReconciliationService.ReconStatus.SUCCESS
                    : state.equals("PENDING") ? PaymentReconciliationService.ReconStatus.PENDING : PaymentReconciliationService.ReconStatus.FAILED;
            when(phone.statusDetails("TEST-ORDER")).thenReturn(new ProviderPaymentStatus(true, outcome, data));
            when(paytm.statusDetails("TEST-ORDER")).thenReturn(new ProviderPaymentStatus(result.get("success").asBoolean(), outcome, data));
        }
        when(orders.unique("TEST-ORDER")).thenReturn(new Document("_id", "TEST-TX").append("orderId", "TEST-ORDER")
                .append("userId", "TEST-USER").append("status", "COMPLETED"));
        when(confirms.confirmVerifiedPayment(any(), anyString())).thenReturn(new GatewayStore.ConfirmResult(true, "Payment confirmed successfully"));
        InternalPaymentService service = new InternalPaymentService(orders, phone, paytm, confirms);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new InternalPaymentController(service, true, "test-only-key")).build();
        var response = mvc.perform(post(base + route).header("x-internal-api-key", "test-only-key")
                        .contentType(MediaType.APPLICATION_JSON).content(fixture.get("input").toString())).andReturn().getResponse();
        assertEquals(fixture.path("expected").path("status").asInt(), response.getStatus());
        assertEquals(fixture.path("expected").path("body"), mapper.readTree(response.getContentAsString()));
        JsonNode calls = fixture.path("expected").path("calls");
        if (calls.size() > 0) {
            JsonNode nodeCall = calls.get(0);
            assertFalse(nodeCall.has("eventQueuedFired"), "Node drops the worker-supplied event flag");
            verify(confirms).confirmVerifiedPayment(any(), eq(nodeCall.get("paymentId").asText()));
        } else verifyNoInteractions(confirms);
    }
}
