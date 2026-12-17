package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.ListIndexesIterable;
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
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsultantStoreCouponServiceTest {
    private final ObjectId actorId = new ObjectId(), userId = new ObjectId(), waitlistId = new ObjectId();
    private final Map<String, MongoCollection<Document>> collections = new HashMap<>();
    private final Map<String, FindIterable<Document>> finds = new HashMap<>();
    private Document actor, waitlist;
    private ConsultantStoreCouponService service;
    private ChatServerClient chat;
    private boolean hasUniqueIndex;
    private boolean partialUniqueIndex;
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        collections.clear(); finds.clear(); hasUniqueIndex = true; partialUniqueIndex = false;
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.getCollection(anyString())).thenAnswer(call -> collections.computeIfAbsent(call.getArgument(0), key -> {
            MongoCollection<Document> collection = mock(MongoCollection.class);
            FindIterable<Document> find = mock(FindIterable.class); finds.put(key, find);
            when(collection.find(any(Bson.class))).thenReturn(find);
            if (Collections.ECOMMERCE_COUPONS.equals(key)) {
                ListIndexesIterable<Document> indexes = mock(ListIndexesIterable.class);
                when(collection.listIndexes()).thenReturn(indexes);
                when(indexes.into(any())).thenAnswer(args -> {
                    Collection<Document> target = args.getArgument(0);
                    if (hasUniqueIndex) {
                        Document index = new Document("key", new Document("code", 1)).append("unique", true);
                        if (partialUniqueIndex) index.append("partialFilterExpression", new Document("status", false));
                        target.add(index);
                    }
                    return target;
                });
                when(collection.countDocuments()).thenReturn(41L);
            }
            if (Collections.JAVA_COUPON_COUNTERS.equals(key)) {
                when(collection.findOneAndUpdate(any(Bson.class), any(Bson.class), any(com.mongodb.client.model.FindOneAndUpdateOptions.class)))
                        .thenReturn(new Document("next", 41L), new Document("next", 42L));
            }
            return collection;
        }));
        chat = mock(ChatServerClient.class);
        service = new ConsultantStoreCouponService(mongo, chat, Clock.fixed(Instant.parse("2026-11-12T23:59:00Z"), ZoneOffset.UTC), ZoneOffset.UTC);
        actor = new Document("_id", actorId).append("accountName", "Ravi Kumar");
        waitlist = new Document("_id", waitlistId).append("user_id", userId.toHexString()).append("threadId", "thread-test");
        mongo.getCollection(Collections.WAITLISTS); mongo.getCollection(Collections.USERS);
        when(finds.get(Collections.WAITLISTS).first()).thenReturn(waitlist);
        when(finds.get(Collections.USERS).first()).thenReturn(new Document("_id", userId));
    }
    @Test void exactCouponSchemaIncludesMongooseDefaultsButNotStrictlyDroppedReservedCount() {
        Map<String, Object> result = service.generate(actor, Map.of("waitlistId", waitlistId.toHexString()));
        Document coupon = (Document) result.get("coupon");
        assertEquals("RA12112641", result.get("code")); assertEquals("Ravi", coupon.get("title"));
        assertEquals("PRODUCT", coupon.get("scope")); assertEquals(10, coupon.get("discountValue"));
        assertEquals(500, coupon.get("minOrderAmount")); assertEquals(1, coupon.get("usageLimit"));
        assertEquals(25, coupon.get("minConsultationMinutes")); assertEquals("TOTAL_PRICE", coupon.get("consultantShareOn"));
        assertEquals(java.util.List.of(actorId), coupon.get("consultantIds")); assertEquals(java.util.List.of(userId), coupon.get("userIds"));
        assertEquals(14L * 86400000, coupon.getDate("endsAt").getTime() - coupon.getDate("startsAt").getTime());
        assertFalse(coupon.containsKey("reservedCount")); assertEquals(0, coupon.get("__v"));
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class); verify(chat).sendMessageUsingRestApi(payload.capture());
        Map<?, ?> message = (Map<?, ?>) payload.getValue().get("message");
        assertEquals("thread-test", message.get("threadId"));
        assertTrue(String.valueOf(message.get("content")).contains("*RA12112641*"));
        assertEquals("ecommerce_coupon", ((Map<?, ?>) message.get("metadata")).get("type"));
    }
    @Test void noWaitlistIdUsesActorScopedThreadLookup() {
        assertEquals("RA12112641", service.generate(actor, Map.of("userId", userId.toHexString(), "threadId", "thread-test")).get("code"));
        verify(collections.get(Collections.WAITLISTS)).find(new Document("consultant_id", actorId.toHexString())
                .append("user_id", userId.toHexString()).append("threadId", "thread-test"));
    }
    @Test void chatOutagePreservesNodeCouponCreationSuccess() {
        when(chat.sendMessageUsingRestApi(anyMap())).thenThrow(new IllegalStateException("chat down"));
        assertNotNull(service.generate(actor, Map.of("waitlistId", waitlistId.toHexString())).get("coupon"));
        verify(collections.get(Collections.ECOMMERCE_COUPONS)).insertOne(any(Document.class));
    }
    @Test void otherConsultantsWaitlistCannotIssueCoupons() {
        when(finds.get(Collections.WAITLISTS).first()).thenReturn(null);
        assertThrows(IllegalArgumentException.class, () -> service.generate(actor, Map.of("waitlistId", waitlistId.toHexString())));
        verifyNoInteractions(chat); assertFalse(collections.containsKey(Collections.ECOMMERCE_COUPONS));
    }
    @Test void mismatchedUserCannotRedirectCouponToAnotherAccount() {
        assertThrows(IllegalArgumentException.class, () -> service.generate(actor, Map.of("waitlistId", waitlistId.toHexString(), "userId", new ObjectId().toHexString())));
        verifyNoInteractions(chat); assertFalse(collections.containsKey(Collections.ECOMMERCE_COUPONS));
    }
    @Test void mismatchedThreadCannotReceiveTheCoupon() {
        assertThrows(IllegalArgumentException.class, () -> service.generate(actor, Map.of("waitlistId", waitlistId.toHexString(), "threadId", "another-thread")));
        verifyNoInteractions(chat);
    }
    @Test void absentUserIdKeepsNodeBusinessMessage() {
        assertEquals("User ID is required", assertThrows(IllegalArgumentException.class, () -> service.generate(actor, Map.of())).getMessage());
    }
    @Test void deletedUserIsRejectedBeforeCouponInsertion() {
        when(finds.get(Collections.USERS).first()).thenReturn(new Document("_id", userId).append("isDeleted", true));
        assertEquals("User account not found or unavailable", assertThrows(IllegalArgumentException.class,
                () -> service.generate(actor, Map.of("waitlistId", waitlistId.toHexString()))).getMessage());
    }
    @Test void missingUniqueIndexFailsClosedRatherThanPretendingCodeIssuanceIsSafe() {
        hasUniqueIndex = false;
        assertTrue(assertThrows(IllegalStateException.class, () -> service.generate(actor, Map.of("waitlistId", waitlistId.toHexString())))
                .getMessage().contains("unique code index"));
        verify(collections.get(Collections.ECOMMERCE_COUPONS), never()).insertOne(any(Document.class));
    }
    @Test void existingCodeCollisionAllocatesAnotherAtomicNumber() {
        // Bootstrap once without producing a real coupon, then stub existing-code lookup.
        hasUniqueIndex = false;
        assertThrows(IllegalStateException.class, () -> service.generate(actor, Map.of("waitlistId", waitlistId.toHexString())));
        hasUniqueIndex = true;
        when(finds.get(Collections.ECOMMERCE_COUPONS).first()).thenReturn(new Document("code", "RA12112641"), null);
        assertEquals("RA12112642", service.generate(actor, Map.of("waitlistId", waitlistId.toHexString())).get("code"));
    }

    @Test void partialUniqueIndexThatDoesNotProtectActiveCouponsIsRejected() {
        partialUniqueIndex = true;
        assertThrows(IllegalStateException.class, () -> service.generate(actor, Map.of("waitlistId", waitlistId.toHexString())));
        verify(collections.get(Collections.ECOMMERCE_COUPONS), never()).insertOne(any(Document.class));
    }
}
