package com.vedicmeet.appserver.offer;

import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of Node modules/offer (offer.routes.js), mounted at /v1/offers behind the generic `authorization`
 * middleware -> @RequireRole({USER, CONSULTANT}). Node exposes the module only at /api/v1/offers, so after
 * the gateway /api->/v2 rewrite the Java path is /v2/v1/offers.
 *
 * Read routes (analytics/coupon-offer, analytics/consultant-coupon, consultant/coupons) always return HTTP
 * 200 with an in-body {code, success, message, data} envelope — exactly as the Node coupon-v2 controller's
 * res.json(...) emits, including in-body 400/500 codes on failure.
 *
 * The offer-engine / offer-consume routes (eligible, consume, shown, remove, active, v2/validate-coupon,
 * v2/apply-coupon)
 * use REAL HTTP status codes (offer.controller.js/coupon-v2.controller.js call res.status(...)), so they
 * return ResponseEntity. Every mutating route is gated with @MigrationWrite (writes OFF by default);
 * /eligible is a POST-for-READ and is intentionally NOT gated, matching Node (no DB mutation).
 */
@RestController
@RequestMapping({"/v2/v1/offers"})
@RequireRole({Role.USER, Role.CONSULTANT})
public class OfferController {

    private final OfferAnalyticsService analytics;
    private final OfferEngineService engine;
    private final OfferConsumeService consume;
    private final AdminCouponsV2Service couponsV2;

    public OfferController(OfferAnalyticsService analytics, OfferEngineService engine,
                           OfferConsumeService consume, AdminCouponsV2Service couponsV2) {
        this.analytics = analytics;
        this.engine = engine;
        this.consume = consume;
        this.couponsV2 = couponsV2;
    }

    // ── Read analytics routes (HTTP 200 + in-body code envelope) ─────────
    @GetMapping("/analytics/coupon-offer")
    public Map<String, Object> analyticsCouponOffer(@RequestParam(required = false) Map<String, String> query) {
        try {
            return ok("Coupon/offer analytics fetched", analytics.analyticsCouponOffer(query));
        } catch (Exception error) {
            return fail(500, error.getMessage());
        }
    }

    @GetMapping("/analytics/consultant-coupon")
    public Map<String, Object> analyticsConsultantCoupon(@RequestParam(required = false) Map<String, String> query) {
        Map<String, String> q = query == null ? Map.of() : query;
        String consultantId = q.get("consultantId");
        // FAITHFUL: coupon-v2.controller.js returns {code:400,...} (still HTTP 200) when consultantId is missing/invalid.
        if (consultantId == null || consultantId.isEmpty() || !ObjectId.isValid(consultantId)) {
            return fail(400, "consultantId is required");
        }
        try {
            return ok("Consultant coupon analytics fetched", analytics.analyticsConsultantCoupon(q));
        } catch (Exception error) {
            return fail(500, error.getMessage());
        }
    }

    @GetMapping("/consultant/coupons")
    public Map<String, Object> consultantCoupons(@CurrentUser AuthPrincipal principal) {
        try {
            return ok("Consultant coupons fetched", analytics.consultantCoupons(principal.getId()));
        } catch (Exception error) {
            return fail(500, error.getMessage());
        }
    }

    // ── POST /eligible — POST-for-READ (NOT gated) ───────────────────────
    @PostMapping("/eligible")
    public ResponseEntity<Map<String, Object>> getEligibleOffers(@RequestBody(required = false) Map<String, Object> body) {
        String validationError = OfferEligibilityInput.error(body);
        if (validationError != null) {
            return ResponseEntity.status(400).body(fail2(validationError));
        }
        try {
            List<Document> offers = engine.getEligibleOffers(String.valueOf(body.get("userId")));
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("success", true);
            response.put("message", "Eligible offers fetched successfully.");
            response.put("data", offers);
            response.put("count", offers.size());
            return ResponseEntity.status(200).body(response);
        } catch (Exception err) {
            return ResponseEntity.status(500).body(serverError(err));
        }
    }

    // ── POST /consume (@MigrationWrite) ──────────────────────────────────
    @PostMapping("/consume")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> consumeOffer(@RequestBody(required = false) Map<String, Object> body) {
        String validationError = firstError(body, "userId", "offerRuleId", "variantId");
        if (validationError != null) {
            return ResponseEntity.status(400).body(fail2(validationError));
        }
        try {
            Map<String, Object> result = consume.consumeOffer(body.get("userId"), body.get("offerRuleId"), body.get("variantId"));
            return ResponseEntity.status(code(result)).body(resultBody(result));
        } catch (Exception err) {
            return ResponseEntity.status(500).body(serverError(err));
        }
    }

    // ── POST /shown (@MigrationWrite) ────────────────────────────────────
    @PostMapping("/shown")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> markOfferShown(@RequestBody(required = false) Map<String, Object> body) {
        String validationError = firstError(body, "userId", "offerRuleId");
        if (validationError != null) {
            return ResponseEntity.status(400).body(fail2(validationError));
        }
        try {
            Map<String, Object> result = consume.markOfferShown(body.get("userId"), body.get("offerRuleId"));
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("success", result.get("success"));
            response.put("message", result.get("message"));
            if (result.containsKey("data")) {
                response.put("data", result.get("data"));
            }
            return ResponseEntity.status(code(result)).body(response);
        } catch (Exception err) {
            return ResponseEntity.status(500).body(serverError(err));
        }
    }

    // ── POST /remove (@MigrationWrite) ───────────────────────────────────
    @PostMapping("/remove")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> removeOffer(@RequestBody(required = false) Map<String, Object> body) {
        String validationError = OfferRemovalInput.error(body);
        if (validationError != null) {
            return ResponseEntity.status(400).body(fail2(validationError));
        }
        try {
            Map<String, Object> result = consume.cancelActiveOffer(body.get("userId"), body.get("offerRuleId"), body.get("variantId"));
            return ResponseEntity.status(code(result)).body(resultBody(result));
        } catch (Exception err) {
            return ResponseEntity.status(500).body(serverError(err));
        }
    }

    // ── POST /v2/validate-coupon (@MigrationWrite) ───────────────────────
    @PostMapping("/v2/validate-coupon")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> validateCoupon(@RequestBody(required = false) Map<String, Object> body,
                                                              @CurrentUser AuthPrincipal principal) {
        Map<String, Object> b = body == null ? Map.of() : body;
        try {
            Object code = b.get("code");
            Object context = b.get("context");
            Object rechargeAmount = b.get("rechargeAmount");
            Object consultantId = b.get("consultantId");
            String userId = principal.getId();

            if (!truthy(code)) {
                return ResponseEntity.status(400).body(fail2("Coupon code is required."));
            }

            if ("RECHARGE".equals(context)) {
                if (!truthy(rechargeAmount)) {
                    return ResponseEntity.status(400).body(fail2("Recharge amount is required for validation."));
                }
                // Node passes (code, parseFloat(rechargeAmount), 0) — userId arg omitted (undefined).
                Map<String, Object> result = couponsV2.validateCouponForRecharge(code, parseFloatJs(rechargeAmount), 0, null);
                Document coupon = (Document) result.get("coupon");
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("type", coupon == null ? null : coupon.get("type"));
                data.put("appliesOn", coupon == null ? null : coupon.get("appliesOn"));
                data.put("code", coupon.get("code"));
                data.put("discountPercent", result.get("discountPercent"));
                data.put("discountAmount", result.get("discountAmount"));
                data.put("finalAmountPaid", result.get("finalAmountPaid"));
                data.put("couponId", coupon.get("_id"));
                data.put("extraCoins", result.get("extraCoins"));
                // Node 52abc61: the validate response now carries the coupon's recharge limits.
                data.put("minAmount", truthy(coupon.get("minAmount")) ? coupon.get("minAmount") : 0);
                data.put("maxAmount", truthy(coupon.get("maxAmount")) ? coupon.get("maxAmount") : null);
                data.put("maxDiscountAmount", truthy(coupon.get("maxDiscountAmount")) ? coupon.get("maxDiscountAmount") : null);
                return ResponseEntity.status(200).body(ok2("Coupon is valid for recharge.", data));
            } else if ("CONSULTATION".equals(context)) {
                Map<String, Object> result = couponsV2.validateCouponForConsultation(
                        code, consultantId, userId, b.get("mode"));
                Document coupon = (Document) result.get("coupon");
                return ResponseEntity.status(200).body(ok2("Coupon is valid for consultation.",
                        formatCouponClientPayload(coupon)));
            } else {
                return ResponseEntity.status(400).body(fail2("Invalid validation context. Use RECHARGE or CONSULTATION."));
            }
        } catch (Exception err) {
            String message = err.getMessage();
            return ResponseEntity.status(200).body(fail2(message != null ? message : "Error validating coupon."));
        }
    }

    @PostMapping("/v2/apply-coupon")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> applyCoupon(@RequestBody(required = false) Map<String, Object> body,
                                                            @CurrentUser AuthPrincipal principal) {
        Map<String, Object> b = body == null ? Map.of() : body;
        Object code = b.get("code");
        if (!truthy(code)) {
            return ResponseEntity.status(400).body(fail2("Coupon code is required."));
        }
        try {
            Map<String, Object> result = consume.applyManualCoupon(
                    principal.getId(), code, b.get("consultantId"), b.get("mode"));
            Document coupon = (Document) result.get("coupon");
            return ResponseEntity.ok(ok2("Coupon applied successfully.", formatCouponClientPayload(coupon)));
        } catch (Exception err) {
            String message = err.getMessage();
            return ResponseEntity.ok(fail2(message != null ? message : "Error applying coupon."));
        }
    }

    // ── POST /active (@MigrationWrite — deactivates stale state) ─────────
    @PostMapping("/active")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> getActiveOffer(@RequestBody(required = false) Map<String, Object> body) {
        String validationError = OfferActiveInput.error(body);
        if (validationError != null) {
            return ResponseEntity.status(400).body(fail2(validationError));
        }
        try {
            Object result = consume.getActiveOffer(body.get("userId"));
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("success", true);
            response.put("message", "offer");
            response.put("data", result);
            return ResponseEntity.status(200).body(response);
        } catch (Exception err) {
            return ResponseEntity.status(500).body(serverError(err));
        }
    }

    // ── Envelope helpers ─────────────────────────────────────────────────
    private static Map<String, Object> ok(String message, Object data) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 200);
        response.put("success", true);
        response.put("message", message);
        response.put("data", data);
        return response;
    }

    private static Map<String, Object> fail(int code, String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", code);
        response.put("success", false);
        response.put("message", message);
        return response;
    }

    private static Map<String, Object> ok2(String message, Object data) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("message", message);
        response.put("data", data);
        return response;
    }

    private static Map<String, Object> fail2(String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", false);
        response.put("message", message);
        return response;
    }

    private static Map<String, Object> serverError(Exception err) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", false);
        response.put("message", "Internal server error.");
        response.put("error", err.getMessage());
        return response;
    }

    private static Map<String, Object> formatCouponClientPayload(Document coupon) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (String field : List.of("type", "appliesOn", "code", "discountPercent")) {
            if (coupon.containsKey(field)) data.put(field, coupon.get(field));
        }
        if (coupon.containsKey("_id")) data.put("couponId", coupon.get("_id"));
        Object consultantId = coupon.get("consultantId");
        data.put("consultantId", truthy(consultantId) ? consultantId : null);
        Object pricingType = coupon.get("pricingType");
        data.put("pricingType", truthy(pricingType) ? pricingType : "PER_MINUTE");
        data.put("fixedPrice", coupon.get("fixedPrice"));
        Object applicableModes = coupon.get("applicableModes");
        data.put("applicableModes", truthy(applicableModes) ? applicableModes : List.of());
        data.put("duration", coupon.get("duration"));
        Object connectButtonText = coupon.get("connectButtonText");
        data.put("connectButtonText", truthy(connectButtonText) ? connectButtonText : "");
        return data;
    }

    // {success, message, data: result.data || null} — status from result.code || 200.
    private static Map<String, Object> resultBody(Map<String, Object> result) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", result.get("success"));
        response.put("message", result.get("message"));
        response.put("data", result.get("data"));
        return response;
    }

    private static int code(Map<String, Object> result) {
        Object c = result.get("code");
        return c instanceof Number ? ((Number) c).intValue() : 200;
    }

    // ── Joi-equivalent required-string checks (schema order) ─────────────
    private static String firstError(Map<String, Object> body, String... fields) {
        for (String field : fields) {
            String error = requireString(body, field);
            if (error != null) {
                return error;
            }
        }
        return null;
    }

    private static String requireString(Map<String, Object> body, String field) {
        if (body == null || !body.containsKey(field)) {
            return "\"" + field + "\" is required";
        }
        Object value = body.get(field);
        if (!(value instanceof String)) {
            return "\"" + field + "\" must be a string";
        }
        if (((String) value).isEmpty()) {
            return "\"" + field + "\" is not allowed to be empty";
        }
        return null;
    }

    // JS truthiness for !code / !rechargeAmount guards.
    private static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0.0 && !Double.isNaN(n.doubleValue());
        return !String.valueOf(value).isEmpty();
    }

    // Mimic JS parseFloat: parse the leading numeric portion, else NaN (never throws).
    private static final Pattern LEADING_NUMBER =
            Pattern.compile("^[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?");

    private static double parseFloatJs(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        Matcher matcher = LEADING_NUMBER.matcher(String.valueOf(value).trim());
        if (matcher.find()) {
            try {
                return Double.parseDouble(matcher.group());
            } catch (NumberFormatException ignored) {
                return Double.NaN;
            }
        }
        return Double.NaN;
    }
}
