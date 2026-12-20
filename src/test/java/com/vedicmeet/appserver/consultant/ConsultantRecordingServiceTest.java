package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.media.LiveKitProvider;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsultantRecordingServiceTest {

    private MongoCollection<Document> waitlists;
    private FindIterable<Document> waitlistQuery;
    private LiveKitProvider liveKit;
    private ConsultantRecordingService service;
    private Document actor;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        waitlists = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        liveKit = mock(LiveKitProvider.class);
        service = new ConsultantRecordingService(mongo, liveKit,
                new AppConstants("test-bucket", "ap-south-1"));
        actor = new Document("_id", new ObjectId());
    }

    @Test
    void tokenDefaultsRoomIdentityAndPublishPermission() {
        when(liveKit.participantToken(anyString(), anyString(), eq(true)))
                .thenReturn(Map.of("token", "T"));
        assertEquals("T", service.token(actor, Map.of()).get("token"));
        verify(liveKit).participantToken(startsWith("room_"), eq(actor.getObjectId("_id").toHexString()), eq(true));
    }

    @Test
    void startRecordingUpdatesWaitlistByIdWithoutOwnershipCheckLikeNode() {
        ObjectId waitlistId = new ObjectId();
        Document egress = new Document("egressId", "EG-1")
                .append("fileResults", List.of(new Document("location",
                        "s3://test-bucket/recordings/file name.ogg")));
        when(liveKit.activeRecordings("room-1")).thenReturn(List.of());
        ObjectId waitlistConsultant = new ObjectId(), waitlistUser = new ObjectId();
        waitlistQueryFor(waitlistId, waitlistConsultant.toHexString(), waitlistUser.toHexString());
        when(liveKit.startRecording("room-1", waitlistId.toHexString(), false,
                waitlistConsultant.toHexString(), waitlistUser.toHexString())).thenReturn(egress);

        assertSame(egress, service.start(actor,
                Map.of("roomName", "room-1", "waitlistId", waitlistId.toHexString())));

        ArgumentCaptor<Document> update = ArgumentCaptor.forClass(Document.class);
        verify(waitlists).updateOne(eq(new Document("_id", waitlistId)), update.capture());
        Document set = (Document) update.getValue().get("$set");
        assertEquals("EG-1", set.get("egressId"));
        assertEquals("active", set.get("egressStatus"));
        assertEquals("https://test-bucket.s3.ap-south-1.amazonaws.com/recordings/file%20name.ogg",
                set.get("recordingUrl"));
        assertEquals(new Document("recordingUrls",
                "https://test-bucket.s3.ap-south-1.amazonaws.com/recordings/file%20name.ogg"),
                update.getValue().get("$addToSet"));
        Document recording = (Document) ((Document) update.getValue().get("$push")).get("recordings");
        assertEquals("EG-1", recording.get("egressId"));
        assertEquals(set.get("recordingUrl"), recording.get("url"));
        assertInstanceOf(Date.class, recording.get("startedAt"));
        assertEquals("active", recording.get("status"));
    }

    /** Node loads the waitlist first: its consultant_id / user_id become the egress identities. */
    @SuppressWarnings("unchecked")
    private void waitlistQueryFor(ObjectId waitlistId, String consultantId, String userId) {
        FindIterable<Document> found = mock(FindIterable.class);
        when(found.first()).thenReturn(new Document("_id", waitlistId)
                .append("consultant_id", consultantId).append("user_id", userId));
        when(waitlists.find(new Document("_id", waitlistId))).thenReturn(found);
    }

    @Test
    void invalidWaitlistIdIsUsedAsSessionPrefixButDoesNotUpdateWaitlist() {
        Document egress = new Document("egressId", "EG-2");
        when(liveKit.activeRecordings("room")).thenReturn(List.of());
        String me = actor.getObjectId("_id").toHexString();
        when(liveKit.startRecording("room", "invalid", false, me, null)).thenReturn(egress);
        assertSame(egress, service.start(actor, Map.of("roomName", "room", "waitlistId", "invalid")));
        verify(liveKit).startRecording("room", "invalid", false, me, null);
        verifyNoInteractions(waitlists);
    }

    @Test
    void activeRecordingReturnsTheFirstListedEgressWithoutStartingAnother() {
        Document first = new Document("egressId", "EG-old").append("status", "EGRESS_COMPLETE");
        Document active = new Document("egressId", "EG-active").append("status", "EGRESS_ACTIVE");
        when(liveKit.activeRecordings("room")).thenReturn(List.of(first, active));

        ConsultantRecordingService.RouteResult result =
                service.startRoute(actor, Map.of("roomName", "room", "isVideo", true));

        assertEquals(200, result.status());
        assertEquals("Recording already active for this room", result.body().get("message"));
        assertSame(first, result.body().get("data"));
        verify(liveKit, never()).startRecording(anyString(), any(), anyBoolean(), any(), any());
        verifyNoInteractions(waitlists);
    }

    @Test
    void activeLookupFailureContinuesWithRequestedVideoRecording() {
        when(liveKit.activeRecordings("room")).thenThrow(new IllegalStateException("lookup failed"));
        Document egress = new Document("egressId", "EG-video");
        String me = actor.getObjectId("_id").toHexString();
        when(liveKit.startRecording("room", null, true, me, null)).thenReturn(egress);

        assertSame(egress, service.start(actor, Map.of("roomName", "room", "isVideo", true)));

        verify(liveKit).startRecording("room", null, true, me, null);
        verifyNoInteractions(waitlists);
    }

    @Test
    void startRouteMatchesNodeRoomNameValidationStatusAndBody() {
        ConsultantRecordingService.RouteResult result = service.startRoute(actor, Map.of("roomName", ""));
        assertEquals(400, result.status());
        assertEquals(Map.of("success", false, "message", "roomName required"), result.body());
        verifyNoInteractions(liveKit, waitlists);
    }

    @Test
    void stopWithoutAnActiveEgressIsIdempotent() {
        when(liveKit.activeRecordings("room-1")).thenReturn(List.of());
        ConsultantRecordingService.StopResult result = service.stop(actor, Map.of("roomName", "room-1"));
        assertEquals("No active recording found to stop", result.message());
        assertNull(result.data());
        verify(liveKit, never()).stopRecording(anyString());
    }

    @Test
    void stopUsesIdOnlyProjectionAndClearsEgressWithoutOwnershipFilter() {
        ObjectId waitlistId = new ObjectId();
        find(new Document("_id", waitlistId).append("egressId", "EG-3")
                .append("recordingUrl", "https://existing/recording.ogg"));
        Document stopped = new Document("egress_id", "EG-3").append("result",
                new Document("value", new Document("location", "test-bucket/recordings/final.ogg")));
        when(liveKit.stopRecording("EG-3")).thenReturn(stopped);

        ConsultantRecordingService.StopResult result = service.stop(actor,
                Map.of("waitlistId", waitlistId.toHexString()));

        assertEquals("Recording stopped", result.message());
        assertSame(stopped, result.data());
        verify(waitlists).find(new Document("_id", waitlistId));
        verify(waitlistQuery).projection(new Document("egressId", 1)
                .append("recordingUrl", 1).append("egressStatus", 1));
        verify(waitlists).updateOne(new Document("_id", waitlistId),
                new Document("$set", new Document("egressStatus", "ending")
                        .append("recordingUrl",
                                "https://test-bucket.s3.ap-south-1.amazonaws.com/recordings/final.ogg"))
                        .append("$unset", new Document("egressId", ""))
                        .append("$addToSet", new Document("recordingUrls",
                                "https://test-bucket.s3.ap-south-1.amazonaws.com/recordings/final.ogg")));
    }

    @Test
    void failedProviderStopStillMarksWaitlistEndingAndReturnsSuccessWithNullData() {
        ObjectId waitlistId = new ObjectId();
        find(new Document("_id", waitlistId).append("egressId", "EG-4")
                .append("recordingUrl", "https://existing/recording.ogg"));
        when(liveKit.stopRecording("EG-4")).thenThrow(new IllegalStateException("provider unavailable"));

        ConsultantRecordingService.RouteResult result = service.stopRoute(actor,
                Map.of("waitlistId", waitlistId.toHexString()));

        assertEquals(200, result.status());
        assertEquals(true, result.body().get("success"));
        assertEquals("Recording stopped", result.body().get("message"));
        assertNull(result.body().get("data"));
        verify(waitlists).updateOne(new Document("_id", waitlistId),
                new Document("$set", new Document("egressStatus", "ending")
                        .append("recordingUrl", "https://existing/recording.ogg"))
                        .append("$unset", new Document("egressId", ""))
                        .append("$addToSet", new Document("recordingUrls", "https://existing/recording.ogg")));
    }

    @SuppressWarnings("unchecked")
    private void find(Document value) {
        waitlistQuery = mock(FindIterable.class);
        when(waitlistQuery.first()).thenReturn(value);
        when(waitlistQuery.projection(any(Bson.class))).thenReturn(waitlistQuery);
        when(waitlists.find(any(Bson.class))).thenReturn(waitlistQuery);
    }
}
