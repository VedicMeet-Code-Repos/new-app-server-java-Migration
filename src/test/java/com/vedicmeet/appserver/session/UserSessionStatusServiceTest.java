package com.vedicmeet.appserver.session;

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
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Node POST /user/session/private_session-status and GET /last-disconnected-consultant (554e0d9). */
class UserSessionStatusServiceTest {

    private final ObjectId waitlistId = new ObjectId();
    private final ObjectId consultantId = new ObjectId();
    private MongoCollection<Document> waitlists;
    private MongoCollection<Document> callInit;
    private MongoCollection<Document> consultants;
    private HashOperations<String, Object, Object> hash;
    private UserSessionStatusService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        waitlists = mock(MongoCollection.class);
        callInit = mock(MongoCollection.class);
        consultants = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.CALL_INITIATED)).thenReturn(callInit);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        hash = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn((HashOperations) hash);
        service = new UserSessionStatusService(mongo, redis);
        found(waitlists, new Document("_id", waitlistId));
    }

    private static Map<Object, Object> redisHash(Object... keyValues) {
        Map<Object, Object> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) map.put(keyValues[i], keyValues[i + 1]);
        return map;
    }

    @SuppressWarnings("unchecked")
    private static void found(MongoCollection<Document> c, Document result) {
        FindIterable<Document> f = mock(FindIterable.class);
        when(c.find(any(Bson.class))).thenReturn(f);
        when(f.projection(any(Bson.class))).thenReturn(f);
        when(f.sort(any(Bson.class))).thenReturn(f);
        when(f.first()).thenReturn(result);
    }

    @Test
    void initiatedCallReturnsTheStoredUserPayload() {
        Document payload = new Document("sessionId", waitlistId.toHexString()).append("type", "incoming_call");
        when(hash.entries(waitlistId.toHexString())).thenReturn(redisHash("status", "initiated", "callBy", "user"));
        found(callInit, new Document("userPayload", payload));

        Map<String, Object> data = service.privateSessionStatus("u1", waitlistId.toHexString(), 5L);

        assertEquals("initiated", data.get("status"));
        assertSame(payload, data.get("userPayload"));
    }

    @Test
    void withoutAStoredPayloadTheConsultantFillsASynthesisedOneAndUserCallsAutoAccept() {
        when(hash.entries(waitlistId.toHexString())).thenReturn(
                redisHash("status", "initiated", "callBy", "user", "consultantId", consultantId.toHexString()));
        found(callInit, null);
        found(consultants, new Document("accountName", "Acharya").append("profileImage", ""));

        Map<String, Object> data = service.privateSessionStatus("u1", waitlistId.toHexString(), 77L);

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) data.get("userPayload");
        assertEquals(77L, payload.get("sentAt"));
        assertEquals("incoming_call", payload.get("type"));
        assertEquals(waitlistId.toHexString(), payload.get("callId"));
        assertEquals("Acharya", payload.get("callerName"));
        assertEquals(UserSessionStatusService.BLANK_PROFILE_IMAGE, payload.get("callerImage"));
        assertEquals("chat", payload.get("callMode"));
        assertEquals("true", payload.get("autoAccept"));
    }

    @Test
    void consultantStartedCallDoesNotAutoAccept() {
        when(hash.entries(waitlistId.toHexString())).thenReturn(
                redisHash("status", "initiated", "callBy", "consultant", "consultantId", consultantId.toHexString()));
        found(callInit, null);
        found(consultants, null);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) service
                .privateSessionStatus("u1", waitlistId.toHexString(), 1L).get("userPayload");
        assertEquals("false", payload.get("autoAccept"));
        assertEquals("Consultant", payload.get("callerName"));
    }

    @Test
    void otherStatesCarryNoPayloadAndAnEmptyHashStillAnswers() {
        when(hash.entries(waitlistId.toHexString())).thenReturn(redisHash("status", "accepted"));
        Map<String, Object> data = service.privateSessionStatus("u1", waitlistId.toHexString(), 1L);
        assertEquals("accepted", data.get("status"));
        assertTrue(data.containsKey("userPayload"));
        assertNull(data.get("userPayload"));
        verifyNoInteractions(callInit);

        when(hash.entries(waitlistId.toHexString())).thenReturn(redisHash());
        assertEquals(java.util.Set.of("userPayload"),
                service.privateSessionStatus("u1", waitlistId.toHexString(), 1L).keySet());
    }

    @Test
    void anotherUsersWaitlistIsNotReadable() {
        found(waitlists, null);
        assertNull(service.privateSessionStatus("intruder", waitlistId.toHexString(), 1L));
        assertNull(service.privateSessionStatus("u1", "not-an-object-id", 1L));
        verifyNoInteractions(hash);
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).find(filter.capture());
        assertEquals("intruder", ((Document) filter.getValue()).get("user_id"));
    }

    @Test
    void lastDisconnectedConsultantUsesTheLatestFinishedCallOrSession() {
        found(waitlists, new Document("consultant_id", consultantId.toHexString()));
        assertEquals(Map.of("consultantId", consultantId.toHexString()), service.lastDisconnectedConsultant("u1"));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).find(filter.capture());
        Document f = (Document) filter.getValue();
        assertEquals(new Document("$in", java.util.List.of("private_call", "session")), f.get("used_for"));
        assertEquals(new Document("$in", java.util.List.of("completed", "canceled", "missed")), f.get("status"));

        found(waitlists, null);
        assertNull(service.lastDisconnectedConsultant("u1"));
        found(waitlists, new Document("status", "missed"));
        assertNull(service.lastDisconnectedConsultant("u1"));
    }
}
