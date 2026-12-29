package com.vedicmeet.appserver.realtime;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.discovery.TimerReadService;
import com.vedicmeet.appserver.remedystudio.RemedyStudioStore;
import com.vedicmeet.appserver.security.Role;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RemedyMessagePermissionTest {
    private final ObjectId actor = new ObjectId();
    private final ObjectId orderId = new ObjectId();
    private final ObjectId threadId = new ObjectId();
    private MongoCollection<Document> orders;
    private FindIterable<Document> results;
    private MongoAppSocketSessionStore store;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        orders = mock(MongoCollection.class);
        results = mock(FindIterable.class);
        when(mongo.getCollection(RemedyStudioStore.ORDERS)).thenReturn(orders);
        when(orders.find(any(Bson.class))).thenReturn(results);
        when(results.sort(any(Bson.class))).thenReturn(results);
        store = new MongoAppSocketSessionStore(mongo, mock(TimerReadService.class),
                mock(AppConstants.class), mock(CallIntegrationOutboxService.class));
    }

    @Test
    void activeRemedyAllowsTheAuthenticatedPerformerWithoutAMessageLimit() {
        when(results.first()).thenReturn(new Document("orderStatus", "CONFIRMED"));

        Map<String, Object> response = store.remedyMessagePermission(null, Role.CONSULTANT,
                actor.toHexString(), true, orderId.toHexString(), threadId.toHexString());

        assertEquals(Map.of("canSend", true, "isRemedySession", true, "remainingMessages", -1), response);
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(orders).find(filter.capture());
        Document query = (Document) filter.getValue();
        assertEquals(orderId, query.get("_id"));
        assertEquals(new Document("$in", List.of(threadId.toHexString(), threadId)), query.get("threadId"));
        assertEquals("PAID", query.get("paymentStatus"));
        assertEquals(List.of(new Document("performerConsultantId", actor),
                new Document("performerMode", "SELF").append("referringConsultantId", actor)), query.get("$or"));
    }

    @Test
    void completedOrderIsReadOnlyAndUserLookupIsBoundToOwner() {
        when(results.first()).thenReturn(new Document("orderStatus", "COMPLETED"));

        Map<String, Object> response = store.remedyMessagePermission(null, Role.USER,
                actor.toHexString(), true, "", threadId.toHexString());

        assertEquals(false, response.get("canSend"));
        assertEquals(true, response.get("isReadOnly"));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(orders).find(filter.capture());
        assertEquals(actor, ((Document) filter.getValue()).get("userId"));
    }

    @Test
    void missingOrUnauthorizedOrderAndMissingContextAreDenied() {
        when(results.first()).thenReturn(null);
        assertEquals(false, store.remedyMessagePermission(null, Role.USER, actor.toHexString(), true,
                orderId.toHexString(), threadId.toHexString()).get("canSend"));
        assertEquals(false, store.remedyMessagePermission(null, Role.USER, actor.toHexString(), true,
                "", "").get("canSend"));
        assertEquals(false, store.remedyMessagePermission(null, Role.USER, null, true,
                orderId.toHexString(), "").get("canSend"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void remedyFlagsCannotBypassAnOrdinaryWaitlist() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        FindIterable<Document> found = mock(FindIterable.class);
        when(mongo.getCollection(AppConstants.Collections.WAITLISTS)).thenReturn(waitlists);
        when(waitlists.find(any(Bson.class))).thenReturn(found);
        when(found.first()).thenReturn(new Document("used_for", "private_call"));
        MongoAppSocketSessionStore sessionStore = new MongoAppSocketSessionStore(mongo,
                mock(TimerReadService.class), mock(AppConstants.class), mock(CallIntegrationOutboxService.class));

        assertNull(sessionStore.remedyMessagePermission(new ObjectId().toHexString(), Role.CONSULTANT,
                actor.toHexString(), true, orderId.toHexString(), threadId.toHexString()));
        verify(mongo, never()).getCollection(RemedyStudioStore.ORDERS);
    }

    @Test
    @SuppressWarnings("unchecked")
    void suppliedOrderCannotOverrideTheRemedyWaitlistOrder() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        FindIterable<Document> found = mock(FindIterable.class);
        when(mongo.getCollection(AppConstants.Collections.WAITLISTS)).thenReturn(waitlists);
        when(waitlists.find(any(Bson.class))).thenReturn(found);
        when(found.first()).thenReturn(new Document("used_for", "remedy_session")
                .append("orderId", orderId.toHexString()).append("threadId", threadId.toHexString()));
        MongoAppSocketSessionStore sessionStore = new MongoAppSocketSessionStore(mongo,
                mock(TimerReadService.class), mock(AppConstants.class), mock(CallIntegrationOutboxService.class));

        assertEquals(false, sessionStore.remedyMessagePermission(new ObjectId().toHexString(), Role.CONSULTANT,
                actor.toHexString(), true, new ObjectId().toHexString(), threadId.toHexString()).get("canSend"));
        verify(mongo, never()).getCollection(RemedyStudioStore.ORDERS);
    }
}
