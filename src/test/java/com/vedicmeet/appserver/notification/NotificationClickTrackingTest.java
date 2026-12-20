package com.vedicmeet.appserver.notification;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.migration.MigrationWrite;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.collection;
import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Node 554e0d9 POST /v1/notification/track_click and the first-open counting shared with mark_read. */
class NotificationClickTrackingTest {

    private final ObjectId userId = new ObjectId();
    private final Document user = new Document("_id", userId);
    private MongoCollection<Document> notifications;
    private MongoCollection<Document> scheduled;
    private MongoCollection<Document> deliveries;
    private MongoCollection<Document> trackings;
    private MongoCollection<Document> batches;
    private NotificationService service;

    @BeforeEach
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        notifications = collection(mongo, Collections.NOTIFICATIONS);
        scheduled = collection(mongo, Collections.SCHEDULED_NOTIFICATIONS);
        deliveries = collection(mongo, "vedicmeet_automation_deliveries");
        trackings = collection(mongo, "notification_trackings");
        batches = collection(mongo, "notification_batches");
        service = new NotificationService(mongo);
    }

    private void flipResult(long modified) {
        when(notifications.updateOne(any(Bson.class), any(Bson.class)))
                .thenReturn(UpdateResult.acknowledged(modified, modified, null));
    }

    @Test
    void routeIsAWriteForUsersAndConsultants() throws Exception {
        var method = NotificationController.class.getMethod("trackClick",
                com.vedicmeet.appserver.security.AuthPrincipal.class, Map.class);
        assertNotNull(method.getAnnotation(MigrationWrite.class));
    }

    @Test
    void withoutAnyCampaignIdOrTitleAndBodyNothingIsTracked() {
        assertEquals(Map.of("tracked", false, "reason", "no_campaign_id"), service.trackClick(Map.of(), user));
        assertEquals(Map.of("tracked", false, "reason", "no_campaign_id"),
                service.trackClick(Map.of("title", "only a title"), user));
        verify(notifications, never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void aTappedScheduledCampaignCountsOneUniqueClickOnTheCampaign() {
        ObjectId campaign = new ObjectId(), rowId = new ObjectId();
        var stub1 = find(List.of());
        var stub2 = find(List.of(new Document("_id", rowId)
                .append("data", new Document("scheduledNotificationId", campaign.toHexString()))));
        when(notifications.find(any(Bson.class))).thenReturn(stub1, stub2);
        flipResult(1);

        Map<String, Object> result = service.trackClick(
                Map.of("scheduledNotificationId", campaign.toHexString()), user);

        assertEquals(Map.of("tracked", true, "reason", "counted"), result);
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(notifications).updateOne(filter.capture(), update.capture());
        assertEquals(new Document("_id", rowId).append("clickedByReceiver", new Document("$ne", userId)),
                filter.getValue());
        assertEquals(new Document("$addToSet",
                new Document("clickedByReceiver", userId).append("readByReceiver", userId)), update.getValue());
        verify(scheduled).updateOne(new Document("_id", campaign),
                new Document("$inc", new Document("clickCount", 1)));
    }

    @Test
    void aUserAlreadyCountedForTheCampaignIsNotCountedAgain() {
        ObjectId campaign = new ObjectId();
        var stub3 = find(List.of(new Document("_id", new ObjectId())));
        when(notifications.find(any(Bson.class))).thenReturn(stub3);

        Map<String, Object> result = service.trackClick(
                Map.of("scheduledNotificationId", campaign.toHexString()), user);

        assertEquals(Map.of("tracked", false, "reason", "already_counted"), result);
        verify(notifications, never()).updateOne(any(Bson.class), any(Bson.class));
        verify(scheduled, never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void anUnknownInboxRowIsReported() {
        var stub4 = find(List.of());
        when(notifications.find(any(Bson.class))).thenReturn(stub4);

        assertEquals(Map.of("tracked", false, "reason", "inbox_row_not_found"),
                service.trackClick(Map.of("notificationId", new ObjectId().toHexString()), user));
    }

    @Test
    void titleAndBodyFallbackMatchesTheLastSevenDaysOfThisUsersRows() {
        var stub5 = find(List.of());
        when(notifications.find(any(Bson.class))).thenReturn(stub5);

        service.trackClick(Map.of("title", "Offer", "body", "20% off"), user);

        ArgumentCaptor<Bson> query = ArgumentCaptor.forClass(Bson.class);
        verify(notifications).find(query.capture());
        Document q = (Document) query.getValue();
        assertEquals(userId, q.get("receiverId"));
        assertEquals("Offer", q.get("title"));
        assertEquals("20% off", q.get("message"));
        assertNotNull(q.get("createdAt", Document.class).get("$gte"));
    }

    @Test
    void thePushThatLostTheRaceDoesNotCountTheCampaignAgain() {
        ObjectId rowId = new ObjectId();
        flipResult(0);

        assertEquals(false, service.registerFirstOpen(new Document("_id", rowId)
                .append("data", new Document("scheduledNotificationId", new ObjectId().toHexString())), userId));
        verify(scheduled, never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void firstOpenOfABatchOrAutomationNotificationUpdatesItsTrackingRows() {
        ObjectId batch = new ObjectId(), delivery = new ObjectId();
        flipResult(1);
        when(trackings.updateOne(any(Bson.class), any(Bson.class))).thenReturn(UpdateResult.acknowledged(1, 1L, null));

        service.registerFirstOpen(new Document("_id", new ObjectId()).append("data",
                new Document("batchId", batch.toHexString()).append("automationDeliveryId", delivery.toHexString())),
                userId);

        ArgumentCaptor<Bson> deliveryUpdate = ArgumentCaptor.forClass(Bson.class);
        verify(deliveries).updateOne(org.mockito.ArgumentMatchers.eq(
                new Document("_id", delivery).append("userId", userId).append("openedAt", null)), deliveryUpdate.capture());
        assertNotNull(((Document) ((Document) deliveryUpdate.getValue()).get("$set")).get("openedAt"));
        verify(batches).updateOne(new Document("_id", batch), new Document("$inc", new Document("totalClicked", 1)));
    }

    @Test
    void markReadIsNowTheSameFirstOpen() {
        ObjectId rowId = new ObjectId();
        var stub6 = find(List.of(new Document("_id", rowId)));
        when(notifications.find(any(Bson.class))).thenReturn(stub6);
        flipResult(1);

        service.markRead(user, rowId.toHexString());

        verify(notifications).updateOne(new Document("_id", rowId).append("clickedByReceiver",
                        new Document("$ne", userId)),
                new Document("$addToSet", new Document("clickedByReceiver", userId).append("readByReceiver", userId)));
    }
}
