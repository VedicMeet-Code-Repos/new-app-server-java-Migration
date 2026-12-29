package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.vedicmeet.appserver.call.CallCancelService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.call.CallLifecycleService;
import com.vedicmeet.appserver.call.CallQueueService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Node 97c7dd7: toggling a mode off cancels initiated private_call rows of that effective mode. */
class ConsultantToggleOffCancelTest {
    static final String CONS = "consultant-1";

    MongoTemplate mongo = mock(MongoTemplate.class);
    CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
    CallCancelService cancel = mock(CallCancelService.class);
    CallQueueService queue = mock(CallQueueService.class);
    CallLifecycleService lifecycle = mock(CallLifecycleService.class);
    MongoCollection<Document> consultants = collection(), waitlists = collection(), rings = collection();
    List<Document> initiatedWaitlists = new ArrayList<>(), ringRows = new ArrayList<>();
    ConsultantIntegrationService service;

    @SuppressWarnings("unchecked") static MongoCollection<Document> collection() { return mock(MongoCollection.class); }

    @SuppressWarnings("unchecked") static FindIterable<Document> iterable(List<Document> rows) {
        FindIterable<Document> it = mock(FindIterable.class);
        when(it.first()).thenAnswer(i -> rows.isEmpty() ? null : rows.get(0));
        when(it.iterator()).thenAnswer(i -> {
            MongoCursor<Document> cursor = mock(MongoCursor.class);
            var inner = rows.iterator();
            when(cursor.hasNext()).thenAnswer(x -> inner.hasNext());
            when(cursor.next()).thenAnswer(x -> inner.next());
            return cursor;
        });
        return it;
    }

    @BeforeEach void setup() {
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.CALL_INITIATED)).thenReturn(rings);
        when(mongo.getCollection(argThat(n -> n != null && !List.of(Collections.CONSULTANTS, Collections.WAITLISTS,
                Collections.CALL_INITIATED).contains(n)))).thenAnswer(i -> {
            MongoCollection<Document> c = collection();
            when(c.find(any(Bson.class))).thenAnswer(x -> iterable(List.of()));
            return c;
        });
        when(consultants.find(any(Bson.class))).thenAnswer(i -> iterable(List.of(new Document("_id", CONS))));
        when(waitlists.find(any(Bson.class))).thenAnswer(i -> {
            Document q = (Document) i.getArgument(0);
            return iterable("initiated".equals(q.get("status")) ? initiatedWaitlists : List.of());
        });
        when(rings.find(any(Bson.class))).thenAnswer(i -> iterable(ringRows));
        service = new ConsultantIntegrationService(mongo, outbox, queue,
                lifecycle, cancel, mock(PushNotificationService.class),
                mock(SocketEventPublisher.class));
    }

    private Document javaWaitlist(String id, String mode, String courier) {
        Document info = new Document("mode", mode).append("callOwner", "java").append("callAttemptId", "att-" + id);
        if (courier != null) info.append("callModeCourier", courier);
        return new Document("_id", id).append("user_id", "user-" + id).append("consultant_id", CONS)
                .append("used_for", "private_call").append("status", "initiated").append("session_info", info);
    }

    private void toggleOff(String key) {
        service.availabilityChanged(new CallIntegrationOutboxService.ClaimedJob("job-1", "CONSULTANT_AVAILABILITY_CHANGED",
                new Document("consultantId", CONS).append("key", key).append("value", false), 0, List.of(), new Document()));
    }

    @Test void goingOnlineRingsWaitingUserAsConsultantWithoutAutoAcceptingUser() {
        CallQueueService.NextCaller next = new CallQueueService.NextCaller();
        next.callBy = "cons";
        next.userId = "user-1";
        next.consultantId = CONS;
        next.roomId = "room-1";
        next.callMode = "audio";
        when(queue.sendCallNotificationToNextUser(any(Document.class))).thenReturn(next);
        when(outbox.stepCompleted(any(), eq("online-notifications"))).thenReturn(true);

        service.availabilityChanged(new CallIntegrationOutboxService.ClaimedJob("job-1", "CONSULTANT_AVAILABILITY_CHANGED",
                new Document("consultantId", CONS).append("key", "isVoiceLive").append("value", true),
                0, List.of(), new Document()));

        verify(lifecycle).initiateCallAs("cons", "user-1", CONS, "room-1", "audio");
        assertEquals("false", com.vedicmeet.appserver.call.CallOpeningPayloads.user(
                "room-1", next.callBy, next.callMode, false, new Document(), 1).get("autoAccept"));
    }

    @Test void helperResolvesToggledOffModeAndExotelAsAudio() {
        assertEquals("chat", ConsultantIntegrationService.toggledOffMode("isChatLive"));
        assertEquals("audio", ConsultantIntegrationService.toggledOffMode("isVoiceLive"));
        assertEquals("video", ConsultantIntegrationService.toggledOffMode("isVideoLive"));
        assertTrue(ConsultantIntegrationService.matchesToggledOffMode(javaWaitlist("a", "chat", "exotel"), "audio"));
        assertFalse(ConsultantIntegrationService.matchesToggledOffMode(javaWaitlist("a", "chat", "exotel"), "chat"));
        assertTrue(ConsultantIntegrationService.matchesToggledOffMode(javaWaitlist("a", "chat", "livekit"), "chat"));
        assertTrue(ConsultantIntegrationService.matchesToggledOffMode(new Document(), "chat"), "missing mode defaults to chat");
        assertTrue(ConsultantIntegrationService.matchesToggledOffMode(
                new Document("consultantPayload", new Document("callMode", "video")), "video"));
    }

    @Test void voiceToggleOffCancelsInitiatedAudioAndExotelChatButNotChatOrVideo() {
        initiatedWaitlists.addAll(List.of(javaWaitlist("A", "audio", null), javaWaitlist("X", "chat", "exotel"),
                javaWaitlist("C", "chat", null), javaWaitlist("V", "video", null)));
        toggleOff("isVoiceLive");
        verify(cancel).cancelPendingAttempt("A", "user-A", CONS, "att-A");
        verify(cancel).cancelPendingAttempt("X", "user-X", CONS, "att-X");
        verify(cancel, never()).cancelPendingAttempt(eq("C"), any(), any(), any());
        verify(cancel, never()).cancelPendingAttempt(eq("V"), any(), any(), any());
    }

    @Test void chatToggleOffLeavesExotelAudioAlone() {
        initiatedWaitlists.addAll(List.of(javaWaitlist("X", "chat", "exotel"), javaWaitlist("C", "chat", null)));
        toggleOff("isChatLive");
        verify(cancel).cancelPendingAttempt("C", "user-C", CONS, "att-C");
        verify(cancel, never()).cancelPendingAttempt(eq("X"), any(), any(), any());
    }

    @Test void cancelledRowsGetStatusGuardedOfflineLog() {
        initiatedWaitlists.add(javaWaitlist("A", "audio", null));
        toggleOff("isVoiceLive");
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).updateOne(filter.capture(), update.capture());
        Document f = (Document) filter.getValue();
        assertEquals(new Document("$in", List.of("initiated", "waiting")), f.get("status"));
        Document push = (Document) ((Document) update.getValue()).get("$push");
        assertEquals("cancelled - consultant went offline", ((Document) push.get("logs")).get("callStatus"));
        assertEquals("canceled", ((Document) ((Document) update.getValue()).get("$set")).get("status"));
    }

    @Test void unacceptedRingsAreStillCancelledRegardlessOfModeAndNotDoubleCancelled() {
        initiatedWaitlists.add(javaWaitlist("A", "audio", null));
        ringRows.add(new Document("owner", "java").append("attemptId", "att-A").append("roomId", "A"));
        ringRows.add(new Document("owner", "java").append("attemptId", "att-R").append("roomId", "R"));
        toggleOff("isVoiceLive");
        verify(cancel, times(1)).cancelPendingAttempt("A", "user-A", CONS, "att-A");
        verify(cancel).cancelPendingAttempt("R", null, CONS, "att-R");
        verify(cancel, never()).cancelPendingAttempt(eq("A"), isNull(), any(), any());
    }
}
