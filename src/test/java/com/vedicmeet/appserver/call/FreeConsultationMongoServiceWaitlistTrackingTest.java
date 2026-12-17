package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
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

class FreeConsultationMongoServiceWaitlistTrackingTest {

    @Test
    void replacementTracksCancelledSourceAndSavedWaitlist() {
        ObjectId oldId = new ObjectId();
        ObjectId newId = new ObjectId();
        Document old = new Document("_id", oldId).append("status", "progress")
                .append("used_for", "private_call").append("user_id", new ObjectId().toHexString())
                .append("session_info", new Document("mode", "chat"));
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        FindIterable<Document> duplicate = mock(FindIterable.class);
        FindIterable<Document> source = mock(FindIterable.class);
        FindIterable<Document> previous = mock(FindIterable.class);
        WaitlistEntryTrackingService tracking = mock(WaitlistEntryTrackingService.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(waitlists.find(any(Bson.class))).thenReturn(duplicate, source, previous);
        when(duplicate.first()).thenReturn(null);
        when(source.first()).thenReturn(old);
        when(previous.first()).thenReturn(old);
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(old);
        when(waitlists.updateOne(any(Bson.class), any(Bson.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));

        FreeConsultationMongoService service = new FreeConsultationMongoService(mongo);
        service.setWaitlistTracking(tracking);
        Document replacement = service.createReplacement(oldId.toHexString(), newId.toHexString(),
                new ObjectId().toHexString(), "thread-1");

        assertEquals(newId, replacement.get("_id"));
        assertEquals("waiting", replacement.getString("status"));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).updateOne(filter.capture(), update.capture());
        assertEquals(oldId, ((Document) filter.getValue()).get("_id"));
        assertEquals("canceled", ((Document) ((Document) update.getValue()).get("$set")).get("status"));
        verify(tracking).updated(old, (Document) update.getValue());
        verify(tracking).saved(replacement);
    }
}
