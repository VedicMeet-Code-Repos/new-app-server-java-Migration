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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuickQueryDistributionServiceTest {

    private static final String DAY = "2026-11-17";

    @Test
    void dailyPropertiesNormalizeGroupOrderAndNeverIncludeNq() {
        var properties = QuickQueryDistributionService.parseDailyProperties(new Document("dailyQueryProps",
                new Document("groupOrderToSendQuery", List.of(" bq ", "CQ", "BQ", "NQ", "bad", 10))
                        .append("maximumPerDayQuery", 8)));
        assertEquals(List.of("BQ", "CQ"), properties.groups());
        assertEquals(8, properties.maximumPerDayQuery());

        var defaults = QuickQueryDistributionService.parseDailyProperties(new Document());
        assertEquals(List.of("CQ", "BQ", "AQ"), defaults.groups());
        assertEquals(5, defaults.maximumPerDayQuery());
    }

    @Test
    void circularOrderStartsAfterTheCursorAndWraps() {
        var a = new QuickQueryDistributionService.Candidate(new Document(), "a", 0);
        var b = new QuickQueryDistributionService.Candidate(new Document(), "b", 0);
        var c = new QuickQueryDistributionService.Candidate(new Document(), "c", 0);
        assertEquals(List.of("a", "b", "c"), ids(QuickQueryDistributionService.circularAfterCursor(List.of(a, b, c), null)));
        assertEquals(List.of("c", "a", "b"), ids(QuickQueryDistributionService.circularAfterCursor(List.of(a, b, c), "b")));
        assertEquals(List.of("a", "b", "c"), ids(QuickQueryDistributionService.circularAfterCursor(List.of(a, b, c), "c")));
        assertEquals(List.of(), QuickQueryDistributionService.circularAfterCursor(List.of(), "a"));
    }

    @Test
    void noEligibleConsultantLogsExhaustionAndSchedulesNextCycleAfterTwentySeconds() {
        ObjectId queryId = new ObjectId();
        Fixture fixture = fixture(query(queryId, "Career?"), master(List.of("BQ", "CQ"), 3), Map.of(), List.of(), List.of());

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        ArgumentCaptor<Date> due = ArgumentCaptor.forClass(Date.class);
        verify(fixture.outbox).enqueueDelayed(org.mockito.ArgumentMatchers.startsWith("USER_QUERY_DISTRIBUTION:" + queryId + ":"),
                eq("USER_QUERY_DISTRIBUTION_SHIFT"), payload.capture(), due.capture());
        assertEquals(DAY, payload.getValue().getString("dayKey"));
        assertEquals(2, payload.getValue().get("cycleCount"));
        assertEquals(List.of(), payload.getValue().get("triedConsultantIdsInGroup"));
        assertEquals(null, payload.getValue().get("currentConsultantId"));
        long delayMs = due.getValue().getTime() - System.currentTimeMillis();
        assertTrue(delayMs > 15_000 && delayMs <= 20_500, "delay " + delayMs);
        assertTrue(fixture.logs().contains("query distribution started"));
        assertTrue(fixture.logs().contains("all groups exhausted, retrying distribution cycle"));
        verify(fixture.push, never()).sendWithTtl(any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
    }

    @Test
    void watchdogOriginIsLoggedAsRecoveredByWatchdog() {
        ObjectId queryId = new ObjectId();
        Fixture fixture = fixture(query(queryId, "Career?"), master(List.of("CQ"), 3), Map.of(), List.of(), List.of());

        fixture.service.start(job("USER_QUERY_CREATED",
                new Document("waitlistId", queryId.toHexString()).append("origin", "watchdog")));

        assertTrue(fixture.logs().contains("query distribution recovered by watchdog"));
    }

    @Test
    void oneConsultantAtATimeGetsADataOnlyIncomingQueryPushWithTwentySecondTtl() {
        ObjectId queryId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        Document consultant = consultant(consultantId, "Astro A", "token-A", "voip-A");
        Fixture fixture = fixture(query(queryId, "Career?"), master(List.of("CQ"), 2),
                Map.of("CQ", List.of(consultant)), List.of(), List.of(new Document("name", "Test User")
                        .append("profileImage", "img.png")));

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        ArgumentCaptor<Map<String, Object>> data = ArgumentCaptor.forClass(Map.class);
        verify(fixture.push).sendWithTtl(eq("cons"), eq("token-A"), eq("New Daily Query"),
                eq("Test User: Career?"), data.capture(), isNull(), eq(false), eq(20));
        assertEquals("incoming_query", data.getValue().get("type"));
        assertEquals(queryId.toHexString(), data.getValue().get("queryId"));
        assertEquals(consultantId.toHexString(), data.getValue().get("consultantId"));
        assertEquals("Test User", data.getValue().get("userName"));
        assertEquals("img.png", data.getValue().get("userImage"));
        assertEquals("Career?", data.getValue().get("concern"));
        assertEquals("20", data.getValue().get("ttl"));
        assertEquals("ringtone", data.getValue().get("ringtone"));
        ArgumentCaptor<Map<String, Object>> voip = ArgumentCaptor.forClass(Map.class);
        verify(fixture.push).sendVoip(eq("voip-A"), eq("cons"), voip.capture());
        assertEquals("incoming_query", voip.getValue().get("type"));
        assertEquals("Test User (Quick Query)", voip.getValue().get("callerName"));
        assertEquals("chat", voip.getValue().get("callMode"));

        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        verify(fixture.outbox).enqueueDelayed(any(), eq("USER_QUERY_DISTRIBUTION_SHIFT"), payload.capture(), any());
        assertEquals(consultantId.toHexString(), payload.getValue().get("currentConsultantId"));
        assertEquals("Astro A", payload.getValue().get("currentConsultantName"));
        assertEquals("CQ", payload.getValue().get("currentGroupName"));
        assertEquals(List.of(consultantId.toHexString()), payload.getValue().get("triedConsultantIdsInGroup"));
        assertEquals(1, payload.getValue().get("cycleCount"));
        verify(fixture.values).set(eq("query_dist_cursor:" + DAY + ":CQ"), eq(consultantId.toHexString()), eq(Duration.ofDays(2)));
        verify(fixture.values).setIfAbsent(eq("query_dist_ringing:" + consultantId.toHexString()),
                eq(queryId.toHexString()), eq(Duration.ofSeconds(22)));
        assertTrue(fixture.logs().contains("query dispatched to consultant"));
    }

    @Test
    void failedNotificationMovesOnWithoutPenalizingTheConsultant() {
        ObjectId queryId = new ObjectId();
        ObjectId consultantId = new ObjectId("000000000000000000000001");
        ObjectId nextConsultantId = new ObjectId("000000000000000000000002");
        Fixture fixture = fixture(query(queryId, "Career?"), master(List.of("CQ"), 2),
                Map.of("CQ", List.of(consultant(consultantId, "Astro A", "token-A", null),
                        consultant(nextConsultantId, "Astro B", "token-B", null))),
                List.of(), List.of());
        when(fixture.push.sendWithTtl(any(), eq("token-A"), any(), any(), any(), isNull(), anyBoolean(), anyInt()))
                .thenReturn(false);

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        ArgumentCaptor<Date> due = ArgumentCaptor.forClass(Date.class);
        verify(fixture.outbox).enqueueDelayed(any(), eq("USER_QUERY_DISTRIBUTION_SHIFT"), payload.capture(), due.capture());
        assertEquals(null, payload.getValue().get("currentConsultantId"));
        assertEquals(List.of(consultantId.toHexString()), payload.getValue().get("triedConsultantIdsInGroup"));
        assertTrue(due.getValue().getTime() - System.currentTimeMillis() <= 4_500);
        assertTrue(fixture.logs().contains("query notification delivery failed"));
        verify(fixture.redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                eq(List.of("query_dist_ringing:" + consultantId.toHexString())), eq(queryId.toHexString()));

        fixture.service.shift(job("USER_QUERY_DISTRIBUTION_SHIFT", payload.getValue()));

        verify(fixture.push).sendWithTtl(eq("cons"), eq("token-B"), any(), any(), any(), isNull(), eq(false), eq(20));
        verify(fixture.values, never()).increment(any(String.class));
    }

    @Test
    void acceptedVoipStillGivesConsultantTheFullAnswerWindowWhenFcmFails() {
        ObjectId queryId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        Fixture fixture = fixture(query(queryId, "Career?"), master(List.of("CQ"), 2),
                Map.of("CQ", List.of(consultant(consultantId, "Astro A", "token-A", "voip-A"))),
                List.of(), List.of());
        when(fixture.push.sendWithTtl(any(), any(), any(), any(), any(), isNull(), anyBoolean(), anyInt()))
                .thenReturn(false);
        when(fixture.push.sendVoip(eq("voip-A"), eq("cons"), any())).thenReturn(true);

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        ArgumentCaptor<Date> due = ArgumentCaptor.forClass(Date.class);
        verify(fixture.outbox).enqueueDelayed(any(), eq("USER_QUERY_DISTRIBUTION_SHIFT"), payload.capture(), due.capture());
        assertEquals(consultantId.toHexString(), payload.getValue().get("currentConsultantId"));
        assertTrue(due.getValue().getTime() - System.currentTimeMillis() > 15_000);
    }

    @Test
    void consultantAtTheDailyCapIsSkippedOnCycleOneButUsedOnceOverQuotaIsAllowed() {
        ObjectId queryId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        Document consultant = consultant(consultantId, "Astro A", "token-A", null);
        List<Document> counts = List.of(new Document("_id", consultantId.toHexString()).append("count", 1));
        Fixture first = fixture(query(queryId, "Career?"), master(List.of("CQ"), 1),
                Map.of("CQ", List.of(consultant)), counts, List.of());
        first.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));
        verify(first.push, never()).sendWithTtl(any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());

        Fixture second = fixture(query(queryId, "Career?"), master(List.of("CQ"), 1),
                Map.of("CQ", List.of(consultant)), counts, List.of());
        second.service.shift(job("USER_QUERY_DISTRIBUTION_SHIFT", new Document("waitlistId", queryId.toHexString())
                .append("dayKey", DAY).append("cycleCount", 2).append("triedConsultantIdsInGroup", List.of())));

        verify(second.push).sendWithTtl(eq("cons"), eq("token-A"), any(), any(), any(), isNull(), eq(false), eq(20));
        verify(second.waitlists).updateOne(any(Bson.class), org.mockito.ArgumentMatchers.argThat((Bson update) ->
                update instanceof Document d && d.toJson().contains("session_info.isOverQuotaAllowed")));
    }

    @Test
    void lowestAcceptedCountTierIsServedAcrossGroupsBeforeAnyoneGetsASecondQuery() {
        ObjectId queryId = new ObjectId();
        ObjectId cqBusy = new ObjectId();
        ObjectId bqFresh = new ObjectId();
        Fixture fixture = fixture(query(queryId, "Career?"), master(List.of("CQ", "BQ"), 3),
                Map.of("CQ", List.of(consultant(cqBusy, "CQ one", "token-cq", null)),
                        "BQ", List.of(consultant(bqFresh, "BQ one", "token-bq", null))),
                List.of(new Document("_id", cqBusy.toHexString()).append("count", 2)), List.of());

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        verify(fixture.push).sendWithTtl(eq("cons"), eq("token-bq"), any(), any(), any(), isNull(), eq(false), eq(20));
        verify(fixture.push, never()).sendWithTtl(any(), eq("token-cq"), any(), any(), any(), any(), anyBoolean(), anyInt());
    }

    @Test
    void consultantsRingingACallOrAnotherQueryAreSkippedAndTheRetryUsesTheShortDelay() {
        ObjectId queryId = new ObjectId();
        ObjectId onCall = new ObjectId();
        ObjectId onQuery = new ObjectId();
        Fixture fixture = fixture(query(queryId, "Career?"), master(List.of("CQ"), 3),
                Map.of("CQ", List.of(consultant(onCall, "A", "token-a", null), consultant(onQuery, "B", "token-b", null))),
                List.of(), List.of());
        when(fixture.values.get("consultant_ringing_call:" + onCall.toHexString())).thenReturn("room-1");
        when(fixture.values.setIfAbsent(eq("query_dist_ringing:" + onQuery.toHexString()), any(), any(Duration.class)))
                .thenReturn(false);
        when(fixture.values.get("query_dist_ringing:" + onQuery.toHexString())).thenReturn(new ObjectId().toHexString());

        fixture.service.start(job("USER_QUERY_CREATED", new Document("waitlistId", queryId.toHexString())));

        verify(fixture.push, never()).sendWithTtl(any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt());
        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        ArgumentCaptor<Date> due = ArgumentCaptor.forClass(Date.class);
        verify(fixture.outbox).enqueueDelayed(any(), eq("USER_QUERY_DISTRIBUTION_SHIFT"), payload.capture(), due.capture());
        assertEquals(1, payload.getValue().get("cycleCount"));
        long delayMs = due.getValue().getTime() - System.currentTimeMillis();
        assertTrue(delayMs > 2_000 && delayMs <= 4_500, "delay " + delayMs);
        assertTrue(!fixture.logs().contains("all groups exhausted, retrying distribution cycle"));
    }

    @Test
    void timedOutConsultantIsLoggedDismissedNudgedAndTheNextOneIsTried() {
        ObjectId queryId = new ObjectId();
        ObjectId missed = new ObjectId();
        ObjectId next = new ObjectId();
        Fixture fixture = fixture(query(queryId, "Career?"), master(List.of("CQ"), 3),
                Map.of("CQ", List.of(consultant(missed, "Missed", "token-m", null), consultant(next, "Next", "token-n", null))),
                List.of(), List.of());
        when(fixture.values.increment("query_miss_count:" + DAY + ":" + missed.toHexString())).thenReturn(1L);

        fixture.service.shift(job("USER_QUERY_DISTRIBUTION_SHIFT", new Document("waitlistId", queryId.toHexString())
                .append("dayKey", DAY).append("currentConsultantId", missed.toHexString())
                .append("currentConsultantName", "Missed").append("currentGroupName", "CQ")
                .append("cycleCount", 1).append("triedConsultantIdsInGroup", List.of(missed.toHexString()))));

        assertTrue(fixture.logs().contains("consultant missed/timed out"));
        verify(fixture.push).send(eq("cons"), eq("token-m"), eq("Query Shifted"),
                eq("The query has been shifted to the next consultant."),
                eq(Map.of("type", "query_dismiss", "queryId", queryId.toHexString(), "acceptedByConsultantId", "shifted")),
                isNull(), eq(false), eq(Map.of()));
        verify(fixture.push).send(eq("cons"), eq("token-m"), eq("Please try to accept"),
                eq("You missed an incoming query. Please try to accept upcoming queries."),
                isNull(), isNull(), eq(true), eq(Map.of()));
        verify(fixture.redis).expire("query_miss_count:" + DAY + ":" + missed.toHexString(), Duration.ofDays(2));
        verify(fixture.redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                eq(List.of("query_dist_ringing:" + missed.toHexString())), eq(queryId.toHexString()));
        verify(fixture.push).sendWithTtl(eq("cons"), eq("token-n"), any(), any(), any(), isNull(), eq(false), eq(20));
        verify(fixture.push, never()).sendWithTtl(any(), eq("token-m"), any(), any(), any(), any(), anyBoolean(), anyInt());
    }

    @Test
    void shiftOfAnAlreadyClaimedQueryOnlyReleasesTheLockAndCancels() {
        ObjectId queryId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        Document claimed = query(queryId, "Career?").append("consultant_id", consultantId.toHexString());
        Fixture fixture = fixture(claimed, master(List.of("CQ"), 3), Map.of(), List.of(), List.of());

        fixture.service.shift(job("USER_QUERY_DISTRIBUTION_SHIFT", new Document("waitlistId", queryId.toHexString())
                .append("currentConsultantId", consultantId.toHexString())));

        verify(fixture.redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                eq(List.of("query_dist_ringing:" + consultantId.toHexString())), eq(queryId.toHexString()));
        verify(fixture.outbox, never()).enqueueDelayed(any(), any(), any(), any());
        verify(fixture.push, never()).send(any(), any(), any(), any(), any(), any(), anyBoolean(), any());
        verify(fixture.outboxRows).updateMany(any(Bson.class), any(Bson.class));
    }

    @Test
    void cancelDistributionReleasesTheAcceptingConsultantsLockAndPendingShift() {
        ObjectId queryId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        Fixture fixture = fixture(query(queryId, "x"), master(List.of("CQ"), 3), Map.of(), List.of(), List.of());

        fixture.service.cancelDistribution(queryId.toHexString(), consultantId.toHexString());

        verify(fixture.redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                eq(List.of("query_dist_ringing:" + consultantId.toHexString())), eq(queryId.toHexString()));
        verify(fixture.outboxRows).updateMany(any(Bson.class), org.mockito.ArgumentMatchers.argThat((Bson update) ->
                update instanceof Document d && d.toJson().contains("CANCELLED")));
        verify(fixture.redis).delete("query_dist_active_job:" + queryId.toHexString());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void resumeUsesFreshOutboxIdsAndTagsThemAsWatchdogRecovery() {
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
        ArgumentCaptor<Document> payloads = ArgumentCaptor.forClass(Document.class);
        verify(outbox, org.mockito.Mockito.times(2)).enqueue(ids.capture(), eq("USER_QUERY_CREATED"), payloads.capture());
        org.junit.jupiter.api.Assertions.assertNotEquals(ids.getAllValues().get(0), ids.getAllValues().get(1));
        assertEquals("watchdog", payloads.getValue().getString("origin"));
    }

    // ---------------------------------------------------------------- fixture

    private static List<String> ids(List<QuickQueryDistributionService.Candidate> candidates) {
        return candidates.stream().map(QuickQueryDistributionService.Candidate::id).toList();
    }

    private static Document query(ObjectId id, String concern) {
        return new Document("_id", id).append("user_id", new ObjectId().toHexString())
                .append("used_for", "query").append("consultant_id", null)
                .append("request_form", new Document("concern", concern))
                .append("session_info", new Document("dayKey", DAY));
    }

    private static Document master(List<String> groups, int maximum) {
        return new Document("dailyQueryProps", new Document("groupOrderToSendQuery", groups)
                .append("maximumPerDayQuery", maximum));
    }

    private static Document consultant(ObjectId id, String name, String fcm, String voip) {
        Document device = new Document("fcmToken", List.of(fcm));
        if (voip != null) device.append("voipToken", voip);
        return new Document("_id", id).append("accountName", name).append("device", device);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Fixture fixture(Document query, Document master, Map<String, List<Document>> byGroup,
                            List<Document> acceptedCounts, List<Document> users) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        PushNotificationService push = mock(PushNotificationService.class);
        when(push.sendWithTtl(any(), any(), any(), any(), any(), isNull(), anyBoolean(), anyInt())).thenReturn(true);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(any(), any(), any(Duration.class))).thenReturn(true);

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

        List<Document> everyone = new ArrayList<>();
        byGroup.values().forEach(everyone::addAll);
        MongoCollection<Document> consultants = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(consultants.find(any(Bson.class))).thenAnswer(invocation -> {
            Document filter = (Document) invocation.getArgument(0);
            FindIterable<Document> rows = mock(FindIterable.class);
            when(rows.projection(any(Bson.class))).thenReturn(rows);
            List<Document> matched;
            if (filter.containsKey("extras.sub_group")) {
                matched = byGroup.getOrDefault(filter.getString("extras.sub_group"), List.of());
            } else {
                matched = everyone;
            }
            doAnswer(call -> {
                List target = call.getArgument(0);
                target.addAll(matched);
                return target;
            }).when(rows).into(any());
            Object idFilter = filter.get("_id");
            Document first = matched.stream().filter(row -> idFilter instanceof ObjectId oid && oid.equals(row.get("_id")))
                    .findFirst().orElse(matched.isEmpty() ? null : matched.get(0));
            when(rows.first()).thenReturn(first);
            return rows;
        });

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

        MongoCollection<Document> outboxRows = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(outboxRows);

        return new Fixture(new QuickQueryDistributionService(mongo, outbox, push, redis), outbox, push, redis,
                values, waitlists, outboxRows);
    }

    private CallIntegrationOutboxService.ClaimedJob job(String type, Document payload) {
        return new CallIntegrationOutboxService.ClaimedJob("J", type, payload, 1, List.of(),
                new Document("_id", "J").append("claimToken", "test-token"));
    }

    private record Fixture(QuickQueryDistributionService service, CallIntegrationOutboxService outbox,
                           PushNotificationService push, StringRedisTemplate redis,
                           ValueOperations<String, String> values, MongoCollection<Document> waitlists,
                           MongoCollection<Document> outboxRows) {
        /** callStatus values written to waitlist.logs through $push updates. */
        String logs() {
            ArgumentCaptor<Bson> updates = ArgumentCaptor.forClass(Bson.class);
            verify(waitlists, org.mockito.Mockito.atLeast(0)).updateOne(any(Bson.class), updates.capture());
            StringBuilder out = new StringBuilder();
            for (Bson update : updates.getAllValues()) {
                if (update instanceof Document d && d.get("$push") instanceof Document push
                        && push.get("logs") instanceof Document entry) {
                    out.append(entry.getString("callStatus")).append('|');
                }
            }
            return out.toString();
        }
    }
}
