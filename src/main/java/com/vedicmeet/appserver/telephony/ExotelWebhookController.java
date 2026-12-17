package com.vedicmeet.appserver.telephony;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWrite;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/** Callback token is an application-owned shared secret, NOT a claimed provider signature. */
@RestController
public class ExotelWebhookController {
    private final ExotelDirectWebhookService service;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final String token;
    private final ExotelConsultationWebhookService consultation;
    private final boolean consultationEnabled;
    public ExotelWebhookController(ExotelDirectWebhookService service, ObjectMapper mapper,
            boolean enabled, String token) {
        this(service, mapper, enabled, token, null, false);
    }
    @Autowired
    public ExotelWebhookController(ExotelDirectWebhookService service, ObjectMapper mapper,
            @Value("${vedicmeet.exotel.direct-webhook-enabled:false}") boolean enabled,
            @Value("${vedicmeet.exotel.webhook-token:}") String token,
            ExotelConsultationWebhookService consultation,
            @Value("${vedicmeet.exotel.consultation-webhook-enabled:false}") boolean consultationEnabled) {
        this.service = service; this.mapper = mapper; this.enabled = enabled; this.token = token;
        this.consultation = consultation; this.consultationEnabled = consultationEnabled;
    }
    @RequestMapping("/v2/webhook/exotel/call-status")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> status(HttpServletRequest request,
            @RequestParam Map<String, String> parameters, @RequestBody(required = false) String body) {
        if (!enabled && !consultationEnabled) return ResponseEntity.ok(Map.of("success", false, "message", "Java Exotel callback execution is disabled"));
        String provided = request.getHeader("x-vedicmeet-exotel-token");
        if (provided == null) provided = parameters.get("token");
        if (token == null || token.length() < 32 || provided == null
                || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "Unauthorized webhook"));
        }
        try {
            if (parameters.size() > 100 || body != null && body.length() > 65_536) throw new IllegalArgumentException("INVALID_EXOTEL_CALLBACK");
            Map<String, Object> payload = new LinkedHashMap<>(parameters);
            if (body != null && !body.isBlank() && request.getContentType() != null
                    && request.getContentType().toLowerCase(java.util.Locale.ROOT).contains("json")) {
                payload.putAll(mapper.readValue(body, new TypeReference<Map<String, Object>>() {}));
            }
            payload.remove("token");
            String custom = String.valueOf(payload.getOrDefault("CustomField", payload.getOrDefault("customField", "")));
            boolean explicitOrdinary = !custom.isBlank() && !custom.startsWith("direct_call:")
                    || payload.containsKey("roomId") || payload.containsKey("RoomId") || payload.containsKey("waitlistId");
            if (custom.startsWith("direct_call:") || !consultationEnabled) {
                if (!enabled) return ResponseEntity.ok(Map.of("success", false, "message", "Java Exotel direct callbacks are disabled"));
                return ResponseEntity.ok(Map.of("success", true, "data", service.handle(payload)));
            }
            if (!explicitOrdinary && enabled) {
                Map<String,Object> direct = service.handle(payload);
                if (!"EXOTEL_DIRECT_CALL_NOT_RESOLVED".equals(direct.get("reason"))) {
                    return ResponseEntity.ok(Map.of("success", true, "data", direct));
                }
            }
            if (consultation == null) throw new IllegalStateException("EXOTEL_CONSULTATION_NOT_WIRED");
            return ResponseEntity.ok(consultation.receive(payload));
        } catch (Exception failure) {
            return ResponseEntity.ok(Map.of("success", false, "message", "error in exotel webhook"));
        }
    }
}
