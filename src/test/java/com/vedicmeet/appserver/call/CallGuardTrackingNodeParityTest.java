package com.vedicmeet.appserver.call;

import com.mongodb.MongoException;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CallGuardTrackingNodeParityTest {
    @Mock MongoTemplate mongo;
    @Mock MongoCollection<Document> waitlists;
    @Mock WaitlistEntryTrackingService tracking;

    @Test
    void insufficientBalanceDispatchesToTheHookedCancellation() {
        CallGuardStore guards = mock(CallGuardStore.class);
        when(guards.loadUser("user")).thenReturn(new Document());
        when(guards.loadConsultant("consultant")).thenReturn(new Document());
        when(guards.loadWaitlistStatus("room")).thenReturn("waiting");

        assertEquals(CallLifecycleService.InitiateOutcome.CANCELED_INSUFFICIENT_BALANCE,
                new CallLifecycleService(guards).initiateCall("user", "consultant", "room", "chat"));

        var ordered = inOrder(guards);
        ordered.verify(guards).cancelInsufficientBalanceWaitlist("room");
        ordered.verify(guards).callToNextUser("consultant", "due to insufficient balance");
        verify(guards, never()).cancelWaitlist(anyString(), anyString());
    }

    @Test
    void insufficientBalanceUsesNodeFilterUpdateAndHookOrdering() {
        MongoCallGuardStore store = store(true);
        ObjectId id = new ObjectId();
        Document previous = new Document("_id", id).append("status", "waiting");
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(previous);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class))).thenReturn(previous);
        long before = System.currentTimeMillis();

        store.cancelInsufficientBalanceWaitlist(id.toHexString());

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Document> update = ArgumentCaptor.forClass(Document.class);
        var ordered = inOrder(tracking, waitlists);
        ordered.verify(tracking).beforeUpdate(filter.capture());
        ordered.verify(waitlists).findOneAndUpdate(eq(filter.getValue()), update.capture());
        ordered.verify(tracking).updated(same(previous), eq(update.getValue()));
        assertEquals(new Document("_id", id), filter.getValue());
        Document changes = update.getValue();
        long timestamp = changes.get("$push", Document.class).get("logs", Document.class)
                .getLong("timestamp");
        assertTrue(timestamp >= before && timestamp <= System.currentTimeMillis());
        assertEquals(new Document("$set", new Document("status", "canceled"))
                .append("$push", new Document("logs",
                        new Document("callStatus", "cancelled due to insufficient balance")
                                .append("timestamp", timestamp))), changes);
        verify(waitlists, never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void missingWaitlistDoesNotGenerateTrackingRows() {
        MongoCallGuardStore store = store(true);

        store.cancelInsufficientBalanceWaitlist(new ObjectId().toHexString());

        verify(tracking).beforeUpdate(any(Bson.class));
        verify(tracking, never()).updated(any(), any());
    }

    @Test
    void ordinaryCancellationKeepsTheUnhookedUpdateOne() {
        MongoCallGuardStore store = store(true);
        ObjectId id = new ObjectId();

        store.cancelWaitlist(id.toHexString(), "cancelled - user not found");

        verify(waitlists).updateOne(eq(new Document("_id", id)), any(Bson.class));
        verifyNoInteractions(tracking);
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class));
    }

    @Test
    void cancellationWithoutTrackingStillUsesTheAtomicNodeOperation() {
        MongoCallGuardStore store = store(false);
        ObjectId id = new ObjectId();

        store.cancelInsufficientBalanceWaitlist(id.toHexString());

        verify(waitlists).findOneAndUpdate(eq(new Document("_id", id)), any(Bson.class));
        verifyNoInteractions(tracking);
    }

    @Test
    void failedMutationPropagatesWithoutPostUpdateTracking() {
        MongoCallGuardStore store = store(true);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class)))
                .thenThrow(new MongoException("test write failed"));

        assertThrows(MongoException.class,
                () -> store.cancelInsufficientBalanceWaitlist(new ObjectId().toHexString()));

        verify(tracking, never()).updated(any(), any());
    }

    private MongoCallGuardStore store(boolean track) {
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        MongoCallGuardStore store = new MongoCallGuardStore(mongo, null, null, null, null);
        if (track) store.setWaitlistTracking(tracking);
        return store;
    }
}
