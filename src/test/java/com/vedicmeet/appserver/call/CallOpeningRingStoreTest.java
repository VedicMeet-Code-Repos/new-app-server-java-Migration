package com.vedicmeet.appserver.call;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallOpeningRingStoreTest {
    CallOpeningDeliveryServiceTest f;MongoTemplate mongo;MongoCollection<Document> timers,parents,pending;
    CallOpeningRingStore store;Document timer,cache,anchor,admission;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        f=new CallOpeningDeliveryServiceTest();f.setup();mongo=mock(MongoTemplate.class);
        timers=mock(MongoCollection.class);parents=mock(MongoCollection.class);pending=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.JAVA_CALL_TIMERS)).thenReturn(timers);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(parents);when(mongo.getCollection(Collections.CALL_INITIATED)).thenReturn(pending);
        anchor=new Document();admission=new Document("pendingId",new ObjectId());
        var state=new CallOpeningAdmissionStore.Current(f.plan,new Document("session_info",new Document("opening",anchor)),f.work,admission);
        when(f.admissions.current(f.job,f.proof)).thenReturn(state);when(f.admissions.fenceCurrent(f.job,f.proof)).thenReturn(state);
        when(timers.find(any(Bson.class))).thenAnswer(i->CallOpeningPreparationStoreTest.found(timer));
        when(pending.find(any(Bson.class))).thenAnswer(i->CallOpeningPreparationStoreTest.found(cache));
        when(pending.insertOne(any(Document.class))).thenAnswer(i->{cache=i.getArgument(0);return null;});
        when(timers.insertOne(any(Document.class))).thenAnswer(i->{timer=i.getArgument(0);return null;});
        when(parents.updateOne(any(Bson.class),any(Bson.class))).thenAnswer(i->{
            Document set=((Document)i.getArgument(1)).get("$set",Document.class);anchor.put("clockId",set.get("session_info.opening.clockId"));
            anchor.put("clockDigest",set.get("session_info.opening.clockDigest"));return UpdateResult.acknowledged(1L,1L,null);});
        doAnswer(i->{f.work.computeIfAbsent("work",key->new Document());f.work.get("work",Document.class).put(i.getArgument(1),i.getArgument(2));return null;})
                .when(f.outbox).updateWork(eq(f.job),anyString(),any());
        store=new CallOpeningRingStore(mongo,f.admissions,f.outbox);
    }
    @Test void pendingIdentityTimestampAndBothPayloadsCommitOnceEvenAfterTtlDeletion()throws Exception{
        assertTrue(store.pending(f.job,f.proof));Object id=cache.get("_id");
        assertEquals(admission.get("pendingId"),id);assertEquals(f.proof.startedAt(),cache.get("createdAt"));
        assertEquals(f.proof.startedAt().getTime(),cache.get("userPayload",Document.class).get("sentAt"));
        cache=null;assertTrue(store.pending(f.job,f.proof));verify(pending).insertOne(any(Document.class));
        assertEquals("mongoTransactionManager",CallOpeningRingStore.class.getMethod("pending",CallIntegrationOutboxService.ClaimedJob.class,CallOpeningAdmissionEvidence.class)
                .getAnnotation(Transactional.class).transactionManager());
    }
    @Test void existingPendingForDifferentActorOrAttemptIsNotAdopted(){
        cache=new Document("_id",admission.get("pendingId")).append("userId","OTHER");
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.pending(f.job,f.proof));
        verify(f.outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());
    }
    @Test void schedulingPointNotAdmissionTimeDefinesDeadlineAndItNeverMoves(){
        var clock=store.schedule(f.job,f.proof);var same=store.schedule(f.job,f.proof);
        assertEquals(60000,clock.dueAt().getTime()-clock.intent().getDate("scheduledAt").getTime());
        assertEquals(clock.dueAt(),same.dueAt());assertEquals("ARMING",timer.get("status"));
        assertEquals("java",timer.get("owner"));assertEquals(f.proof.attemptId(),timer.get("attemptId"));
        verify(timers).insertOne(any(Document.class));verify(parents).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void consultantDelayIsCommittedWithSourceMissedDeadline(){
        f.plan.put("needLatency",true);var clock=store.schedule(f.job,f.proof);
        assertEquals(7000,clock.consultantAt().getTime()-clock.intent().getDate("scheduledAt").getTime());
        assertEquals(53000,clock.dueAt().getTime()-clock.consultantAt().getTime());
    }
    @Test void carrierInitialClockIsFortyFiveSecondsAndLaterCallbackClockIsInherited(){
        f.plan.put("courier","exotel");var clock=store.schedule(f.job,f.proof);
        assertEquals(45000,clock.dueAt().getTime()-clock.intent().getDate("scheduledAt").getTime());
        timer.put("revision",2L);timer.put("generation","callback-generation");timer.put("dueAt",new Date(System.currentTimeMillis()+60000));
        var advanced=store.read(f.job,f.proof);assertTrue(advanced.inherited());assertEquals(timer.get("dueAt"),advanced.dueAt());
    }
    @Test void carrierCallbackBeforeInitialReservationCannotBeOverwritten(){
        f.plan.put("courier","exotel");timer=bound().append("status","PENDING").append("dueAt",new Date(12345)).append("generation","callback").append("revision",3L);
        var clock=store.schedule(f.job,f.proof);assertTrue(clock.inherited());assertEquals(12345,clock.dueAt().getTime());
        verify(timers,never()).insertOne(any());verify(parents,never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @ParameterizedTest @ValueSource(strings={"clockId","clockDigest"})
    void missingPrivateClockCheckpointIsNotRegenerated(String field){
        anchor.put(field,"old");assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.schedule(f.job,f.proof));verify(timers,never()).insertOne(any());
    }
    @ParameterizedTest @ValueSource(strings={"dueAt","scheduledAt","operationId","admissionId","sourceSeconds","consultantNotBefore","attemptId","policy"})
    void changedClockReceiptNeverGetsFreshMinute(String field){
        store.schedule(f.job,f.proof);f.work.get("work",Document.class).get("openingClock",Document.class).remove(field);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.read(f.job,f.proof));verify(timers).insertOne(any(Document.class));
    }
    @Test void missingTimerIsReviewNotFreshSchedule(){
        store.schedule(f.job,f.proof);timer=null;assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.schedule(f.job,f.proof));verify(timers).insertOne(any(Document.class));
    }
    @Test void failedAuthorityFenceCannotInsertPendingOrTimer(){
        when(f.admissions.fenceCurrent(f.job,f.proof)).thenThrow(new IllegalStateException("CALL_OUTBOX_CLAIM_LOST"));
        assertThrows(IllegalStateException.class,()->store.pending(f.job,f.proof));assertThrows(IllegalStateException.class,()->store.schedule(f.job,f.proof));
        verifyNoInteractions(pending,timers,parents);
    }
    @Test void repairChangesOnlyGenerationRevisionAndStatusNotOriginalDeadline(){
        var clock=store.schedule(f.job,f.proof);Date due=clock.dueAt();
        when(timers.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{
            Document set=((Document)i.getArgument(1)).get("$set",Document.class);timer.putAll(set);timer.put("revision",2L);return timer;});
        var next=store.revise(f.job,f.proof,clock);assertEquals(due,next.dueAt());assertEquals(due,timer.get("dueAt"));assertEquals(2,CallOpeningRingStore.revision(timer));
        assertEquals(2,CallOpeningRingStore.revision(store.read(f.job,f.proof).timer()));
    }
    private Document bound(){return new Document("owner","java").append("roomId",f.proof.roomId()).append("userId",f.proof.userId())
            .append("consultantId",f.proof.consultantId()).append("attemptId",f.proof.attemptId());}
}
