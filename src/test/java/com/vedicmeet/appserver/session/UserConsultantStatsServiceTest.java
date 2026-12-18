package com.vedicmeet.appserver.session;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Node user-consultant-stats-service.js recordConsultation / refreshUserSegments (production 554e0d9). */
class UserConsultantStatsServiceTest {

    private final ObjectId waitlistId = new ObjectId();
    private final ObjectId userId = new ObjectId();
    private final ObjectId consultantId = new ObjectId();
    private final Date ended = Date.from(Instant.parse("2026-12-18T10:00:00Z"));

    private MongoCollection<Document> waitlists;
    private MongoCollection<Document> stats;
    private MongoCollection<Document> users;
    private UserConsultantStatsService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        waitlists = mock(MongoCollection.class);
        stats = mock(MongoCollection.class);
        users = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.USER_CONSULTANT_STATS)).thenReturn(stats);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        service = new UserConsultantStatsService(mongo);
    }

    @Test
    void firstRecordingClaimsTheWaitlistThenUpsertsStatsAndUserSegments() {
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class)))
                .thenReturn(new Document("_id", waitlistId));
        when(users.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("spendByMonth", new Document("2026-12", 1500.0).append("2026-09", 400.0)
                        .append("2026-07", 100.0)));

        var result = service.recordConsultation(waitlistId.toHexString(), userId.toHexString(),
                consultantId.toHexString(), 12.345, 99.999, ended);

        assertTrue(result.ok());
        ArgumentCaptor<Bson> claimFilter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> claimUpdate = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).findOneAndUpdate(claimFilter.capture(), claimUpdate.capture());
        assertEquals(new Document("_id", waitlistId).append("isStatsRecorded", new Document("$ne", true)),
                claimFilter.getValue());
        assertEquals(new Document("$set", new Document("isStatsRecorded", true).append("statsRecordedAt", ended)),
                claimUpdate.getValue());

        ArgumentCaptor<Bson> statsFilter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<List<Document>> pipeline = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<UpdateOptions> options = ArgumentCaptor.forClass(UpdateOptions.class);
        verify(stats).updateOne(statsFilter.capture(), pipeline.capture(), options.capture());
        assertEquals(new Document("userId", userId).append("consultantId", consultantId), statsFilter.getValue());
        assertTrue(options.getValue().isUpsert());
        Document totals = (Document) pipeline.getValue().get(0).get("$set");
        // minutes and spend are rounded to 2 dp before they are added.
        assertEquals(12.35, add(totals, "totalMinutes"));
        assertEquals(100.0, add(totals, "totalSpent"));
        assertEquals(ended, totals.get("lastConsultAt"));
        assertEquals("$$NOW", totals.get("updatedAt"));

        ArgumentCaptor<Bson> inc = ArgumentCaptor.forClass(Bson.class);
        verify(users).findOneAndUpdate(any(Bson.class), inc.capture(), any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("$inc", new Document("spendByMonth.2026-12", 100.0)), inc.getValue());

        ArgumentCaptor<Bson> segments = ArgumentCaptor.forClass(Bson.class);
        verify(users).updateOne(eq(new Document("_id", userId)), segments.capture());
        Document set = (Document) ((Document) segments.getValue()).get("$set");
        assertEquals(1500.0, set.get("segments.spend3m"));   // 3m window = Oct..Dec
        assertEquals(2000.0, set.get("segments.spend6m"));   // 6m window = Jul..Dec
        assertEquals(true, set.get("segments.isPower"));      // 1500 > 1000
        assertEquals(false, set.get("segments.isPotential")); // 2000 is not > 2000
    }

    private static double add(Document totals, String field) {
        Document round = (Document) totals.get(field);
        Document add = (Document) ((List<?>) round.get("$round")).get(0);
        return ((Number) ((List<?>) add.get("$add")).get(1)).doubleValue();
    }

    @Test
    void secondCallForTheSameWaitlistIsSkippedWithoutTouchingAnyTotals() {
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class))).thenReturn(null);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(1L);

        var result = service.recordConsultation(waitlistId.toHexString(), userId.toHexString(),
                consultantId.toHexString(), 20, 50, ended);

        assertTrue(result.skipped());
        assertEquals("already_recorded", result.skippedReason());
        verifyNoInteractions(stats, users);
    }

    @Test
    void missingIdsAreResolvedFromTheWaitlistAndSkippedWhenStillUnknown() {
        @SuppressWarnings("unchecked")
        com.mongodb.client.FindIterable<Document> find = mock(com.mongodb.client.FindIterable.class);
        when(waitlists.find(any(Bson.class))).thenReturn(find);
        when(find.projection(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(new Document("user_id", userId.toHexString()));

        var result = service.recordConsultation(waitlistId.toHexString(), null, null, 20, 50, ended);

        assertEquals("missing_ids", result.skippedReason());
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class));
        verifyNoInteractions(stats, users);
    }

    @Test
    void failureReleasesTheClaimSoTheJobCanRetry() {
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class)))
                .thenReturn(new Document("_id", waitlistId));
        when(stats.updateOne(any(Bson.class), anyList(), any(UpdateOptions.class)))
                .thenThrow(new IllegalStateException("mongo down"));

        assertThrows(IllegalStateException.class, () -> service.recordConsultation(waitlistId.toHexString(),
                userId.toHexString(), consultantId.toHexString(), 20, 50, ended));

        ArgumentCaptor<Bson> release = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).updateOne(eq(new Document("_id", waitlistId)), release.capture());
        assertEquals(new Document("$unset", new Document("isStatsRecorded", 1).append("statsRecordedAt", 1)),
                release.getValue());
    }

    @Test
    void tierExpressionMatchesNodeThresholds() {
        Document sw = (Document) UserConsultantStatsService.tierExpression().get("$switch");
        List<?> branches = (List<?>) sw.get("branches");
        assertEquals(List.of("$totalMinutes", 15.0), ((Document) ((Document) branches.get(0)).get("case")).get("$lte"));
        assertEquals("none", ((Document) branches.get(0)).get("then"));
        assertEquals(List.of("$consultationCount", 5), ((Document) ((Document) branches.get(1)).get("case")).get("$gte"));
        assertEquals("most_repeat", ((Document) branches.get(1)).get("then"));
        assertEquals(List.of("$consultationCount", 2), ((Document) ((Document) branches.get(2)).get("case")).get("$gte"));
        assertEquals("repeat", ((Document) branches.get(2)).get("then"));
        assertEquals("loyal", sw.get("default"));
    }

    @Test
    void spendWindowsIncludeTheCurrentMonthAndPowerThresholdsAreStrict() {
        Instant now = Instant.parse("2026-12-18T10:00:00Z");
        assertEquals("2026-12", UserConsultantStatsService.monthKey(now, 0));
        assertEquals("2026-10", UserConsultantStatsService.monthKey(now, 2));
        assertEquals("2026-07", UserConsultantStatsService.monthKey(now, 5));
        assertEquals("2025-12", UserConsultantStatsService.monthKey(now, 12));
        double[] w = UserConsultantStatsService.sumWindows(new Document("2026-12", 10).append("2026-10", 20.5)
                .append("2026-09", 30).append("2026-07", 40).append("2026-06", 1000), now);
        assertEquals(30.5, w[0]);
        assertEquals(100.5, w[1]);
        assertEquals(0.0, UserConsultantStatsService.sumWindows(null, now)[0]);
    }

    @Test
    void refreshRecomputesSegmentsFromTheStoredMap() {
        @SuppressWarnings("unchecked")
        com.mongodb.client.FindIterable<Document> find = mock(com.mongodb.client.FindIterable.class);
        when(users.find(any(Bson.class))).thenReturn(find);
        when(find.projection(any(Bson.class))).thenReturn(find);
        String month = UserConsultantStatsService.monthKey(Instant.now(), 0);
        when(find.first()).thenReturn(new Document("spendByMonth", new Document(month, 1000.01)));

        service.refreshUserSegments(userId.toHexString());

        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(users).updateOne(eq(new Document("_id", userId)), update.capture());
        Document set = (Document) ((Document) update.getValue()).get("$set");
        assertEquals(true, set.get("segments.isPower"));
        assertEquals(false, set.get("segments.isPotential"));
    }
}
