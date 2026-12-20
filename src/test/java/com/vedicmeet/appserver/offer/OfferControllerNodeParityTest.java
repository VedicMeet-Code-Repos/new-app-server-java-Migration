package com.vedicmeet.appserver.offer;

import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OfferControllerNodeParityTest {

    private static final String USER_ID = "507f1f77bcf86cd799439011";
    private static final String CONSULTANT_ID = "507f1f77bcf86cd799439012";

    private final OfferAnalyticsService analytics = mock(OfferAnalyticsService.class);
    private final OfferEngineService engine = mock(OfferEngineService.class);
    private final OfferConsumeService consume = mock(OfferConsumeService.class);
    private final AdminCouponsV2Service coupons = mock(AdminCouponsV2Service.class);
    private final OfferController controller = new OfferController(analytics, engine, consume, coupons);

    @Test
    void rechargeValidationExposesTheCouponLimits() {
        Document coupon = new Document("_id", new ObjectId()).append("code", "WELCOME").append("type", "INFLUENCER")
                .append("appliesOn", "RECHARGE").append("minAmount", 200).append("maxAmount", 0);
        Map<String, Object> validated = new LinkedHashMap<>();
        validated.put("coupon", coupon);
        validated.put("discountPercent", 10);
        validated.put("discountAmount", 0);
        validated.put("finalAmountPaid", 1000.0);
        validated.put("extraCoins", 100.0);
        when(coupons.validateCouponForRecharge("WELCOME", 1000.0, 0, null)).thenReturn(validated);
        Map<String, Object> body = new HashMap<>();
        body.put("code", "WELCOME");
        body.put("context", "RECHARGE");
        body.put("rechargeAmount", "1000");

        ResponseEntity<Map<String, Object>> response = controller.validateCoupon(body, principal());

        assertEquals(200, response.getStatusCode().value());
        @SuppressWarnings("unchecked") Map<String, Object> data = (Map<String, Object>) response.getBody().get("data");
        assertEquals(200, data.get("minAmount"));
        assertEquals(null, data.get("maxAmount"), "Node: coupon.maxAmount || null");
        assertEquals(null, data.get("maxDiscountAmount"));
        assertEquals(100.0, data.get("extraCoins"));
    }

    @Test
    void applyCouponRejectsFalsyCodeWithHttp400BeforeServiceCall() {
        Map<String, Object> body = new HashMap<>();
        body.put("code", "");

        ResponseEntity<Map<String, Object>> response = controller.applyCoupon(body, principal());

        assertEquals(400, response.getStatusCode().value());
        assertEquals(Map.of("success", false, "message", "Coupon code is required."),
                response.getBody());
        verify(consume, never()).applyManualCoupon(USER_ID, "", CONSULTANT_ID, "AUDIO");
    }

    @Test
    void applyCouponPersistsAndReturnsNodeClientPayload() {
        Document coupon = coupon();
        Map<String, Object> body = request();
        when(consume.applyManualCoupon(USER_ID, "SAVE10", CONSULTANT_ID, "AUDIO"))
                .thenReturn(Map.of("coupon", coupon));

        ResponseEntity<Map<String, Object>> response = controller.applyCoupon(body, principal());

        assertEquals(200, response.getStatusCode().value());
        Map<String, Object> expectedData = new LinkedHashMap<>();
        expectedData.put("type", "GENERAL");
        expectedData.put("appliesOn", "CONSULTATION");
        expectedData.put("code", "SAVE10");
        expectedData.put("discountPercent", 10);
        expectedData.put("couponId", new ObjectId("507f1f77bcf86cd799439013"));
        expectedData.put("consultantId", new ObjectId(CONSULTANT_ID));
        expectedData.put("pricingType", "FIXED");
        expectedData.put("fixedPrice", 25);
        expectedData.put("applicableModes", List.of("CALL"));
        expectedData.put("duration", null);
        expectedData.put("connectButtonText", "");
        assertEquals(Map.of("success", true, "message", "Coupon applied successfully.",
                "data", expectedData), response.getBody());
        verify(consume).applyManualCoupon(USER_ID, "SAVE10", CONSULTANT_ID, "AUDIO");
    }

    @Test
    void applyCouponReturnsHttp200BusinessFailureOnServiceError() {
        when(consume.applyManualCoupon(USER_ID, "SAVE10", CONSULTANT_ID, "AUDIO"))
                .thenThrow(new IllegalStateException("Coupon has expired."));

        ResponseEntity<Map<String, Object>> response = controller.applyCoupon(request(), principal());

        assertEquals(200, response.getStatusCode().value());
        assertEquals(Map.of("success", false, "message", "Coupon has expired."),
                response.getBody());
    }

    @Test
    void applyCouponIsWriteGated() throws Exception {
        Method method = OfferController.class.getMethod("applyCoupon", Map.class, AuthPrincipal.class);
        assertNotNull(method.getAnnotation(MigrationWrite.class));
    }

    private static AuthPrincipal principal() {
        return new AuthPrincipal(Map.of("_id", USER_ID, "role", "user"));
    }

    private static Map<String, Object> request() {
        Map<String, Object> body = new HashMap<>();
        body.put("code", "SAVE10");
        body.put("consultantId", CONSULTANT_ID);
        body.put("mode", "AUDIO");
        return body;
    }

    private static Document coupon() {
        return new Document("type", "GENERAL")
                .append("appliesOn", "CONSULTATION")
                .append("code", "SAVE10")
                .append("discountPercent", 10)
                .append("_id", new ObjectId("507f1f77bcf86cd799439013"))
                .append("consultantId", new ObjectId(CONSULTANT_ID))
                .append("pricingType", "FIXED")
                .append("fixedPrice", 25)
                .append("applicableModes", List.of("CALL"))
                .append("duration", null)
                .append("connectButtonText", "");
    }
}
