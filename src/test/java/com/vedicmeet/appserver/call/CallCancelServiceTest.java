package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import org.bson.Document;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Facade routing; timer/event/template effects are checked in CallTerminalEffectsServiceTest,
 * CallTerminalEffectsNodeTest and CallTerminalNotificationStoreTest, not duplicated before commit.
 */
class CallCancelServiceTest {
    final CallTerminalEntryService entry=mock(CallTerminalEntryService.class);
    final CallCancelService service=new CallCancelService(entry);
    static CallTerminalEntryService.Result done(){return new CallTerminalEntryService.Result(CallTerminalEntryService.State.COMMITTED,"receipt","CANCELLED");}
    @Test void noOwnedCallIsNoData(){when(entry.cancelCurrent("R","U",null)).thenReturn(new CallTerminalEntryService.Result(CallTerminalEntryService.State.IGNORED,null,null));
        assertEquals(CallCancelService.CancelOutcome.NO_DATA,service.cancelCall("R","U",null));}
    @Test void bothIdsKeepNodeCallerIdUndefinedConsultantSemanticsButUseOnlyTheTerminalProtocol(){
        var plan=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",CallTerminalPolicyTest.call("initiated"),CallTerminalPolicyTest.row("initiated"),"U","C");
        assertEquals("consultant",plan.cancelledBy());assertFalse(plan.flagConsultant());
        when(entry.cancelCurrent("R","U","C")).thenReturn(done());assertEquals(CallCancelService.CancelOutcome.CANCELLED,service.cancelCall("R","U","C"));
        verify(entry).cancelCurrent("R","U","C");verifyNoMoreInteractions(entry);
    }
    @Test void consultantOnlyRetainsPenaltyAndRequiredActionPlan(){
        var plan=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",CallTerminalPolicyTest.call("initiated"),CallTerminalPolicyTest.row("initiated"),null,"C");
        assertTrue(plan.flagConsultant());when(entry.cancelCurrent("R",null,"C")).thenReturn(done());
        assertEquals(CallCancelService.CancelOutcome.CANCELLED,service.cancelCall("R",null,"C"));verify(entry).cancelCurrent("R",null,"C");
    }
    @Test void userOnlyRetainsConsultantNoticePlanWithoutAnyDirectPreCommitPush(){
        Document row=CallTerminalPolicyTest.row("initiated");var plan=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",CallTerminalPolicyTest.call("initiated"),row,"U",null);
        var request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",false,null,null);
        assertTrue(CallTerminalNotificationStore.plan(request,plan,false,new Document("name","User")).stream().anyMatch(n->"user-cancel-consultant".equals(n.key())));
        when(entry.cancelCurrent("R","U",null)).thenReturn(done());service.cancelCall("R","U",null);verify(entry).cancelCurrent("R","U",null);verifyNoMoreInteractions(entry);
    }
    @Test void consultantFirstPurchaseRetainsDurableContinuationPlan(){
        Document row=CallTerminalPolicyTest.row("initiated").append("coupon",new Document("type","first_purchase"));
        assertTrue(CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",CallTerminalPolicyTest.call("initiated"),row,null,"C").firstPurchaseContinuation());
        when(entry.cancelCurrent("R",null,"C")).thenReturn(done());assertEquals(CallCancelService.CancelOutcome.CANCELLED,service.cancelCall("R",null,"C"));
    }
    @Test void pendingPushCarriesOriginalAttemptAndBeforeAcceptAuthority(){when(entry.cancelPendingAttempt("R","U",null,"A")).thenReturn(done());
        assertEquals(CallCancelService.CancelOutcome.CANCELLED,service.cancelPendingAttempt("R","U",null,"A"));verify(entry).cancelPendingAttempt("R","U",null,"A");}
    @Test void providerCancellationCarriesBothActorsAttemptSidAndCancellingParty(){when(entry.cancelProvider("R","U","C","A","SID",null,"C")).thenReturn(done());
        assertEquals(CallCancelService.CancelOutcome.CANCELLED,service.cancelProvider("R","U","C","A","SID",null,"C"));verify(entry).cancelProvider("R","U","C","A","SID",null,"C");}
    @Test void unknownCommitPropagatesWithoutFakeSuccess(){when(entry.cancelCurrent(any(),any(),isNull())).thenThrow(new IllegalStateException("unknown commit"));
        assertThrows(IllegalStateException.class,()->service.cancelCall("R","U",null));}
    @Test void nullOrWrongCommittedOutcomeCannotBecomeCancelled(){assertThrows(IllegalStateException.class,()->service.cancelCall("R","U",null));
        when(entry.cancelCurrent("R","U",null)).thenReturn(new CallTerminalEntryService.Result(CallTerminalEntryService.State.COMMITTED,"receipt","USER_MISSED"));
        assertThrows(IllegalStateException.class,()->service.cancelCall("R","U",null));}
}
