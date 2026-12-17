package com.vedicmeet.appserver.telephony;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/** Node Calls/connect.json transport; never disables TLS verification or automatically retries. */
@Component
public class ExotelHttpGateway implements ExotelGateway {
    record Settings(boolean enabled, String baseUrl, String accountSid, String apiKey, String apiToken,
                    String callerId, boolean record, String callType, int timeoutSeconds,
                    String callbackUrl, String webhookToken) {
        @Override public String toString() { return "Exotel settings [credentials redacted]"; }
    }
    private final Settings settings;
    private final ObjectMapper mapper;
    private final HttpClient http;

    @Autowired
    public ExotelHttpGateway(@Value("${vedicmeet.exotel.enabled:false}") boolean enabled,
            @Value("${vedicmeet.exotel.base-url:https://api.exotel.com}") String baseUrl,
            @Value("${vedicmeet.exotel.account-sid:}") String accountSid,
            @Value("${vedicmeet.exotel.api-key:}") String apiKey,
            @Value("${vedicmeet.exotel.api-token:}") String apiToken,
            @Value("${vedicmeet.exotel.caller-id:}") String callerId,
            @Value("${vedicmeet.exotel.record:true}") boolean record,
            @Value("${vedicmeet.exotel.call-type:trans}") String callType,
            @Value("${vedicmeet.exotel.timeout-seconds:30}") int timeoutSeconds,
            @Value("${vedicmeet.exotel.status-callback-url:}") String callbackUrl,
            @Value("${vedicmeet.exotel.webhook-token:}") String webhookToken, ObjectMapper mapper) {
        this(new Settings(enabled, baseUrl, accountSid, apiKey, apiToken, callerId, record,
                callType, timeoutSeconds, callbackUrl, webhookToken), mapper,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    }

    ExotelHttpGateway(Settings settings, ObjectMapper mapper, HttpClient http) {
        this.settings = settings;
        this.mapper = mapper;
        this.http = http;
    }

    @Override public Submitted connect(Connect input) {
        // Node throwError('EXOTEL_ISSUE', ...) exposes the machine code as err.message.
        if (!settings.enabled()) throw new SubmissionFailure("EXOTEL_ISSUE", false);
        if (blank(settings.accountSid()) || !settings.accountSid().matches("[A-Za-z0-9_-]+")
                || blank(settings.apiKey()) || blank(settings.apiToken()) || blank(settings.callerId())
                || blank(settings.callbackUrl()) || settings.webhookToken().length() < 32) {
            throw new SubmissionFailure("Exotel TEST credentials and authenticated callback must be configured", false);
        }
        URI base, callback;
        try { base = URI.create(settings.baseUrl()); callback = URI.create(settings.callbackUrl()); }
        catch (IllegalArgumentException malformed) { throw new SubmissionFailure("Exotel URL configuration is invalid", false); }
        if (!secureOrLoopback(base) || !secureOrLoopback(callback)
                || base.getRawUserInfo() != null || callback.getRawUserInfo() != null
                || base.getRawQuery() != null || base.getRawFragment() != null || callback.getRawFragment() != null
                || callback.getRawQuery() != null && callback.getRawQuery().matches("(?i)(?:.*&)?token=.*")) {
            throw new SubmissionFailure("Exotel URLs must use HTTPS (HTTP only on local test loopback)", false);
        }
        if (input == null || blank(input.from()) || blank(input.to())) {
            throw new SubmissionFailure("Both Exotel call participants are required", false);
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("From", input.from()); form.put("To", input.to()); form.put("CallerId", settings.callerId());
        form.put("Record", String.valueOf(settings.record())); form.put("CallType", settings.callType());
        form.put("TimeOut", String.valueOf(settings.timeoutSeconds()));
        if (input.timeLimitSeconds() > 0) form.put("TimeLimit", numeric(Math.min(input.timeLimitSeconds(), 14400)));
        // This shared-token check is an explicit migration security improvement, not an Exotel HMAC.
        String callbackUrl = settings.callbackUrl() + (settings.callbackUrl().contains("?") ? "&" : "?")
                + "token=" + encode(settings.webhookToken());
        form.put("StatusCallback", callbackUrl);
        form.put("StatusCallbackEvents[0]", "answered"); form.put("StatusCallbackEvents[1]", "terminal");
        form.put("StatusCallbackEvents[2]", "ringing");
        if (!blank(input.customField())) form.put("CustomField", input.customField());
        String body = form.entrySet().stream().map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        URI target = URI.create(settings.baseUrl().replaceAll("/+$", "")
                + "/v1/Accounts/" + settings.accountSid() + "/Calls/connect.json");
        String auth = Base64.getEncoder().encodeToString((settings.apiKey() + ":" + settings.apiToken())
                .getBytes(StandardCharsets.UTF_8));
        try {
            HttpRequest request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Basic " + auth)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new SubmissionFailure("Exotel returned HTTP " + response.statusCode(), response.statusCode() >= 500);
            }
            JsonNode json = mapper.readTree(response.body());
            String sid = value(json.path("Call").path("Sid"), json.path("Sid"), json.path("sid"));
            return new Submitted(sid);
        } catch (SubmissionFailure known) { throw known; }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new SubmissionFailure("Exotel call outcome is unknown; do not retry automatically", true);
        } catch (Exception transportFailure) {
            // Never expose provider response bodies, credentials, phone numbers or callback tokens.
            throw new SubmissionFailure("Exotel call outcome is unknown; do not retry automatically", true);
        }
    }

    private static String value(JsonNode... nodes) {
        for (JsonNode node : nodes) if (!node.isMissingNode() && !node.isNull() && !node.asText().isBlank()) return node.asText();
        return null;
    }
    private static boolean secureOrLoopback(URI uri) {
        return uri.getHost() != null && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())
                && ("127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost())));
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static String numeric(double value) { return value == (long) value ? Long.toString((long) value) : Double.toString(value); }
}
