package com.vedicmeet.appserver.notification;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.migration.MigrationWrite;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConsultationFollowUpNotificationNodeParityTest {

    private static final ObjectId USER_ID = new ObjectId("507f1f77bcf86cd799439011");
    private static final ObjectId CONSULTANT_ID = new ObjectId("507f1f77bcf86cd799439012");

    @Test
    void missingRequiredFieldsReturnNode400BeforeDatabaseAccess() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        PushNotificationService notifications = mock(PushNotificationService.class);
        ConsultationFollowUpNotificationService service = service(mongo, notifications);

        ConsultationFollowUpNotificationService.RouteResult result = service.send(Map.of("threadId", "thread"));

        assertEquals(400, result.status());
        assertEquals(Map.of("success", false,
                "message", "threadId, senderId and recipientId are required"), result.body());
        verify(mongo, never()).getCollection(anyString());
    }

    @Test
    void missingWaitlistReturnsHttp200BusinessFailure() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> collection = mock(MongoCollection.class);
        FindIterable<Document> query = mock(FindIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(collection);
        when(collection.find(any(Bson.class))).thenReturn(query);
        when(query.first()).thenReturn(null);

        ConsultationFollowUpNotificationService.RouteResult result =
                service(mongo, mock(PushNotificationService.class)).send(request());

        assertEquals(200, result.status());
        assertEquals(Map.of("success", false, "message", "Waitlist not found for thread"), result.body());
        verify(collection).find(new Document("threadId", "thread-1"));
    }

    @Test
    void senderMismatchSkipsLookupAndNotificationLikeNode() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> collection = mock(MongoCollection.class);
        FindIterable<Document> query = mock(FindIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(collection);
        when(collection.find(any(Bson.class))).thenReturn(query);
        when(query.first()).thenReturn(new Document("threadId", "thread-1")
                .append("consultant_id", CONSULTANT_ID).append("user_id", USER_ID));
        PushNotificationService notifications = mock(PushNotificationService.class);

        ConsultationFollowUpNotificationService.RouteResult result =
                service(mongo, notifications).send(requestWith("senderId", new ObjectId("507f1f77bcf86cd799439099")));

        assertEquals(200, result.status());
        assertEquals(Map.of("success", true, "message", "Skipped: sender is not consultant"), result.body());
        verify(mongo).getCollection(Collections.WAITLISTS);
        verify(notifications, never()).send(anyString(), any(), anyString(), anyString(),
                anyMap(), any(), anyBoolean(), anyMap());
    }

    @Test
    void sendsExpectedPayloadAndUsesExactMongoFilters() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        MongoCollection<Document> users = mock(MongoCollection.class);
        MongoCollection<Document> consultants = mock(MongoCollection.class);
        FindIterable<Document> waitlistQuery = mock(FindIterable.class);
        FindIterable<Document> userQuery = mock(FindIterable.class);
        FindIterable<Document> consultantQuery = mock(FindIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(waitlists.find(any(Bson.class))).thenReturn(waitlistQuery);
        when(users.find(any(Bson.class))).thenReturn(userQuery);
        when(consultants.find(any(Bson.class))).thenReturn(consultantQuery);
        when(waitlistQuery.first()).thenReturn(new Document("threadId", "thread-1")
                .append("consultant_id", CONSULTANT_ID).append("user_id", USER_ID));
        when(userQuery.first()).thenReturn(new Document("_id", USER_ID)
                .append("device", new Document("fcmToken", List.of("fcm-token"))));
        when(consultantQuery.first()).thenReturn(new Document("_id", CONSULTANT_ID)
                .append("accountName", "Consultant Name").append("profileImage", "/profile.png"));

        PushNotificationService notifications = mock(PushNotificationService.class);
        ConsultationFollowUpNotificationService service = service(mongo, notifications);
        ConsultationFollowUpNotificationService.RouteResult result = service.send(request());

        assertEquals(200, result.status());
        assertEquals(Map.of("success", true, "message", "Follow-up notification sent"), result.body());
        verify(waitlists).find(new Document("threadId", "thread-1"));
        verify(users).find(new Document("_id", USER_ID));
        verify(consultants).find(new Document("_id", CONSULTANT_ID));
        verify(notifications).send(eq("user"), eq("fcm-token"), eq("Consultant Name"),
                eq("Please follow up"),
                argThat(data -> data.equals(Map.of(
                        "type", "consultation_follow_up",
                        "threadId", "thread-1",
                        "consultantId", CONSULTANT_ID.toString(),
                        "chatTitle", "Consultant Name",
                        "chatBody", "Please follow up",
                        "chatPersonName", "Consultant Name",
                        "chatPersonIcon", "https://bucket.s3.region.amazonaws.com/profile.png",
                        "chatReplyActionTitle", "Open"))),
                isNull(), eq(true), eq(Map.of()));
    }

    @Test
    void routeForwardsServiceStatusAndBodyAndIsWriteGated() throws Exception {
        Method method = NotificationOpenController.class.getMethod(
                "consultationFollowUp", Map.class);
        assertNotNull(method.getAnnotation(MigrationWrite.class));

        ConsultationFollowUpNotificationService followUp =
                mock(ConsultationFollowUpNotificationService.class);
        Map<String, Object> responseBody = Map.of("success", false, "message", "Node response");
        when(followUp.send(any())).thenReturn(
                new ConsultationFollowUpNotificationService.RouteResult(503, responseBody));
        ResponseEntity<Map<String, Object>> response =
                new NotificationOpenController(followUp, mock(QuickQueryNotificationOpenService.class)).consultationFollowUp(request());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals(responseBody, response.getBody());
    }

    private static ConsultationFollowUpNotificationService service(
            MongoTemplate mongo, PushNotificationService notifications) {
        return new ConsultationFollowUpNotificationService(mongo, notifications,
                new AppConstants("bucket", "region"));
    }

    private static Map<String, Object> request() {
        return requestWith("senderId", CONSULTANT_ID);
    }

    private static Map<String, Object> requestWith(String senderKey, Object senderId) {
        return Map.of("threadId", "thread-1", senderKey, senderId, "recipientId", USER_ID,
                "message", "Please follow up");
    }
}
