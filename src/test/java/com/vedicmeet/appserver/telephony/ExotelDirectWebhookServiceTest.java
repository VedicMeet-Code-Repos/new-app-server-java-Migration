package com.vedicmeet.appserver.telephony;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExotelDirectWebhookServiceTest {
    private MongoCollection<Document> calls;
    private FindIterable<Document> find;
    private StringRedisTemplate redis;
    private ExotelDirectWebhookService service;
    private final ObjectId callId = new ObjectId();
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class); calls = mock(MongoCollection.class); find = mock(FindIterable.class);
        when(mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS)).thenReturn(calls);
        when(calls.find(any(Bson.class))).thenReturn(find);
        redis = mock(StringRedisTemplate.class); when(redis.opsForValue()).thenReturn(mock(ValueOperations.class));
        service = new ExotelDirectWebhookService(mongo, redis);
    }
    @Test void completedCallbackIsOwnerScopedAndCannotStoreTheSecretOrPhonePayload() {
        when(calls.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("status", "completed"));
        Map<String, Object> response = service.handle(Map.of("CustomField", "direct_call:" + callId, "CallSid", "fake-sid",
                "ConversationDuration", 42, "token", "private-token", "From", "private-phone"));
        assertEquals("completed", response.get("status"));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class), update = ArgumentCaptor.forClass(Bson.class);
        verify(calls).findOneAndUpdate(filter.capture(), update.capture(), any(FindOneAndUpdateOptions.class));
        assertEquals("java", ((Document) filter.getValue()).get("owner"));
        assertEquals(callId, ((Document) filter.getValue()).get("_id"));
        assertEquals("completed", ((Document) update.getValue()).get("$set", Document.class).get("status"));
        assertFalse(update.getValue().toString().contains("private-token")); assertFalse(update.getValue().toString().contains("private-phone"));
        assertEquals(42.0, ((Document) update.getValue()).get("$max", Document.class).get("duration"));
    }
    @Test void missedCallbackAfterCompletedCannotDowngradeTheTerminalState() {
        when(find.first()).thenReturn(new Document("status", "completed").append("callSid", "fake-sid"));
        Map<String, Object> response = service.handle(Map.of("CustomField", "direct_call:" + callId, "CallSid", "fake-sid",
                "EventType", "terminal", "Legs[0][Status]", "no-answer"));
        assertEquals("completed", response.get("status"));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(calls).findOneAndUpdate(filter.capture(), any(Bson.class), any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("$ne", "completed"), ((Document) filter.getValue()).get("status"));
    }
    @Test void staleSidDoesNotMutateOrClaimSuccessForAnotherCall() {
        when(find.first()).thenReturn(new Document("status", "initiated").append("callSid", "current-sid"));
        assertEquals(false, service.handle(Map.of("CustomField", "direct_call:" + callId, "CallSid", "old-sid")).get("success"));
    }
    @Test void nodeOwnedOrMissingRecordCannotBeModified() {
        when(find.first()).thenReturn(null);
        assertEquals("NOT_JAVA_OWNED_OR_STALE_CALL_SID", service.handle(Map.of("CustomField", "direct_call:" + callId)).get("reason"));
    }
    @Test void ordinaryCallDoesNotFallThroughIntoConsultationSettlement() {
        assertEquals("EXOTEL_DIRECT_CALL_NOT_RESOLVED", service.handle(Map.of("CustomField", "ordinary-room")).get("reason"));
        verifyNoInteractions(calls);
    }
    @Test void mongoSidFallbackSurvivesMissingRedisMapping() {
        when(find.first()).thenReturn(new Document("_id", callId).append("status", "completed").append("callSid", "fake-sid"));
        when(calls.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("status", "completed"));
        assertEquals("completed", service.handle(Map.of("CallSid", "fake-sid", "ConversationDuration", "5")).get("status"));
        verify(calls).find(new Document("callSid", "fake-sid").append("owner", "java"));
    }
}
