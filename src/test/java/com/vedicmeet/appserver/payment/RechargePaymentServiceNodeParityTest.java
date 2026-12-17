package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RechargePaymentServiceNodeParityTest {
    private final PaymentHttpTransport http = mock(PaymentHttpTransport.class);
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void helperForwardsDecimalPaidAmountToPaymentServiceWithoutLegacyWholeRupeeTruncation() throws Exception {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), anyString()))
                .thenReturn(new PaymentHttpTransport.Response(200,
                        "{\"success\":true,\"result\":{\"raw\":{\"id\":\"order_TEST\",\"amount\":11875,\"currency\":\"INR\",\"created_at\":42}}}"));

        assertEquals(Map.of("id", "order_TEST", "amount", 11875, "currency", "INR", "created_at", 42),
                client(true, "https://payment.test.invalid/").createOrder("118.75", null, "test-user"));
        var body = ArgumentCaptor.forClass(String.class);
        verify(http).exchange(eq("POST"), eq("https://payment.test.invalid/api/payment/internal/create-order"),
                eq(Map.of("x-internal-api-key", "test-only-internal-key")), eq("application/json"), body.capture());
        assertEquals(Map.of("gateway", "razorpay", "paidAmount", "118.75", "currency", "INR", "userId", "test-user"),
                mapper.readValue(body.getValue(), Map.class));
    }

    @Test
    void helperReconstructsTheLegacyOrderWhenProviderOmitsRaw() {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), anyString()))
                .thenReturn(new PaymentHttpTransport.Response(200,
                        "{\"success\":true,\"result\":{\"orderId\":\"order_TEST\",\"amountPaise\":11875,\"receipt\":\"test-user\"}}"));
        long before = Instant.now().getEpochSecond();
        Map<String, Object> response = client(true, "https://payment.test.invalid").createOrder(118.75, "", "test-user");
        assertTrue(((Long) response.get("created_at")) >= before);
        assertTrue(((Long) response.get("created_at")) <= Instant.now().getEpochSecond());
        assertEquals(Map.of("id", "order_TEST", "amount", 11875, "currency", "INR",
                "created_at", response.get("created_at"), "receipt", "test-user"), response);
    }

    @Test
    void walletFallbackUnlikePaymentHelperDoesNotInventCreatedAtOrCurrency() {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), anyString()))
                .thenReturn(new PaymentHttpTransport.Response(200,
                        "{\"success\":true,\"result\":{\"orderId\":\"order_TEST\",\"amountPaise\":11875,\"receipt\":\"test-user\"}}"));
        Map<String, Object> response = client(true, "https://payment.test.invalid")
                .createWalletOrder("118.75", null, "test-user");
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("id", "order_TEST");
        expected.put("amount", 11875);
        expected.put("currency", null);
        expected.put("receipt", "test-user");
        assertEquals(expected, response);
    }

    @Test
    void phonePeInitiationForwardsPaiseAndSdkFieldsThroughTheCurrentBoundary() throws Exception {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), anyString()))
                .thenReturn(new PaymentHttpTransport.Response(200,
                        "{\"success\":true,\"result\":{\"orderId\":\"order_TEST\",\"token\":\"test-only-sdk-token\",\"state\":\"PENDING\",\"expireAt\":123}}"));
        RechargePaymentServiceClient client = client(true, "https://payment.test.invalid");
        PaymentInitiateService initiate = new PaymentInitiateService(mock(PaymentInitiateStore.class), client, true);

        assertEquals(Map.of("success", true, "data", Map.of("orderId", "order_TEST",
                        "token", "test-only-sdk-token", "state", "PENDING", "expireAt", 123)),
                initiate.phonePeInitiatePayment(Map.of("amount", "118.75", "merchantOrderId", "test-merchant-order",
                        "email", "test@example.invalid", "shortName", "Test")));
        var body = ArgumentCaptor.forClass(String.class);
        verify(http).exchange(eq("POST"), eq("https://payment.test.invalid/api/payment/internal/create-order"),
                eq(Map.of("x-internal-api-key", "test-only-internal-key")), eq("application/json"), body.capture());
        assertEquals(Map.of("gateway", "phonepe", "amountPaise", 11875.0, "paidAmount", 118.75,
                        "merchantOrderId", "test-merchant-order", "email", "test@example.invalid", "shortName", "Test"),
                mapper.readValue(body.getValue(), Map.class));
    }

    @Test
    void phonePeFlagsAndProviderFailuresNeverClaimInitiationSucceeded() {
        RechargePaymentServiceClient client = mock(RechargePaymentServiceClient.class);
        PaymentInitiateStore store = mock(PaymentInitiateStore.class);
        String error = "Phonepe is not working.Please Try Some another Payment Method";
        assertEquals(error, assertThrows(IllegalStateException.class, () ->
                new PaymentInitiateService(store, client, false).phonePeInitiatePayment(Map.of("amount", 100)))
                .getMessage());
        verifyNoInteractions(client);
        when(client.createPhonePeOrder(anyMap())).thenThrow(new IllegalStateException("PAYMENT_SERVICE_DISABLED"));
        assertEquals(error, assertThrows(IllegalStateException.class, () ->
                new PaymentInitiateService(store, client, true).phonePeInitiatePayment(Map.of("amount", 100)))
                .getMessage());
    }

    @Test
    void disabledClientCannotCallAnyProvider() {
        assertEquals("PAYMENT_SERVICE_DISABLED", assertThrows(IllegalStateException.class,
                () -> client(false, "").createOrder(100, "INR", "test-user")).getMessage());
        verifyNoInteractions(http);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "http://payment.test.invalid", "https://name:password@payment.test.invalid",
            "https://payment.test.invalid?key=test-only", "not a uri"})
    void missingOrUnsafeEndpointCannotCallAnyProviderOrEchoConfiguration(String endpoint) {
        assertEquals("PAYMENT_SERVICE_NOT_CONFIGURED", assertThrows(IllegalStateException.class,
                () -> client(true, endpoint).createOrder(100, "INR", "test-user")).getMessage());
        verifyNoInteractions(http);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"success\":false,\"message\":\"untrusted provider detail\"}",
            "{\"success\":true}", "{\"success\":true,\"result\":null}", "null"})
    void providerBusinessFailureIsNeverTurnedIntoAnOrder(String body) {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), anyString()))
                .thenReturn(new PaymentHttpTransport.Response(200, body));
        assertEquals("PAYMENT_INIT_FAILED", assertThrows(IllegalStateException.class,
                () -> client(true, "https://payment.test.invalid").createOrder(100, "INR", "test-user")).getMessage());
    }

    @Test
    void badHttpAndMalformedJsonRemainDistinctFailures() {
        when(http.exchange(anyString(), anyString(), anyMap(), anyString(), anyString()))
                .thenReturn(new PaymentHttpTransport.Response(503, "{}"),
                        new PaymentHttpTransport.Response(200, "not json"));
        RechargePaymentServiceClient client = client(true, "https://payment.test.invalid");
        assertEquals("PAYMENT_SERVICE_UNAVAILABLE", assertThrows(IllegalStateException.class,
                () -> client.createOrder(100, "INR", "test-user")).getMessage());
        assertEquals("PAYMENT_SERVICE_RESPONSE_INVALID", assertThrows(IllegalStateException.class,
                () -> client.createOrder(100, "INR", "test-user")).getMessage());
    }

    static Stream<Object[]> bonuses() {
        return Stream.of(new Object[]{new Document("118", 20), true, "0", 138.49},
                new Object[]{List.of(new Document("118", 20)), true, "120", 140.0},
                new Object[]{new Document("118", 20), false, "120", 120.0},
                new Object[]{new Document("118", 20), "false", "120", 140.0},
                new Object[]{new Document("118.49", "15"), true, "", 133.49},
                new Object[]{List.of(), true, "invalid", 118.49});
    }

    @ParameterizedTest
    @MethodSource("bonuses")
    @SuppressWarnings("unchecked")
    void initiationUsesNumericCoinFallbackAndNodeFirstRechargeExtraLookup(
            Object extras, Object first, Object coins, double expected) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> master = mock(MongoCollection.class);
        MongoCollection<Document> seed = mock(MongoCollection.class);
        MongoCollection<Document> saved = mock(MongoCollection.class);
        FindIterable<Document> masterRows = mock(FindIterable.class);
        FindIterable<Document> seedRows = mock(FindIterable.class);
        when(mongo.getCollection(Collections.MASTERS)).thenReturn(master);
        when(mongo.getCollection(Collections.SEED_MASTERS)).thenReturn(seed);
        when(mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS)).thenReturn(saved);
        when(master.find()).thenReturn(masterRows);
        when(masterRows.projection(any(Bson.class))).thenReturn(masterRows);
        when(masterRows.first()).thenReturn(new Document("payment", new Document("Extra", extras).append("GST", 18)));
        when(seed.find(new Document("for", "userMasterSettings"))).thenReturn(seedRows);
        when(seedRows.projection(any(Bson.class))).thenReturn(seedRows);
        when(seedRows.first()).thenReturn(new Document("data", new Document("isGstInclusive", true)));
        ObjectId userId = new ObjectId();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("paidAmount", "118.49");
        input.put("coins", coins);
        input.put("isFirstRecharge", first);
        CryptoService crypto = mock(CryptoService.class);
        when(crypto.encrypt(any())).thenReturn("encrypted");

        assertEquals("encrypted", new PaymentOrderService(mongo, mock(RechargePaymentServiceClient.class),
                crypto, mapper).initiate(input, new Document("_id", userId)));

        ArgumentCaptor<Document> row = ArgumentCaptor.forClass(Document.class);
        verify(saved).insertOne(row.capture());
        assertInstanceOf(String.class, row.getValue().get("coins"));
        assertEquals(expected, Double.parseDouble(row.getValue().getString("coins")));
        assertEquals(userId, row.getValue().get("userId"));
        verify(saved).deleteMany(new Document("userId", userId));
        verify(crypto).encrypt(new Document(row.getValue()).append("id",row.getValue().getObjectId("_id").toHexString()));
    }

    private RechargePaymentServiceClient client(boolean enabled, String endpoint) {
        return new RechargePaymentServiceClient(http, mapper, enabled, endpoint, "test-only-internal-key");
    }
}
