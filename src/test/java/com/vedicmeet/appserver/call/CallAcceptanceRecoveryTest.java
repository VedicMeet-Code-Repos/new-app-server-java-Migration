package com.vedicmeet.appserver.call;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.FindIterable;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Fault-injected logic/adapter tests. Real Mongo rollback and Redis Lua live in datastore-it. */
class CallAcceptanceRecoveryTest {
    static final Date START=new Date(System.currentTimeMillis()-20_000);
    static Map<String,String> accepted(){return Map.of("owner","java","status","accepted","userId","U","consultantId","C",
            "attemptId","A","secondAcceptedBy","C","startTime",String.valueOf(START.getTime()));}
    static Document row(){return new Document("_id","R").append("status","progress").append("user_id","U").append("consultant_id","C")
            .append("threadId","chat-thread").append("requested_time",120).append("used_for","private_call")
            .append("timeLap",new Document("startTime",START)).append("session_info",new Document("mode","chat")
                    .append("callOwner","java").append("callAttemptId","A").append("acceptanceAttemptId","A").append("acceptanceSecondBy","C").append("acceptanceRecoveryId","CALL_ACCEPT_RECOVERY:R:A")
                    .append("acceptanceRecoveryPolicy",CallAcceptanceEvidence.POLICY));}
    static CallIntegrationOutboxService.ClaimedJob job(){return new CallIntegrationOutboxService.ClaimedJob("CALL_ACCEPT_RECOVERY:R:A","CALL_ACCEPT_RECOVERY",
            new Document("roomId","R").append("userId","U").append("consultantId","C").append("attemptId","A")
                    .append("secondAcceptedBy","C").append("startTime",START).append("policy",CallAcceptanceEvidence.POLICY),1,List.of(),new Document("claimToken","lease-A"));}
    static CallIntegrationOutboxService leasedOutbox(){
        var outbox=mock(CallIntegrationOutboxService.class);
        when(outbox.currentClaim(any())).thenAnswer(i->{var j=(CallIntegrationOutboxService.ClaimedJob)i.getArgument(0);
            return new Document("type",j.type()).append("payload",j.payload()).append("completedSteps",List.of());});
        return outbox;
    }
    @Test void lostWorkerLeaseCannotReadOrRepairTheSession(){
        var runtime=mock(MongoRedisCallRuntimeStore.class);var outbox=leasedOutbox();
        var job=job();when(outbox.currentClaim(job)).thenThrow(new IllegalStateException("CALL_OUTBOX_CLAIM_LOST"));
        assertThrows(IllegalStateException.class,()->new CallAcceptanceRecoveryService(runtime,outbox).process(job));
        verifyNoInteractions(runtime);
    }
    @Test void parentWithoutOriginalRecoveryReceiptCannotAuthorizeEffects(){
        var runtime=mock(MongoRedisCallRuntimeStore.class);var outbox=leasedOutbox();
        var job=job();when(outbox.currentClaim(job)).thenReturn(new Document("type",job.type()).append("payload",job.payload()));
        Document unbound=row();unbound.get("session_info",Document.class).remove("acceptanceRecoveryId");
        when(runtime.findWaitlist("R")).thenReturn(unbound);when(runtime.recoverCommittedProgress(any(),anyMap())).thenReturn(row());
        assertThrows(IllegalStateException.class,()->new CallAcceptanceRecoveryService(runtime,outbox).process(job));
        verify(runtime,never()).recoverCommittedProgress(any(),anyMap());verify(runtime,never()).enqueueRecoveryJoin(any(),any(),any());
    }
    private CallAcceptStore second(){CallAcceptStore store=mock(CallAcceptStore.class);
        when(store.claimAcceptance(eq("R"),eq("C"),eq(false),anyLong())).thenReturn(new CallAcceptStore.AcceptanceClaim(CallAcceptStore.ClaimType.SECOND,accepted()));return store;}

    @Test void clockFailureAfterMongoProgressNeverRollsAcceptedStateBack(){
        CallAcceptStore store=second();when(store.progressWaitlist("R",accepted(),"C")).thenReturn(row());
        doThrow(new IllegalStateException("clock unavailable")).when(store).startDurationTimer("R",120);
        assertThrows(IllegalStateException.class,()->new CallAcceptService(store).acceptCall("R",null,"C",null));
        verify(store,never()).rollbackSecondAcceptance(any(),any(),any());
        var order=inOrder(store);order.verify(store).progressWaitlist("R",accepted(),"C");order.verify(store).cancelMissedTimer("R","A");
    }
    @Test void missedCancellationFailureAfterCommitAlsoLeavesRecoveryEvidenceIntact(){
        CallAcceptStore store=second();when(store.progressWaitlist("R",accepted(),"C")).thenReturn(row());
        doThrow(new IllegalStateException("redis unavailable")).when(store).cancelMissedTimer("R","A");
        assertThrows(IllegalStateException.class,()->new CallAcceptService(store).acceptCall("R",null,"C",null));
        verify(store,never()).rollbackSecondAcceptance(any(),any(),any());
    }
    @Test void failedMongoTransitionRollsBackOnlyOriginalClaimEvidence(){
        CallAcceptStore store=second();when(store.progressWaitlist("R",accepted(),"C")).thenThrow(new IllegalStateException("aborted"));
        when(store.findWaitlist("R")).thenReturn(row().append("status","initiated"));
        assertThrows(IllegalStateException.class,()->new CallAcceptService(store).acceptCall("R",null,"C",null));
        verify(store).rollbackSecondAcceptance("R","C",accepted());verify(store,never()).cancelMissedTimer(any(),any());
    }
    @Test void unknownMongoCommitOutcomeIsNotBlindlyCompensated(){
        CallAcceptStore store=second();when(store.progressWaitlist("R",accepted(),"C")).thenThrow(new IllegalStateException("unknown commit"));
        when(store.findWaitlist("R")).thenThrow(new IllegalStateException("cannot read"));
        assertThrows(IllegalStateException.class,()->new CallAcceptService(store).acceptCall("R",null,"C",null));
        verify(store,never()).rollbackSecondAcceptance(any(),any(),any());
    }
    @Test void retryOfCommittedAcceptanceRepairsRatherThanReprogresses(){
        CallAcceptStore store=second();when(store.recoverCommittedProgress("R",accepted())).thenReturn(row());
        assertEquals(CallAcceptService.AcceptOutcome.ALREADY_ACCEPTED,new CallAcceptService(store).acceptCall("R",null,"C",null));
        verify(store,never()).progressWaitlist(any(),anyMap(),any());verify(store,never()).startDurationTimer(any(),anyLong());
        verify(store).emitJoinCallRoom(eq("U"),argThat(p->"chat-thread".equals(p.get("roomId")) && "R".equals(p.get("waitlistId"))));
        verify(store).emitJoinCallRoom(eq("C"),argThat(p->"chat-thread".equals(p.get("roomId"))));
    }
    @Test void acceptedRejoinStillAttemptsConsultantDeliveryIfUserEmissionFails(){
        CallAcceptStore store=second();when(store.recoverCommittedProgress("R",accepted())).thenReturn(row());
        doThrow(new IllegalStateException("user socket unavailable")).when(store).emitJoinCallRoom(eq("U"),anyMap());
        assertThrows(IllegalStateException.class,()->new CallAcceptService(store).acceptCall("R",null,"C",null));
        verify(store).emitJoinCallRoom(eq("C"),anyMap());verify(store,never()).rollbackSecondAcceptance(any(),any(),any());
    }
    @Test void retryAfterCrashBetweenRedisSecondAcceptAndMongoResumesSameOriginalSecondActor(){
        CallAcceptStore store=mock(CallAcceptStore.class);
        when(store.claimAcceptance(eq("R"),eq("U"),eq(false),anyLong())).thenReturn(new CallAcceptStore.AcceptanceClaim(CallAcceptStore.ClaimType.ALREADY_ACCEPTED,accepted()));
        when(store.findWaitlist("R")).thenReturn(row().append("status","initiated"));
        when(store.progressWaitlist("R",accepted(),"C")).thenReturn(row());
        assertEquals(CallAcceptService.AcceptOutcome.PROGRESS_STARTED,new CallAcceptService(store).acceptCall("R","U",null,null));
        verify(store).progressWaitlist("R",accepted(),"C");verify(store).startDurationTimer("R",120);
        verify(store).emitJoinCallRoom(eq("U"),anyMap());
    }
    @ParameterizedTest @ValueSource(strings={"completed","canceled","missed","initiated"})
    void staleAcceptedHashCannotRejoinATerminalOrUnstartedCall(String status){
        CallAcceptStore store=mock(CallAcceptStore.class);
        when(store.claimAcceptance(eq("R"),eq("U"),eq(false),anyLong())).thenReturn(new CallAcceptStore.AcceptanceClaim(CallAcceptStore.ClaimType.ALREADY_ACCEPTED,accepted()));
        when(store.findWaitlist("R")).thenReturn(row().append("status",status));
        assertEquals(CallAcceptService.AcceptOutcome.STATE_CONFLICT,new CallAcceptService(store).acceptCall("R","U",null,null));
        verify(store,never()).emitJoinCallRoom(any(),any());
    }
    @Test void durableRecoveryUsesPhaseTwoJoinContractAndOtherActor(){
        MongoRedisCallRuntimeStore runtime=mock(MongoRedisCallRuntimeStore.class);CallIntegrationOutboxService outbox=leasedOutbox();
        Document row=row();row.put("coupon",new Document("_id","67d195c835f0c73d7a488f7d"));
        when(runtime.findWaitlist("R")).thenReturn(row);when(runtime.recoverCommittedProgress(eq("R"),anyMap())).thenReturn(row);
        new CallAcceptanceRecoveryService(runtime,outbox).process(job());
        verify(runtime).enqueueRecoveryJoin(eq(job()),eq("U"),argThat(p->List.of("chat","audio").equals(p.get("accessbilities")) && "chat-thread".equals(p.get("roomId"))));
        verify(outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());
    }
    @Test void recordedJoinStepStillRequiresTransactionalChildReceiptValidation(){
        MongoRedisCallRuntimeStore runtime=mock(MongoRedisCallRuntimeStore.class);CallIntegrationOutboxService outbox=leasedOutbox();
        when(runtime.findWaitlist("R")).thenReturn(row());when(runtime.recoverCommittedProgress(eq("R"),anyMap())).thenReturn(row());
        doReturn(new Document("type",job().type()).append("payload",job().payload()).append("completedSteps",List.of("JOIN_ENQUEUED")))
                .when(outbox).currentClaim(any());
        new CallAcceptanceRecoveryService(runtime,outbox).process(job());
        verify(runtime).recoverCommittedProgress(eq("R"),anyMap());verify(runtime).enqueueRecoveryJoin(eq(job()),eq("U"),anyMap());
    }
    @ParameterizedTest @ValueSource(strings={"completed","canceled","missed"})
    void recoveryCannotResurrectTerminalMongoRows(String status){
        MongoRedisCallRuntimeStore runtime=mock(MongoRedisCallRuntimeStore.class);when(runtime.findWaitlist("R")).thenReturn(row().append("status",status));
        new CallAcceptanceRecoveryService(runtime,leasedOutbox()).process(job());
        verify(runtime,never()).recoverCommittedProgress(any(),anyMap());verify(runtime,never()).enqueueRecoveryJoin(any(),any(),any());
    }
    @Test void replacedAttemptIsNotRepaired(){
        MongoRedisCallRuntimeStore runtime=mock(MongoRedisCallRuntimeStore.class);Document row=row();row.get("session_info",Document.class).put("callAttemptId","B");
        when(runtime.findWaitlist("R")).thenReturn(row);new CallAcceptanceRecoveryService(runtime,leasedOutbox()).process(job());
        verify(runtime,never()).recoverCommittedProgress(any(),anyMap());
    }
    @Test void mismatchedStartCheckpointFailsInsteadOfGivingFreshTime(){
        MongoRedisCallRuntimeStore runtime=mock(MongoRedisCallRuntimeStore.class);Document row=row();row.get("timeLap",Document.class).put("startTime",new Date(START.getTime()+1));
        when(runtime.findWaitlist("R")).thenReturn(row);
        assertThrows(IllegalStateException.class,()->new CallAcceptanceRecoveryService(runtime,leasedOutbox()).process(job()));
        verify(runtime,never()).recoverCommittedProgress(any(),anyMap());
    }
    @Test void failedJoinSubmissionCannotBeCheckpointed(){
        var runtime=mock(MongoRedisCallRuntimeStore.class);var outbox=leasedOutbox();
        when(runtime.findWaitlist("R")).thenReturn(row());when(runtime.recoverCommittedProgress(any(),anyMap())).thenReturn(row());
        doThrow(new IllegalStateException("JOIN_ENQUEUE_FAILED")).when(runtime).enqueueRecoveryJoin(any(),any(),anyMap());
        assertThrows(IllegalStateException.class,()->new CallAcceptanceRecoveryService(runtime,outbox).process(job()));
        verify(outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());
    }
    @Test void runtimeJoinUsesCheckedTransportRatherThanTheBestEffortPublisher(){
        var events=mock(com.vedicmeet.appserver.realtime.SocketEventPublisher.class);
        var runtime=new MongoRedisCallRuntimeStore(null,null,null,null,events,null,null);
        runtime.emitJoinCallRoom("U",Map.of("roomId","thread"));
        verify(events).enqueueJoin("U",Map.of("roomId","thread"));verify(events,never()).emitRequiredToRoom(any(),any(),any());verify(events,never()).emitToRoom(any(),any(),any());
    }
    @Test void leaseLossAfterClockRepairCannotEmitOrCheckpoint(){
        var runtime=mock(MongoRedisCallRuntimeStore.class);var outbox=leasedOutbox();var job=job();
        when(runtime.findWaitlist("R")).thenReturn(row());when(runtime.recoverCommittedProgress(any(),anyMap())).thenAnswer(i->{doThrow(new IllegalStateException("CALL_OUTBOX_CLAIM_LOST")).when(outbox).requireClaim(job);return row();});
        assertThrows(IllegalStateException.class,()->new CallAcceptanceRecoveryService(runtime,outbox).process(job));
        verify(runtime,never()).enqueueRecoveryJoin(any(),any(),any());verify(outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());
    }
    @Test void terminalCommitDuringRepairCannotEmitJoin(){
        var runtime=mock(MongoRedisCallRuntimeStore.class);var outbox=leasedOutbox();
        when(runtime.findWaitlist("R")).thenReturn(row(),row().append("status","completed"));
        when(runtime.recoverCommittedProgress(any(),anyMap())).thenReturn(row());
        new CallAcceptanceRecoveryService(runtime,outbox).process(job());verify(runtime,never()).enqueueRecoveryJoin(any(),any(),any());
        verify(outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());
    }
    @Test void persistedPayloadRatherThanStaleClaimSnapshotControlsRepair(){
        var runtime=mock(MongoRedisCallRuntimeStore.class);var outbox=leasedOutbox();var original=job();
        var forged=new CallIntegrationOutboxService.ClaimedJob(original.id(),original.type(),new Document("roomId","OTHER"),1,List.of(),original.raw());
        when(outbox.currentClaim(forged)).thenReturn(new Document("type",original.type()).append("payload",original.payload()));
        when(runtime.findWaitlist("R")).thenReturn(row());when(runtime.recoverCommittedProgress(any(),anyMap())).thenReturn(row());
        new CallAcceptanceRecoveryService(runtime,outbox).process(forged);
        verify(runtime).recoverCommittedProgress(eq("R"),argThat(m->"A".equals(m.get("attemptId"))));verify(runtime,never()).findWaitlist("OTHER");
    }
    @Test void staleCompletedStepSnapshotCannotSuppressUnfinishedPersistedDelivery(){
        var runtime=mock(MongoRedisCallRuntimeStore.class);var outbox=leasedOutbox();var original=job();
        var stale=new CallIntegrationOutboxService.ClaimedJob(original.id(),original.type(),original.payload(),1,List.of("JOIN_EMITTED"),original.raw());
        when(runtime.findWaitlist("R")).thenReturn(row());when(runtime.recoverCommittedProgress(any(),anyMap())).thenReturn(row());
        new CallAcceptanceRecoveryService(runtime,outbox).process(stale);verify(runtime).enqueueRecoveryJoin(eq(stale),eq("U"),anyMap());
        verify(outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());verify(outbox,never()).markStep(anyString(),any());
    }
    @Test @SuppressWarnings("unchecked") void progressAndRecoveryOutboxHaveOneTransactionalBoundaryAndAttemptBoundClaim() throws Exception {
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class),out=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(out);
        when(rows.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(row());
        MongoRedisCallRuntimeStore runtime=new MongoRedisCallRuntimeStore(mongo,null,null,null,null,null,null);
        long before=System.currentTimeMillis();runtime.progressWaitlist("R",accepted(),"C");
        ArgumentCaptor<Bson> filter=ArgumentCaptor.forClass(Bson.class),update=ArgumentCaptor.forClass(Bson.class);
        verify(rows).findOneAndUpdate(filter.capture(),update.capture(),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue(),u=(Document)update.getValue();
        assertEquals("java",f.get("session_info.callOwner"));assertEquals("A",f.get("session_info.callAttemptId"));assertEquals("U",f.get("user_id"));
        Document set=u.get("$set",Document.class);Date committedStart=set.get("timeLap",Document.class).getDate("startTime");
        assertTrue(committedStart.getTime()>=before && committedStart.getTime()<=System.currentTimeMillis());
        assertEquals(START,set.get("session_info.acceptanceClaimedAt"));
        assertEquals(job().id(),set.get("session_info.acceptanceRecoveryId"));
        assertEquals(CallAcceptanceEvidence.POLICY,set.get("session_info.acceptanceRecoveryPolicy"));
        assertEquals(new Document("$ne",true),f.get("session_info.terminalEffectsPending"));
        verify(out).updateOne(any(Bson.class),argThat((Bson b)->"CALL_ACCEPT_RECOVERY".equals(((Document)b).get("$setOnInsert",Document.class).get("type"))),any(com.mongodb.client.model.UpdateOptions.class));
        Transactional annotation=MongoRedisCallRuntimeStore.class.getMethod("progressWaitlist",String.class,Map.class,String.class).getAnnotation(Transactional.class);
        assertEquals("mongoTransactionManager",annotation.transactionManager());
    }
    @Test @SuppressWarnings("unchecked") void runtimeRepairUsesOriginalStartNotRetryTime(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class);FindIterable<Document> found=mock(FindIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(rows.find(any(Bson.class))).thenReturn(found);when(found.first()).thenReturn(row());
        AtomicCallAcceptanceRepository acceptance=mock(AtomicCallAcceptanceRepository.class);JavaCallTimerService timers=mock(JavaCallTimerService.class);
        when(acceptance.restoreProgress("R","U","C","C","A",START)).thenReturn(true);
        Date deadline=new Date(START.getTime()+120_000);when(timers.ensureTimeout("R","U","C","A",deadline)).thenReturn(true);
        var runtime=new MongoRedisCallRuntimeStore(mongo,null,acceptance,timers,null,null,null);
        assertNotNull(runtime.recoverCommittedProgress("R",accepted()));verify(timers).ensureTimeout("R","U","C","A",deadline);
        verify(found,times(2)).first();
    }
    @Test @SuppressWarnings("unchecked") void runtimeRepairRechecksMongoAfterClockAndReturnsNoTerminalSnapshot(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class);FindIterable<Document> found=mock(FindIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(rows.find(any(Bson.class))).thenReturn(found);
        when(found.first()).thenReturn(row(),row().append("status","completed"));
        var acceptance=mock(AtomicCallAcceptanceRepository.class);var timers=mock(JavaCallTimerService.class);
        when(acceptance.restoreProgress("R","U","C","C","A",START)).thenReturn(true);
        when(timers.ensureTimeout(eq("R"),eq("U"),eq("C"),eq("A"),any())).thenReturn(true);
        var runtime=new MongoRedisCallRuntimeStore(mongo,null,acceptance,timers,null,null,null);
        assertNull(runtime.recoverCommittedProgress("R",accepted()));
    }
}
