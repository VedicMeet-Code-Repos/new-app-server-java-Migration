package com.vedicmeet.appserver.offer;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OfferAnalyticsServiceTest {

    private static final String CONSULTANT_ID = "507f1f77bcf86cd799439011";

    // ── Aggregation pipelines are structurally valid Mongo JSON ──────────
    // These $group stages are byte-identical to AdminSessionBreakdownService (verified); the shape is
    // re-asserted here so the offer copy cannot silently drift.

    @Test
    void aggregationPipelinesAreValidJson() {
        OfferAnalyticsService service = new OfferAnalyticsService(mock(MongoTemplate.class));
        Document match = new Document("status", "completed");

        List<Document> summary = service.summaryPipeline(match);
        assertEquals(2, summary.size());
        assertTrue(summary.get(0).containsKey("$match"));
        assertTrue(((Document) summary.get(1).get("$group")).containsKey("sessionsWithCoupon"));

        List<Document> perCoupon = service.perCouponPipeline(match, 0, 10);
        assertEquals(5, perCoupon.size());
        assertEquals(0, perCoupon.get(3).getInteger("$skip"));
        assertEquals(10, perCoupon.get(4).getInteger("$limit"));

        List<Document> overall = service.overallPipeline(match);
        assertEquals(2, overall.size());
        assertTrue(((Document) overall.get(1).get("$group")).containsKey("avgDurMins"));

        List<Document> couponBreakdown = service.couponBreakdownPipeline(match);
        assertEquals(4, couponBreakdown.size());
        assertEquals(20, couponBreakdown.get(3).getInteger("$limit"));

        for (List<Document> pipeline : List.of(summary, perCoupon, overall, couponBreakdown)) {
            for (Document stage : pipeline) {
                assertNotNull(Document.parse(stage.toJson())); // strict BSON JSON round-trip
            }
        }
    }

    @Test
    void perCouponPipelinePagesWithPageTimesLimit() {
        OfferAnalyticsService service = new OfferAnalyticsService(mock(MongoTemplate.class));
        List<Document> perCoupon = service.perCouponPipeline(new Document(), 3, 15);
        assertEquals(45, perCoupon.get(3).getInteger("$skip")); // page * limit
        assertEquals(15, perCoupon.get(4).getInteger("$limit"));
    }

    // ── analyticsCouponOffer match quirks ───────────────────────────────

    @Test
    void couponOfferAddsCouponCodeFilterAndKeepsConsultantIdAsRawString() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.WAITLISTS,
                List.of(new Document("totalSessions", 5)));
        ArgumentCaptor<List> pipelines = ArgumentCaptor.forClass(List.class);

        Map<String, String> query = new HashMap<>();
        query.put("consultantId", CONSULTANT_ID);
        query.put("couponCode", "SAVE50");
        Map<String, Object> out = new OfferAnalyticsService(mongo).analyticsCouponOffer(query);

        verify(coll, org.mockito.Mockito.times(2)).aggregate(pipelines.capture());
        Document summaryMatch = (Document) ((Document) pipelines.getAllValues().get(0).get(0)).get("$match");
        assertEquals("SAVE50", summaryMatch.get("coupon.code"));
        // FAITHFUL(node-quirk): consultant_id stays a String (native aggregate does not cast to ObjectId).
        assertInstanceOf(String.class, summaryMatch.get("consultant_id"));
        assertEquals(CONSULTANT_ID, summaryMatch.get("consultant_id"));
        assertEquals(List.of("summary", "perCoupon"), new ArrayList<>(out.keySet()));
        assertEquals(new Document("totalSessions", 5), out.get("summary")); // summary[0]
    }

    @Test
    void couponOfferOmitsCouponCodeFilterWhenAbsentAndReturnsEmptySummaryOnNoRows() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.WAITLISTS, List.of());
        ArgumentCaptor<List> pipelines = ArgumentCaptor.forClass(List.class);

        Map<String, Object> out = new OfferAnalyticsService(mongo).analyticsCouponOffer(new HashMap<>());

        verify(coll, org.mockito.Mockito.times(2)).aggregate(pipelines.capture());
        Document summaryMatch = (Document) ((Document) pipelines.getAllValues().get(0).get(0)).get("$match");
        assertFalse(summaryMatch.containsKey("coupon.code"));
        assertFalse(summaryMatch.containsKey("consultant_id"));
        assertEquals(Map.of(), out.get("summary")); // summary[0] || {}
        assertEquals(List.of(), out.get("perCoupon"));
    }

    @Test
    void couponOfferSwallowsAggregationErrorsIntoEmptyShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        @SuppressWarnings("unchecked")
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(coll);
        when(coll.aggregate(anyList())).thenThrow(new RuntimeException("boom"));

        Map<String, Object> out = new OfferAnalyticsService(mongo).analyticsCouponOffer(new HashMap<>());

        assertEquals(Map.of(), out.get("summary"));
        assertEquals(List.of(), out.get("perCoupon"));
    }

    // ── analyticsConsultantCoupon double-nest + recentSessions mapping ──

    @Test
    void consultantCouponDoubleWrapsDataAndMapsRecentSessionsFaithfully() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.WAITLISTS,
                List.of(new Document("totalSessions", 9)));
        Date endedAt = new Date(1_700_000_000_000L);
        Document session = new Document("_id", new ObjectId())
                .append("coupon", new Document("couponCode", "SAVE50"))
                .append("onCompletion", new Document("consultantAmount", 0) // falsy -> earned 0
                        .append("baseAmount", 150)
                        .append("callDurationInSeconds", 90))
                .append("timeLap", new Document("endTime", endedAt))
                .append("session_info", new Document("mode", "audio"));
        findReturning(coll, List.of(session));

        Map<String, String> query = new HashMap<>();
        query.put("consultantId", CONSULTANT_ID);
        Map<String, Object> out = new OfferAnalyticsService(mongo).analyticsConsultantCoupon(query);

        // FAITHFUL(node-quirk): coupon-v2.service.js returns { data: {...} } -> wire shape data.data.*
        assertEquals(List.of("data"), new ArrayList<>(out.keySet()));
        Map<?, ?> inner = (Map<?, ?>) out.get("data");
        assertEquals(List.of("overall", "couponBreakdown", "recentSessions"), new ArrayList<>(inner.keySet()));
        assertEquals(new Document("totalSessions", 9), inner.get("overall")); // overall[0]

        List<?> recent = (List<?>) inner.get("recentSessions");
        assertEquals(1, recent.size());
        Map<?, ?> row = (Map<?, ?>) recent.get(0);
        assertEquals(0, row.get("earned"));  // `|| 0` on falsy consultantAmount
        assertEquals(150, row.get("revenue"));
        assertEquals(1.5, ((Number) row.get("durationMins")).doubleValue()); // round1(90/60)
        assertEquals(endedAt, row.get("endedAt"));
        assertEquals("audio", row.get("mode"));
    }

    @Test
    void consultantCouponRecentSessionLeavesMissingEndedAtAndModeNull() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.WAITLISTS, List.of());
        Document session = new Document("_id", new ObjectId())
                .append("coupon", new Document("couponCode", "X"))
                .append("onCompletion", new Document("consultantAmount", 42).append("baseAmount", 99));
        findReturning(coll, List.of(session));

        Map<String, String> query = new HashMap<>();
        query.put("consultantId", CONSULTANT_ID);
        Map<String, Object> out = new OfferAnalyticsService(mongo).analyticsConsultantCoupon(query);

        Map<?, ?> inner = (Map<?, ?>) out.get("data");
        assertEquals(Map.of(), inner.get("overall")); // overall[0] || {}
        Map<?, ?> row = (Map<?, ?>) ((List<?>) inner.get("recentSessions")).get(0);
        assertEquals(42, row.get("earned"));
        assertEquals(99, row.get("revenue"));
        assertEquals(0.0, ((Number) row.get("durationMins")).doubleValue()); // round1(0/60)
        // FAITHFUL(node-quirk): no `|| fallback` on endedAt/mode -> null in Java (undefined dropped by Node res.json).
        assertNull(row.get("endedAt"));
        assertNull(row.get("mode"));
    }

    // ── consultantCoupons find filter ───────────────────────────────────

    @Test
    void consultantCouponsFiltersByObjectIdAndConsultantType() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        @SuppressWarnings("unchecked")
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.V2_COUPONS)).thenReturn(coll);
        @SuppressWarnings("unchecked")
        FindIterable<Document> find = mock(FindIterable.class);
        List<Document> rows = List.of(new Document("code", "C1"));
        when(coll.find(any(Bson.class))).thenReturn(find);
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(find).into(any());
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);

        List<Document> out = new OfferAnalyticsService(mongo).consultantCoupons(CONSULTANT_ID);

        verify(coll).find(filter.capture());
        Document query = (Document) filter.getValue();
        assertEquals(new ObjectId(CONSULTANT_ID), query.get("consultantId"));
        assertEquals("CONSULTANT", query.get("type"));
        assertEquals(rows, out);
    }

    // ── Pure helpers: Node Number() default/coercion semantics ──────────

    @Test
    void couponOfferDefaultsLimitTenPageZeroWhenKeysAbsent() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.WAITLISTS, List.of());
        ArgumentCaptor<List> pipelines = ArgumentCaptor.forClass(List.class);

        new OfferAnalyticsService(mongo).analyticsCouponOffer(new HashMap<>());

        verify(coll, org.mockito.Mockito.times(2)).aggregate(pipelines.capture());
        List perCoupon = pipelines.getAllValues().get(1);
        assertEquals(0, ((Document) perCoupon.get(3)).getInteger("$skip"));  // page 0
        assertEquals(10, ((Document) perCoupon.get(4)).getInteger("$limit")); // limit 10
    }

    @Test
    void couponOfferCoercesStringLimitAndPageLikeNumber() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.WAITLISTS, List.of());
        ArgumentCaptor<List> pipelines = ArgumentCaptor.forClass(List.class);

        Map<String, String> query = new HashMap<>();
        query.put("limit", "5");
        query.put("page", "2");
        new OfferAnalyticsService(mongo).analyticsCouponOffer(query);

        verify(coll, org.mockito.Mockito.times(2)).aggregate(pipelines.capture());
        List perCoupon = pipelines.getAllValues().get(1);
        assertEquals(10, ((Document) perCoupon.get(3)).getInteger("$skip"));  // page(2) * limit(5)
        assertEquals(5, ((Document) perCoupon.get(4)).getInteger("$limit"));
    }

    // ── Mongo mock helpers (mirrors AdminCountTrackingServiceTest) ───────

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> aggregateReturning(MongoTemplate mongo, String name, List<Document> rows) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(coll.aggregate(anyList())).thenReturn(aggregate);
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(aggregate).into(any());
        return coll;
    }

    @SuppressWarnings("unchecked")
    private void findReturning(MongoCollection<Document> coll, List<Document> rows) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(coll.find(any(Bson.class))).thenReturn(find);
        when(find.projection(any())).thenReturn(find);
        when(find.sort(any())).thenReturn(find);
        when(find.limit(org.mockito.ArgumentMatchers.anyInt())).thenReturn(find);
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(find).into(any());
    }
}
