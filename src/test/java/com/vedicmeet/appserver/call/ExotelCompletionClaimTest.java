package com.vedicmeet.appserver.call;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Inspects the ACTUAL store query; real transactional effects belong to datastore-it. */
class ExotelCompletionClaimTest {
    private static final String ROOM = "000000000000000000000003";
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    @SuppressWarnings("unchecked")
    private final MongoCollection<Document> rows = mock(MongoCollection.class);
    private final CallCompletionStore.CompletionPolicy policy = new CallCompletionStore.CompletionPolicy(false, false, null);
    private final CallCompletionStore.ExotelCompletion proof = new CallCompletionStore.ExotelCompletion("SID", 120,
            "https://recordings.example.test/a");

    private MongoRedisCallCompletionStore store() {
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);
        return new MongoRedisCallCompletionStore(mongo, null, null, null, null, null);
    }

    @Test
    void providerClaimBindsOwnerCourierSidAndActorsInAtomicWriteAndStoresRecordingAndStart() {
        long before = System.currentTimeMillis();
        var result = store().claimExotelAndApply(ROOM, "U", "C", "ended", "system", amounts(120),
                bound(new Document()), new Document(), new Document(), policy, proof);
        assertFalse(result.claimed());
        var filter = ArgumentCaptor.forClass(Bson.class);
        var update = ArgumentCaptor.forClass(Bson.class);
        verify(rows).findOneAndUpdate(filter.capture(), update.capture(), any(FindOneAndUpdateOptions.class));
        Document claim = (Document) filter.getValue(), change = ((Document) update.getValue()).get("$set", Document.class);
        assertEquals("java", claim.get("session_info.callOwner"));
        assertEquals("exotel", claim.get("session_info.callModeCourier"));
        assertEquals("SID", claim.get("session_info.exotelCallSid"));
        assertEquals("U", claim.get("user_id"));
        assertEquals("C", claim.get("consultant_id"));
        assertEquals(new Document("$ne", "completed"), claim.get("status"));
        assertTrue(claim.containsKey("timeLap.startTime"));
        assertNull(claim.get("timeLap.startTime"));
        assertEquals(proof.recordingUrl(), change.get("session_info.recordingUrl"));
        Date end = change.getDate("timeLap.endTime"), start = change.getDate("timeLap.startTime");
        assertTrue(end.getTime() >= before);
        assertEquals(120_000, end.getTime() - start.getTime());
        verify(mongo, never()).getCollection(Collections.USERS);
        verify(mongo, never()).getCollection(Collections.WALLET_TRANSACTIONS);
    }

    @Test
    void existingAppStartIsNeverOverwrittenByCarrierCompletion() {
        store().claimExotelAndApply(ROOM, "U", "C", "ended", "system", amounts(120),
                bound(new Document("timeLap", new Document("startTime", new Date(1)))), new Document(), new Document(), policy, proof);
        var update = ArgumentCaptor.forClass(Bson.class);
        verify(rows).findOneAndUpdate(any(Bson.class), update.capture(), any(FindOneAndUpdateOptions.class));
        assertFalse(((Document) update.getValue()).get("$set", Document.class).containsKey("timeLap.startTime"));
    }

    @Test
    void regularSettlementAlsoFencesAnExplicitNodeOwnerChangedAfterPreRead() {
        store().claimAndApply(ROOM, "U", "C", "ended", "user", amounts(60),
                bound(new Document()), new Document(), new Document(), policy);
        var filter = ArgumentCaptor.forClass(Bson.class);
        verify(rows).findOneAndUpdate(filter.capture(), any(Bson.class), any(FindOneAndUpdateOptions.class));
        assertEquals("java",
                ((Document) filter.getValue()).get("session_info.callOwner"));
    }

    @Test
    void zeroEvidenceRetainsProgressCasAndDoesNotInventStartOrRecording() {
        store().claimExotelAndApply(ROOM, "U", "C", "ended", "system", amounts(60),
                bound(new Document()), new Document(), new Document(), policy, new CallCompletionStore.ExotelCompletion("SID", 0, null));
        var filter = ArgumentCaptor.forClass(Bson.class);
        var update = ArgumentCaptor.forClass(Bson.class);
        verify(rows).findOneAndUpdate(filter.capture(), update.capture(), any(FindOneAndUpdateOptions.class));
        assertEquals("progress", ((Document) filter.getValue()).get("status"));
        Document fields = ((Document) update.getValue()).get("$set", Document.class);
        assertFalse(fields.containsKey("timeLap.startTime"));
        assertFalse(fields.containsKey("session_info.recordingUrl"));
    }

    @Test
    void callerCannotUseProviderProofToCommitADifferentDuration() {
        var store = store();
        assertThrows(IllegalArgumentException.class, () -> store.claimExotelAndApply(ROOM, "U", "C", "ended", "system",
                amounts(121), new Document(), new Document(), new Document(), policy, proof));
        verifyNoInteractions(rows);
    }

    @Test
    void bothPublicSettlementPathsHaveAnExternalMongoTransactionBoundary() throws Exception {
        for (var method : MongoRedisCallCompletionStore.class.getMethods()) {
            if (List.of("claimAndApply", "claimExotelAndApply").contains(method.getName())) {
                var transaction = method.getAnnotation(Transactional.class);
                assertNotNull(transaction);
                assertEquals("mongoTransactionManager", transaction.transactionManager());
            }
        }
    }

    @Test
    void openClaimCannotResurrectActiveTerminalOrNodeOwnedRowsOrChangeParties() {
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);
        when(rows.updateOne(any(Bson.class), any(Bson.class))).thenReturn(UpdateResult.acknowledged(1, 1L, null));
        var store = new MongoRedisCallRuntimeStore(mongo, null, null, null, null, null, null);
        assertTrue(store.claimOpenWaitlist(ROOM, "U", "C", "user"));
        var filter = ArgumentCaptor.forClass(Bson.class);
        var update = ArgumentCaptor.forClass(Bson.class);
        verify(rows).updateOne(filter.capture(), update.capture());
        Document claim = (Document) filter.getValue();
        assertEquals("U", claim.get("user_id"));
        assertEquals("C", claim.get("consultant_id"));
        assertEquals(new Document("$in", List.of("waiting", "missed")), claim.get("status"));
        assertEquals(new Document("$in", java.util.Arrays.asList(null, "java")), claim.get("session_info.callOwner"));
        assertEquals("java", ((Document) update.getValue()).get("$set", Document.class).get("session_info.callOwner"));
        when(rows.updateOne(any(Bson.class), any(Bson.class))).thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertFalse(store.claimOpenWaitlist(ROOM, "U", "C", "user"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sameRoomLockIsNotASecondPermissionToDeleteAndReopenTheHash() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq(ROOM), any(Duration.class))).thenReturn(false);
        when(values.get(anyString())).thenReturn(ROOM);
        var store = new MongoRedisCallRuntimeStore(null, redis, null, null, null, null, null);
        assertFalse(store.claimConsultantCallForOpen("C", ROOM, 14400));
        verify(values, never()).get(anyString());
        verify(redis, never()).delete(ROOM);
    }

    private CallCompletionStore.Amounts amounts(double seconds) {
        return new CallCompletionStore.Amounts(20, 8, 12, 0, 0, 0, "NORMAL", seconds);
    }
    private Document bound(Document row){return row.append("_id",ROOM).append("user_id","U").append("consultant_id","C").append("session_info",new Document("callOwner","java").append("callAttemptId","A"));}
}
