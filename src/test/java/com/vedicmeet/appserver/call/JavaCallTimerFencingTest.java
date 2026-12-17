package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Query/command contract tests, not a substitute for real Mongo transactions or Redis Lua. */
class JavaCallTimerFencingTest {
    MongoTemplate mongo;MongoCollection<Document> rows,jobs;FindIterable<Document> rowFind,jobFind;
    TimerWriteService clock;JavaCallTimerService timers;Document row,current;
    @BeforeEach @SuppressWarnings("unchecked") void setUp(){
        mongo=mock(MongoTemplate.class);rows=mock(MongoCollection.class);jobs=mock(MongoCollection.class);
        rowFind=mock(FindIterable.class);jobFind=mock(FindIterable.class);clock=mock(TimerWriteService.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(mongo.getCollection(Collections.JAVA_CALL_TIMERS)).thenReturn(jobs);
        when(rows.find(any(Bson.class))).thenReturn(rowFind);when(jobs.find(any(Bson.class))).thenReturn(jobFind);
        row=new Document("_id","R").append("user_id","U").append("consultant_id","C").append("status","progress")
                .append("session_info",new Document("callOwner","java").append("callAttemptId","A"));
        current=new Document("_id","CALL_TIMEOUT:R").append("owner","java").append("attemptId","A").append("status","RUNNING")
                .append("generation","G").append("claimToken","T").append("revision",5L).append("dueAt",new Date(System.currentTimeMillis()-1000));
        when(rowFind.first()).thenAnswer(inv->row);when(jobFind.first()).thenAnswer(inv->current);
        timers=new JavaCallTimerService(mongo,clock);
    }
    static JavaCallTimerService.ClaimedTimer timer(){return new JavaCallTimerService.ClaimedTimer("CALL_TIMEOUT:R",JavaCallTimerService.Type.CALL_TIMEOUT,
            "R","U","C","call",2,"G","T","A",new Date(System.currentTimeMillis()-1000));}

    @Test void staleGenerationCannotAcknowledgeNewerJobOrDeleteItsClock(){
        timers.markCompleted(timer()); // Mongo returns null: lost CAS, no authority to clear a key.
        var filter=ArgumentCaptor.forClass(Bson.class);verify(jobs).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue();assertEquals("G",f.get("generation"));assertEquals("T",f.get("claimToken"));assertEquals("RUNNING",f.get("status"));
        verifyNoInteractions(clock);
    }
    @Test void successfulAcknowledgementUsesReturnedNextRevisionForClockDeletion(){
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("revision",6L));
        timers.markCompleted(timer());verify(clock).stopTimerFenced("R:duration",6);
    }
    @Test void retryChangesDeliveryBackoffNotOriginalBillingDeadlineAndRedactsExceptionText(){
        timers.retryOrFail(timer(),new IllegalStateException("sensitive-provider-detail"),5);
        var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Bson.class);
        verify(jobs).updateOne(filter.capture(),update.capture());Document f=(Document)filter.getValue(),u=(Document)update.getValue();
        assertEquals("G",f.get("generation"));assertEquals("T",f.get("claimToken"));
        Document set=u.get("$set",Document.class);assertEquals("PENDING",set.get("status"));assertTrue(set.containsKey("nextAttemptAt"));
        assertFalse(set.containsKey("dueAt"));assertEquals("IllegalStateException",set.get("lastError"));assertFalse(u.toJson().contains("sensitive-provider-detail"));
    }
    @ParameterizedTest @ValueSource(longs={0,1,59,600}) void activeClockIncludingZeroTtlDefersInsteadOfExecuting(long ttl){
        when(clock.getRemainingTime("R:duration")).thenReturn(ttl);assertFalse(timers.canExecute(timer()));
        var update=ArgumentCaptor.forClass(Bson.class);verify(jobs).updateOne(any(Bson.class),update.capture());
        assertEquals("PENDING",((Document)update.getValue()).get("$set",Document.class).get("status"));verify(clock,never()).stopTimerFenced(any(),anyLong());
    }
    @Test void missingClockDoesNotFireBeforeDurableDeadline(){
        current.put("dueAt",new Date(System.currentTimeMillis()+60_000));when(clock.getRemainingTime("R:duration")).thenReturn(-2L);
        assertFalse(timers.canExecute(timer()));
    }
    @Test void missingClockAndExpiredDeadlineAllowsCurrentAttempt(){
        when(clock.getRemainingTime("R:duration")).thenReturn(-2L);assertTrue(timers.canExecute(timer()));verify(jobs,never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void immortalClockFailsForInvestigationInsteadOfCharging(){
        when(clock.getRemainingTime("R:duration")).thenReturn(-1L);assertThrows(IllegalStateException.class,()->timers.canExecute(timer()));
    }
    @Test void replacementAttemptRetiresOldWorkWithoutDeletingAnyClock(){
        row.get("session_info",Document.class).put("callAttemptId","B");assertFalse(timers.canExecute(timer()));
        verifyNoInteractions(clock);verify(jobs).updateOne(any(Bson.class),argThat((Bson b)->"ATTEMPT_OR_PARTY_CHANGED".equals(((Document)b).get("$set",Document.class).get("retiredReason"))));
    }
    @Test void missingClaimDoesNotReadBillingClock(){
        current=null;assertFalse(timers.canExecute(timer()));verifyNoInteractions(clock);
    }
    @Test void acceptanceRecoveryCannotOverwritePendingRechargeOrRearmOldDeadline(){
        current.put("status","RECHARGE_PENDING");assertThrows(IllegalStateException.class,()->timers.ensureTimeout("R","U","C","A",new Date(System.currentTimeMillis()+60_000)));
        verifyNoInteractions(clock);verify(jobs,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @Test void pendingRechargeTimerIsNotExecutableFromAnOldLease(){
        current.put("status","RECHARGE_PENDING");
        // Model the actual Mongo predicate: a pending row is NOT returned by status RUNNING.
        // The generic fixture above otherwise returns current for every possible filter.
        when(jobFind.first()).thenReturn(null);assertFalse(timers.canExecute(timer()));
        var filter=ArgumentCaptor.forClass(Bson.class);verify(jobs).find(filter.capture());Document f=(Document)filter.getValue();
        assertEquals("RUNNING",f.get("status"));assertEquals("G",f.get("generation"));assertEquals("T",f.get("claimToken"));verifyNoInteractions(clock);
    }
    @ParameterizedTest @ValueSource(strings={"node","missing"}) void noJavaOwnershipMeansNoClockReadOrMutation(String owner){
        row.get("session_info",Document.class).put("callOwner","missing".equals(owner)?null:owner);assertFalse(timers.canExecute(timer()));verifyNoInteractions(clock);}
    @Test void unownedRowsCannotAcquireJavaTimers(){row.put("status","initiated");row.get("session_info",Document.class).remove("callOwner");
        assertThrows(IllegalStateException.class,()->timers.scheduleMissed("R","U","C","call",60));verifyNoInteractions(clock);verify(jobs,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));}
    @ParameterizedTest @ValueSource(strings={"owner","attempt","user","consultant"}) void acknowledgementCannotClearAReassignedCallsClock(String changed){
        switch(changed){case "owner"->row.get("session_info",Document.class).put("callOwner","node");case "attempt"->row.get("session_info",Document.class).put("callAttemptId","B");
            case "user"->row.put("user_id","other");case "consultant"->row.put("consultant_id","other");}
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("revision",6L));timers.markCompleted(timer());verifyNoInteractions(clock);}
    @Test void claimReclaimsOldRunningAndFailedArmingWithFreshExecutionToken(){
        timers.claimNextDue();var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Bson.class);
        verify(jobs).findOneAndUpdate(filter.capture(),update.capture(),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue(),u=(Document)update.getValue();assertEquals("java",f.get("owner"));
        assertTrue(f.toJson().contains("FAILED_TO_ARM"));assertTrue(f.toJson().contains("claimedAt"));
        assertFalse(u.get("$set",Document.class).getString("claimToken").isBlank());
    }
    @Test void recoveringActiveExtendedClockDoesNotResetItOrReserveAnotherGeneration(){
        current.put("status","PENDING");when(clock.getRemainingTime("R:duration")).thenReturn(600L);
        assertTrue(timers.ensureTimeout("R","U","C","A",new Date(System.currentTimeMillis()+1000)));
        verify(clock,never()).registerTimerFenced(any(),anyLong(),anyLong());verify(jobs,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @Test void recoveryAfterCrashGrantsOnlyTimeRemainingFromOriginalDeadline(){
        current=null;when(clock.getRemainingTime("R:duration")).thenReturn(-2L);
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(
                new Document("_id","CALL_TIMEOUT:R").append("generation","new").append("revision",7L));
        when(clock.registerTimerFenced(eq("R:duration"),anyLong(),eq(7L))).thenReturn(true);
        Date deadline=new Date(System.currentTimeMillis()+39_000);
        assertTrue(timers.ensureTimeout("R","U","C","A",deadline));
        var seconds=ArgumentCaptor.forClass(Long.class);verify(clock).registerTimerFenced(eq("R:duration"),seconds.capture(),eq(7L));
        assertTrue(seconds.getValue()>0 && seconds.getValue()<=39);
    }
    @Test void overdueRecoveryCreatesDueWorkWithoutGrantingAnotherSession(){
        current=null;when(clock.getRemainingTime("R:duration")).thenReturn(-2L);
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id","CALL_TIMEOUT:R").append("generation","new").append("revision",7L));
        assertTrue(timers.ensureTimeout("R","U","C","A",new Date(System.currentTimeMillis()-120_000)));
        verify(clock,never()).registerTimerFenced(any(),anyLong(),anyLong());
    }
    @ParameterizedTest @ValueSource(strings={"COMPLETED","CANCELLED","FAILED"}) void terminalTimerCannotBeRearmedByAcceptanceRecovery(String status){
        current.put("status",status);assertFalse(timers.ensureTimeout("R","U","C","A",new Date()));verifyNoInteractions(clock);
    }
    @Test void wrongPartyCannotRecoverOrExtendAnotherCallsTimer(){
        assertFalse(timers.ensureTimeout("R","intruder","C","A",new Date()));verifyNoInteractions(clock);
        when(clock.getRemainingTime("R:duration")).thenReturn(50L);
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertThrows(IllegalStateException.class,()->timers.extendTimeout("R",50));
        verify(clock,never()).extendTimerFenced(any(),anyLong(),anyLong());
    }
    @Test void noJavaTimerMeansNoPermissionToDeleteNodeClock(){timers.cancelTimeout("R");verifyNoInteractions(clock);}
    @Test void scheduledRejoinMissedTimerMaySettleOriginalProgressSession(){
        var timer=new JavaCallTimerService.ClaimedTimer("CALL_MISSED:R",JavaCallTimerService.Type.CALL_MISSED,"R","U","C","session",1,"G","T","A",new Date(System.currentTimeMillis()-1000));
        when(clock.getRemainingTime("timer:R")).thenReturn(-2L);assertTrue(timers.canExecute(timer));verify(jobs,never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void scheduledRejoinCanActuallyArmItsMissedTimerWhilePreservingOriginalProgress(){
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(
                new Document("_id","CALL_MISSED:R").append("generation","new").append("revision",8L));
        when(clock.registerTimerFenced("timer:R",60,8)).thenReturn(true);timers.scheduleMissed("R","U","C","session",60);
        verify(clock).registerTimerFenced("timer:R",60,8);assertEquals("progress",row.get("status"));
    }
    @Test void terminalCleanupCannotDeleteReplacementAttemptsClocks(){
        timers.cancelTerminalTimers("R","A");var filter=ArgumentCaptor.forClass(Bson.class);
        verify(jobs,times(2)).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        for(Bson value:filter.getAllValues()){Document f=(Document)value;assertEquals("A",f.get("attemptId"));assertEquals("java",f.get("owner"));}
        verifyNoInteractions(clock);
    }
    @Test void terminalCleanupUsesEachSuccessfullyCancelledTimersOwnRevision(){
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("revision",10L),new Document("revision",21L));
        timers.cancelTerminalTimers("R","A");verify(clock).stopTimerFenced("timer:R",10L);verify(clock).stopTimerFenced("R:duration",21L);
    }
    @Test void terminalCleanupNeedsAnAttemptRatherThanRoomOnlyAuthority(){assertThrows(IllegalArgumentException.class,()->timers.cancelTerminalTimers("R",null));verifyNoInteractions(jobs,clock);}
    @Test void newTimeoutScheduleBindsAttemptPartiesGenerationAndMonotonicRevision(){
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id","CALL_TIMEOUT:R").append("generation","new").append("revision",8L));
        when(clock.registerTimerFenced("R:duration",120,8)).thenReturn(true);timers.scheduleTimeout("R","U","C",120);
        var update=ArgumentCaptor.forClass(Bson.class);verify(jobs).findOneAndUpdate(any(Bson.class),update.capture(),any(FindOneAndUpdateOptions.class));
        Document u=(Document)update.getValue(),set=u.get("$set",Document.class);assertEquals("A",set.get("attemptId"));assertEquals("ARMING",set.get("status"));assertNotNull(set.get("generation"));
        assertEquals(1L,u.get("$inc",Document.class).get("revision"));verify(clock).registerTimerFenced("R:duration",120,8);
    }
    @Test void redisAdapterSuppliesRevisionAndPersistentMetadataKey(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);
        when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString())).thenReturn(1L);
        RedisTimerClockImpl adapter=new RedisTimerClockImpl(redis);assertTrue(adapter.setPendingFenced("R:duration",120,8));
        verify(redis).execute(any(DefaultRedisScript.class),eq(List.of("R:duration","java:timer-revision:R:duration")),eq("8"),eq("ARM"),eq("120"));
        verify(redis,never()).expire(anyString(),anyLong(),any(TimeUnit.class));
        assertThrows(IllegalArgumentException.class,()->adapter.setPendingFenced("R:duration",120,0));
        assertThrows(IllegalArgumentException.class,()->adapter.deleteFenced("R:duration",9_007_199_254_740_992L));
    }
}
