package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Command contracts only. Actual Lua behavior is tested in datastore-it, never mocked as proof. */
class AtomicCallTerminalRepositoryTest {
    @Test void settledSessionHashCleanupRepeatsIntentAttemptAndCommittedPhaseChecks(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);new AtomicCallTerminalRepository(redis).deleteSettledSession("I","R","A");
        ArgumentCaptor<DefaultRedisScript> script=ArgumentCaptor.forClass(DefaultRedisScript.class);
        verify(redis).execute(script.capture(),eq(List.of("R",CallAcceptanceEvidence.retirementKey("R","A"))),eq("I"),eq("A"));String lua=script.getValue().getScriptAsString();
        assertTrue(lua.contains("terminalIntentId"));assertTrue(lua.contains("attemptId"));assertTrue(lua.contains("COMMITTED"));assertTrue(lua.contains("completed"));
        verify(redis,never()).delete(anyString());
    }
    @Test @SuppressWarnings("unchecked") void reservationReturnsPhaseAndAttemptFromOneScriptExecution(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);
        when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString()))
                .thenReturn(List.of("RESERVED","status","partially_accepted","owner","java","attemptId","A","userId","U","consultantId","C",
                        "terminalPreviousStatus","partially_accepted","terminalState","RESERVED","terminalIntentId","I"));
        var result=new AtomicCallTerminalRepository(redis).reserve("I","R","A","U","C",CallTerminalPolicy.Kind.MISS,true,true,"SID");
        assertEquals("RESERVED",result.result());assertEquals("partially_accepted",result.call().get("status"));assertEquals("A",result.call().get("attemptId"));
        verify(redis).execute(any(DefaultRedisScript.class),eq(List.of("R","timer:R")),eq("I"),eq("A"),eq("U"),eq("C"),eq("MISS"),eq("1"),eq("1"),eq("SID"));
        verify(redis,never()).opsForHash();
    }
    @Test @SuppressWarnings("unchecked") void unknownRedisReplyIsRetryableNotACommittedTransition(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);
        assertThrows(IllegalStateException.class,()->new AtomicCallTerminalRepository(redis).reserve("I","R","A","U","C",CallTerminalPolicy.Kind.MISS,false,false));
        verify(redis,never()).opsForHash();
    }
    @Test void completionAndLeaseReleaseRequireExactIntentAndAttempt(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);AtomicCallTerminalRepository repo=new AtomicCallTerminalRepository(redis);
        repo.finish("I","R","A","C","cancelled");
        verify(redis).execute(any(DefaultRedisScript.class),eq(List.of("R","lock:consultant-call:C",CallAcceptanceEvidence.retirementKey("R","A"))),eq("I"),eq("A"),eq("cancelled"));
        verify(redis,never()).delete(anyString());
        assertThrows(IllegalArgumentException.class,()->repo.finish("I","R","A","C","accepted"));
    }
    @Test @SuppressWarnings("unchecked") void releaseCanOnlyTouchItsOwnReservedMarker(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);new AtomicCallTerminalRepository(redis).release("I","R","A","accepted");
        ArgumentCaptor<DefaultRedisScript> script=ArgumentCaptor.forClass(DefaultRedisScript.class);
        verify(redis).execute(script.capture(),eq(List.of("R")),eq("I"),eq("A"),eq("accepted"));
        String lua=script.getValue().getScriptAsString();assertTrue(lua.contains("terminalIntentId"));assertTrue(lua.contains("terminalState"));assertTrue(lua.contains("attemptId"));
    }
    @Test void reservedCancellationDefersOrdinarySettlementBeforeAnyDatabaseWrite(){
        CallCompletionStore store=mock(CallCompletionStore.class);when(store.getCallHash("R")).thenReturn(Map.of("owner","java","status","accepted","terminalState","RESERVED"));
        assertEquals(CallCompletionService.Outcome.TERMINAL_RESERVED,new CallCompletionService(store,new CallTimeoutSettlementService()).complete("R","U","C","completed","user").outcome());
        verify(store,never()).findWaitlist(any());verify(store,never()).claimAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any(),any());
    }
    @Test void reservedPartialPhaseAlsoDefersZeroDurationProviderCompletionRatherThanDroppingIt(){
        CallCompletionStore store=mock(CallCompletionStore.class);when(store.getCallHash("R")).thenReturn(Map.of("owner","java","status","partially_accepted","terminalState","RESERVED"));
        assertEquals(CallCompletionService.Outcome.TERMINAL_RESERVED,new CallCompletionService(store,new CallTimeoutSettlementService())
                .completeFromExotel("R",new CallCompletionStore.ExotelCompletion("SID",0,null,"A")).outcome());
        verify(store,never()).findWaitlist(any());
    }
    @Test void durationWorkerRetriesReservedCancellationRatherThanPermanentlyRetiringClock(){
        JavaCallTimerService timers=mock(JavaCallTimerService.class);CallCompletionService completion=mock(CallCompletionService.class);var timer=JavaCallTimerFencingTest.timer();
        when(timers.claimNextDue()).thenReturn(timer).thenReturn(null);when(timers.canExecute(timer)).thenReturn(true);
        when(completion.completeFromTimer(timer)).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.TERMINAL_RESERVED,null,0));
        new JavaCallTimerWorker(timers,mock(CallMissedService.class),completion,mock(CallContinuationService.class)).poll();
        verify(timers).retryOrFail(eq(timer),any(IllegalStateException.class),eq(5));verify(timers,never()).markCompleted(any());verify(timers,never()).retire(any(),any());
    }
    @Test void runtimeStatusConflictAbortsLegacyCallerBeforeItCanClearClocks(){
        StringRedisTemplate redis=mock(StringRedisTemplate.class);
        var runtime=new MongoRedisCallRuntimeStore(null,redis,null,null,null,null,null);
        assertThrows(IllegalStateException.class,()->runtime.setStatus("R","accepted"));
        verify(redis,never()).opsForHash();verify(redis,never()).delete(anyString());
    }
}
