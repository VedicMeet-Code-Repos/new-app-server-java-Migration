package com.vedicmeet.appserver.admin;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.auth.cache.AuthDocumentCache;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.crypto.CryptoUtil;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminUserServiceWaitlistTrackingTest {

    @Test
    void adminCancellationTracksTheMatchedWaitlistUpdate() {
        String waitlistId = new ObjectId().toHexString();
        Document previous = new Document("_id", new ObjectId(waitlistId)).append("status", "waiting");
        Document updated = new Document(previous).append("status", "canceled");
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        AdminMongoSupport support = mock(AdminMongoSupport.class);
        WaitlistEntryTrackingService tracking = mock(WaitlistEntryTrackingService.class);
        when(support.id(waitlistId)).thenReturn(new ObjectId(waitlistId));
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(previous);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(updated);

        AdminUserService service = new AdminUserService(mongo, support, mock(AuthDocumentCache.class),
                mock(CryptoUtil.class), mock(AppConstants.class), mock(MongoTransactionManager.class));
        service.setWaitlistTracking(tracking);
        service.cancelWaitlist(waitlistId);

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(tracking).beforeUpdate(filter.capture());
        assertEquals(new ObjectId(waitlistId), ((Document) filter.getValue()).get("_id"));
        assertEquals(List.of("waiting", "initiated", "partially_accepted", "booked"),
                ((Document) filter.getValue()).get("status", Document.class).get("$in"));
        verify(tracking).updated(org.mockito.ArgumentMatchers.same(previous),
                (Document) update.capture());
        assertEquals("canceled", ((Document) ((Document) update.getValue()).get("$set")).get("status"));
        assertEquals("cancelled", ((Document) ((Document) update.getValue()).get("$push", Document.class)
                .get("logs", Document.class)).get("callStatus"));
    }
}
