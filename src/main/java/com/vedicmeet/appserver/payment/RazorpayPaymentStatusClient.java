package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/** Read-only merchant-authenticated payment lookup. Disabled and unconfigured by default. */
@Component
public class RazorpayPaymentStatusClient {
    private final PaymentHttpTransport http;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final String baseUrl;
    private final String key;
    private final String secret;

    public RazorpayPaymentStatusClient(PaymentHttpTransport http, ObjectMapper mapper,
            @Value("${vedicmeet.payment.razorpay-status.enabled:false}") boolean enabled,
            @Value("${vedicmeet.payment.razorpay-status.base-url:}") String baseUrl,
            @Value("${RAZORPAY_LIVE_KEY:}") String key,
            @Value("${RAZORPAY_LIVE_SECRET:}") String secret) {
        this.http = http; this.mapper = mapper; this.enabled = enabled;
        this.baseUrl = baseUrl; this.key = key; this.secret = secret;
    }

    public ProviderPaymentStatus statusDetails(String paymentId) {
        if (!enabled || blank(key) || blank(secret) || blank(baseUrl)
                || paymentId == null || !paymentId.matches("pay_[a-zA-Z0-9]{1,128}")) return unavailable();
        try {
            URI uri = URI.create(baseUrl);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null) return unavailable();
            String basic = Base64.getEncoder().encodeToString((key + ":" + secret).getBytes(StandardCharsets.UTF_8));
            String url = baseUrl.replaceAll("/+$", "") + "/v1/payments/" + paymentId;
            PaymentHttpTransport.Response response = http.exchange("GET", url,
                    Map.of("Authorization", "Basic " + basic), "application/json", null);
            if (!response.is2xx()) return unavailable();
            Map<String, Object> data = mapper.readValue(response.body, new TypeReference<Map<String, Object>>() {});
            if (data == null) return unavailable();
            var state = "captured".equals(data.get("status")) && Boolean.TRUE.equals(data.get("captured"))
                    ? PaymentReconciliationService.ReconStatus.SUCCESS : PaymentReconciliationService.ReconStatus.PENDING;
            return new ProviderPaymentStatus(true, state, data);
        } catch (Exception invalid) { return unavailable(); }
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }
    private ProviderPaymentStatus unavailable() {
        return ProviderPaymentStatus.unavailable(PaymentReconciliationService.ReconStatus.ERROR);
    }
}
