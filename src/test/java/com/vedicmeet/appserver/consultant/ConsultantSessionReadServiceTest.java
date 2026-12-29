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

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsultantSessionReadServiceTest {

    private MongoTemplate mongo;
    private MongoCollection<Document> seeds;
    private MongoCollection<Document> events;
    private MongoCollection<Document> waitlists;
    private MongoCollection<Document> users;
    private ChatServerClient chat;
    private ConsultantSessionReadService service;
    private Document actor;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        mongo = mock(MongoTemplate.class);
        seeds = mock(MongoCollection.class);
        events = mock(MongoCollection.class);
        waitlists = mock(MongoCollection.class);
        users = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.SEED_MASTERS)).thenReturn(seeds);
        when(mongo.getCollection(Collections.CONSULTANT_LIVE_EVENTS)).thenReturn(events);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        chat = mock(ChatServerClient.class);
        service = new ConsultantSessionReadService(mongo, chat);
        actor = new Document("_id", new ObjectId()).append("accountName", "Astrologer")
                .append("profileImage", "image");
    }

    @Test
    void initializeReturnsNodeThreadAndSeedShape() {
        find(seeds, new Document("data", new Document("max", 10)));
        recentWaitlist(null);
        when(chat.createThreadAdmin(anyMap())).thenReturn(Map.of("success", true, "data", "thread-1"));

        Map<String, Object> result = service.initialize(actor);

        assertEquals("thread-1", result.get("threadId"));
        assertEquals(10, ((Document) result.get("consultantMasterSettings")).get("max"));
        assertEquals(true, result.get("isConsultantLeftLastMessage"));
        assertNull(result.get("lastSessionReminder"));
        verify(chat).createThreadAdmin(argThat(payload -> payload.containsKey("user")
                && payload.containsKey("admin")));
    }

    @Test
    void lastCustomerReminderUsesLatestMessageAndRespectsHistoryAndDeletion() {
        find(seeds, null);
        when(chat.createThreadAdmin(anyMap())).thenReturn(Map.of("success", true, "data", "admin"));
        when(chat.isNewServerReady()).thenReturn(true);
        Document waitlist = new Document("_id", new ObjectId()).append("user_id", new ObjectId())
                .append("threadId", "thread-1").append("status", "completed")
                .append("request_form", new Document("firstName", "Asha").append("lastName", "Singh"))
                .append("session_info", new Document("mode", "video"));
        recentWaitlist(waitlist);
        find(users, new Document("isDeleted", false));
        when(chat.previousMessages("thread-1")).thenReturn(Map.of("success", true, "data",
                Map.of("chats", List.of(Map.of("senderId", new ObjectId().toHexString())))));
        Map<String, Object> result = service.initialize(actor);
        assertEquals(false, result.get("isConsultantLeftLastMessage"));
        assertEquals("Asha Singh", ((Map<?, ?>) result.get("lastSessionReminder")).get("customerName"));
        assertEquals("video", ((Map<?, ?>) result.get("lastSessionReminder")).get("mode"));

        waitlist.get("session_info", Document.class).put("canConsultantAccessHistory", false);
        assertNull(service.initialize(actor).get("lastSessionReminder"));
        waitlist.get("session_info", Document.class).remove("canConsultantAccessHistory");
        find(users, new Document("isDeleted", true));
        assertNull(service.initialize(actor).get("lastSessionReminder"));
        when(chat.previousMessages("thread-1")).thenReturn(Map.of("success", true, "data",
                Map.of("chats", List.of(Map.of("from", Map.of("_id", actor.getObjectId("_id").toHexString()))))));
        result = service.initialize(actor);
        assertEquals(true, result.get("isConsultantLeftLastMessage"));
        assertNull(result.get("lastSessionReminder"));
    }

    @Test
    void lastCustomerReminderFallsBackToLegacyChat() {
        find(seeds, null);
        when(chat.createThreadAdmin(anyMap())).thenReturn(Map.of("success", true, "data", "admin"));
        when(chat.isNewServerReady()).thenReturn(true);
        when(chat.previousMessages("thread-1")).thenThrow(mock(ChatServerClient.ChatServerException.class));
        when(chat.threadMessages("thread-1", 1, 20)).thenReturn(Map.of("success", true, "data",
                Map.of("messages", List.of(Map.of("userId", "customer")))));
        recentWaitlist(new Document("_id", new ObjectId()).append("user_id", new ObjectId())
                .append("threadId", "thread-1").append("status", "completed"));
        find(users, new Document("isDeleted", false));
        assertNotNull(service.initialize(actor).get("lastSessionReminder"));
        verify(chat).threadMessages("thread-1", 1, 20);
    }

    @SuppressWarnings("unchecked")
    private void recentWaitlist(Document value) {
        FindIterable<Document> iterable = mock(FindIterable.class);
        when(waitlists.find(any(Bson.class))).thenReturn(iterable);
        when(iterable.sort(any(Bson.class))).thenReturn(iterable);
        when(iterable.first()).thenReturn(value);
    }

    @Test
    void explicitLiveEventReadKeepsProductionCompatibility() {
        ObjectId eventId = new ObjectId();
        Document event = new Document("_id", eventId).append("status", "live");
        find(events, event);
        assertSame(event, service.liveEvent(actor, eventId.toHexString()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void activeWaitlistAggregationIsScopedToAuthenticatedConsultant() {
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(waitlists.aggregate(anyList())).thenReturn(aggregate);
        when(aggregate.into(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.activeWaitlist(actor);

        ArgumentCaptor<List<? extends Bson>> pipeline = ArgumentCaptor.forClass(List.class);
        verify(waitlists).aggregate(pipeline.capture());
        String json = ((Document) pipeline.getValue().get(0)).toJson();
        assertTrue(json.contains(actor.getObjectId("_id").toHexString()), json);
        assertTrue(json.contains("waiting") && json.contains("progress") && json.contains("missed"), json);
    }

    @SuppressWarnings("unchecked")
    private void find(MongoCollection<Document> collection, Document value) {
        FindIterable<Document> iterable = mock(FindIterable.class);
        when(iterable.first()).thenReturn(value);
        when(collection.find(any(Bson.class))).thenReturn(iterable);
    }
}
