package com.vedicmeet.appserver.admin;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminFlagServiceTest {

    @Test
    void updateRequiresFlagIdBeforeAnyDatabaseWrite() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        AdminFlagService service = service(mongo);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.update(Map.of("status", "resolved")));

        assertEquals("FLAG_ID_REQUIRE", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void refundRequestRequiresFlagIdBeforeAnyDatabaseWrite() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        AdminFlagService service = service(mongo);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.refundRequest(Map.of("status", "resolved")));

        assertEquals("FLAG_ID_REQUIRE", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void refundRequestTracksTheWaitlistLogUpdate() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        AdminMongoSupport support = mock(AdminMongoSupport.class);
        WaitlistEntryTrackingService tracking = mock(WaitlistEntryTrackingService.class);
        ObjectId flagId = new ObjectId();
        ObjectId waitlistId = new ObjectId();
        Document flag = new Document("flag_status", "pending")
                .append("flag_type", "refund_request")
                .append("waitlist_id", waitlistId);
        ObjectId userId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        Document waitlist = new Document("_id", waitlistId)
                .append("status", "completed")
                .append("user_id", userId)
                .append("consultant_id", consultantId)
                .append("onCompletion", new Document("consultantAmount", 25));
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(waitlist);
        when(support.findById(Collections.FLAG_LOGS, flagId)).thenReturn(flag);
        MongoCollection<Document> flags = collection(mongo, Collections.FLAG_LOGS);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        collection(mongo, Collections.USERS);
        collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> waitlistFind = mock(FindIterable.class);
        when(waitlists.find(any(Bson.class))).thenReturn(waitlistFind);
        when(waitlistFind.first()).thenReturn(waitlist);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(waitlist);

        AdminFlagService service = new AdminFlagService(mongo, support, mock(PushNotificationService.class));
        service.setWaitlistTracking(tracking);
        assertEquals("Successfully updated flag status!",
                service.refundRequest(Map.of("flagId", flagId.toHexString(), "status", "resolved")));

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).findOneAndUpdate(filter.capture(), update.capture(), any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("_id", waitlistId), filter.getValue());
        Document updateDocument = (Document) update.getValue();
        assertEquals(true, updateDocument.get("$set", Document.class).get("onCompletion.isAmountRefunded"));
        assertEquals("refunded", updateDocument.get("$push", Document.class).get("logs", Document.class).get("callStatus"));
        verify(tracking).beforeUpdate(filter.getValue());
        verify(tracking).updated(waitlist, updateDocument);
    }

    @Test
    void getFlagsRequiresConsultantIdBeforeAnyDatabaseRead() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        AdminFlagService service = service(mongo);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.getFlags(Map.of()));

        assertEquals("CONSULTANT_ID_REQUIRE", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void listPipelineStagesAreValidParsedDocuments() {
        List<Document> pipeline = assertDoesNotThrow(() -> AdminFlagService.listPipeline(
                new Document("flag_status", "pending"), new Document("createdAt", -1), 0, 1000));

        assertEquals(14, pipeline.size());
        assertEquals(new Document("flag_status", "pending"), pipeline.get(0).get("$match"));
        assertEquals(new Document("createdAt", -1), pipeline.get(11).get("$sort"));
        assertEquals(0, pipeline.get(12).get("$skip"));
        assertEquals(1000, pipeline.get(13).get("$limit"));
    }

    private AdminFlagService service(MongoTemplate mongo) {
        return new AdminFlagService(mongo, new AdminMongoSupport(mongo), mock(PushNotificationService.class));
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> collection = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(collection);
        return collection;
    }
}
