package com.vedicmeet.appserver.session;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.DistinctIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuickQueryDistributionServiceTest {

    @Test
    void dailyPropertiesNormalizeGroupOrderAndUseSafeDefaults() {
        var properties = QuickQueryDistributionService.parseDailyProperties(new Document("dailyQueryProps",
                new Document("groupOrderToSendQuery", List.of(" bq ", "CQ", "BQ", "bad", 10))
                        .append("maximumPerDayQuery", 8)));
        assertEquals(List.of("BQ", "CQ"), properties.groups());
        assertEquals(8, properties.maximumPerDayQuery());

        var defaults = QuickQueryDistributionService.parseDailyProperties(new Document());
        assertEquals(List.of("CQ", "BQ", "AQ", "NQ"), defaults.groups());
        assertEquals(5, defaults.maximumPerDayQuery());
    }

    @Test
    void noEligibleConsultantSchedulesRetryAtFirstGroupAfterSixtySeconds() {
        ObjectId queryId = new ObjectId();
        Fixture fixture = fixture(new Document("_id", queryId).append("user_id", new ObjectId().toHexString())
                        .append("used_for", "query").append("consultant_id", null)
                        .append("session_info", new Document("dayKey", "2026-11-17")),
                new Document("dailyQueryProps", new Document("groupOrderToSendQuery", List.of("BQ", "CQ"))
                        .append("maximumPerDayQuery", 3)), List.of(), List.of(), List.of());

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        verify(fixture.outbox).enqueueDelayed(eq("USER_QUERY_DISTRIBUTION:" + queryId + ":1"),
                eq("USER_QUERY_DISTRIBUTION_SHIFT"), payload.capture(), any());
        assertEquals("2026-11-17", payload.getValue().getString("dayKey"));
        assertEquals(List.of("BQ", "CQ"), payload.getValue().get("groups"));
        assertEquals(0, payload.getValue().get("groupIndex"));
        assertEquals(List.of(), payload.getValue().get("notifiedConsultantIds"));
        verify(fixture.push, never()).sendWithTtl(any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
    }

    @Test
    void liveConsultantsReceiveOnlyTheirGroupQueryAndAreRecordedForDismissal() {
        ObjectId queryId = new ObjectId();
        ObjectId userId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        Document query = new Document("_id", queryId).append("user_id", userId.toHexString())
                .append("used_for", "query").append("consultant_id", null)
                .append("request_form", new Document("concern", "Career?"))
                .append("session_info", new Document("dayKey", "2026-11-17"));
        Document consultant = new Document("_id", consultantId)
                .append("device", new Document("fcmToken", List.of("token-A")));
        Fixture fixture = fixture(query,
                new Document("dailyQueryProps", new Document("groupOrderToSendQuery", List.of("CQ"))
                        .append("maximumPerDayQuery", 2)), List.of(consultant), List.of(),
                List.of(new Document("name", "Test User")));

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        verify(fixture.push).sendWithTtl(eq("cons"), eq("token-A"),
                eq("User raised daily query accept it soon & convert it and generate revenue baby"),
                eq("Name : Test User\nConcern : Career?"), any(), eq(null), eq(false), eq(60));
        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        verify(fixture.outbox).enqueueDelayed(eq("USER_QUERY_DISTRIBUTION:" + queryId + ":1"),
                eq("USER_QUERY_DISTRIBUTION_SHIFT"), payload.capture(), any());
        assertEquals(List.of(consultantId.toHexString()), payload.getValue().get("notifiedConsultantIds"));
    }

    @Test
    void consultantAtDailyQueryCapIsNotNotified() {
        ObjectId queryId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        Document consultant = new Document("_id", consultantId)
                .append("device", new Document("fcmToken", List.of("token-A")));
        Fixture fixture = fixture(new Document("_id", queryId).append("user_id", new ObjectId().toHexString())
                        .append("used_for", "query").append("consultant_id", null)
                        .append("session_info", new Document("dayKey", "2026-11-17")),
                new Document("dailyQueryProps", new Document("groupOrderToSendQuery", List.of("CQ"))
                        .append("maximumPerDayQuery", 1)), List.of(consultant),
                List.of(new Document("_id", consultantId.toHexString()).append("count", 1)), List.of());

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        verify(fixture.push, never()).sendWithTtl(any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        verify(fixture.outbox).enqueueDelayed(any(), eq("USER_QUERY_DISTRIBUTION_SHIFT"),
                payload.capture(), any());
        assertEquals(List.of(), payload.getValue().get("notifiedConsultantIds"));
    }

    @Test
    void resumeUsesFreshOutboxIdsAfterEarlierResumeJobsComplete() {
        ObjectId queryId = new ObjectId();
        MongoTemplate mongo = mock(MongoTemplate.class);
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        PushNotificationService push = mock(PushNotificationService.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        FindIterable<Document> pending = mock(FindIterable.class);
        when(waitlists.find(any(Bson.class))).thenReturn(pending);
        when(pending.projection(any(Bson.class))).thenReturn(pending);
        when(pending.into(anyList())).thenAnswer(invocation -> {
            List<Document> rows = invocation.getArgument(0);
            rows.add(new Document("_id", queryId));
            return rows;
        });
        MongoCollection<Document> outboxRows = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(outboxRows);
        FindIterable<Document> noPending = mock(FindIterable.class);
        when(outboxRows.find(any(Bson.class))).thenReturn(noPending);
        when(noPending.first()).thenReturn(null);

        QuickQueryDistributionService service = new QuickQueryDistributionService(mongo, outbox, push);
        service.resumePendingQueries();
        service.resumePendingQueries();

        ArgumentCaptor<String> ids = ArgumentCaptor.forClass(String.class);
        verify(outbox, org.mockito.Mockito.times(2)).enqueue(ids.capture(), eq("USER_QUERY_CREATED"), any());
        assertEquals(2, ids.getAllValues().size());
        org.junit.jupiter.api.Assertions.assertNotEquals(ids.getAllValues().get(0), ids.getAllValues().get(1));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Fixture fixture(Document query, Document master, List<Document> liveConsultants,
                            List<Document> acceptedCounts, List<Document> users) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        PushNotificationService push = mock(PushNotificationService.class);

        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        FindIterable<Document> queryRows = mock(FindIterable.class);
        when(waitlists.find(any(Bson.class))).thenReturn(queryRows);
        when(queryRows.first()).thenReturn(query);

        DistinctIterable<Object> busy = mock(DistinctIterable.class);
        when(waitlists.distinct(eq("consultant_id"), any(Bson.class), eq(Object.class))).thenReturn(busy);
        when(busy.into(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        AggregateIterable<Document> counts = mock(AggregateIterable.class);
        when(waitlists.aggregate(anyList())).thenReturn(counts);
        doAnswer(invocation -> {
            List target = invocation.getArgument(0);
            target.addAll(acceptedCounts);
            return target;
        }).when(counts).into(any());

        MongoCollection<Document> consultants = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        FindIterable<Document> consultantRows = mock(FindIterable.class);
        when(consultants.find(any(Bson.class))).thenReturn(consultantRows);
        when(consultantRows.projection(any(Bson.class))).thenReturn(consultantRows);
        doAnswer(invocation -> {
            List target = invocation.getArgument(0);
            target.addAll(liveConsultants);
            return target;
        }).when(consultantRows).into(any());

        MongoCollection<Document> masters = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
        FindIterable<Document> masterRows = mock(FindIterable.class);
        when(masters.find(any(Bson.class))).thenReturn(masterRows);
        when(masterRows.projection(any(Bson.class))).thenReturn(masterRows);
        when(masterRows.first()).thenReturn(master);

        MongoCollection<Document> userCollection = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.USERS)).thenReturn(userCollection);
        FindIterable<Document> userRows = mock(FindIterable.class);
        when(userCollection.find(any(Bson.class))).thenReturn(userRows);
        when(userRows.projection(any(Bson.class))).thenReturn(userRows);
        when(userRows.first()).thenReturn(users.isEmpty() ? null : users.get(0));

        return new Fixture(new QuickQueryDistributionService(mongo, outbox, push), outbox, push);
    }

    private CallIntegrationOutboxService.ClaimedJob job(String type, Document payload) {
        return new CallIntegrationOutboxService.ClaimedJob("J", type, payload, 1, List.of(),
                new Document("_id", "J").append("claimToken", "test-token"));
    }

    private record Fixture(QuickQueryDistributionService service, CallIntegrationOutboxService outbox,
                           PushNotificationService push) {}
}
