package com.vedicmeet.appserver.user;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.pricing.OfferService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Faithful-port tests for UserService.couponApplied (Node utils/classes/user.js:5727).
 * Covers the only non-throwing reachable path (empty coupon keeps couponId null and inserts) and the
 * three Node ReferenceErrors that bound reachability: the emergency charge-times throw, the couponModel
 * throw (any non-bonus couponCode), and the CONSULTANT_NOT_EXIST guard.
 */
class UserWriteServiceTest {

    private UserWriteService service(MongoTemplate mongo, OfferService offerService) {
        return new UserWriteService(mongo, mock(PushNotificationService.class),
                new AppConstants("vedic-meet-bucket", "ap-south-1"), offerService);
    }

    private Document user() {
        return new Document("_id", new ObjectId())
                .append("mobile", "9998887776")
                .append("deviceToken", List.of("tok-last"))
                .append("isMembership", false);
    }

    private Map<String, Object> input(String consultantId, String couponCode, boolean isEmergency) {
        Map<String, Object> in = new HashMap<>();
        if (consultantId != null) in.put("consultantId", consultantId);
        if (couponCode != null) in.put("couponCode", couponCode);
        in.put("isEmergency", isEmergency);
        return in;
    }

    private Document consultant(String consultantId) {
        return new Document("_id", new ObjectId(consultantId)).append("price", new Document("default", 20));
    }

    // ---- guard: consultant.findById -> null throws CONSULTANT_NOT_EXIST (even with a given id) ----
    @Test
    void throwsConsultantNotExistWhenConsultantMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> none = findReturning(List.of());
        when(consultants.find(any(Bson.class))).thenReturn(none);

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                service(mongo, mock(OfferService.class))
                        .couponApplied(input(new ObjectId().toHexString(), "", false), user()));
        assertEquals("CONSULTANT_NOT_EXIST", ex.getMessage());
    }

    // ---- FAITHFUL(ReferenceError): isEmergency hits undefined CONSULTANT_EMERGENCY_CALL_CHARGE_TIMES ----
    @Test
    void throwsEmergencyChargeTimesReferenceError() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String consultantId = new ObjectId().toHexString();
        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> consultantIter = findReturning(List.of(consultant(consultantId)));
        when(consultants.find(any(Bson.class))).thenReturn(consultantIter);

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                service(mongo, mock(OfferService.class))
                        .couponApplied(input(consultantId, "", true), user()));
        assertEquals("CONSULTANT_EMERGENCY_CALL_CHARGE_TIMES is not defined", ex.getMessage());
    }

    // ---- FAITHFUL(ReferenceError): any non-bonus couponCode hits undefined couponModel ----
    @Test
    void throwsCouponModelReferenceErrorForNonBonusCoupon() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String consultantId = new ObjectId().toHexString();

        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> consultantIter = findReturning(List.of(consultant(consultantId)));
        when(consultants.find(any(Bson.class))).thenReturn(consultantIter);

        // Block A coupon-validity gate: couponExist != null -> gate passes.
        MongoCollection<Document> coupons = collection(mongo, Collections.COUPONS);
        FindIterable<Document> couponIter = findReturning(List.of(new Document("couponCode", "WELCOME")));
        when(coupons.find(any(Bson.class))).thenReturn(couponIter);

        MongoCollection<Document> masters = collection(mongo, Collections.MASTERS);
        FindIterable<Document> mastersIter = findReturning(List.of());
        when(masters.find(any(Bson.class))).thenReturn(mastersIter);

        MongoCollection<Document> formRequests = collection(mongo, Collections.CONSULTANT_FORM_REQUESTS);
        FindIterable<Document> formIter = findReturning(List.of());
        when(formRequests.find(any(Bson.class))).thenReturn(formIter);

        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        FindIterable<Document> waitlistIter = findReturning(List.of());
        when(waitlists.find(any(Bson.class))).thenReturn(waitlistIter);

        OfferService offerService = mock(OfferService.class);
        when(offerService.getConsOfferDiscountForUser(any(), any(), any()))
                .thenReturn(Map.of("status", false));

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                service(mongo, offerService)
                        .couponApplied(input(consultantId, "WELCOME", false), user()));
        assertEquals("couponModel is not defined", ex.getMessage());
    }

    // ---- happy path: empty coupon, no membership -> inserts applied_coupons with faithful shape ----
    @Test
    void emptyCouponInsertsAppliedCouponWithFaithfulShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String consultantId = new ObjectId().toHexString();

        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> consultantIter = findReturning(List.of(consultant(consultantId)));
        when(consultants.find(any(Bson.class))).thenReturn(consultantIter);

        MongoCollection<Document> appliedCoupons = collection(mongo, Collections.APPLIED_COUPONS);

        OfferService offerService = mock(OfferService.class);
        when(offerService.getConsOfferDiscountForUser(any(), any(), any()))
                .thenReturn(Map.of("status", false));

        Document user = user();
        Document result = service(mongo, offerService).couponApplied(input(consultantId, "", false), user);

        assertEquals("", result.get("couponCode"));
        assertNull(result.get("couponId"));
        assertEquals(Boolean.TRUE, result.get("status"));
        assertEquals(Boolean.FALSE, result.get("isUserHaveActiveMembership"));
        assertEquals("", result.get("membershipPlan"));
        assertEquals(Boolean.FALSE, result.get("isEmergency"));
        assertEquals(Boolean.FALSE, result.get("isConsOnline"));
        assertEquals(user.get("_id"), result.get("userId"));
        assertEquals(new ObjectId(consultantId), result.get("consultantId"));
        assertEquals(20.0, (double) result.get("consultantChargeCoinMin"));
        assertEquals(20.0, (double) result.get("consultantFinalCallChargeCoinMin"));
        assertEquals(Integer.valueOf(0), result.get("__v"));
        // toJSON virtuals:true -> `id` mirrors _id hex.
        assertEquals(((ObjectId) result.get("_id")).toHexString(), result.get("id"));
        verify(appliedCoupons).insertOne(any(Document.class));
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }

    @SuppressWarnings("unchecked")
    private FindIterable<Document> findReturning(List<Document> rows) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(find.projection(any(Bson.class))).thenReturn(find);
        when(find.sort(any(Bson.class))).thenReturn(find);
        when(find.limit(anyInt())).thenReturn(find);
        when(find.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        return find;
    }
}
