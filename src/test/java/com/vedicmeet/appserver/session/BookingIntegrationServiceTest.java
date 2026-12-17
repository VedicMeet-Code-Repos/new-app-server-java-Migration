package com.vedicmeet.appserver.session;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.call.CallLifecycleService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BookingIntegrationServiceTest {

    @Test
    void callInitiationJobDelegatesExactCorrelationIds() {
        Fixture f = fixture();
        CallIntegrationOutboxService.ClaimedJob job = job("CALL_INITIATE", new Document()
                .append("userId", "U").append("consultantId", "C")
                .append("waitlistId", "W").append("callMode", "audio"));

        f.service.initiate(job);

        verify(f.calls).initiateCall("U", "C", "W", "audio");
    }

    @Test
    void chatFormJobUsesPersistedThreadAndForm() {
        Fixture f = fixture();
        Document form = new Document("question", "career");

        f.service.feedChatForm(job("BOOKING_CHAT_FORM", new Document("threadId", "T")
                .append("form", form)));

        verify(f.forms).deliver(argThat(job->"T".equals(job.payload().get("threadId"))&&form.equals(job.payload().get("form"))));
    }

    @Test
    void uncertainFormDeliveryPropagatesReviewRatherThanAcknowledgingIt() {
        Fixture f = fixture();
        doThrow(new BookingChatFormDeliveryService.ReviewRequired("BOOKING_CHAT_DELIVERY_OUTCOME_UNKNOWN")).when(f.forms).deliver(any());

        assertThrows(IllegalStateException.class, () -> f.service.feedChatForm(
                job("BOOKING_CHAT_FORM", new Document("threadId", "T")
                        .append("form", new Document()))));
    }

    @Test
    void instantPostBookingNotifiesConsultantAndRecordsCompletedSteps() {
        Fixture f = fixture();
        ObjectId userId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        findResult(f.users, new Document("_id", userId).append("name", "Asha"));
        findResult(f.consultants, new Document("_id", consultantId)
                .append("device", new Document("fcmToken", List.of("token-1"))));
        when(f.outbox.stepCompleted(any(), anyString())).thenReturn(false);

        f.service.postBooking(job("BOOKING_POST_PROCESSING", new Document("userId", userId)
                .append("consultantId", consultantId).append("waitlistId", "W")
                .append("scheduled", false)));

        verify(f.push).sendNotificationAndCons(eq("cons"), eq("token-1"),
                contains("waitlist"), anyMap(), eq("New User in Waitlist"), eq("cons"));
        verify(f.outbox).markStep("JOB", "consultant-notification");
        verify(f.outbox).markStep("JOB", "traffic-source");
        verify(f.notifications).updateOne(any(Document.class), any(Document.class), any());
    }

    @Test
    void completedStepsAreNotRepeatedOnRetry() {
        Fixture f = fixture();
        ObjectId userId = new ObjectId();
        ObjectId consultantId = new ObjectId();
        findResult(f.users, new Document("_id", userId));
        findResult(f.consultants, new Document("_id", consultantId)
                .append("device", new Document("fcmToken", List.of("token-1"))));
        when(f.outbox.stepCompleted(any(), anyString())).thenReturn(true);

        f.service.postBooking(job("BOOKING_POST_PROCESSING", new Document("userId", userId)
                .append("consultantId", consultantId).append("waitlistId", "W")
                .append("scheduled", false)));

        verifyNoInteractions(f.push);
        verify(f.notifications, never()).updateOne(any(Document.class), any(Document.class), any());
        verify(f.outbox, never()).markStep(anyString(), anyString());
    }

    @SuppressWarnings("unchecked")
    private static Fixture fixture() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        @SuppressWarnings("unchecked") MongoCollection<Document> origins=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS)).thenReturn(origins);
        findResult(origins,null); // this fixture represents an old, unversioned continuation
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        when(outbox.currentClaim(any())).thenAnswer(i->{var j=i.getArgument(0,CallIntegrationOutboxService.ClaimedJob.class);return new Document("_id",j.id()).append("type",j.type()).append("payload",j.payload());});
        CallLifecycleService calls = mock(CallLifecycleService.class);
        PushNotificationService push = mock(PushNotificationService.class);
        BookingChatFormDeliveryService forms = mock(BookingChatFormDeliveryService.class);
        MongoCollection<Document> users = mock(MongoCollection.class);
        MongoCollection<Document> consultants = mock(MongoCollection.class);
        MongoCollection<Document> notifications = mock(MongoCollection.class);
        MongoCollection<Document> explores = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(mongo.getCollection(Collections.NOTIFICATION_RECORDS)).thenReturn(notifications);
        when(mongo.getCollection(Collections.EXPLORES)).thenReturn(explores);
        return new Fixture(new BookingIntegrationService(mongo, outbox, calls, push, forms),
                outbox, calls, push, forms, users, consultants, notifications);
    }

    @SuppressWarnings("unchecked")
    private static void findResult(MongoCollection<Document> collection, Document result) {
        FindIterable<Document> iterable = mock(FindIterable.class);
        when(collection.find(any(Document.class))).thenReturn(iterable);
        when(iterable.first()).thenReturn(result);
    }

    private static CallIntegrationOutboxService.ClaimedJob job(String type, Document payload) {
        return new CallIntegrationOutboxService.ClaimedJob("JOB", type, payload, 1, List.of(),
                new Document("_id", "JOB"));
    }

    private record Fixture(BookingIntegrationService service,
                           CallIntegrationOutboxService outbox,
                           CallLifecycleService calls,
                           PushNotificationService push,
                           BookingChatFormDeliveryService forms,
                           MongoCollection<Document> users,
                           MongoCollection<Document> consultants,
                           MongoCollection<Document> notifications) {}
}
