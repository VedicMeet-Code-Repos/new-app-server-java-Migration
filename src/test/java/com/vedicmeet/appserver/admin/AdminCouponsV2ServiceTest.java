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
