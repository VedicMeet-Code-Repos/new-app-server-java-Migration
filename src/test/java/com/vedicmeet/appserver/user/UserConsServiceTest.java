package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.discovery.WaitlistStatusService;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Shape + pipeline-validity tests for the faithful user/cons port (get-single, available-coupon).
 * Only structure/branching is asserted (matching Node behaviour, not exact aggregation output).
 */
class UserConsServiceTest {

    private static final String MEDIA = "https://vedic-meet-bucket.s3.ap-south-1.amazonaws.com/";

    private UserConsService service(MongoTemplate mongo, WaitlistStatusService waitlist) {
        return new UserConsService(mongo, new AppConstants("vedic-meet-bucket", "ap-south-1"), waitlist);
    }

    @Test
    @SuppressWarnings("unchecked")
    void getSingleBuildsValidPipelineAndShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String id = new ObjectId().toHexString();

        Document consultantDoc = new Document("_id", new ObjectId(id))
                .append("profileImage", "img.png")
                .append("rating", 0);
        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        AggregateIterable<Document> agg = aggregateReturning(List.of(consultantDoc));
        when(consultants.aggregate(anyList())).thenReturn(agg);

        Document relDoc = new Document("_id", new ObjectId()).append("isUserFollowed", true);
        MongoCollection<Document> rels = collection(mongo, Collections.USER_CONS_RELS);
        FindIterable<Document> relIter = findReturning(List.of(relDoc));
        when(rels.find(any(Bson.class))).thenReturn(relIter);

        Document slot = new Document("_id", new ObjectId()).append("isActive", true);
        MongoCollection<Document> slots = collection(mongo, Collections.CONSULTANT_SLOTS_BOOKS);
        FindIterable<Document> slotIter = findReturning(List.of(slot));
        when(slots.find(any(Bson.class))).thenReturn(slotIter);

        WaitlistStatusService waitlist = mock(WaitlistStatusService.class);
        Document status = new Document("state", "available");
        when(waitlist.getConsultantStatusBatch(anyList())).thenReturn(Map.of(id, status));

        Map<String, Object> data = service(mongo, waitlist).getSingle(id, userWithId());

        assertSame(consultantDoc, data.get("consultant"));
        assertEquals(MEDIA + "img.png", data.get("profileImage"));
        assertSame(relDoc, data.get("userConsRel"));
        assertEquals(1, ((List<?>) data.get("consultantSlotsBook")).size());
        assertSame(status, data.get("waitlistStatus"));

        // The aggregation stages must all serialise to valid JSON, with the ObjectId $match first.
        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);
        verify(consultants).aggregate(pipeline.capture());
        List<?> stages = pipeline.getValue();
        assertDoesNotThrow(() -> stages.forEach(s -> ((Document) s).toJson()));
        Document match = (Document) ((Document) stages.get(0)).get("$match");
        assertEquals(new ObjectId(id), match.get("_id"));
        assertTrue(((Document) stages.get(1)).containsKey("$lookup"));
        assertTrue(((Document) stages.get(stages.size() - 1)).containsKey("$addFields"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void getSingleKeepsHttpsProfileImageAsIs() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String id = new ObjectId().toHexString();

        Document consultantDoc = new Document("_id", new ObjectId(id))
                .append("profileImage", "https://cdn.example.com/x.png");
        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        AggregateIterable<Document> agg = aggregateReturning(List.of(consultantDoc));
        when(consultants.aggregate(anyList())).thenReturn(agg);

        MongoCollection<Document> rels = collection(mongo, Collections.USER_CONS_RELS);
        FindIterable<Document> relIter = findReturning(List.of());
        when(rels.find(any(Bson.class))).thenReturn(relIter);
        MongoCollection<Document> slots = collection(mongo, Collections.CONSULTANT_SLOTS_BOOKS);
        FindIterable<Document> slotIter = findReturning(List.of());
        when(slots.find(any(Bson.class))).thenReturn(slotIter);

        WaitlistStatusService waitlist = mock(WaitlistStatusService.class);
        when(waitlist.getConsultantStatusBatch(anyList())).thenReturn(Map.of(id, new Document()));

        Map<String, Object> data = service(mongo, waitlist).getSingle(id, userWithId());
        assertEquals("https://cdn.example.com/x.png", data.get("profileImage"));
    }

    @Test
    void availableCouponZeroCompletedReturnsLimitless() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(0L);

        Document couponDoc = new Document("code", "CHAT_AUDIO_LIMITLESS");
        MongoCollection<Document> coupons = collection(mongo, Collections.COUPON_MASTERS);
        FindIterable<Document> couponIter = findReturning(List.of(couponDoc));
        when(coupons.find(any(Bson.class))).thenReturn(couponIter);

        Document user = userWithDevice(List.of("t1", "t2"));
        Map<String, Object> data = service(mongo, mock(WaitlistStatusService.class)).availableCoupon(user);
        assertSame(couponDoc, data.get("coupon"));

        // filter must carry the LAST device uuid token + status:completed.
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).countDocuments(filter.capture());
        Document f = (Document) filter.getValue();
        assertEquals("t2", f.get("deviceUsedToken"));
        assertEquals("completed", f.get("status"));
    }

    @Test
    void availableCouponOneCompletedReturnsEndlessCode() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(1L);

        Document couponDoc = new Document("code", "5COINSPERMIN_99AUDIOENDLESS");
        MongoCollection<Document> coupons = collection(mongo, Collections.COUPON_MASTERS);
        FindIterable<Document> couponIter = findReturning(List.of(couponDoc));
        when(coupons.find(any(Bson.class))).thenReturn(couponIter);

        Map<String, Object> data = service(mongo, mock(WaitlistStatusService.class))
                .availableCoupon(userWithDevice(List.of("only")));
        assertSame(couponDoc, data.get("coupon"));
    }

    @Test
    void availableCouponManyCompletedReturnsNull() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(5L);

        Map<String, Object> data = service(mongo, mock(WaitlistStatusService.class))
                .availableCoupon(userWithDevice(List.of("t")));
        assertNull(data.get("coupon"));
        assertTrue(data.containsKey("coupon"));
    }

    @Test
    void availableCouponNoUuidOmitsTokenFromFilter() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(0L);
        MongoCollection<Document> coupons = collection(mongo, Collections.COUPON_MASTERS);
        FindIterable<Document> couponIter = findReturning(List.of(new Document("code", "CHAT_AUDIO_LIMITLESS")));
        when(coupons.find(any(Bson.class))).thenReturn(couponIter);

        // user has no device -> token undefined -> key dropped (Mongoose strips undefined).
        service(mongo, mock(WaitlistStatusService.class)).availableCoupon(userWithId());

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).countDocuments(filter.capture());
        Document f = (Document) filter.getValue();
        assertFalse(f.containsKey("deviceUsedToken"));
        assertEquals("completed", f.get("status"));
    }

    private Document userWithId() {
        return new Document("_id", new ObjectId());
    }

    private Document userWithDevice(List<String> uuids) {
        return new Document("_id", new ObjectId())
                .append("device", new Document("uuid", new ArrayList<>(uuids)));
    }

    // --- mock harness (mirrors AdminPayoutServiceTest / UserReadsServiceTest) ---

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }

    @SuppressWarnings("unchecked")
    private FindIterable<Document> findReturning(List<Document> rows) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(find.sort(any(Bson.class))).thenReturn(find);
        when(find.skip(anyInt())).thenReturn(find);
        when(find.limit(anyInt())).thenReturn(find);
        when(find.projection(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(find).into(any());
        return find;
    }

    @SuppressWarnings("unchecked")
    private AggregateIterable<Document> aggregateReturning(List<Document> rows) {
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(aggregate.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(aggregate).into(any());
        return aggregate;
    }
}
