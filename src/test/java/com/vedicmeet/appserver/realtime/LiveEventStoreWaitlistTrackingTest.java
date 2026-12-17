package com.vedicmeet.appserver.realtime;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LiveEventStoreWaitlistTrackingTest {

    @Test
    void claimingProgressTracksThePreviousAndUpdatedWaitlist() {
        ObjectId waitlistId = new ObjectId();
        Document previous = new Document("_id", waitlistId).append("status", "waiting")
                .append("used_for", "live_event");
        Document changed = new Document("_id", waitlistId).append("status", "progress")
                .append("used_for", "live_event");
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        FindIterable<Document> rows = mock(FindIterable.class);
        WaitlistEntryTrackingService tracking = mock(WaitlistEntryTrackingService.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(waitlists.find(any(Bson.class))).thenReturn(rows);
        when(rows.first()).thenReturn(previous);
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(previous);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(changed);

        LiveEventStore store = new LiveEventStore(mongo);
        store.setWaitlistTracking(tracking);
        Document result = store.claimProgress(waitlistId.toHexString());

        assertSame(changed, result);
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(tracking).beforeUpdate(filter.capture());
        Document filterDocument = (Document) filter.getValue();
        assertEquals(waitlistId, filterDocument.get("_id"));
        assertEquals("live_event", filterDocument.get("used_for"));
        assertEquals("waiting", filterDocument.get("status"));

        ArgumentCaptor<Document> update = ArgumentCaptor.forClass(Document.class);
        verify(tracking).updated(org.mockito.ArgumentMatchers.same(previous), update.capture());
        assertEquals("progress", ((Document) update.getValue().get("$set")).get("status"));
        assertEquals("started", ((Document) update.getValue().get("$push", Document.class)
                .get("logs", Document.class)).get("callStatus"));
    }
}
