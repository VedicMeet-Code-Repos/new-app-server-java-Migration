package com.vedicmeet.appserver.session;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Node 52abc61 coupon-v2.service.js validateCouponForRecharge: minAmount / maxAmount / maxDiscountAmount. */
class UserSessionCouponRechargeLimitsTest {
    private final Map<String, Document> first = new HashMap<>();
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final UserSessionCouponService service = new UserSessionCouponService(mongo);
    private final Document actor = new Document("_id", "507f1f77bcf86cd799439011");

    @SuppressWarnings("unchecked")
    UserSessionCouponRechargeLimitsTest() {
        when(mongo.getCollection(org.mockito.ArgumentMatchers.anyString())).thenAnswer(call -> {
            String name = call.getArgument(0);
            MongoCollection<Document> collection = mock(MongoCollection.class);
            FindIterable<Document> found = mock(FindIterable.class);
            when(collection.find(any(Bson.class))).thenReturn(found);
            when(found.projection(any(Bson.class))).thenReturn(found);
            when(found.first()).thenAnswer(i -> first.get(name));
            return collection;
        });
        first.put(Collections.INFLUENCERS, new Document("_id", "I1").append("sharePercent", 20));
    }

    private Document coupon() {
        return new Document("code", "WELCOME").append("isActive", true).append("type", "INFLUENCER")
                .append("appliesOn", "RECHARGE").append("discountPercent", 10).append("influencerId", "I1");
    }

    private Map<String, Object> input(double base) {
        return Map.of("code", "WELCOME", "context", "RECHARGE", "rechargeBaseAmount", base, "gstAmount", 0);
    }

    @Test void belowMinimumAmountSurfacesTheNodeMessage() {
        first.put(Collections.V2_COUPONS, coupon().append("minAmount", 200));
        var error = assertThrows(RuntimeException.class, () -> service.validate(actor, input(150)));
        assertEquals("Minimum recharge amount of \u20b9200 is required to use this coupon.", error.getMessage());
    }

    @Test void aboveMaximumAmountSurfacesTheNodeMessage() {
        first.put(Collections.V2_COUPONS, coupon().append("maxAmount", 500));
        var error = assertThrows(RuntimeException.class, () -> service.validate(actor, input(501)));
        assertEquals("Maximum recharge amount for this coupon is \u20b9500.", error.getMessage());
    }

    @Test void extraCoinsAreCappedAtMaxDiscountAmountAndLimitsAreReported() {
        first.put(Collections.V2_COUPONS, coupon().append("minAmount", 100).append("maxAmount", 5000)
                .append("maxDiscountAmount", 25));
        var result = service.validate(actor, input(1000));
        assertEquals(25.0, result.data().get("extraCoins"));
        assertEquals(100, result.data().get("minAmount"));
        assertEquals(5000, result.data().get("maxAmount"));
        assertEquals(25, result.data().get("maxDiscountAmount"));
    }

    @Test void couponWithoutLimitsIsUncappedAndReportsDefaults() {
        first.put(Collections.V2_COUPONS, coupon());
        var result = service.validate(actor, input(1000));
        assertEquals(100.0, result.data().get("extraCoins"));
        assertEquals(0, result.data().get("minAmount"));
        assertNull(result.data().get("maxAmount"));
        assertNull(result.data().get("maxDiscountAmount"));
    }
}
