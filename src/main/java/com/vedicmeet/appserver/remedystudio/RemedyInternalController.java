package com.vedicmeet.appserver.remedystudio;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Node {@code rest-apis/modules/remedy-internal.js}: POST /v1/remedy-studio/internal/order-sync, no user auth,
 * guarded by the {@code x-internal-api-key} / {@code internal-api-key} header. Node falls back to a hard-coded key
 * when INTERNAL_API_KEY is unset; Java does not: a blank key disables the route (503).
 */
@RestController
@RequestMapping("/v2/v1/remedy-studio/internal")
public class RemedyInternalController {
    private final RemedyOrderService orders;
    private final String key;

    public RemedyInternalController(RemedyOrderService orders, @Value("${vedicmeet.remedy.internal-api-key:}") String key) {
        this.orders = orders;
        this.key = key;
    }

    @PostMapping("/order-sync")
    public ResponseEntity<Map<String, Object>> orderSync(HttpServletRequest request, @RequestBody(required = false) Map<String, Object> body) {
        if (key == null || key.isBlank()) return error(503, "Remedy internal API is disabled");
        String primary = request.getHeader("x-internal-api-key");
        String supplied = primary != null && !primary.isEmpty() ? primary : request.getHeader("internal-api-key");
        if (!same(key, supplied)) return error(401, "Unauthorized: Invalid internal API key");
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 200);
            out.put("success", true);
            out.put("message", "Remedy order sync processed");
            out.put("result", orders.syncOrderStateFromAdmin(body == null ? new LinkedHashMap<>() : body));
            return ResponseEntity.ok(out);
        } catch (RuntimeException failure) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 500);
            out.put("success", false);
            out.put("message", "Remedy order sync failed");
            out.put("result", new LinkedHashMap<>());
            return ResponseEntity.status(500).body(out);
        }
    }

    private static boolean same(String expected, String actual) {
        return actual != null && !actual.isEmpty() && actual.length() <= 4096 && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    private static ResponseEntity<Map<String, Object>> error(int status, String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", false);
        out.put("message", message);
        return ResponseEntity.status(status).body(out);
    }
}
