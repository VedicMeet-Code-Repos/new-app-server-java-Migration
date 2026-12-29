package com.vedicmeet.appserver.realtime;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.FindIterable;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.discovery.TimerReadService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MongoAppSocketSessionStoreWaitlistTrackingTest {

    @Test
    @SuppressWarnings("unchecked")
    void consultantDetailsIncludeSessionAvailabilityForWaitingCards() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> consultants = mock(MongoCollection.class);
        FindIterable<Document> result = mock(FindIterable.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(consultants.find(any(Bson.class))).thenReturn(result);
        when(result.projection(any(Bson.class))).thenReturn(result);
        Document availability = new Document("isChatLive", true);
        when(result.first()).thenReturn(new Document("sessionsStatus", availability));
        MongoAppSocketSessionStore store = new MongoAppSocketSessionStore(mongo,
                mock(TimerReadService.class), mock(AppConstants.class), mock(CallIntegrationOutboxService.class));

        assertEquals(availability, store.consultantDetails(new ObjectId().toHexString()).get("sessionsStatus"));
        ArgumentCaptor<Bson> projection = ArgumentCaptor.forClass(Bson.class);
        verify(result).projection(projection.capture());
        assertEquals(1, ((Document) projection.getValue()).get("sessionsStatus"));
    }

    @Test
    void userCancellationTracksTheStatusAndLogUpdate() {
        ObjectId waitlistId = new ObjectId();
        Document previous = new Document("_id", waitlistId).append("status", "waiting")
                .append("user_id", "user-1").append("consultant_id", "consultant-1")
                .append("used_for", "private_call").append("coupon", new Document());
        Document changed = new Document(previous).append("status", "canceled");
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        WaitlistEntryTrackingService tracking = mock(WaitlistEntryTrackingService.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(previous);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(changed);

        MongoAppSocketSessionStore store = new MongoAppSocketSessionStore(mongo,
                mock(TimerReadService.class), mock(AppConstants.class),
                mock(CallIntegrationOutboxService.class));
        store.setWaitlistTracking(tracking);
        var factory=mock(org.springframework.data.mongodb.MongoDatabaseFactory.class);
        when(mongo.getMongoDatabaseFactory()).thenReturn(factory);
        org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(true);
        org.springframework.transaction.support.TransactionSynchronizationManager.bindResource(factory,new Object());
        Document result;
        try { result=store.cancelWaitlist(waitlistId.toHexString(), "user-1", "left"); }
        finally { org.springframework.transaction.support.TransactionSynchronizationManager.unbindResource(factory);
            org.springframework.transaction.support.TransactionSynchronizationManager.clear(); }

        assertSame(changed, result);
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(tracking).beforeUpdate(filter.capture());
        assertEquals(waitlistId, ((Document) filter.getValue()).get("_id"));
        verify(tracking).updated(org.mockito.ArgumentMatchers.same(previous),
                (Document) update.capture());
        assertEquals("canceled", ((Document) ((Document) update.getValue()).get("$set")).get("status"));
        assertEquals("left", ((Document) ((Document) update.getValue()).get("$push", Document.class)
                .get("logs", Document.class)).get("callStatus"));
    }
}
