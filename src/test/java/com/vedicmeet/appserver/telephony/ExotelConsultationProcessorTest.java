package com.vedicmeet.appserver.telephony;

import com.vedicmeet.appserver.call.*;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.HashOperations;
import java.util.Date;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExotelConsultationProcessorTest {
    static final String R=ExotelConsultationIngressTest.ROOM,A=ExotelConsultationIngressTest.ATTEMPT,S=ExotelConsultationIngressTest.SID;
    final ExotelConsultationStore store=mock(ExotelConsultationStore.class);
    final StringRedisTemplate redis=mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked") final HashOperations<String,Object,Object> hash=mock(HashOperations.class);
    final CallAcceptService accept=mock(CallAcceptService.class);
    final CallCompletionService complete=mock(CallCompletionService.class);
    final CallMissedService missed=mock(CallMissedService.class);
    final CallCancelService cancel=mock(CallCancelService.class);
    final JavaCallTimerService timers=mock(JavaCallTimerService.class);
    final CallContinuationService next=mock(CallContinuationService.class);
    ExotelConsultationCallbackProcessor processor(){return new ExotelConsultationCallbackProcessor(store,redis,accept,complete,missed,cancel,timers,next,true);}
    void ready(String state){
        when(store.waitlist(R)).thenReturn(ExotelConsultationIngressTest.row());when(redis.opsForHash()).thenReturn(hash);
        when(hash.entries(R)).thenReturn(Map.of("owner","java","attemptId",A,"exotelCallSid",S,"status",state));
        when(missed.handleProvider(R,"U","C",A,S)).thenReturn(CallMissedService.Outcome.MISSED_BOTH);
        when(cancel.cancelProvider(eq(R),eq("U"),eq("C"),eq(A),eq(S),nullable(String.class),nullable(String.class))).thenReturn(CallCancelService.CancelOutcome.CANCELLED);
    }
    CallIntegrationOutboxService.ClaimedJob job(String state,double seconds){return new CallIntegrationOutboxService.ClaimedJob("job","EXOTEL_CONSULTATION_CALLBACK",
            new Document("roomId",R).append("attemptId",A).append("sid",S).append("callStatus",state)
                    .append("conversationSeconds",seconds).append("receivedAt",new Date(1_000)),1,List.of(),new Document());}
    @Test void disabledWorkerCannotPerformAnySideEffects(){
        assertThrows(IllegalStateException.class,()->new ExotelConsultationCallbackProcessor(store,redis,accept,complete,missed,cancel,timers,next,false).process(job("user_answered",0)));
        verifyNoInteractions(store,redis,accept,complete,missed,cancel,timers,next);
    }
    @Test void consultantAnswerUsesFirstAcceptAndOriginalReceiptDeadline(){
        ready("initiated");when(accept.acceptCall(R,null,"C",null)).thenReturn(CallAcceptService.AcceptOutcome.PARTIALLY_ACCEPTED);
        processor().process(job("consultant_answered",0));
        verify(accept).acceptCall(R,null,"C",null);verify(timers).scheduleMissedUntil(eq(R),eq("U"),eq("C"),eq(new Date(46_000)));
        verifyNoInteractions(complete,missed,cancel);
    }
    @Test void retryAfterFirstAcceptCanRepairDeadlineButNeverAddsFortyFiveSecondsFromNow(){
        ready("partially_accepted");when(accept.acceptCall(R,null,"C",null)).thenReturn(CallAcceptService.AcceptOutcome.NOOP_SAME_ACCEPTOR);
        processor().process(job("consultant_answered",0));verify(timers).scheduleMissedUntil(R,"U","C",new Date(46_000));
    }
    @Test void userAnswerCanSupplyMissingConsultantAnswerInCorrectOrder(){
        ready("initiated");when(accept.acceptCall(R,"U",null,null)).thenReturn(CallAcceptService.AcceptOutcome.PROGRESS_STARTED);
        processor().process(job("user_answered",0));var ordered=inOrder(accept);
        ordered.verify(accept).acceptCall(R,null,"C",null);ordered.verify(accept).acceptCall(R,"U",null,null);
        verifyNoInteractions(complete,missed,cancel);
    }
    @ParameterizedTest @ValueSource(strings={"consultant_answered","user_answered","user_missed","consultant_missed","user_declined","consultant_declined","terminal_busy"})
    void liveZeroDurationEventsNeverResetClocksOrCancelCalls(String state){
        ready("accepted");processor().process(job(state,0));verifyNoInteractions(accept,complete,missed,cancel,timers);
    }
    @Test void carrierCompletionBypassesRedisReadsAndCarriesAttemptIntoMoneyClaim(){
        ready("initiated");when(complete.completeFromExotel(eq(R),any())).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.COMPLETED,null,10));
        processor().process(job("call_completed",120));var proof=ArgumentCaptor.forClass(CallCompletionStore.ExotelCompletion.class);
        verify(complete).completeFromExotel(eq(R),proof.capture());assertEquals(A,proof.getValue().attemptId());assertEquals(S,proof.getValue().sid());
        assertEquals(120,proof.getValue().conversationSeconds());verify(store).terminal(R,A,S);verifyNoInteractions(redis,accept,missed,cancel);
    }
    @ParameterizedTest @ValueSource(strings={"user_missed","consultant_declined","terminal_failed"})
    void positiveConversationCompletesEvenIfProviderStatusIsInconsistent(String state){
        ready("accepted");when(complete.completeFromExotel(eq(R),any())).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.COMPLETED,null,10));
        processor().process(job(state,10));verify(complete).completeFromExotel(eq(R),any());verifyNoInteractions(missed,cancel);
    }
    @Test void callbackBeforeSidBindingIsRetryableNotAutoAdopted(){
        ready("initiated");var row=ExotelConsultationIngressTest.row();row.get("session_info",Document.class).put("exotelCallSid",null);
        when(store.waitlist(R)).thenReturn(row);
        assertThrows(IllegalStateException.class,()->processor().process(job("user_answered",0)));verifyNoInteractions(accept,complete,missed,cancel);
    }
    @ParameterizedTest @ValueSource(strings={"node","old-attempt","old-sid"})
    void oldJobsCannotChangeAForeignOrNewerCall(String kind){
        ready("initiated");var row=ExotelConsultationIngressTest.row();var s=row.get("session_info",Document.class);
        if(kind.equals("node"))s.put("callOwner","node");else if(kind.equals("old-sid"))s.put("exotelCallSid","other");else s.put("callAttemptId","new-attempt");
        when(store.waitlist(R)).thenReturn(row);processor().process(job("call_completed",120));verifyNoInteractions(redis,complete,missed,cancel,accept);
    }
    @ParameterizedTest @ValueSource(strings={"user_missed","consultant_missed"})
    void unacceptedMissedEventsDispatchMissedHandlingAndTerminalizeSubmission(String state){
        ready("initiated");processor().process(job(state,0));verify(missed).handleProvider(R,"U","C",A,S);verify(store).terminal(R,A,S);verifyNoInteractions(timers);
    }
    @ParameterizedTest @ValueSource(strings={"user_declined","consultant_declined","terminal_failed"})
    void declineIdentifiesTheCorrectCancellingParty(String state){
        ready("initiated");processor().process(job(state,0));
        verify(cancel).cancelProvider(R,"U","C",A,S,state.equals("consultant_declined")?null:"U",state.equals("user_declined")?null:"C");verify(store).terminal(R,A,S);
    }
    @Test void failedSettlementDoesNotTerminalizeTheProviderRecord(){
        ready("accepted");when(complete.completeFromExotel(eq(R),any())).thenThrow(new IllegalStateException("injected Mongo failure"));
        assertThrows(IllegalStateException.class,()->processor().process(job("call_completed",120)));verify(store,never()).terminal(anyString(),anyString(),anyString());
    }
    @Test void ignoredMissAfterAcceptanceRaceDoesNotTerminalizeTheCarrierRecordOrCancelANewerClock(){ready("initiated");
        when(missed.handleProvider(R,"U","C",A,S)).thenReturn(CallMissedService.Outcome.INVALID_STATE);processor().process(job("user_missed",0));
        verify(store,never()).terminal(anyString(),anyString(),anyString());verifyNoInteractions(timers);}
    @Test void ignoredDeclineDoesNotTerminalizeAReplacementCall(){ready("initiated");
        when(cancel.cancelProvider(R,"U","C",A,S,"U",null)).thenReturn(CallCancelService.CancelOutcome.NO_DATA);processor().process(job("user_declined",0));
        verify(store,never()).terminal(anyString(),anyString(),anyString());verifyNoInteractions(timers);}
    @Test void unprovenMissedOutcomeRemainsRetryable(){ready("initiated");when(missed.handleProvider(R,"U","C",A,S)).thenReturn(null);
        assertThrows(IllegalStateException.class,()->processor().process(job("user_missed",0)));verify(store,never()).terminal(anyString(),anyString(),anyString());}
    @Test void unprovenCancelOutcomeRemainsRetryable(){ready("initiated");when(cancel.cancelProvider(R,"U","C",A,S,"U",null)).thenReturn(null);
        assertThrows(IllegalStateException.class,()->processor().process(job("user_declined",0)));verify(store,never()).terminal(anyString(),anyString(),anyString());}
    @ParameterizedTest @EnumSource(value=CallCompletionService.Outcome.class,names={"COMPLETED","DUPLICATE"},mode=EnumSource.Mode.EXCLUDE)
    void refusedCarrierSettlementIsNotSilentlyAcknowledgedAsSuccessful(CallCompletionService.Outcome outcome){
        ready("accepted");when(complete.completeFromExotel(eq(R),any())).thenReturn(new CallCompletionService.Result(outcome,null,0));
        var failure=assertThrows(IllegalStateException.class,()->processor().process(job("call_completed",120)));
        if(outcome==CallCompletionService.Outcome.REFUND_REVIEW_REQUIRED)assertEquals("EXOTEL_SCHEDULED_REFUND_REVIEW_REQUIRED",failure.getMessage());
        verify(store,never()).terminal(anyString(),anyString(),anyString());verifyNoInteractions(redis,accept,missed,cancel,timers,next);
    }
    @Test void zeroConversationCompletionPreservesNodeNoOpForAnUnacceptedCall(){
        ready("initiated");when(complete.completeFromExotel(eq(R),any())).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.REDIS_NOT_ACCEPTED,null,0));
        assertDoesNotThrow(()->processor().process(job("call_completed",0)));
        verify(store,never()).terminal(anyString(),anyString(),anyString());verifyNoInteractions(redis,accept,missed,cancel,timers,next);
    }
    @Test void definiteDialRejectionCanContinueTheConsultantQueue(){processor().dialRejected(new CallIntegrationOutboxService.ClaimedJob("j","EXOTEL_DIAL_REJECTED",
            new Document("consultantId","C"),1,List.of(),new Document()));verify(next).afterReconnectWindow("C");}

    @Test void aMissingRedisSidCanBeRepairedOnlyFromTheSameDurableJavaAttempt(){
        ready("partially_accepted");
        Map<Object,Object> missing=Map.of("owner","java","attemptId",A,"status","partially_accepted");
        Map<Object,Object> restored=Map.of("owner","java","attemptId",A,"status","partially_accepted","exotelCallSid",S);
        when(hash.entries(R)).thenReturn(missing,restored);
        when(redis.execute(any(org.springframework.data.redis.core.script.DefaultRedisScript.class),eq(List.of(R)),eq(A),eq(S))).thenReturn(1L);
        when(accept.acceptCall(R,"U",null,null)).thenReturn(CallAcceptService.AcceptOutcome.PROGRESS_STARTED);
        processor().process(job("user_answered",0));verify(accept).acceptCall(R,"U",null,null);verifyNoInteractions(cancel,missed,complete);
    }
    @Test void missedHealingDoesNotTakeAConsultantAlreadyOwnedByAnotherRoom(){
        ready("missed");when(store.waitlist(R)).thenReturn(ExotelConsultationIngressTest.row().append("status","missed"));
        when(redis.execute(any(org.springframework.data.redis.core.script.DefaultRedisScript.class),eq(List.of(R,"lock:consultant-call:C")),eq(A),eq(S))).thenReturn(0L);
        processor().process(job("user_answered",0));verify(store,never()).healMissed(anyString(),anyString(),anyString(),anyString(),anyString());
        verifyNoInteractions(accept,timers,cancel,missed,complete);
    }
    @Test void retryAfterMongoHealingButBeforeRedisHealingResumesWithoutRepeatingTheMongoTransition(){
        ready("missed");var row=ExotelConsultationIngressTest.row();row.get("session_info",Document.class).put("exotelHealAttemptId",A);
        when(store.waitlist(R)).thenReturn(row);
        when(hash.entries(R)).thenReturn(Map.of("owner","java","attemptId",A,"exotelCallSid",S,"status","missed"),
                Map.of("owner","java","attemptId",A,"exotelCallSid",S,"status","partially_accepted"));
        when(redis.execute(any(org.springframework.data.redis.core.script.DefaultRedisScript.class),eq(List.of(R,"lock:consultant-call:C")),eq(A),eq(S))).thenReturn(2L);
        when(redis.execute(any(org.springframework.data.redis.core.script.DefaultRedisScript.class),eq(List.of(R,"lock:consultant-call:C")),eq(A),eq(S),eq("C"))).thenReturn(1L);
        when(accept.acceptCall(R,"U",null,null)).thenReturn(CallAcceptService.AcceptOutcome.PROGRESS_STARTED);
        processor().process(job("user_answered",0));verify(store,never()).healMissed(anyString(),anyString(),anyString(),anyString(),anyString());
        verify(accept).acceptCall(R,"U",null,null);
    }
}
