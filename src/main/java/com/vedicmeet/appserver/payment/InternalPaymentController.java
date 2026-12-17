package com.vedicmeet.appserver.payment;

import com.vedicmeet.appserver.migration.MigrationWrite;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/** Explicit service-key security improvement over Node's unattached middleware. Disabled by default. */
@RestController
@MigrationWrite
@RequestMapping({"/v2/payment/internal", "/v2/api/wallet"})
public class InternalPaymentController {
    private final InternalPaymentService payments;
    private final boolean enabled;
    private final String key;

    public InternalPaymentController(InternalPaymentService payments,
            @Value("${vedicmeet.payment.internal-api-enabled:false}") boolean enabled,
            @Value("${vedicmeet.payment.internal-api-key:}") String key) {
        this.payments = payments; this.enabled = enabled; this.key = key;
    }

    @PostMapping("/check-phonepe-status")
    public ResponseEntity<?> phonepe(HttpServletRequest request, @RequestBody(required = false) Map<String, Object> body) {
        return status(request, body, "merchantOrderId", true);
    }

    @PostMapping("/check-paytm-status")
    public ResponseEntity<?> paytm(HttpServletRequest request, @RequestBody(required = false) Map<String, Object> body) {
        return status(request, body, "orderId", false);
    }

    @PostMapping("/confirm-payment")
    public ResponseEntity<?> confirm(HttpServletRequest request, @RequestBody(required = false) Map<String, Object> body) {
        ResponseEntity<?> denied = authorize(request);
        if (denied != null) return denied;
        if (missing(body, "orderId") || missing(body, "userId")) return error(400, "orderId and userId are required");
        if (!valid(body.get("orderId")) || !valid(body.get("userId"))
                || (body.get("paymentId") != null && !"".equals(body.get("paymentId")) && !valid(body.get("paymentId")))) {
            return error(400, "Invalid payment identifiers");
        }
        try {
            GatewayStore.ConfirmResult result = payments.confirm((String) body.get("orderId"), (String) body.get("userId"),
                    (String) body.get("paymentId"));
            return ResponseEntity.ok(Map.of("success", true, "message", result.message, "data", result));
        } catch (InternalPaymentService.Rejected rejected) { return error(500, rejected.getMessage()); }
        catch (RuntimeException failure) { return error(500, "Internal server error"); }
    }

    private ResponseEntity<?> status(HttpServletRequest request, Map<String, Object> body, String field, boolean phonepe) {
        ResponseEntity<?> denied = authorize(request);
        if (denied != null) return denied;
        if (missing(body, field)) return error(400, field + " is required");
        if (!valid(body.get(field))) return error(400, "Invalid " + field);
        try {
            return ResponseEntity.ok(phonepe ? payments.phonePeStatus((String) body.get(field))
                    : payments.paytmStatus((String) body.get(field)));
        } catch (RuntimeException failure) { return error(500, "Internal server error"); }
    }

    private ResponseEntity<?> authorize(HttpServletRequest request) {
        if (!enabled || key == null || key.isBlank()) return error(503, "Internal payment API is disabled");
        String primary = request.getHeader("x-internal-api-key"), alias = request.getHeader("internal-api-key");
        if (primary != null && alias != null && !same(primary, alias)) return error(401, "Unauthorized");
        return same(key, primary == null ? alias : primary) ? null : error(401, "Unauthorized");
    }

    private boolean same(String expected, String actual) {
        return actual != null && actual.length() <= 4096 && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }
    private boolean missing(Map<String, Object> body, String field) {
        Object value = body == null ? null : body.get(field);
        return value == null || "".equals(value) || Boolean.FALSE.equals(value) || (value instanceof Number n && n.doubleValue() == 0);
    }
    private boolean valid(Object value) {
        return value instanceof String text && !text.isBlank() && text.length() <= 256
                && text.chars().noneMatch(Character::isISOControl);
    }
    private ResponseEntity<?> error(int status, String message) {
        return ResponseEntity.status(status).body(Map.of("success", false, "message", message));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> malformedBody() { return error(400, "Invalid request body"); }
}
