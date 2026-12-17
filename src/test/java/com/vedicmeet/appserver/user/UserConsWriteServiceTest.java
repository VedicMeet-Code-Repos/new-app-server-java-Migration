package com.vedicmeet.appserver.user;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Faithful-port tests for the user-side consultant_leave_a_message write-hybrid
 * (Node modules/user/cons.js). Covers the first-consultation gate, the chat payload + mapping upsert
 * (limits = 4), and the JS loose-equality push guard ("1" fires, "true" does not).
 */
class UserConsWriteServiceTest {

    private static final String MEDIA = "https://vedic-meet-bucket.s3.ap-south-1.amazonaws.com/";

    private UserConsWriteService service(MongoTemplate mongo, ChatServerClient chat,
                                         CallIntegrationOutboxService outbox) {
        return new UserConsWriteService(mongo, new AppConstants("vedic-meet-bucket", "ap-south-1"), chat, outbox);
    }

    @Test
    void returnsFailureWhenNoCompletedConsultation() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        FindIterable<Document> noWaitlist = findReturning(List.of());
        when(waitlists.find(any(Bson.class))).thenReturn(noWaitlist);

        ChatServerClient chat = mock(ChatServerClient.class);
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);

        Map<String, Object> result = service(mongo, chat, outbox)
                .consultantLeaveAMessage(user("Alice"), new ObjectId().toHexString(), "1");

        assertEquals(false, result.get("success"));
        assertTrue(((String) result.get("message")).startsWith("You have not completed your first consultation"));
        verify(chat, never()).createThreadLeaveMessage(any());
        verify(outbox, never()).enqueue(any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void happyPathBuildsPayloadUpsertsMappingAndPushesForNumericOne() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String consultantId = new ObjectId().toHexString();

        Document completed = new Document("_id", new ObjectId()).append("status", "completed");
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        FindIterable<Document> waitlistIter = findReturning(List.of(completed));
        when(waitlists.find(any(Bson.class))).thenReturn(waitlistIter);

        Document consultant = new Document("_id", new ObjectId(consultantId))
                .append("accountName", "Guru").append("profileImage", "guru.png");
        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> consultantIter = findReturning(List.of(consultant));
        when(consultants.find(any(Bson.class))).thenReturn(consultantIter);

        ChatServerClient chat = mock(ChatServerClient.class);
        when(chat.createThreadLeaveMessage(any())).thenReturn(Map.of("data", "thread-123"));

        Document mapping = new Document("_id", new ObjectId());
        MongoCollection<Document> mappings = collection(mongo, Collections.CONSULTANT_LEAVE_MESSAGE_MAPPINGS);
        when(mappings.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(mapping);

        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);

        Map<String, Object> result = service(mongo, chat, outbox)
                .consultantLeaveAMessage(user("Alice"), consultantId, "1");

        assertEquals(true, result.get("success"));
        assertEquals("thread-123", ((Map<String, Object>) result.get("data")).get("threadId"));

        // Chat payload: self image raw, consultant image media-prefixed, names mapped.
        ArgumentCaptor<Map> payloadCap = ArgumentCaptor.forClass(Map.class);
        verify(chat).createThreadLeaveMessage(payloadCap.capture());
        Map<String, Object> payload = payloadCap.getValue();
        Map<String, Object> userBlock = (Map<String, Object>) payload.get("user");
        Map<String, Object> consBlock = (Map<String, Object>) payload.get("cons");
        assertEquals("Alice", userBlock.get("name"));
        assertEquals("selfie.png", userBlock.get("profileImage"));
        assertEquals("Guru", consBlock.get("name"));
        assertEquals(MEDIA + "guru.png", consBlock.get("profileImage"));

        // Mapping upsert seeds limits = 4 (user-side quirk) and refreshes thread/waitlist ids.
        ArgumentCaptor<Bson> updateCap = ArgumentCaptor.forClass(Bson.class);
        verify(mappings).findOneAndUpdate(any(Bson.class), updateCap.capture(), any(FindOneAndUpdateOptions.class));
        Document update = (Document) updateCap.getValue();
        Document setOnInsert = (Document) update.get("$setOnInsert");
        assertEquals(4, setOnInsert.get("userMessageLimit"));
        assertEquals(4, setOnInsert.get("consMessageLimit"));
        Document set = (Document) update.get("$set");
        assertEquals("thread-123", set.get("thread_id"));

        // Notification routed to the consultant with the leading-space body + screen data.
        ArgumentCaptor<Document> pushCap = ArgumentCaptor.forClass(Document.class);
        verify(outbox).enqueue(any(), eq("APP_PUSH_NOTIFICATION"), pushCap.capture());
        Document push = pushCap.getValue();
        assertEquals("cons", push.get("targetType"));
        assertEquals(consultantId, push.get("targetId"));
        assertEquals(" Alice has left a message for you.", push.get("body"));
        assertEquals("LeaveAMessageChatScreen", ((Document) push.get("data")).get("screen"));
    }

    @Test
    void doesNotPushWhenFlagIsStringTrue() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String consultantId = new ObjectId().toHexString();

        Document completed = new Document("_id", new ObjectId()).append("status", "completed");
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        FindIterable<Document> waitlistIter = findReturning(List.of(completed));
        when(waitlists.find(any(Bson.class))).thenReturn(waitlistIter);
        Document consultant = new Document("_id", new ObjectId(consultantId)).append("accountName", "Guru");
        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> consultantIter = findReturning(List.of(consultant));
        when(consultants.find(any(Bson.class))).thenReturn(consultantIter);

        ChatServerClient chat = mock(ChatServerClient.class);
        when(chat.createThreadLeaveMessage(any())).thenReturn(Map.of("data", "thread-9"));
        MongoCollection<Document> mappings = collection(mongo, Collections.CONSULTANT_LEAVE_MESSAGE_MAPPINGS);
        when(mappings.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("_id", new ObjectId()));

        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);

        Map<String, Object> result = service(mongo, chat, outbox)
                .consultantLeaveAMessage(user("Alice"), consultantId, "true");

        assertEquals(true, result.get("success"));
        // FAITHFUL(node-quirk): "true" == true is false in JS, so no push fires.
        verify(outbox, never()).enqueue(any(), any(), any());
    }

    private Document user(String name) {
        return new Document("_id", new ObjectId()).append("name", name).append("profileImage", "selfie.png");
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }

    @SuppressWarnings("unchecked")
    private FindIterable<Document> findReturning(List<Document> rows) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(find.projection(any(Bson.class))).thenReturn(find);
        when(find.sort(any(Bson.class))).thenReturn(find);
        when(find.limit(anyInt())).thenReturn(find);
        when(find.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        return find;
    }
}
