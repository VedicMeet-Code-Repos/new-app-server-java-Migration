package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Shape + pipeline-validity tests for the faithful userreads port (guide_me, strings_per_service,
 * membership, coupon). Randomised helpers are exercised with single-element lists so the picked
 * index is deterministic; only structure is asserted (matching the Node behaviour, not exact values).
 */
class UserReadsServiceTest {

    private UserReadsService service(MongoTemplate mongo) {
        return new UserReadsService(mongo, new AppConstants("vedic-meet-bucket", "ap-south-1"));
    }

    @Test
    void getRandomQuestionSetReturnsQuestionAndDailyList() {
        UserReadsService svc = service(mock(MongoTemplate.class));
        List<Document> allProblems = List.of(new Document("key", "relationship")
                .append("problemList", List.of("Q1")));
        Map<String, Object> out = svc.getRandomQuestionSet(List.of("relationship"), allProblems, List.of("d1"));
        assertEquals("Q1", out.get("mainQuestion"));
        assertEquals(List.of("d1"), out.get("subQuestions"));
    }

    @Test
    void getRandomQuestionSetReturnsEmptyWhenProblemHasNoList() {
        UserReadsService svc = service(mock(MongoTemplate.class));
        List<Document> allProblems = List.of(new Document("key", "relationship"));
        Map<String, Object> out = svc.getRandomQuestionSet(List.of("relationship"), allProblems, List.of("d1"));
        assertEquals("", out.get("mainQuestion"));
        assertEquals(new ArrayList<>(), out.get("subQuestions"));
    }

    @Test
    void getRandomQuestionSetFallsBackToRelationshipWhenNoUserMatch() {
        UserReadsService svc = service(mock(MongoTemplate.class));
        // userProblems has no match -> availableProblems empty -> key defaults to "relationship".
        List<Document> allProblems = List.of(new Document("key", "relationship")
                .append("problemList", List.of("QR")));
        Map<String, Object> out = svc.getRandomQuestionSet(List.of("money"), allProblems, List.of("d1"));
        assertEquals("QR", out.get("mainQuestion"));
    }

    @Test
    void calculateDaysBetweenIgnoresStartDateAndReturnsString() {
        UserReadsService svc = service(mock(MongoTemplate.class));
        Date end = Date.from(LocalDate.now(ZoneOffset.UTC).plusDays(10).atStartOfDay(ZoneOffset.UTC).toInstant());
        Object result = svc.calculateDaysBetween(new Date(0L), end); // 1970 start must be ignored
        assertEquals("10", result);
        assertTrue(result instanceof String);
    }

    @Test
    void guideMeReturnsConsultationFlagAndQuestionShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        FindIterable<Document> waitlistIter = findReturning(List.of());
        when(waitlists.find(any(Bson.class))).thenReturn(waitlistIter);

        Document seed = new Document("data", new Document("guide_me",
                List.of(new Document("key", "relationship").append("problemList", List.of("Q1"))))
                .append("dailyQueryList", List.of("d1")));
        MongoCollection<Document> seeds = collection(mongo, Collections.SEED_MASTERS);
        FindIterable<Document> seedIter = findReturning(List.of(seed));
        when(seeds.find(any(Bson.class))).thenReturn(seedIter);

        Document user = new Document("_id", new ObjectId())
                .append("details", new Document("problems", List.of("relationship")));
        Map<String, Object> out = service(mongo).guideMe(user);

        assertEquals(Boolean.FALSE, out.get("isTodayConsultationTaken"));
        assertEquals("Q1", out.get("mainQuestion"));
        assertEquals(List.of("d1"), out.get("subQuestions"));
    }

    @Test
    void getMembershipDetailsNonMemberReturnsBaseShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> plans = collection(mongo, Collections.MEMBERSHIP_DISCOUNTS);
        FindIterable<Document> planIter = findReturning(List.of());
        when(plans.find(any(Bson.class))).thenReturn(planIter);

        Document user = new Document("_id", new ObjectId());
        Map<String, Object> out = service(mongo).getMembershipDetails(user, null);

        assertEquals(2, out.size());
        assertEquals(false, out.get("isMembership"));
        assertEquals(false, out.get("isFirstFree"));
    }

    @Test
    void getMembershipDetailsVastuAddsCountsAndFirstFree() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> plans = collection(mongo, Collections.MEMBERSHIP_DISCOUNTS);
        FindIterable<Document> planIter = findReturning(List.of());
        when(plans.find(any(Bson.class))).thenReturn(planIter);
        MongoCollection<Document> vastu = collection(mongo, Collections.USER_VASTU_COMPASS_RECORDS);
        when(vastu.countDocuments(any(Bson.class))).thenReturn(2L);
        MongoCollection<Document> wallet = collection(mongo, Collections.WALLET_TRANSACTIONS);
        FindIterable<Document> walletIter = findReturning(List.of());
        when(wallet.find(any(Bson.class))).thenReturn(walletIter);

        Document user = new Document("_id", new ObjectId());
        Map<String, Object> out = service(mongo).getMembershipDetails(user, "vastu");

        assertEquals(2L, out.get("vastuCount"));
        assertEquals(false, out.get("isVastuValidation"));
        assertEquals(true, out.get("isFirstFree"));
        assertEquals(false, out.get("isMembership"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void coupponPromocodeListBuildsValidPipelineAndShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coupons = collection(mongo, Collections.COUPONS);
        Document facet = new Document("list", List.of(new Document("couponCode", "SAVE10")))
                .append("count", List.of(new Document("total", 1)));
        AggregateIterable<Document> agg = aggregateReturning(List.of(facet));
        when(coupons.aggregate(anyList())).thenReturn(agg);
        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);

        Document user = new Document("_id", new ObjectId()).append("price", 150);
        Map<String, Object> out = service(mongo).coupponPromocodeList(1, 10, "COUPON", user);

        assertEquals(1, ((List<?>) out.get("list")).size());
        assertEquals(1, out.get("total"));
        assertEquals(150, out.get("price"));
        assertEquals(50, out.get("adminCommission"));

        verify(coupons).aggregate(pipeline.capture());
        // Every pipeline stage must serialise to valid JSON (Document.parse-safe aggregation).
        assertDoesNotThrow(() -> pipeline.getValue().forEach(stage -> ((Document) stage).toJson()));
        Document match = (Document) ((Document) pipeline.getValue().get(0)).get("$match");
        assertEquals("COUPON", match.get("couponType"));
        assertEquals(Boolean.TRUE, match.get("status"));
        assertTrue(((Document) pipeline.getValue().get(pipeline.getValue().size() - 1)).containsKey("$facet"));
    }

    @Test
    void coupponPromocodeListDefaultsPriceToZeroWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coupons = collection(mongo, Collections.COUPONS);
        Document facet = new Document("list", List.of()).append("count", List.of());
        AggregateIterable<Document> agg = aggregateReturning(List.of(facet));
        when(coupons.aggregate(anyList())).thenReturn(agg);

        Document user = new Document("_id", new ObjectId());
        Map<String, Object> out = service(mongo).coupponPromocodeList(1, 10, "OFFERS", user);

        assertEquals(0, out.get("total"));
        assertEquals(0, out.get("price"));
        assertFalse(((List<?>) out.get("list")).iterator().hasNext());
    }

    // --- mock harness (mirrors AdminPayoutServiceTest) ---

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
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(aggregate).into(any());
        return aggregate;
    }
}
