package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class CallTerminalPolicyTest {
    static Map<String,String> call(String phase){return new LinkedHashMap<>(Map.of("owner","java","attemptId","A","userId","U","consultantId","C","status",phase));}
    static Document row(String status){return new Document("_id","R").append("user_id","U").append("consultant_id","C").append("status",status)
            .append("used_for","private_call").append("session_info",new Document("callOwner","java").append("callAttemptId","A"));}
    @Test void neitherAcceptedUltimatelyCancelsThroughActualNodeUserMissedHelper(){
        var p=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,"call",call("initiated"),row("initiated"),"U","C");
        assertEquals("MISSED_BOTH",p.outcome());assertEquals("canceled",p.status());assertEquals("both",p.actionBy());
        assertTrue(p.flagConsultant());assertTrue(p.userMissedHelper());assertFalse(p.consultantHelperHasUser());assertFalse(p.nextUser());
    }
    @Test void consultantMissAfterUserAcceptedRemainsRetryableMissed(){
        Map<String,String> call=call("partially_accepted");call.put("firstAcceptedBy","U");
        var p=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,"call",call,row("initiated"),"U","C");
        assertEquals("CONSULTANT_MISSED",p.outcome());assertEquals("missed",p.status());assertEquals("C",p.actionBy());
        assertTrue(p.flagConsultant());assertTrue(p.consultantHelperHasUser());assertFalse(p.userMissedHelper());
    }
    @Test void userMissAfterConsultantAcceptedCancelsAndMayDispatchNextAsSystem(){
        Map<String,String> call=call("partially_accepted");call.put("firstAcceptedBy","C");
        var p=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,"call",call,row("initiated"),"U","C");
        assertEquals("USER_MISSED",p.outcome());assertEquals("canceled",p.status());assertTrue(p.nextUser());assertTrue(p.userMissedHelper());assertFalse(p.flagConsultant());
    }
    @Test void scheduledRejoinMissRequiresFinancialSettlementNotARefundOrStatusShortcut(){
        Map<String,String> call=call("partially_accepted");call.put("firstAcceptedBy","U");
        var p=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,"session",call,row("progress").append("used_for","session"),"U","C");
        assertEquals("SESSION_SETTLED",p.outcome());assertTrue(p.sessionSettlement());assertFalse(p.refundScheduled());
        assertNull(CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,"session",call,row("initiated"),"U","C"));
    }
    @ParameterizedTest @ValueSource(strings={"accepted","missed","cancelled","completed"}) void lateMissCannotUndoAnAcceptedOrFinishedCall(String phase){
        assertNull(CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,"call",call(phase),row("initiated"),"U","C"));
    }
    @Test void unknownPartialAcceptorIsRejectedRatherThanPunishingBothParties(){
        Map<String,String> call=call("partially_accepted");call.put("firstAcceptedBy","stranger");
        assertNull(CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,"call",call,row("initiated"),"U","C"));
    }
    @Test void explicitUserCancellationOfPrepaidSessionHasOneRefundPlan(){
        var p=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",call("accepted"),row("progress").append("used_for","session"),"U",null);
        assertEquals("user",p.cancelledBy());assertTrue(p.refundScheduled());assertFalse(p.flagConsultant());
        assertEquals(150,CallTerminalPolicy.scheduledRefund(row("initiated").append("session_info",new Document("price",10).append("sessionMeta",new Document("sessionTimeInMinutes",15)))));
    }
    @Test void consultantOnlyCancelFlagsButBothIdsSourceBranchDoesNot(){
        var row=row("initiated").append("coupon",new Document("type","first_purchase"));var call=call("initiated");
        var one=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",call,row,null,"C");
        var both=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",call,row,"U","C");
        assertTrue(one.flagConsultant());assertTrue(one.firstPurchaseContinuation());assertEquals("consultant",both.cancelledBy());assertFalse(both.flagConsultant());
        call.put("callerId","U");assertEquals("user",CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",call,row,"U","C").cancelledBy());
    }
    @Test void unauthorizedOrClosedCancellationIsRejected(){
        assertNull(CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",call("initiated"),row("initiated"),null,null));
        assertNull(CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",call("initiated"),row("initiated"),"stranger",null));
        assertNull(CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.CANCEL,"call",call("accepted"),row("completed"),"U",null));
    }
    @ParameterizedTest @ValueSource(doubles={-1,Double.NaN,Double.POSITIVE_INFINITY}) void corruptStoredPricesCannotCreateMoney(double price){
        assertThrows(IllegalStateException.class,()->CallTerminalPolicy.scheduledRefund(row("initiated").append("session_info",new Document("price",price)
                .append("sessionMeta",new Document("sessionTimeInMinutes",15)))));
    }
    @Test void missingPrepaymentEvidenceDoesNotSilentlyTurnAnOwedRefundIntoZero(){
        assertThrows(IllegalStateException.class,()->CallTerminalPolicy.scheduledRefund(row("initiated")));
        assertThrows(IllegalStateException.class,()->CallTerminalPolicy.scheduledRefund(row("initiated").append("session_info",new Document("price",0))));
        assertEquals(0,CallTerminalPolicy.scheduledRefund(row("initiated").append("session_info",new Document("price",0)
                .append("sessionMeta",new Document("sessionTimeInMinutes",15)))));
    }
}
