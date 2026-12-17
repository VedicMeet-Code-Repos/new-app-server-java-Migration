package com.vedicmeet.appserver.cron;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.mongodb.client.FindIterable;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.InteraktClient;
import com.vedicmeet.appserver.integrations.PabblyClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LegacyCronServiceTest {

    @Test
    void dailyMaintenanceResetsExactNodeCounters() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> consultants = mock(MongoCollection.class);
        MongoCollection<Document> mappings = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(mongo.getCollection(Collections.CONSULTANT_LEAVE_MESSAGE_MAPPINGS)).thenReturn(mappings);
        when(consultants.updateMany(any(Document.class), any(Document.class)))
                .thenReturn(UpdateResult.acknowledged(3, 3L, null));
        when(mappings.updateMany(any(Document.class), any(Document.class)))
                .thenReturn(UpdateResult.acknowledged(4, 4L, null));

        LegacyCronService.MaintenanceResult result = service(mongo).resetDailyLimits();

        assertEquals(3, result.consultants());
        assertEquals(4, result.mappings());
        ArgumentCaptor<Bson> consultantUpdate = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> mappingUpdate = ArgumentCaptor.forClass(Bson.class);
        verify(consultants).updateMany(any(Bson.class), consultantUpdate.capture());
        verify(mappings).updateMany(any(Bson.class), mappingUpdate.capture());
        Document consultantSet = (Document) ((Document) consultantUpdate.getValue()).get("$set");
        Document mappingSet = (Document) ((Document) mappingUpdate.getValue()).get("$set");
        assertEquals(0, consultantSet.get("limit.liveSessions.current"));
        assertEquals(5, mappingSet.get("userMessageLimit"));
        assertEquals(5, mappingSet.get("consMessageLimit"));
    }

    @Test
    void fixedClockIsConvertedToIndiaTimeForBusinessWindows() {
        LegacyCronService service = service(mock(MongoTemplate.class));
        assertEquals("2026-09-09T12:00", service.nowIst().toString());
    }

    @Test
    void usedFirstPurchaseOfferCancelsMissedRetryAndTracksStatusAndLog() {
        ObjectId waitlistId = new ObjectId();
        Document missed = new Document("_id", waitlistId).append("user_id", "user-1")
                .append("consultant_id", "consultant-1").append("status", "missed")
                .append("coupon", new Document("type", "first_purchase"))
                .append("session_info", new Document("missedRetryCount", 0))
                .append("updatedAt", Date.from(Instant.parse("2026-09-09T06:00:00Z")));
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        FindIterable<Document> dueRows = mock(FindIterable.class);
        FindIterable<Document> busyRows = mock(FindIterable.class);
        FindIterable<Document> usedOfferRows = mock(FindIterable.class);
        MongoCursor<Document> cursor = mock(MongoCursor.class);
        WaitlistEntryTrackingService tracking = mock(WaitlistEntryTrackingService.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(waitlists.find(any(Bson.class))).thenReturn(dueRows, busyRows, usedOfferRows);
        when(dueRows.sort(any(Bson.class))).thenReturn(dueRows);
        when(dueRows.limit(anyInt())).thenReturn(dueRows);
        when(dueRows.iterator()).thenReturn(cursor);
        when(cursor.hasNext()).thenReturn(true, false);
        when(cursor.next()).thenReturn(missed);
        when(busyRows.projection(any(Bson.class))).thenReturn(busyRows);
        when(busyRows.first()).thenReturn(null);
        when(usedOfferRows.projection(any(Bson.class))).thenReturn(usedOfferRows);
        when(usedOfferRows.first()).thenReturn(new Document("_id", new ObjectId()));
        when(waitlists.updateOne(any(Bson.class), any(Bson.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(missed);

        LegacyCronService service = service(mongo);
        service.setWaitlistTracking(tracking);
        assertEquals(0, service.retryMissedCalls());

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).updateOne(filter.capture(), update.capture());
        assertEquals(waitlistId, ((Document) filter.getValue()).get("_id"));
        assertEquals("missed", ((Document) filter.getValue()).get("status"));
        assertEquals("canceled", ((Document) ((Document) update.getValue()).get("$set")).get("status"));
        verify(tracking).updated(missed, (Document) update.getValue());
    }

    private LegacyCronService service(MongoTemplate mongo) {
        return new LegacyCronService(mongo, mock(CallIntegrationOutboxService.class),
                mock(PabblyClient.class), mock(InteraktClient.class),
                Clock.fixed(Instant.parse("2026-09-09T06:30:00Z"), ZoneOffset.UTC),
                30, 24, 5, 100, 7, 1000, "FREE5MINUTES");
    }
}
