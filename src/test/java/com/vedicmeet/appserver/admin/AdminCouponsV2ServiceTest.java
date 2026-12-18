package com.vedicmeet.appserver.admin;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AdminCouponsV2ServiceTest {

    @Mock
    MongoTemplate mongo;

    @Mock
    AdminMongoSupport support;

    AdminCouponsV2Service service;

    @BeforeEach
    void setUp() {
        service = new AdminCouponsV2Service(mongo, support);
    }

    @Test
    void createRejectsMissingRequiredFieldsBeforeMongo() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.create(Map.of("code", "SAVE10"), "admin"));

        assertEquals("code, type, discountPercent, appliesOn, validFrom, validTo are required.", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void createRejectsTypeAppliesOnMismatchBeforeMongo() {
        Map<String, Object> body = Map.of(
                "code", "SAVE10",
                "type", "INFLUENCER",
                "discountPercent", 10,
                "appliesOn", "CONSULTATION",
                "validFrom", "2026-01-01",
                "validTo", "2026-12-31",
                "influencerId", "64b64c08c59f4d67dcb67501");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.create(body, "admin"));

        assertEquals("Coupon type INFLUENCER must have appliesOn = RECHARGE.", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void createRejectsUnknownTypeWithUndefinedMessageBeforeMongo() {
        Map<String, Object> body = Map.of(
                "code", "SAVE10",
                "type", "SPECIAL",
                "discountPercent", 10,
                "appliesOn", "CONSULTATION",
                "validFrom", "2026-01-01",
                "validTo", "2026-12-31");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.create(body, "admin"));

        assertEquals("Coupon type SPECIAL must have appliesOn = undefined.", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void createRejectsMissingInfluencerIdBeforeMongo() {
        Map<String, Object> body = Map.of(
                "code", "SAVE10",
                "type", "INFLUENCER",
                "discountPercent", 10,
                "appliesOn", "RECHARGE",
                "validFrom", "2026-01-01",
                "validTo", "2026-12-31");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.create(body, "admin"));

        assertEquals("INFLUENCER coupons require an influencerId", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void createRejectsMissingConsultantIdBeforeMongo() {
        Map<String, Object> body = Map.of(
                "code", "SAVE10",
                "type", "CONSULTANT",
                "discountPercent", 10,
                "appliesOn", "CONSULTATION",
                "validFrom", "2026-01-01",
                "validTo", "2026-12-31");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.create(body, "admin"));

        assertEquals("CONSULTANT coupons require a consultantId", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void validateRejectsMissingCodeOrContextBeforeMongo() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.validate(Map.of("code", "SAVE10")));

        assertEquals("code and context (RECHARGE|CONSULTATION) are required.", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void validateRejectsInvalidContextBeforeMongo() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.validate(Map.of("code", "SAVE10", "context", "CART")));

        assertEquals("context must be RECHARGE or CONSULTATION.", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void consultationModeNormalizesAudioToCallAndUsesTheNodeCouponFilter() {
        MongoCollection<Document> coupons = mock(MongoCollection.class);
        FindIterable<Document> query = mock(FindIterable.class);
        Document coupon = new Document("code", "SAVE10")
                .append("type", "GENERAL")
                .append("appliesOn", "CONSULTATION")
                .append("applicableModes", java.util.List.of("CALL"))
                .append("discountPercent", 10);
        org.mockito.ArgumentCaptor<Bson> filter = org.mockito.ArgumentCaptor.forClass(Bson.class);
        org.mockito.Mockito.when(mongo.getCollection(Collections.V2_COUPONS)).thenReturn(coupons);
        when(coupons.find(filter.capture())).thenReturn(query);
        when(query.first()).thenReturn(coupon);

        Map<String, Object> result = service.validateCouponForConsultation(
                " save10 ", null, "507f1f77bcf86cd799439011", "audio");

        assertEquals(coupon, result.get("coupon"));
        assertEquals(10, result.get("discountPercent"));
        assertEquals(new Document("code", "SAVE10").append("isActive", true), filter.getValue());
        verify(coupons).find(any(Bson.class));
    }

    @SuppressWarnings("unchecked")
    private void rechargeCoupon(Document coupon, Document influencer) {
        MongoCollection<Document> coupons = mock(MongoCollection.class);
        FindIterable<Document> couponQuery = mock(FindIterable.class);
        when(mongo.getCollection(Collections.V2_COUPONS)).thenReturn(coupons);
        when(coupons.find(any(Bson.class))).thenReturn(couponQuery);
        when(couponQuery.first()).thenReturn(coupon);
        if (influencer != null) {
            MongoCollection<Document> influencers = mock(MongoCollection.class);
            FindIterable<Document> influencerQuery = mock(FindIterable.class);
            when(mongo.getCollection(Collections.INFLUENCERS)).thenReturn(influencers);
            when(influencers.find(any(Bson.class))).thenReturn(influencerQuery);
            when(influencerQuery.first()).thenReturn(influencer);
        }
    }

    private Document influencerCoupon() {
        return new Document("code", "WELCOME").append("type", "INFLUENCER").append("appliesOn", "RECHARGE")
                .append("discountPercent", 10).append("influencerId", "I1");
    }

    @Test
    void rechargeCouponEnforcesMinimumAndMaximumAmountWithNodeMessages() {
        rechargeCoupon(influencerCoupon().append("minAmount", 200).append("maxAmount", 1000.5), null);
        IllegalStateException low = assertThrows(IllegalStateException.class,
                () -> service.validateCouponForRecharge("WELCOME", 199, 0, null));
        assertEquals("Minimum recharge amount of \u20b9200 is required to use this coupon.", low.getMessage());
        IllegalStateException high = assertThrows(IllegalStateException.class,
                () -> service.validateCouponForRecharge("WELCOME", 1001, 0, null));
        assertEquals("Maximum recharge amount for this coupon is \u20b91000.5.", high.getMessage());
    }

    @Test
    void rechargeCouponCapsExtraCoinsAtMaxDiscountAmountAndReportsTheLimits() {
        rechargeCoupon(influencerCoupon().append("minAmount", 100).append("maxAmount", 5000)
                .append("maxDiscountAmount", 30), new Document("_id", "I1").append("sharePercent", 20));
        Map<String, Object> result = service.validateCouponForRecharge("WELCOME", 1000, 180, null);
        assertEquals(30.0, result.get("extraCoins"), "10% of 1000 = 100 is capped at maxDiscountAmount 30");
        assertEquals(1180.0, result.get("finalAmountPaid"));
        assertEquals(100, result.get("minAmount"));
        assertEquals(5000, result.get("maxAmount"));
        assertEquals(30, result.get("maxDiscountAmount"));
    }

    @Test
    void rechargeCouponWithoutLimitsKeepsDefaultsAndUncappedExtraCoins() {
        rechargeCoupon(influencerCoupon(), new Document("_id", "I1").append("sharePercent", 20));
        Map<String, Object> result = service.validateCouponForRecharge("WELCOME", 1000, 0, null);
        assertEquals(100.0, result.get("extraCoins"));
        assertEquals(0, result.get("minAmount"));
        assertNull(result.get("maxAmount"));
        assertNull(result.get("maxDiscountAmount"));
    }

    @Test
    void consultationModeMatchesNodeRequiredAndUnsupportedMessages() {
        MongoCollection<Document> coupons = mock(MongoCollection.class);
        FindIterable<Document> query = mock(FindIterable.class);
        Document coupon = new Document("code", "SAVE10")
                .append("type", "GENERAL")
                .append("appliesOn", "CONSULTATION")
                .append("applicableModes", java.util.List.of("CHAT"));
        when(mongo.getCollection(Collections.V2_COUPONS)).thenReturn(coupons);
        when(coupons.find(any(Bson.class))).thenReturn(query);
        when(query.first()).thenReturn(coupon);

        IllegalStateException missing = assertThrows(IllegalStateException.class,
                () -> service.validateCouponForConsultation(
                        "SAVE10", null, "507f1f77bcf86cd799439011", null));
        assertEquals("This coupon requires a consultation mode (chat or call).", missing.getMessage());

        IllegalStateException wrong = assertThrows(IllegalStateException.class,
                () -> service.validateCouponForConsultation(
                        "SAVE10", null, "507f1f77bcf86cd799439011", "CALL"));
        assertEquals("This coupon is not valid for this mode.", wrong.getMessage());
    }
}
