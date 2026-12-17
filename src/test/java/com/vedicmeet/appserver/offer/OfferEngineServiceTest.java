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

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Faithful-port tests for OfferEngineService (Node offer-engine.service.js getEligibleOffers).
 * Covers the eligibility aggregation shape (valid BSON + faithful gate stages) and the orchestration:
 * the completed private-call count for the user's phone flows into the trigger window, and missing
 * users are not evaluated.
 */
class OfferEngineServiceTest {

    private static final String USER_ID = "507f1f77bcf86cd799439011";

    @Test
    void pipelineIsValidBsonAndHasFaithfulStageShape() {
        OfferEngineService service = new OfferEngineService(mock(MongoTemplate.class), mock(UserSegmentService.class));
        Date now = new Date(1_700_000_000_000L);

        List<Document> pipeline = service.pipeline(now, 3, List.of("WALLET_200_PLUS"), new ObjectId(USER_ID));

        assertEquals(10, pipeline.size());

        Document match = (Document) pipeline.get(0).get("$match");
        assertEquals(true, match.get("isActive"));
        assertEquals(new Document("$lte", now), match.get("validity.startAt"));
        assertEquals(new Document("$gte", now), match.get("validity.endAt"));
        assertEquals(new Document("$lte", 3L), match.get("trigger.min"));
        assertEquals(new Document("$gte", 3L), match.get("trigger.max"));

        assertEquals("offer_variants", ((Document) pipeline.get(1).get("$lookup")).get("from"));
        assertEquals("user_offer_states", ((Document) pipeline.get(4).get("$lookup")).get("from"));
        assertTrue(pipeline.get(8).containsKey("$sort"));
        Document project = (Document) pipeline.get(9).get("$project");
        assertEquals(1, project.get("name"));
        assertEquals(1, project.get("variants"));
        assertEquals(1, project.get("timeWindow"));
        Document finalMatch = (Document) pipeline.get(7).get("$match");
        List<?> useChecks = (List<?>) ((Document) finalMatch.get("$expr")).get("$and");
        assertEquals(2, useChecks.size());
        assertTrue(((Document) useChecks.get(0)).containsKey("$or"));
        assertTrue(((Document) useChecks.get(1)).containsKey("$or"));

        // Valid aggregation JSON: every stage serializes to BSON without error.
        for (Document stage : pipeline) {
            assertNotNull(stage.toJson());
        }
    }

    @Test
    void getEligibleOffersSharesStatsAndUserEvenWhenUserHasNoPhone() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Document user=new Document("_id",new ObjectId(USER_ID));
        userFindReturns(mongo, user);
        List<Document> rows = List.of(new Document("name", "WELCOME"));
        aggregateReturns(mongo, rows);
        UserSegmentService seg = mock(UserSegmentService.class);
        Document stats=OfferWaitlistStats.empty();
        when(seg.getWaitlistConsultationStats(same(user),any(Date.class))).thenReturn(stats);
        when(seg.getUserSegments(eq(USER_ID),same(user),same(stats))).thenReturn(List.of());

        List<Document> out = new OfferEngineService(mongo, seg).getEligibleOffers(USER_ID);

        assertEquals(rows, out);
        verify(seg).getWaitlistConsultationStats(same(user),any(Date.class));
        verify(seg).getUserSegments(USER_ID,user,stats);
        verify(mongo, never()).getCollection(Collections.WAITLISTS); // engine delegates the shared facet, no separate count
    }

    @Test
    void getEligibleOffersUsesSharedPrivateCallCountForTriggerWindow() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Document user=new Document("_id",new ObjectId(USER_ID)).append("details",new Document("phone","9000000001"));
        userFindReturns(mongo,user);

        MongoCollection<Document> rules = aggregateReturns(mongo, List.of());
        UserSegmentService seg = mock(UserSegmentService.class);
        Document stats=OfferWaitlistStats.empty();stats.put("consultationCount",4L);
        when(seg.getWaitlistConsultationStats(same(user),any(Date.class))).thenReturn(stats);
        when(seg.getUserSegments(eq(USER_ID),same(user),same(stats))).thenReturn(List.of());

        new OfferEngineService(mongo, seg).getEligibleOffers(USER_ID);

        verify(seg).getWaitlistConsultationStats(same(user),any(Date.class));
        verify(seg).getUserSegments(USER_ID,user,stats);
        verify(mongo,never()).getCollection(Collections.WAITLISTS);

        @SuppressWarnings("rawtypes")
        ArgumentCaptor<List> pipelineCap = ArgumentCaptor.forClass(List.class);
        verify(rules).aggregate(pipelineCap.capture());
        Document match = (Document) ((Document) pipelineCap.getValue().get(0)).get("$match");
        assertEquals(new Document("$lte", 4L), match.get("trigger.min")); // count flows into gate
        assertFalse(((Document) match).isEmpty());
    }

    @Test
    void getEligibleOffersReturnsEmptyWhenUserDoesNotExist() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        userFindReturns(mongo, null);
        UserSegmentService segments = mock(UserSegmentService.class);

        assertTrue(new OfferEngineService(mongo, segments).getEligibleOffers(USER_ID).isEmpty());

        verifyNoInteractions(segments);
        verify(mongo, never()).getCollection(Collections.OFFER_RULES);
    }

    @SuppressWarnings("unchecked")
    private void userFindReturns(MongoTemplate mongo, Document user) {
        MongoCollection<Document> users = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        FindIterable<Document> find = mock(FindIterable.class);
        when(users.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(user);
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> aggregateReturns(MongoTemplate mongo, List<Document> rows) {
        MongoCollection<Document> rules = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.OFFER_RULES)).thenReturn(rules);
        AggregateIterable<Document> agg = mock(AggregateIterable.class);
        when(rules.aggregate(anyList())).thenReturn(agg);
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(agg).into(any());
        return rules;
    }
}
