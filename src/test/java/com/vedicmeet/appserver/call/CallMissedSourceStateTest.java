package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Full current Node flow, not the obsolete adapter's intermediate update. Actual 76-case
 * dispatcher+userMissedCall source evidence is pinned in CallTerminalNodePolicyTest.
 */
class CallMissedSourceStateTest {
    @Test void partialUserMissEndsCancelledAfterTheActualNodeUserMissedHelper(){
        var call=CallTerminalPolicyTest.call("partially_accepted");call.put("firstAcceptedBy","C");
        var plan=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,"call",call,CallTerminalPolicyTest.row("initiated"),"U","C");
        assertEquals("USER_MISSED",plan.outcome());assertEquals("canceled",plan.status());assertTrue(plan.userMissedHelper());assertTrue(plan.nextUser());
        var entry=mock(CallTerminalEntryService.class);var timer=new JavaCallTimerService.ClaimedTimer("CALL_MISSED:R",JavaCallTimerService.Type.CALL_MISSED,
                "R","U","C","call",1,"G","T","A",new java.util.Date(1));
        when(entry.missedTimer(timer)).thenReturn(new CallTerminalEntryService.Result(CallTerminalEntryService.State.COMMITTED,"receipt",plan.outcome()));
        assertEquals(CallMissedService.Outcome.USER_MISSED,new CallMissedService(entry).handleTimer(timer));verify(entry).missedTimer(timer);
    }
    @ParameterizedTest @ValueSource(strings={"MISSED_BOTH","USER_MISSED","CONSULTANT_MISSED","SESSION_SETTLED"})
    void providerUsesTheOriginalAuthorityAndOnlyProvenTerminalOutcome(String outcome){
        var entry=mock(CallTerminalEntryService.class);when(entry.missedProvider("R","U","C","A","SID"))
                .thenReturn(new CallTerminalEntryService.Result(CallTerminalEntryService.State.COMMITTED,"receipt",outcome));
        assertEquals(outcome,new CallMissedService(entry).handleProvider("R","U","C","A","SID").name());verify(entry).missedProvider("R","U","C","A","SID");
    }
    @Test void deferredTimerIsNotAnAcknowledgedMiss(){var entry=mock(CallTerminalEntryService.class);var timer=JavaCallTimerFencingTest.timer();
        when(entry.missedTimer(timer)).thenReturn(new CallTerminalEntryService.Result(CallTerminalEntryService.State.NOT_EXECUTABLE,null,null));
        assertEquals(CallMissedService.Outcome.NOT_EXECUTABLE,new CallMissedService(entry).handleTimer(timer));}
    @Test void unknownOutcomeFailsRatherThanAcknowledgingTheTimer(){var entry=mock(CallTerminalEntryService.class);
        assertThrows(IllegalStateException.class,()->new CallMissedService(entry).handleTimer(JavaCallTimerFencingTest.timer()));}
}
