package com.vedicmeet.appserver.offer;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Faithful-port tests for OfferConsumeService (Node offer-consume.service.js).
 * Focus: the deterministic money/lock guard branches of consumeOffer, cancelActiveOffer modified-count
 * contract, and the aggregation-pipeline shapes — including the faithfully-replayed Node $and overwrite bug
 * in the eligible-offers pipeline. No production logic is exercised beyond what Node itself does.
 */
@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
class OfferConsumeServiceTest {

    private static final String USER_ID = "507f1f77bcf86cd799439011";
    private static final String RULE_ID = "507f1f77bcf86cd799439012";
    private static final String VARIANT_ID = "507f1f77bcf86cd799439013";

    private OfferConsumeService service(MongoTemplate mongo, OfferLockService lock) {
        return new OfferConsumeService(mongo, lock, mock(UserSegmentService.class), mock(AdminCouponsV2Service.class));
    }

    // ── consumeOffer lock guards ─────────────────────────────────────────

    @Test
    void consumeOfferReturns409AndTouchesNothingWhenUserLockBusy() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        OfferLockService lock = mock(OfferLockService.class);
        when(lock.acquireLock("user:" + USER_ID, 10L)).thenReturn(null);

        Map<String, Object> out = service(mongo, lock).consumeOffer(USER_ID, RULE_ID, VARIANT_ID);

        assertEquals(false, out.get("success"));
        assertEquals(409, out.get("code"));
        assertEquals("You are already consuming another offer. Please wait.", out.get("message"));
        verify(mongo, never()).getCollection(anyString());        // bailed before any DB work
        verify(lock, never()).releaseLock(anyString(), anyString()); // nothing acquired -> nothing released
    }

    @Test
    void consumeOfferReturns409AndReleasesUserLockWhenOfferLockBusy() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        OfferLockService lock = mock(OfferLockService.class);
        when(lock.acquireLock("user:" + USER_ID, 10L)).thenReturn("utok");
        when(lock.acquireLock(USER_ID + ":" + RULE_ID, 10L)).thenReturn(null);

        Map<String, Object> out = service(mongo, lock).consumeOffer(USER_ID, RULE_ID, VARIANT_ID);

        assertEquals(409, out.get("code"));
        assertEquals("Another request is already processing this offer. Please wait.", out.get("message"));
        verify(mongo, never()).getCollection(anyString());
        verify(lock).releaseLock("user:" + USER_ID, "utok");             // user lock released in finally
        verify(lock, never()).releaseLock(eq(USER_ID + ":" + RULE_ID), anyString()); // offer lock never held
    }

    @Test
    void consumeOfferReturns410AndReleasesBothLocksWhenRuleMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        OfferLockService lock = mock(OfferLockService.class);
        when(lock.acquireLock(anyString(), anyLong())).thenReturn("utok", "otok");
        findFirstReturns(mongo, Collections.USERS, null);
        countReturns(mongo, Collections.WAITLISTS, 0L);
        findFirstReturns(mongo, Collections.OFFER_RULES, null);

        Map<String, Object> out = service(mongo, lock).consumeOffer(USER_ID, RULE_ID, VARIANT_ID);

        assertEquals(false, out.get("success"));
        assertEquals(410, out.get("code"));
        assertEquals("Offer is no longer active or has expired.", out.get("message"));
        verify(lock).releaseLock(USER_ID + ":" + RULE_ID, "otok");
        verify(lock).releaseLock("user:" + USER_ID, "utok");
    }

    // ── cancelActiveOffer modified-count contract ────────────────────────

    @Test
    void cancelActiveOfferReturns404WhenNothingModified() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        OfferCancellationStore cancellation=mock(OfferCancellationStore.class);
        when(cancellation.cancel(USER_ID,null,null)).thenReturn(false);

        Map<String, Object> out = new OfferConsumeService(mongo,mock(OfferLockService.class),mock(UserSegmentService.class),mock(AdminCouponsV2Service.class),cancellation)
                .cancelActiveOffer(USER_ID, null, null);

        assertEquals(false, out.get("success"));
        assertEquals(404, out.get("code"));
        assertEquals("No active offer or coupon to cancel.", out.get("message"));
        verify(cancellation).cancel(USER_ID,null,null);
    }

    @Test
    void cancelActiveOfferReturns200WhenRowsModified() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        OfferCancellationStore cancellation=mock(OfferCancellationStore.class);
        when(cancellation.cancel(USER_ID,null,null)).thenReturn(true);

        Map<String, Object> out = new OfferConsumeService(mongo,mock(OfferLockService.class),mock(UserSegmentService.class),mock(AdminCouponsV2Service.class),cancellation)
                .cancelActiveOffer(USER_ID, null, null);

        assertEquals(true, out.get("success"));
        assertEquals(200, out.get("code"));
        assertEquals("Active offer/coupon cancelled.", out.get("message"));
        verify(cancellation).cancel(USER_ID,null,null);
    }

    // ── aggregation pipeline shapes ──────────────────────────────────────

    @Test
    void couponActivePipelineIsValidBsonAndWellShaped() {
        List<Document> p = service(mock(MongoTemplate.class), mock(OfferLockService.class))
                .couponActivePipeline(new ObjectId(USER_ID), new Date());

        assertEquals(7, p.size());
        Document match = (Document) p.get(0).get("$match");
        assertEquals(true, match.get("isActive"));
        assertEquals(false, match.get("isExhausted"));
        assertEquals("v2_coupons", ((Document) p.get(1).get("$lookup")).get("from"));
        assertEquals(1, p.get(6).get("$limit"));
        for (Document stage : p) assertNotNull(stage.toJson());
    }

    @Test
    void offerActivePipelineIsValidBsonAndWellShaped() {
        List<Document> p = service(mock(MongoTemplate.class), mock(OfferLockService.class))
                .offerActivePipeline(new ObjectId(USER_ID), new Date(), 3L);

        assertEquals(8, p.size());
        assertEquals("offer_rules", ((Document) p.get(1).get("$lookup")).get("from"));
        assertEquals("offer_variants", ((Document) p.get(3).get("$lookup")).get("from"));
        for (Document stage : p) assertNotNull(stage.toJson());
    }

    @Test
    void eligiblePipelineReplaysNodeAndOverwriteBugAndIsValidBson() {
        List<Document> p = service(mock(MongoTemplate.class), mock(OfferLockService.class))
                .eligiblePipeline(new ObjectId(USER_ID), new Date(), 3L, List.of("WALLET_200_PLUS"));

        assertEquals(10, p.size());
        Document match = (Document) p.get(0).get("$match");
        assertEquals(true, match.get("isActive"));

        // FAITHFUL(node-bug): the JS literal keeps only the LAST `$and`, so validity is dropped and exactly
        // the two segment/targetUsers $or clauses survive. Assert that quirk is preserved.
        List<?> and = (List<?>) match.get("$and");
        assertEquals(2, and.size());
        assertTrue(((Document) and.get(0)).containsKey("$or"));
        assertTrue(((Document) and.get(1)).containsKey("$or"));
        assertFalse(match.containsKey("validity.startAt"));
        assertFalse(match.containsKey("validity.endAt"));

        // pricePerMinute $switch retains PER_MINUTE/FIXED/PERCENT branches + default.
        Document addFields = (Document) p.get(6).get("$addFields");
        Document sw = (Document) ((Document) addFields.get("pricePerMinute")).get("$switch");
        assertEquals(3, ((List<?>) sw.get("branches")).size());
        assertEquals(999999, sw.get("default"));

        for (Document stage : p) assertNotNull(stage.toJson());
    }

    // ── Node 5b177ee ─────────────────────────────────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    void applyingACouponClearsAStaleExhaustedFlagInTheSameUpsert() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> offerStates = mock(MongoCollection.class);
        MongoCollection<Document> couponStates = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.USER_OFFER_STATES)).thenReturn(offerStates);
        when(mongo.getCollection(Collections.USER_COUPON_STATES)).thenReturn(couponStates);
        AdminCouponsV2Service coupons = mock(AdminCouponsV2Service.class);
        Document coupon = new Document("_id", new ObjectId()).append("code", "SAVE10");
        when(coupons.validateCouponForConsultation("SAVE10", "C1", USER_ID, null))
                .thenReturn(Map.of("coupon", coupon));
        OfferConsumeService service = new OfferConsumeService(mongo, mock(OfferLockService.class),
                mock(UserSegmentService.class), coupons);

        service.applyManualCoupon(USER_ID, "SAVE10", "C1");

        org.mockito.ArgumentCaptor<Bson> update = org.mockito.ArgumentCaptor.forClass(Bson.class);
        verify(couponStates).findOneAndUpdate(any(Bson.class), update.capture(),
                any(com.mongodb.client.model.FindOneAndUpdateOptions.class));
        Document set = ((Document) update.getValue()).get("$set", Document.class);
        assertEquals(false, set.get("isExhausted"));
        assertEquals(true, set.get("isActive"));
        assertFalse(((Document) update.getValue()).get("$setOnInsert", Document.class).containsKey("isExhausted"),
                "the same field cannot be in $set and $setOnInsert");
    }

    @Test
    void manualCouponActivePipelineProjectsConnectButtonText() {
        OfferConsumeService service = service(mock(MongoTemplate.class), mock(OfferLockService.class));
        List<Document> pipeline = service.couponActivePipeline(new ObjectId(USER_ID), new Date());
        Document offer = pipeline.get(pipeline.size() - 2).get("$project", Document.class).get("offer", Document.class);
        assertEquals(new Document("$ifNull", List.of("$couponDetails.connectButtonText", "")),
                offer.get("connectButtonText"));
    }

    // ── mock helpers ─────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private void findFirstReturns(MongoTemplate mongo, String name, Document doc) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        FindIterable<Document> find = mock(FindIterable.class);
        when(coll.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(doc);
    }

    @SuppressWarnings("unchecked")
    private void countReturns(MongoTemplate mongo, String name, long n) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        when(coll.countDocuments(any(Bson.class))).thenReturn(n);
    }

    @SuppressWarnings("unchecked")
    private void updateManyModifies(MongoTemplate mongo, String name, long modified) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        UpdateResult result = mock(UpdateResult.class);
        when(result.getModifiedCount()).thenReturn(modified);
        when(coll.updateMany(any(Bson.class), any(Bson.class))).thenReturn(result);
    }
}
