package com.vedicmeet.appserver.consultant;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsultantCallHistoryAvailabilityTest {
    private final ObjectId actorId = new ObjectId(), userId = new ObjectId();
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-12T23:59:59Z"), ZoneOffset.UTC);
    private final List<Document> history = new ArrayList<>(), calls = new ArrayList<>();
    private ConsultantSessionReadService service;
    private MongoCollection<Document> waitlists, daily;
    private Document master;
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class); waitlists = mock(MongoCollection.class); daily = mock(MongoCollection.class);
        MongoCollection<Document> masters = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
        when(mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS)).thenReturn(daily);
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class); when(waitlists.aggregate(anyList())).thenReturn(aggregate);
        when(aggregate.into(any())).thenAnswer(inv -> { java.util.Collection<Document> rows = inv.getArgument(0); rows.addAll(history); return rows; });
        FindIterable<Document> find = mock(FindIterable.class); when(daily.find(any(Bson.class))).thenReturn(find);
        when(find.into(any())).thenAnswer(inv -> { java.util.Collection<Document> rows = inv.getArgument(0); rows.addAll(calls); return rows; });
        FindIterable<Document> masterFind = mock(FindIterable.class); when(masters.find()).thenReturn(masterFind); when(masterFind.projection(any())).thenReturn(masterFind);
        master = new Document("consultantDailyCallProps", new Document()); when(masterFind.first()).thenReturn(master);
        service = new ConsultantSessionReadService(mongo, mock(ChatServerClient.class), clock);
        history.add(new Document("user_id", userId.toHexString()).append("isUserDeleted", false)
                .append("session_info", new Document("mode", "chat").append("callModeCourier", "EXOTEL")));
    }
    @Test void noCallsKeepsButtonAvailableAndExplicitNullBlockReason() {
        Document row = read(); assertEquals(false, row.get("isCallNowBlocked")); assertTrue(row.containsKey("callNowBlockReason")); assertNull(row.get("callNowBlockReason"));
        assertEquals("call", row.get("session_info", Document.class).get("mode"));
        verify(daily).find(new Document("consultantId", actorId).append("dayKey", "2026-11-12")
                .append("status", new Document("$in", List.of("completed", "initiated"))));
    }
    @Test void dailyCompletedLimitTakesPrecedenceOverUserAndDeletion() {
        master.get("consultantDailyCallProps", Document.class).put("maximumCallsPerDay", 1);
        calls.add(new Document("status", "completed").append("userId", userId)); history.get(0).put("isUserDeleted", true);
        assertEquals("Daily call limit reached", read().get("callNowBlockReason"));
    }
    @Test void recentAttemptBlocksOnlyTheSameUser() {
        calls.add(new Document("status", "initiated").append("userId", userId).append("createdAt", new Date(clock.millis() - 179999)));
        assertEquals("Already called today", read().get("callNowBlockReason"));
    }
    @Test void attemptExactlyThreeMinutesOldNoLongerBlocksHistoryButton() {
        calls.add(new Document("status", "initiated").append("userId", userId).append("createdAt", new Date(clock.millis() - 180000)));
        assertEquals(false, read().get("isCallNowBlocked"));
    }
    @Test void deletedUserIsUnavailableEvenWithoutCalls() {
        history.get(0).put("isUserDeleted", true); assertEquals("User unavailable", read().get("callNowBlockReason"));
    }
    @Test void unassignedQueryIsVisibleOnlyInsideTheTenSecondDistributionWindow() {
        service.waitlistHistory(new Document("_id", actorId), "all", "query");
        ArgumentCaptor<List<? extends Bson>> pipeline = ArgumentCaptor.forClass(List.class); verify(waitlists).aggregate(pipeline.capture());
        Document match = ((Document) pipeline.getValue().get(0)).get("$match", Document.class);
        assertFalse(match.containsKey("consultant_id"));
        List<Document> choices = match.getList("$or", Document.class);
        assertEquals(actorId.toHexString(), choices.get(0).get("consultant_id"));
        assertEquals(Date.from(clock.instant().minusSeconds(10)), choices.get(1).get("createdAt", Document.class).get("$gte"));
    }
    private Document read() { return service.waitlistHistory(new Document("_id", actorId), "all", "private_call").get(0); }
}
