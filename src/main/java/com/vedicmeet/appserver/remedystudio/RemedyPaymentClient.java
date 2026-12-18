package com.vedicmeet.appserver.remedystudio;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.payment.PaymentHttpTransport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.map;

/**
 * Port of the three remedy methods of Node {@code payment-service-client.js}: the user-token proxy to the separate
 * payment-service ({@code /api/payment/remedy/create|confirm|fail}). Payments themselves stay in that service; this
 * is only the boundary call and is OFF unless {@code vedicmeet.remedy.online-payment-enabled=true}.
 */
@Component
public class RemedyPaymentClient {
    private final PaymentHttpTransport http;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final String base;

    public RemedyPaymentClient(PaymentHttpTransport http, ObjectMapper mapper,
                               @Value("${vedicmeet.remedy.online-payment-enabled:false}") boolean enabled,
                               @Value("${vedicmeet.remedy.payment-service-url:}") String base) {
        this.http = http;
        this.mapper = mapper;
        this.enabled = enabled;
        this.base = base == null ? "" : base.replaceAll("/+$", "");
    }

    public boolean enabled() {
        return enabled;
    }

    static boolean safeUrl(String value) {
        try {
            URI uri = URI.create(value);
            boolean local = List.of("127.0.0.1", "localhost", "[::1]").contains(uri.getHost());
            return uri.getHost() != null && ("https".equals(uri.getScheme()) || local && "http".equals(uri.getScheme()))
                    && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private void requireReady() {
        if (!enabled || !safeUrl(base)) throw new RemedyFailure("REMEDY_ONLINE_PAYMENT_DISABLED");
    }

    /** POST /remedy/create: requires the user token; returns data.result or throws. */
    public Map<String, Object> create(Map<String, Object> payload, String userToken) {
        if (userToken == null || userToken.isBlank()) throw new RemedyFailure("Authorization token required");
        Map<String, Object> data = post("/remedy/create", payload, userToken);
        if (!Boolean.TRUE.equals(data.get("success")) || !(data.get("result") instanceof Map<?, ?>)) {
            Object message = data.get("message");
            throw new RemedyFailure(message == null || String.valueOf(message).isEmpty() ? "PAYMENT_INIT_FAILED" : String.valueOf(message));
        }
        return map(data.get("result"));
    }

    public Map<String, Object> confirm(Map<String, Object> payload, String userToken) {
        Map<String, Object> data = post("/remedy/confirm", payload, userToken);
        if (data.get("result") instanceof Map<?, ?> r) return map(r);
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("success", false);
        fallback.put("orderCreated", false);
        fallback.put("message", data.get("message") == null ? "PAYMENT_FAILED" : data.get("message"));
        return fallback;
    }

    public Map<String, Object> fail(Map<String, Object> payload, String userToken) {
        Map<String, Object> data = post("/remedy/fail", payload, userToken);
        if (data.get("result") instanceof Map<?, ?> r) return map(r);
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("status", "IGNORED");
        return fallback;
    }

    private Map<String, Object> post(String path, Map<String, Object> payload, String userToken) {
        requireReady();
        PaymentHttpTransport.Response response;
        try {
            String body = mapper.writeValueAsString(payload);
            response = http.exchange("POST", base + "/api/payment" + path,
                    Map.of("vm-user-auth", userToken == null ? "" : userToken), "application/json", body);
        } catch (RemedyFailure known) {
            throw known;
        } catch (Exception unreachable) {
            throw new RemedyFailure("Payment service is not reachable. Please try again.");
        }
        Map<String, Object> parsed;
        try {
            parsed = response.body == null || response.body.length() > 1_048_576 ? new LinkedHashMap<>()
                    : mapper.readValue(response.body, new TypeReference<LinkedHashMap<String, Object>>() { });
        } catch (Exception invalid) {
            parsed = new LinkedHashMap<>();
        }
        if (!response.is2xx()) {
            Object message = parsed.get("message");
            throw new RemedyFailure(message == null || String.valueOf(message).isEmpty()
                    ? "Payment service request failed" : String.valueOf(message));
        }
        return parsed;
    }
}
