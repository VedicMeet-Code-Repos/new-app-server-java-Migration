package com.vedicmeet.appserver.consultant;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConsultantPreferenceOnlineTimeTest {

    @Test
    void liveAvailabilityUpdateReconcilesFromTheUpdatedSessionsStatus() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        ConsultantOnlineTimeService onlineTime = mock(ConsultantOnlineTimeService.class);
        MongoCollection<Document> consultants = mock(MongoCollection.class);
        ObjectId id = new ObjectId();
        Document status = new Document("isChatLive", true).append("isVoiceLive", false).append("isVideoLive", false);
        Document updated = new Document("_id", id).append("sessionsStatus", status);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(consultants.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(updated);

        new ConsultantPreferenceService(mongo, outbox, onlineTime).updateSessionStatus(
                new Document("_id", id), "isChatLive", true, null);

        verify(onlineTime).handleAvailabilityToggle(id.toHexString(), "isChatLive", true, status);
    }
}
