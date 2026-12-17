package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsultantDirectCallStoreTest {
    private MongoCollection<Document> calls, claims;
    private FindIterable<Document> find;
    private ConsultantDirectCallStore store;
    private final ObjectId consultant = new ObjectId(), user = new ObjectId(), waitlist = new ObjectId();
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class); calls = mock(MongoCollection.class); claims = mock(MongoCollection.class);
        find = mock(FindIterable.class); when(calls.find(any(Bson.class))).thenReturn(find);
        when(mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS)).thenReturn(calls);
        when(mongo.getCollection(Collections.JAVA_DIRECT_CALL_CLAIMS)).thenReturn(claims);
        store = new ConsultantDirectCallStore(mongo);
    }
    @Test void reservationWritesSharedFenceBeforeCountsAndInsert() {
        Document record = store.reserve(consultant, user, waitlist, "2026-11-12", 5, 1, new Date());
        var ordered = inOrder(claims, calls);
        ordered.verify(claims).updateOne(any(Bson.class), any(Bson.class), any(com.mongodb.client.model.UpdateOptions.class));
        Document completed = new Document("consultantId", consultant).append("dayKey", "2026-11-12").append("status", "completed");
        ordered.verify(calls).countDocuments(completed);
        ordered.verify(calls).countDocuments(new Document(completed).append("userId", user));
        ordered.verify(calls).find(any(Bson.class)); ordered.verify(calls).insertOne(record);
        assertEquals("java", record.get("owner")); assertEquals("initiated", record.get("status"));
        assertEquals(consultant, record.get("consultantId")); assertEquals(user, record.get("userId"));
    }
    @Test void dailyCompletedLimitRejectsWithoutCreatingAnAttempt() {
        when(calls.countDocuments(any(Bson.class))).thenReturn(5L);
        assertEquals("You have reached the daily maximum limit of 5 calls.", assertThrows(IllegalArgumentException.class,
                () -> store.reserve(consultant, user, waitlist, "2026-11-12", 5, 1, new Date())).getMessage());
        verify(calls, never()).insertOne(any(Document.class));
    }
    @Test void perUserCompletedLimitRejectsWithoutCreatingAnAttempt() {
        when(calls.countDocuments(any(Bson.class))).thenReturn(0L, 1L);
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> store.reserve(consultant, user, waitlist, "2026-11-12", 5, 1, new Date())).getMessage().contains("with this user today"));
        verify(calls, never()).insertOne(any(Document.class));
    }
    @Test void threeMinuteDuplicateWindowIsInclusiveAndActorScoped() {
        when(find.first()).thenReturn(new Document("_id", new ObjectId()));
        Date now = new Date(1_000_000);
        assertThrows(IllegalArgumentException.class, () -> store.reserve(consultant, user, waitlist, "2026-11-12", 5, 1, now));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class); verify(calls).find(filter.capture());
        Document query = (Document) filter.getValue();
        assertEquals(consultant, query.get("consultantId")); assertEquals(user, query.get("userId"));
        assertEquals(new Date(820000), query.get("createdAt", Document.class).get("$gte"));
    }
    @Test void unknownProviderOutcomeDoesNotMarkTheAttemptFailed() {
        store.submissionFailure(waitlist, true);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class); verify(calls).updateOne(any(Bson.class), update.capture());
        Document fields = ((Document) update.getValue()).get("$set", Document.class);
        assertFalse(fields.containsKey("status")); assertEquals("UNKNOWN", fields.get("metadata.submissionOutcome"));
    }
}
