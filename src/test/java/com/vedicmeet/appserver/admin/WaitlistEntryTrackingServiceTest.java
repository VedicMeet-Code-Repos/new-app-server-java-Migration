package com.vedicmeet.appserver.admin;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WaitlistEntryTrackingServiceTest {

    @Test
    void trackingIsDisabledUnlessBothGatesAreEnabled() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        AdminCountTrackingService tracking = mock(AdminCountTrackingService.class);
        WaitlistEntryTrackingService service = new WaitlistEntryTrackingService(mongo, tracking, true, false);

        service.saved(new Document("_id", new ObjectId()).append("status", "waiting"));
        assertNull(service.beforeUpdate(new Document("_id", new ObjectId())));
        service.updated(new Document("_id", new ObjectId()).append("status", "waiting"),
                new Document("$push", new Document("logs", new Document("callStatus", "started"))));

        verifyNoInteractions(mongo, tracking);
    }

    @Test
    void savedWaitingSessionCreatesSystemTrackingForTheActiveAdmin() {
        Fixture fixture = new Fixture();
        ObjectId waitlistId = new ObjectId();
        Document entry = new Document("_id", waitlistId).append("status", "waiting")
                .append("used_for", "session").append("createdAt", new java.util.Date())
                .append("priority", 2).append("requested_time", 900);

        fixture.service.saved(entry);

        var body = fixture.capturedBodies.get(0);
        assertEquals("booked_session", body.get("type"));
        assertEquals(waitlistId.toHexString(), body.get("entryId"));
        assertEquals("system", body.get("source"));
        assertEquals("new", body.get("status"));
        assertEquals("medium", body.get("priority"));
        Document metadata = (Document) body.get("metadata");
        assertEquals("created", metadata.get("action"));
        assertEquals(true, metadata.get("isSessionEntry"));
        assertFalse(metadata.containsKey("trackedStatus"));
        verify(fixture.tracking).trackEntry(fixture.adminId.toHexString(), body);
    }

    @Test
    void statusAndLogChangesMirrorNodeTransitionTrackingOrder() {
        Fixture fixture = new Fixture();
        ObjectId waitlistId = new ObjectId();
        Document previous = new Document("_id", waitlistId).append("status", "waiting")
                .append("used_for", "private_call").append("createdAt", new java.util.Date())
                .append("priority", 1).append("requested_time", 300);
        Document update = new Document("$set", new Document("status", "progress"))
                .append("$push", new Document("logs", new Document("callStatus", "started")));

        fixture.service.updated(previous, update);

        assertEquals(4, fixture.capturedBodies.size());
        assertTransition(fixture.capturedBodies.get(0), waitlistId, "waiting", "progress");
        assertTransition(fixture.capturedBodies.get(1), waitlistId, "progress", "progress");
        assertTransition(fixture.capturedBodies.get(2), waitlistId, "waiting", "waiting");
        assertTransition(fixture.capturedBodies.get(3), waitlistId, "progress", "waiting");
    }

    @Test
    void unrelatedUpdatesAndMissingAdminDoNotCreateTrackingRows() {
        Fixture fixture = new Fixture();
        fixture.admins.firstResult = null;
        Document entry = new Document("_id", new ObjectId()).append("status", "waiting");
        fixture.service.saved(entry);
        fixture.service.updated(entry, new Document("$set", new Document("updatedAt", new java.util.Date())));

        verify(fixture.tracking, never()).trackEntry(any(), any());
        assertEquals(0, fixture.capturedBodies.size());
    }

    private static void assertTransition(Map<String, Object> body, ObjectId id, String trackedStatus,
                                         String currentStatus) {
        String expectedType = switch (trackedStatus) {
            case "waiting" -> "waitlist_management";
            case "progress" -> "progress_call";
            case "completed" -> "completed_call";
            case "canceled", "blocked" -> "cancelled_consultation";
            case "missed" -> "missed_call";
            default -> throw new AssertionError(trackedStatus);
        };
        assertEquals(expectedType, body.get("type"));
        assertEquals(id.toHexString() + "_" + trackedStatus, body.get("entryId"));
        Document metadata = (Document) body.get("metadata");
        assertEquals(trackedStatus, metadata.get("trackedStatus"));
        assertEquals(currentStatus, metadata.get("currentStatus"));
    }

    private static final class Fixture {
        private final MongoTemplate mongo = mock(MongoTemplate.class);
        private final AdminCountTrackingService tracking = mock(AdminCountTrackingService.class);
        private final ObjectId adminId = new ObjectId();
        private final FakeAdmins admins = new FakeAdmins(adminId);
        private final List<Map<String, Object>> capturedBodies = new ArrayList<>();
        private final WaitlistEntryTrackingService service;

        private Fixture() {
            when(mongo.getCollection(Collections.ADMINS)).thenReturn(admins.collection);
            when(tracking.trackEntry(eq(adminId.toHexString()), any())).thenAnswer(invocation -> {
                capturedBodies.add(invocation.getArgument(1));
                return Map.of();
            });
            service = new WaitlistEntryTrackingService(mongo, tracking, true, true);
        }
    }

    private static final class FakeAdmins {
        private final MongoCollection<Document> collection = mock(MongoCollection.class);
        private final FindIterable<Document> results = mock(FindIterable.class);
        private Document firstResult;

        private FakeAdmins(ObjectId adminId) {
            firstResult = new Document("_id", adminId);
            when(collection.find(any(Bson.class))).thenReturn(results);
            when(results.projection(any(Bson.class))).thenReturn(results);
            when(results.first()).thenAnswer(invocation -> firstResult);
        }
    }
}
