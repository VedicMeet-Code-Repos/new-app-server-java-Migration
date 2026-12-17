package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.Date;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ScheduledRejoinGuardsTest {
    @Test @SuppressWarnings("unchecked") void oldAcceptanceRecoveryCannotRestoreTheHashCancelRingOrResetDuration(){
        MongoTemplate mongo=mock(MongoTemplate.class);StringRedisTemplate redis=mock(StringRedisTemplate.class);JavaCallTimerService timers=mock(JavaCallTimerService.class);AtomicCallAcceptanceRepository accepts=mock(AtomicCallAcceptanceRepository.class);
        MongoCollection<Document> rows=mock(MongoCollection.class);FindIterable<Document> found=mock(FindIterable.class);when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(rows.find(any(Bson.class))).thenReturn(found);when(found.first()).thenReturn(ScheduledSessionRejoinServiceTest.row());
        var runtime=new MongoRedisCallRuntimeStore(mongo,redis,accepts,timers,null,null,null);assertNull(runtime.recoverCommittedProgress("R",Map.of("userId","U","consultantId","C","attemptId","A")));verifyNoInteractions(redis,timers,accepts);
    }
    @Test @SuppressWarnings("unchecked") void acceptanceRecordWriteRepeatsRoomOwnerAttemptAndBothParties(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class),pending=mock(MongoCollection.class);when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(mongo.getCollection(Collections.CALL_INITIATED)).thenReturn(pending);
        when(rows.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        new MongoRedisCallRuntimeStore(mongo,null,null,null,null,null,null).markAccepted("R",null,"C",Map.of("owner","java","attemptId","A","userId","U","consultantId","C"));
        var f=ArgumentCaptor.forClass(Bson.class);verify(pending).findOneAndUpdate(f.capture(),any(Bson.class));Document filter=(Document)f.getValue();
        assertEquals(new Document("owner","java").append("roomId","R").append("attemptId","A").append("userId","U").append("consultantId","C").append("isAcceptedByConsultant",false),filter);
    }
    @Test @SuppressWarnings("unchecked") void lostAuthorityCannotMarkAnUnrelatedPendingRecord(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class),pending=mock(MongoCollection.class);when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(rows.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(IllegalStateException.class,()->new MongoRedisCallRuntimeStore(mongo,null,null,null,null,null,null).markAccepted("R",null,"C",Map.of("owner","java","attemptId","A","userId","U","consultantId","C")));verifyNoInteractions(pending);
    }
    @Test @SuppressWarnings("unchecked") void initialAcceptanceCancellationCannotMatchScheduledRejoinClock(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> timers=mock(MongoCollection.class);TimerWriteService clocks=mock(TimerWriteService.class);when(mongo.getCollection(Collections.JAVA_CALL_TIMERS)).thenReturn(timers);
        new JavaCallTimerService(mongo,clocks).cancelInitialMissed("R","A");var f=ArgumentCaptor.forClass(Bson.class);verify(timers).findOneAndUpdate(f.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));Document filter=(Document)f.getValue();
        assertEquals("A",filter.get("attemptId"));assertEquals("call",filter.get("callType"));assertEquals(new Document("$exists",false),filter.get("rejoinId"));verifyNoInteractions(clocks);
    }
    @ParameterizedTest @ValueSource(strings={"INVALID","BUSY","SUPERSEDED","unknown"}) @SuppressWarnings("unchecked")
    void unsafeRedisReplyCannotBecomeReadyOrAnAcknowledgedClockMutation(String state){StringRedisTemplate redis=mock(StringRedisTemplate.class);when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString())).thenReturn(List.of(state));
        assertThrows(IllegalStateException.class,()->new ScheduledSessionRejoinRedis(redis).publish(ScheduledSessionRejoinServiceTest.row()));}
    @Test @SuppressWarnings("unchecked") void rejoinStartCarriesBothOriginalTimerRevisionsIntoOneLuaOperation(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);Document row=ScheduledSessionRejoinServiceTest.row(),op=ScheduledSessionRejoinStore.op(row);op.append("duration",new Document("revision",4L)).append("missed",new Document("revision",6L));
        when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString())).thenReturn(List.of("ARMING","2000","1000",""));
        var proof=new ScheduledSessionRejoinRedis(redis).begin(row);assertEquals(new Date(2000),proof.durationDueAt());
        verify(redis).execute(any(DefaultRedisScript.class),eq(List.of("R","R:duration","timer:R","java:timer-revision:R:duration","java:timer-revision:timer:R")),eq(op.get("id")),eq("A"),eq("U"),eq("C"),eq("4"),eq("6"));verify(redis,never()).opsForHash();
    }
    @Test @SuppressWarnings("unchecked") void expectedWaitIsClaimFencedAndDoesNotConsumeFailureBudget(){MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> jobs=mock(MongoCollection.class);when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(jobs);when(jobs.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_SESSION_REJOIN",new Document(),3,List.of(),new Document("claimToken","T"));new CallIntegrationOutboxService(mongo).deferRejoin(job);
        var f=ArgumentCaptor.forClass(Bson.class);var u=ArgumentCaptor.forClass(Bson.class);verify(jobs).updateOne(f.capture(),u.capture());assertEquals("T",((Document)f.getValue()).get("claimToken"));assertEquals(-1,((Document)u.getValue()).get("$inc",Document.class).get("attempts"));
    }
}
