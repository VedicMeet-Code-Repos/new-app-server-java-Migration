package com.vedicmeet.appserver.call;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TimerSettlementFenceTest {
    static final CallCompletionStore.Amounts AMOUNTS=new CallCompletionStore.Amounts(20,8,12,0,0,0,"NORMAL",120);
    static final CallCompletionStore.CompletionPolicy POLICY=new CallCompletionStore.CompletionPolicy(false,false,null);
    @ParameterizedTest @ValueSource(longs={0,1,120}) void activeRedisClockCannotEnterMoneyTransaction(long ttl){
        MongoTemplate mongo=mock(MongoTemplate.class);StringRedisTemplate redis=mock(StringRedisTemplate.class);
        when(redis.getExpire("R:duration",TimeUnit.SECONDS)).thenReturn(ttl);
        var result=store(mongo,redis).claimTimerAndApply("R","U","C","completed","system",AMOUNTS,new Document(),new Document(),new Document(),POLICY,JavaCallTimerFencingTest.timer());
        assertFalse(result.claimed());assertEquals("CLOCK_ACTIVE",result.rejection());verifyNoInteractions(mongo);
    }
    @Test @SuppressWarnings("unchecked") void expiredClockWithoutMatchingExecutionTokenCannotTouchWalletOrWaitlist(){
        MongoTemplate mongo=mock(MongoTemplate.class);StringRedisTemplate redis=mock(StringRedisTemplate.class);MongoCollection<Document> jobs=mock(MongoCollection.class);
        when(redis.getExpire("R:duration",TimeUnit.SECONDS)).thenReturn(-2L);when(mongo.getCollection(Collections.JAVA_CALL_TIMERS)).thenReturn(jobs);
        var result=store(mongo,redis).claimTimerAndApply("R","U","C","completed","system",AMOUNTS,new Document(),new Document(),new Document(),POLICY,JavaCallTimerFencingTest.timer());
        assertEquals("STALE_TIMER",result.rejection());
        var filter=ArgumentCaptor.forClass(Bson.class);verify(jobs).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue();assertEquals("G",f.get("generation"));assertEquals("T",f.get("claimToken"));assertEquals("A",f.get("attemptId"));assertTrue(f.containsKey("dueAt"));
        verify(mongo,never()).getCollection(Collections.WAITLISTS);verify(mongo,never()).getCollection(Collections.USERS);verify(mongo,never()).getCollection(Collections.WALLET_TRANSACTIONS);
    }
    @Test @SuppressWarnings("unchecked") void financialWaitlistClaimRepeatsExactAttemptEvenAfterTimerClaimWon(){
        MongoTemplate mongo=mock(MongoTemplate.class);StringRedisTemplate redis=mock(StringRedisTemplate.class);MongoCollection<Document> jobs=mock(MongoCollection.class),rows=mock(MongoCollection.class);
        when(redis.getExpire("R:duration",TimeUnit.SECONDS)).thenReturn(-2L);when(mongo.getCollection(Collections.JAVA_CALL_TIMERS)).thenReturn(jobs);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);
        when(jobs.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document());
        Document snapshot=new Document("_id","R").append("user_id","U").append("consultant_id","C").append("session_info",new Document("callOwner","java").append("callAttemptId","A"));
        assertFalse(store(mongo,redis).claimTimerAndApply("R","U","C","completed","system",AMOUNTS,snapshot,new Document(),new Document(),POLICY,JavaCallTimerFencingTest.timer()).claimed());
        var filter=ArgumentCaptor.forClass(Bson.class);verify(rows).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue();assertEquals("A",f.get("session_info.callAttemptId"));assertEquals("java",f.get("session_info.callOwner"));assertEquals("progress",f.get("status"));assertEquals("U",f.get("user_id"));
    }
    @Test void serviceRejectsReplacementAttemptBeforeReadingWallet(){
        CallCompletionStore store=mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of("status","accepted","owner","java","attemptId","B"));
        when(store.findWaitlist("R")).thenReturn(new Document("session_info",new Document("callOwner","java").append("callAttemptId","B")));
        assertEquals(CallCompletionService.Outcome.TIMER_SUPERSEDED,new CallCompletionService(store,new CallTimeoutSettlementService()).completeFromTimer(JavaCallTimerFencingTest.timer()).outcome());
        verify(store,never()).findUser(any());verify(store,never()).claimAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any(),any());
    }
    @Test void timerWorkerDefersLiveClockRatherThanAcknowledgingIt(){
        JavaCallTimerService timers=mock(JavaCallTimerService.class);CallCompletionService completion=mock(CallCompletionService.class);var timer=JavaCallTimerFencingTest.timer();
        when(timers.claimNextDue()).thenReturn(timer,null);when(timers.canExecute(timer)).thenReturn(true);
        when(completion.completeFromTimer(timer)).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.CLOCK_ACTIVE,null,0));
        new JavaCallTimerWorker(timers,mock(CallMissedService.class),completion,mock(CallContinuationService.class)).poll();
        verify(timers).deferActiveClock(timer);verify(timers,never()).markCompleted(any());
    }
    @Test void timerWorkerRetriesMissingAcceptanceRuntimeInsteadOfDroppingUnsettledCall(){
        JavaCallTimerService timers=mock(JavaCallTimerService.class);CallCompletionService completion=mock(CallCompletionService.class);var timer=JavaCallTimerFencingTest.timer();
        when(timers.claimNextDue()).thenReturn(timer,null);when(timers.canExecute(timer)).thenReturn(true);
        when(completion.completeFromTimer(timer)).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.REDIS_NOT_ACCEPTED,null,0));
        new JavaCallTimerWorker(timers,mock(CallMissedService.class),completion,mock(CallContinuationService.class)).poll();
        verify(timers).retryOrFail(eq(timer),any(IllegalStateException.class),eq(5));verify(timers,never()).markCompleted(any());
    }
    @Test void changedRechargeQuoteRetriesInsteadOfAcknowledgingOrRetiringUnsettledCall(){
        JavaCallTimerService timers=mock(JavaCallTimerService.class);CallCompletionService completion=mock(CallCompletionService.class);var timer=JavaCallTimerFencingTest.timer();
        when(timers.claimNextDue()).thenReturn(timer,null);when(timers.canExecute(timer)).thenReturn(true);var failure=new CallCompletionStore.StaleQuote();
        when(completion.completeFromTimer(timer)).thenThrow(failure);
        new JavaCallTimerWorker(timers,mock(CallMissedService.class),completion,mock(CallContinuationService.class)).poll();
        verify(timers).retryOrFail(timer,failure,5);verify(timers,never()).markCompleted(any());verify(timers,never()).retire(any(),anyString());
    }
    @Test void supersededTimerWorkerCannotDeleteNewAttemptClock(){
        JavaCallTimerService timers=mock(JavaCallTimerService.class);CallCompletionService completion=mock(CallCompletionService.class);var timer=JavaCallTimerFencingTest.timer();
        when(timers.claimNextDue()).thenReturn(timer,null);when(timers.canExecute(timer)).thenReturn(true);
        when(completion.completeFromTimer(timer)).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.TIMER_SUPERSEDED,null,0));
        new JavaCallTimerWorker(timers,mock(CallMissedService.class),completion,mock(CallContinuationService.class)).poll();
        verify(timers).retire(timer,"TIMER_SUPERSEDED");verify(timers,never()).markCompleted(any());
    }
    @Test void timerAndWalletClaimShareMongoTransactionAnnotation() throws Exception{
        var annotation=MongoRedisCallCompletionStore.class.getMethod("claimTimerAndApply",String.class,String.class,String.class,String.class,String.class,
                CallCompletionStore.Amounts.class,Document.class,Document.class,Document.class,CallCompletionStore.CompletionPolicy.class,JavaCallTimerService.ClaimedTimer.class)
                .getAnnotation(Transactional.class);assertEquals("mongoTransactionManager",annotation.transactionManager());
    }
    private MongoRedisCallCompletionStore store(MongoTemplate mongo,StringRedisTemplate redis){return new MongoRedisCallCompletionStore(mongo,redis,null,null,null,null);}
}
