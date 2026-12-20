package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.session.SessionBookingStore;
import com.vedicmeet.appserver.session.QuickQueryDistributionService;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsultantSessionAssignmentServiceTest {

    private MongoCollection<Document> waitlists;
    private MongoCollection<Document> fixed;
    private MongoCollection<Document> consultants;
    private ChatServerClient chat;
    private ConsultantSessionAssignmentService service;
    private Document actor;
    private QuickQueryDistributionService quickQueries;
    private MongoCollection<Document> users;
    private CallIntegrationOutboxService outbox;
    private SessionBookingStore bookings;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        waitlists = mock(MongoCollection.class);
        fixed = mock(MongoCollection.class);
        consultants = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS)).thenReturn(fixed);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        users = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        chat = mock(ChatServerClient.class);
        quickQueries = mock(QuickQueryDistributionService.class);
        outbox = mock(CallIntegrationOutboxService.class);
        bookings = mock(SessionBookingStore.class);
        when(bookings.nextOrderId()).thenReturn("ORD1");
        service = new ConsultantSessionAssignmentService(mongo, chat,
                bookings, outbox,
                mock(MongoTransactionManager.class), quickQueries);
        actor = new Document("_id", new ObjectId()).append("accountName", "Astrologer A");
    }

    @Test
    void fixedSessionAtomicClaimLoserGetsProductionBusinessCode() {
        when(fixed.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(null);

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptFixedSession(actor, new ObjectId().toHexString());

        assertFalse(result.success());
        assertEquals("SESSION_ALREADY_ACCEPTED_BY_ANOTHER_CONSULTANT", result.code());
        verifyNoInteractions(chat);
    }

    @Test
    void alreadyOwnedQueryIsIdempotentForSameConsultant() {
        Document query = new Document("_id", new ObjectId()).append("used_for", "query")
                .append("status", "completed").append("consultant_id", actor.getObjectId("_id").toHexString())
                .append("threadId", "thread");
        find(waitlists, query);

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptQuery(actor, query.getObjectId("_id").toHexString());

        assertTrue(result.success());
        assertEquals("ALREADY_ACCEPTED_BY_YOU", result.code());
        verifyNoInteractions(chat);
    }

    @Test
    void alreadyOwnedQueryReturnsTheOtherConsultantName() {
        ObjectId otherId = new ObjectId();
        Document query = new Document("_id", new ObjectId()).append("used_for", "query")
                .append("status", "completed").append("consultant_id", otherId.toHexString());
        find(waitlists, query);
        find(consultants, new Document("_id", otherId).append("accountName", "Astrologer B"));

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptQuery(actor, query.getObjectId("_id").toHexString());

        assertFalse(result.success());
        assertEquals("ALREADY_ACCEPTED_BY_OTHER", result.code());
        assertTrue(result.message().contains("Astrologer B"));
        verifyNoInteractions(chat);
    }

    @Test
    void acceptQueryRejectsConsultantAtDailyLimitBeforeClaiming() {
        Document query = new Document("_id", new ObjectId()).append("used_for", "query")
                .append("status", "completed").append("session_info", new Document("dayKey", "2026-11-17"));
        find(waitlists, query);
        when(quickQueries.maximumPerDayQuery("2026-11-17")).thenReturn(1);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(1L);

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptQuery(actor, query.getObjectId("_id").toHexString());

        assertFalse(result.success());
        assertEquals("DAILY_QUERY_LIMIT_REACHED", result.code());
        assertEquals("You have reached your daily limit for queries.", result.message());
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class));
        verifyNoInteractions(chat);
    }

    @Test
    void overQuotaDispatchWaivesTheDailyCapAndAGreetingFailureIsNotFatal() {
        ObjectId userId = new ObjectId();
        Document query = new Document("_id", new ObjectId()).append("used_for", "query")
                .append("status", "completed").append("user_id", userId.toHexString())
                .append("request_form", new Document("concern", "Career?"))
                .append("session_info", new Document("dayKey", "2026-11-17").append("isOverQuotaAllowed", true));
        find(waitlists, query);
        find(users, new Document("_id", userId).append("name", "Test User"));
        Document claimed = new Document(query).append("consultant_id", actor.getObjectId("_id").toHexString());
        Document completed = new Document(claimed).append("threadId", "T1").append("orderId", "ORD1");
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(claimed, completed);
        when(chat.createThreadForQuery(any())).thenReturn(Map.of("success", true, "data", "T1"));
        when(chat.sendMessageUsingRestApi(any())).thenThrow(new RuntimeException("CHAT_SERVER_CALL_FAILED"));

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptQuery(actor, query.getObjectId("_id").toHexString());

        assertTrue(result.success());
        assertEquals("Query accepted.", result.message());
        verify(waitlists, never()).countDocuments(any(Bson.class));
        verify(quickQueries).cancelDistribution(query.getObjectId("_id").toHexString(),
                actor.getObjectId("_id").toHexString());
        verify(outbox).enqueue(eq("CONSULTANT_QUERY_ACCEPTED:" + query.getObjectId("_id").toHexString()),
                eq("CONSULTANT_QUERY_ACCEPTED"), any(Document.class));
    }

    @Test
    void missingQueryUserFailsBeforeAnyClaim() {
        Document query = new Document("_id", new ObjectId()).append("used_for", "query")
                .append("status", "completed").append("user_id", new ObjectId().toHexString())
                .append("session_info", new Document("isOverQuotaAllowed", true));
        find(waitlists, query);
        find(users, null);

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptQuery(actor, query.getObjectId("_id").toHexString());

        assertFalse(result.success());
        assertEquals("Query user account not found.", result.message());
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class));
    }

    @Test
    void threadCreationFailureRollsTheClaimBackWithAnAuditLogAndReturnsThreadCreateFailed() {
        ObjectId userId = new ObjectId();
        Document query = new Document("_id", new ObjectId()).append("used_for", "query")
                .append("status", "completed").append("user_id", userId.toHexString())
                .append("session_info", new Document("isOverQuotaAllowed", true));
        find(waitlists, query);
        find(users, new Document("_id", userId).append("name", "Test User"));
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document(query).append("consultant_id", actor.getObjectId("_id").toHexString()));
        when(chat.createThreadForQuery(any())).thenThrow(new RuntimeException("CHAT_SERVER_CALL_FAILED"));

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptQuery(actor, query.getObjectId("_id").toHexString());

        assertFalse(result.success());
        assertEquals("THREAD_CREATE_FAILED", result.code());
        assertEquals("Failed to create chat thread.", result.message());
        verify(chat, times(2)).createThreadForQuery(any());
        verify(waitlists).updateOne(any(Bson.class), argThat((Bson update) -> update instanceof Document d
                && d.toJson().contains("query thread creation failed - claim rolled back")
                && d.toJson().contains("\"consultant_id\": null")));
        verifyNoInteractions(outbox);
    }

    @Test
    void ownerRepeatingAnAcceptWithoutAThreadGetsTheThreadRepaired() {
        ObjectId userId = new ObjectId();
        String consultantId = actor.getObjectId("_id").toHexString();
        Document query = new Document("_id", new ObjectId()).append("used_for", "query")
                .append("status", "completed").append("consultant_id", consultantId)
                .append("user_id", userId.toHexString()).append("threadId", null)
                .append("javaMigrationClaim", new Document("token", "t")
                        .append("claimedAt", new java.util.Date(System.currentTimeMillis() - 120_000)));
        find(waitlists, query);
        find(users, new Document("_id", userId).append("name", "Test User"));
        Document attached = new Document(query).append("threadId", "T9").append("orderId", "ORD1");
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(attached);
        when(chat.createThreadForQuery(any())).thenReturn(Map.of("success", true, "data", "T9"));
        when(chat.sendMessageUsingRestApi(any())).thenReturn(Map.of("success", true));

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptQuery(actor, query.getObjectId("_id").toHexString());

        assertTrue(result.success());
        assertEquals("ALREADY_ACCEPTED_BY_YOU", result.code());
        assertEquals("T9", ((Document) ((Document) result.data()).get("waitlist")).getString("threadId"));
        verify(outbox).enqueue(eq("CONSULTANT_QUERY_ACCEPTED:" + query.getObjectId("_id").toHexString()),
                eq("CONSULTANT_QUERY_ACCEPTED"), any(Document.class));
    }

    @Test
    void ownerRepeatingWhileTheFirstAcceptIsStillRunningDoesNotCreateASecondThread() {
        String consultantId = actor.getObjectId("_id").toHexString();
        Document query = new Document("_id", new ObjectId()).append("used_for", "query")
                .append("status", "completed").append("consultant_id", consultantId).append("threadId", null)
                .append("javaMigrationClaim", new Document("token", "t").append("claimedAt", new java.util.Date()));
        find(waitlists, query);

        ConsultantSessionAssignmentService.AssignmentResult result =
                service.acceptQuery(actor, query.getObjectId("_id").toHexString());

        assertFalse(result.success());
        verifyNoInteractions(chat);
    }

    @Test
    void overQuotaFlagIsReadFromSessionInfoOrFromLaterCycleLogs() {
        assertTrue(ConsultantSessionAssignmentService.overQuotaAllowed(
                new Document("session_info", new Document("isOverQuotaAllowed", true))));
        assertTrue(ConsultantSessionAssignmentService.overQuotaAllowed(new Document("logs",
                java.util.List.of(new Document("callStatus", "x").append("cycle", 2)))));
        assertTrue(ConsultantSessionAssignmentService.overQuotaAllowed(new Document("logs",
                java.util.List.of(new Document("callStatus", "all groups exhausted, retrying distribution cycle")))));
        assertFalse(ConsultantSessionAssignmentService.overQuotaAllowed(new Document("logs",
                java.util.List.of(new Document("callStatus", "x").append("cycle", 1)))));
    }

    @SuppressWarnings("unchecked")
    private void find(MongoCollection<Document> collection, Document value) {
        FindIterable<Document> iterable = mock(FindIterable.class);
        when(iterable.first()).thenReturn(value);
        when(collection.find(any(Bson.class))).thenReturn(iterable);
    }
}
