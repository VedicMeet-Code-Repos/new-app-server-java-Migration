package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class MissedTimerRoutingTest {
    final JavaCallTimerService timers=mock(JavaCallTimerService.class);
    final CallMissedService missed=mock(CallMissedService.class);
    final CallCompletionService completion=mock(CallCompletionService.class);
    final CallContinuationService continuation=mock(CallContinuationService.class);
    void ready(){when(timers.claimNextDue()).thenReturn(CallTerminalEntryServiceTest.timer(),null);}
    void poll(){new JavaCallTimerWorker(timers,missed,completion,continuation).poll();}
    @Test void missedTimerPassesItsWholeClaimRatherThanRoomOnlyArguments(){ready();when(missed.handleTimer(any())).thenReturn(CallMissedService.Outcome.MISSED_BOTH);poll();
        verify(missed).handleTimer(CallTerminalEntryServiceTest.timer());verify(timers).markCompleted(CallTerminalEntryServiceTest.timer());
        verify(timers,never()).canExecute(any());verifyNoInteractions(completion,continuation);}
    @Test void deferredOrSupersededClaimCannotBeAcknowledged(){ready();when(missed.handleTimer(any())).thenReturn(CallMissedService.Outcome.NOT_EXECUTABLE);poll();
        verify(timers,never()).markCompleted(any());verify(timers,never()).retryOrFail(any(),any(),anyInt());}
    @Test void knownAtomicRejectionMayAcknowledgeOnlyTheOldFencedClaim(){ready();when(missed.handleTimer(any())).thenReturn(CallMissedService.Outcome.INVALID_STATE);poll();
        verify(timers).markCompleted(CallTerminalEntryServiceTest.timer());}
    @Test void failedOrUnknownCommitRemainsRetryable(){ready();when(missed.handleTimer(any())).thenThrow(new IllegalStateException("injected unknown commit"));poll();
        verify(timers).retryOrFail(eq(CallTerminalEntryServiceTest.timer()),any(IllegalStateException.class),eq(5));verify(timers,never()).markCompleted(any());}
    @Test void nullOutcomeCannotSilentlyDropADurableCallback(){ready();poll();verify(timers).retryOrFail(eq(CallTerminalEntryServiceTest.timer()),any(IllegalStateException.class),eq(5));verify(timers,never()).markCompleted(any());}
    @Test void timerSwitchAloneCannotEnableDatabaseMutation(){var gate=JavaCallTimerWorker.class.getAnnotation(ConditionalOnExpression.class);assertNotNull(gate);
        assertTrue(gate.value().contains("vedicmeet.migration.writes-enabled:false"));assertTrue(gate.value().contains("vedicmeet.call.timer-worker-enabled:false"));}
}
