package com.vedicmeet.appserver.realtime;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.discovery.TimerReadService;
import com.vedicmeet.appserver.security.Role;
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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Node PostSessionChatService.validateAndRecordMessage (production 554e0d9) through can_send_message. */
class PostSessionChatClaimTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private final ObjectId waitlistId = new ObjectId();
    private final ObjectId userOid = new ObjectId();
    private final ObjectId consOid = new ObjectId();
    private final String user = userOid.toHexString();
    private final String cons = consOid.toHexString();

    private MongoCollection<Document> waitlists;
    private MongoCollection<Document> stats;
    private MongoCollection<Document> consultants;
    private CallIntegrationOutboxService outbox;
    private MongoAppSocketSessionStore store;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        waitlists = mock(MongoCollection.class);
        stats = mock(MongoCollection.class);
        consultants = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.USER_CONSULTANT_STATS)).thenReturn(stats);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        outbox = mock(CallIntegrationOutboxService.class);
        store = new MongoAppSocketSessionStore(mongo, mock(TimerReadService.class),
                mock(AppConstants.class), outbox);
        found(consultants, new Document("_id", consOid).append("accountName", "Acharya"));
        found(stats, null); // no relationship row yet -> tier "none"
    }

    @SuppressWarnings("unchecked")
    private static void found(MongoCollection<Document> collection, Document result) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(collection.find(any(Bson.class))).thenReturn(find);
        when(find.projection(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(result);
    }

    private Document completedSession(Document sessionInfo) {
        return new Document("_id", waitlistId).append("user_id", user).append("consultant_id", cons)
                .append("used_for", "private_call").append("status", "completed").append("threadId", "T1")
                .append("request_form", new Document("firstName", "Asha"))
                .append("timeLap", new Document("endTime", Date.from(NOW.minusSeconds(600))))
                .append("session_info", sessionInfo);
    }

    private void claimedWith(Document after) {
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(after);
    }

    @Test
    void newTierConsultantMessageIsCountedAtomicallyAndPushedToTheUser() {
        Document row = completedSession(new Document("messageLimit", 3));
        found(waitlists, row);
        claimedWith(row);

        var claim = store.claimWaitlistMessage(waitlistId.toHexString(), Role.CONSULTANT, cons, "hello", NOW);

        assertNotNull(claim.source());
        assertEquals(2, claim.remaining());
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).findOneAndUpdate(filter.capture(), update.capture(), any(FindOneAndUpdateOptions.class));
        Document f = (Document) filter.getValue();
        assertEquals(cons, f.get("consultant_id"));
        assertEquals(List.of(new Document("session_info.postSessionChat.consultantSent", new Document("$lt", 3)),
                new Document("session_info.postSessionChat.consultantSent", new Document("$exists", false))),
                f.get("$or"));
        Document inc = (Document) ((Document) update.getValue()).get("$inc");
        assertEquals(1, inc.get("session_info.postSessionChat.consultantSent"));
        assertEquals(-1, inc.get("session_info.messageLimit"));

        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        verify(outbox).enqueue(eq("APP_PUSH:POST_CHAT:" + waitlistId.toHexString() + ":s:consultantSent:1"),
                eq("APP_PUSH_NOTIFICATION"), payload.capture());
        assertEquals("user", payload.getValue().get("targetType"));
        assertEquals("Vedic Meet", payload.getValue().get("title"));
        assertEquals("Acharya : hello", payload.getValue().get("body"));
    }

    @Test
    void newTierRejectsAUserMessageWithNodesReason() {
        found(waitlists, completedSession(new Document()));

        var claim = store.claimWaitlistMessage(waitlistId.toHexString(), Role.USER, user, "hi", NOW);

        assertNull(claim.source());
        assertEquals("Only consultant can send post-session messages in this tier", claim.rejection());
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class));
        verifyNoInteractions(outbox);
    }

    @Test
    void repeatTierUserMessageReachesTheConsultantAsAChatMessagePush() {
        Document row = completedSession(new Document("postSessionChat", new Document("userSent", 1)));
        found(waitlists, row);
        found(stats, new Document("tier", "repeat"));
        claimedWith(row);

        var claim = store.claimWaitlistMessage(waitlistId.toHexString(), Role.USER, user, "namaste", NOW);

        assertEquals(2, claim.remaining()); // 4 - 1 sent - this one
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).findOneAndUpdate(any(Bson.class), update.capture(), any(FindOneAndUpdateOptions.class));
        Document inc = (Document) ((Document) update.getValue()).get("$inc");
        assertEquals(Map.of("session_info.postSessionChat.userSent", 1), Map.copyOf(inc));

        ArgumentCaptor<Document> payload = ArgumentCaptor.forClass(Document.class);
        verify(outbox).enqueue(eq("APP_PUSH:POST_CHAT:" + waitlistId.toHexString() + ":s:userSent:2"),
                eq("APP_PUSH_NOTIFICATION"), payload.capture());
        assertEquals("cons", payload.getValue().get("targetType"));
        assertEquals(cons, payload.getValue().get("targetId"));
        assertEquals("Asha sent a message!", payload.getValue().get("title"));
        assertEquals("namaste", payload.getValue().get("body"));
        assertEquals(new Document("type", "chat_message").append("threadId", "T1")
                .append("waitlistId", waitlistId.toHexString()), payload.getValue().get("data"));
    }

    @Test
    void loyalTierCountsOnTheStatsRowAfterResettingAStaleDay() {
        Document row = completedSession(new Document());
        found(waitlists, row);
        found(stats, new Document("tier", "loyal").append("dailyChat", new Document("date", "2026-12-17")
                .append("consultantSent", 5).append("userSent", 5)));
        when(stats.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("tier", "loyal"));

        var claim = store.claimWaitlistMessage(waitlistId.toHexString(), Role.USER, user, "hi", NOW);

        assertNotNull(claim.source());
        assertEquals(4, claim.remaining());
        ArgumentCaptor<Bson> reset = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> resetUpdate = ArgumentCaptor.forClass(Bson.class);
        verify(stats).updateOne(reset.capture(), resetUpdate.capture());
        assertEquals(new Document("$ne", "2026-12-18"), ((Document) reset.getValue()).get("dailyChat.date"));
        assertEquals(new Document("$set", new Document("dailyChat.date", "2026-12-18")
                .append("dailyChat.consultantSent", 0).append("dailyChat.userSent", 0)), resetUpdate.getValue());
        ArgumentCaptor<Bson> guard = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> inc = ArgumentCaptor.forClass(Bson.class);
        verify(stats).findOneAndUpdate(guard.capture(), inc.capture(), any(FindOneAndUpdateOptions.class));
        assertEquals("2026-12-18", ((Document) guard.getValue()).get("dailyChat.date"));
        assertEquals(new Document("$inc", new Document("dailyChat.userSent", 1)), inc.getValue());
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class));
    }

    @Test
    void losingTheLastSlotRaceIsRejectedWithoutAPush() {
        Document row = completedSession(new Document("postSessionChat", new Document("consultantSent", 2)));
        found(waitlists, row);
        claimedWith(null); // another sender took message 3 between our read and write

        var claim = store.claimWaitlistMessage(waitlistId.toHexString(), Role.CONSULTANT, cons, "x", NOW);

        assertNull(claim.source());
        assertEquals("Message limit reached", claim.rejection());
        verifyNoInteractions(outbox);
    }

    @Test
    void queryUserMessagesOverTwoLinesAreRejected() {
        Document query = new Document("_id", waitlistId).append("user_id", user).append("consultant_id", cons)
                .append("used_for", "query").append("status", "completed").append("threadId", "T1")
                .append("timeLap", new Document("startTime", Date.from(NOW.minusSeconds(60))))
                .append("session_info", new Document("queryChat", new Document("userSent", 0)));
        found(waitlists, query);

        var claim = store.claimWaitlistMessage(waitlistId.toHexString(), Role.USER, user, "a\nb\nc", NOW);

        assertEquals("Query messages cannot exceed 2 lines", claim.rejection());
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class));
    }

    @Test
    void firstConsultantQueryReplyRecordsTheResponseTimeOnce() {
        long acceptedAt = NOW.minusSeconds(90).toEpochMilli();
        Document query = new Document("_id", waitlistId).append("user_id", user).append("consultant_id", cons)
                .append("used_for", "query").append("status", "completed").append("threadId", "T1")
                .append("timeLap", new Document("startTime", Date.from(NOW.minusSeconds(120))))
                .append("session_info", new Document("messageLimit", 5)
                        .append("queryChat", new Document("consultantSent", 0).append("userSent", 0)))
                .append("logs", List.of(new Document("callStatus", "query accepted by consultant")
                        .append("timestamp", acceptedAt)));
        found(waitlists, query);
        claimedWith(query);

        var claim = store.claimWaitlistMessage(waitlistId.toHexString(), Role.CONSULTANT, cons, "reply", NOW);

        assertEquals(4, claim.remaining());
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).findOneAndUpdate(any(Bson.class), update.capture(), any(FindOneAndUpdateOptions.class));
        Document inc = (Document) ((Document) update.getValue()).get("$inc");
        assertEquals(1, inc.get("session_info.queryChat.consultantSent"));
        assertEquals(1, inc.get("session_info.postSessionChat.consultantSent"));
        assertEquals(-1, inc.get("session_info.messageLimit"));

        ArgumentCaptor<Bson> logFilter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> logUpdate = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).updateOne(logFilter.capture(), logUpdate.capture());
        assertEquals(new Document("$ne", "consultant first message sent"),
                ((Document) logFilter.getValue()).get("logs.callStatus"));
        Document push = (Document) ((Document) ((Document) logUpdate.getValue()).get("$push")).get("logs");
        assertEquals("consultant first message sent", push.get("callStatus"));
        assertEquals(cons, push.get("consultantId"));
        Document set = (Document) ((Document) logUpdate.getValue()).get("$set");
        assertEquals(push.get("responseTimeSeconds"), set.get("session_info.queryChat.firstMessageResponseTimeSeconds"));
    }

    @Test
    void aSecondQueryReplyDoesNotLogAgain() {
        Document query = new Document("_id", waitlistId).append("user_id", user).append("consultant_id", cons)
                .append("used_for", "query").append("status", "completed").append("threadId", "T1")
                .append("timeLap", new Document("startTime", Date.from(NOW.minusSeconds(120))))
                .append("session_info", new Document("queryChat", new Document("consultantSent", 1)))
                .append("logs", List.of(new Document("callStatus", "consultant first message sent")));
        found(waitlists, query);
        claimedWith(query);

        store.claimWaitlistMessage(waitlistId.toHexString(), Role.CONSULTANT, cons, "again", NOW);

        verify(waitlists, never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void aStrangerCannotClaimAMessage() {
        found(waitlists, null);
        var claim = store.claimWaitlistMessage(waitlistId.toHexString(), Role.USER, new ObjectId().toHexString(), "x", NOW);
        assertEquals("Session record not found", claim.rejection());
        verifyNoInteractions(outbox);
    }

    @Test
    void remedySessionsAreNotClaimedByTheJavaCounters() {
        found(waitlists, completedSession(new Document()).append("used_for", "remedy_session"));
        assertNull(store.claimWaitlistMessage(waitlistId.toHexString(), Role.CONSULTANT, cons, "x", NOW));
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class));
    }

    @Test
    void completedRoomStatusReportsTheTierToParticipantsOnly() {
        // postSessionChatStatus uses the real clock, so end the session 10 minutes before the real now.
        Document recent = completedSession(new Document())
                .append("timeLap", new Document("endTime", Date.from(Instant.now().minusSeconds(600))));
        found(waitlists, recent);
        Map<String, Object> status = store.postSessionChatStatus(waitlistId.toHexString(), Role.CONSULTANT, cons);
        assertEquals("none", status.get("tier"));
        assertEquals(true, status.get("canSend"));

        found(waitlists, new Document(recent).append("status", "progress"));
        assertNull(store.postSessionChatStatus(waitlistId.toHexString(), Role.CONSULTANT, cons));
        found(waitlists, null);
        assertNull(store.postSessionChatStatus(waitlistId.toHexString(), Role.USER, "someone-else"));
    }
}
