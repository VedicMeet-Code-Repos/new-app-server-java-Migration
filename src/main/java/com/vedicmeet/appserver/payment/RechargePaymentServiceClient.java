package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Node payment-helper.js delegates recharge creation to payment-service, not the Razorpay SDK. */
@Component
public class RechargePaymentServiceClient {
    private final PaymentHttpTransport http;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final String baseUrl;
    private final String apiKey;

    public RechargePaymentServiceClient(PaymentHttpTransport http, ObjectMapper mapper,
            @Value("${vedicmeet.payment.service.enabled:false}") boolean enabled,
            @Value("${vedicmeet.payment.service.url:}") String baseUrl,
            @Value("${vedicmeet.payment.service.api-key:}") String apiKey) {
        this.http = http;
        this.mapper = mapper;
        this.enabled = enabled;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
    }

    public Map<String, Object> createOrder(Object paidAmount, String currency, String userId) {
        return legacyOrder(request(paidAmount, currency, userId), true);
    }

    public Map<String, Object> createWalletOrder(Object amount, String currency, String userId) {
        return legacyOrder(request(amount, currency, userId), false);
    }

    private Map<String, Object> request(Object paidAmount, String currency, String userId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("gateway", "razorpay");
        payload.put("paidAmount", paidAmount);
        payload.put("currency", currency == null || currency.isEmpty() ? "INR" : currency);
        payload.put("userId", userId);
        return requestPayload(payload);
    }

    public Map<String, Object> createPhonePeOrder(Map<String, Object> input) {
        Object rawAmount = input == null ? null : input.get("amount");
        double amount;
        try {
            amount = rawAmount == null || "".equals(rawAmount) || Boolean.FALSE.equals(rawAmount) ? 0
                    : Double.parseDouble(rawAmount.toString());
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("Invalid payment amount");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("gateway", "phonepe");
        payload.put("amountPaise", amount * 100);
        if (amount != 0) payload.put("paidAmount", amount);
        if (input != null) {
            for (String field : new String[]{"merchantOrderId", "mobileNumber", "email", "shortName"}) {
                if (input.containsKey(field)) payload.put(field, input.get(field));
            }
        }
        Map<String, Object> result = requestPayload(payload);
        if (result.get("raw") instanceof Map<?, ?> raw) return stringKeys(raw);
        Map<String, Object> data = new LinkedHashMap<>();
        for (String field : new String[]{"orderId", "token", "state", "expireAt"}) {
            if (result.containsKey(field)) data.put(field, result.get(field));
        }
        return data;
    }

    private Map<String, Object> requestPayload(Map<String, Object> payload) {
        if (!enabled) throw new IllegalStateException("PAYMENT_SERVICE_DISABLED");
        URI uri;
        try {
            uri = URI.create(baseUrl == null ? "" : baseUrl);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("PAYMENT_SERVICE_NOT_CONFIGURED");
        }
        boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost())
                || "[::1]".equals(uri.getHost());
        if (uri.getHost() == null || !("https".equals(uri.getScheme()) || local && "http".equals(uri.getScheme()))
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("PAYMENT_SERVICE_NOT_CONFIGURED");
        }
        Map<String, Object> envelope;
        try {
            PaymentHttpTransport.Response response = http.exchange("POST",
                    baseUrl.replaceAll("/+$", "") + "/api/payment/internal/create-order",
                    Map.of("x-internal-api-key", apiKey), "application/json", mapper.writeValueAsString(payload));
            if (!response.is2xx()) throw new IllegalStateException("PAYMENT_SERVICE_UNAVAILABLE");
            if (response.body == null) throw new IllegalStateException("PAYMENT_SERVICE_RESPONSE_INVALID");
            envelope = mapper.readValue(response.body, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (JsonProcessingException malformed) {
            throw new IllegalStateException("PAYMENT_SERVICE_RESPONSE_INVALID");
        }
        if (envelope == null || !Boolean.TRUE.equals(envelope.get("success"))
                || !(envelope.get("result") instanceof Map<?, ?> result)) {
            // Unlike Node, never echo a provider response that could include credentials.
            throw new IllegalStateException("PAYMENT_INIT_FAILED");
        }
        return stringKeys(result);
    }

    private Map<String, Object> legacyOrder(Map<String, Object> result, boolean helper) {
        if (result.get("raw") instanceof Map<?, ?> raw) return stringKeys(raw);
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", result.get("orderId"));
        order.put("amount", result.get("amountPaise"));
        Object resultCurrency = result.get("currency");
        order.put("currency", helper && (resultCurrency == null || "".equals(resultCurrency)) ? "INR" : resultCurrency);
        if (helper) order.put("created_at", Instant.now().getEpochSecond());
        order.put("receipt", result.get("receipt"));
        return order;
    }

    private static Map<String, Object> stringKeys(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }
}
