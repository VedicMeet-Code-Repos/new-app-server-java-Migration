package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ScheduledConsultantTerminalPolicyTest {
    @ParameterizedTest @EnumSource(value=CallTerminalPolicy.Kind.class,names={"SESSION_CANCEL","SESSION_END"})
    void onlyExplicitConsultantAndOriginalProgressSessionMaySettle(CallTerminalPolicy.Kind kind){
        for(String phase:new String[]{"partially_accepted","accepted"}){
            var plan=CallTerminalPolicy.evaluate(kind,"session",call(phase),row(),null,"C");
            assertNotNull(plan);assertEquals("SESSION_ENDED",plan.outcome());assertEquals("completed",plan.status());assertTrue(plan.sessionSettlement());
            assertFalse(plan.flagConsultant());assertFalse(plan.refundScheduled());assertFalse(plan.userMissedHelper());assertFalse(plan.nextUser());
        }
        for(String phase:new String[]{"initiated","missed","cancelled","completed","unknown"})assertNull(CallTerminalPolicy.evaluate(kind,"session",call(phase),row(),null,"C"));
        assertNull(CallTerminalPolicy.evaluate(kind,"session",call("accepted"),row(),"U",null));
        assertNull(CallTerminalPolicy.evaluate(kind,"session",call("accepted"),row(),"U","C"));
        assertNull(CallTerminalPolicy.evaluate(kind,"session",call("accepted"),row(),null,"X"));
        assertNull(CallTerminalPolicy.evaluate(kind,"call",call("accepted"),row(),null,"C"));
        assertNull(CallTerminalPolicy.evaluate(kind,"session",call("accepted"),row().append("status","completed"),null,"C"));
        assertNull(CallTerminalPolicy.evaluate(kind,"session",call("accepted"),row().append("used_for","private_call"),null,"C"));
    }
    @ParameterizedTest @EnumSource(value=CallTerminalPolicy.Kind.class,names={"SESSION_CANCEL","SESSION_END"})
    void sourceExotelGuardDistinguishesEndFromSessionCancel(CallTerminalPolicy.Kind kind){
        var row=row().append("session_info",new Document("callModeCourier","exotel"));
        assertEquals(kind==CallTerminalPolicy.Kind.SESSION_CANCEL,CallTerminalPolicy.evaluate(kind,"session",call("accepted"),row,null,"C")!=null);
    }
    @ParameterizedTest @EnumSource(value=CallTerminalPolicy.Kind.class,names={"SESSION_CANCEL","SESSION_END"})
    void malformedScheduledAuthorityCannotEvenCreateAnIntent(CallTerminalPolicy.Kind kind){
        assertThrows(IllegalArgumentException.class,()->new MongoCallTerminalStore.Request(kind,"R","U","C","A","U","C","session",false,null,null));
        assertThrows(IllegalArgumentException.class,()->new MongoCallTerminalStore.Request(kind,"R","U","C","A",null,"C","call",false,null,null));
        assertThrows(IllegalArgumentException.class,()->new MongoCallTerminalStore.Request(kind,"R","U","C","A",null,"C","session",true,null,null));
        assertThrows(IllegalArgumentException.class,()->new MongoCallTerminalStore.Request(kind,"R","U","C","A",null,"C","session",false,"SID",null));
        assertThrows(IllegalArgumentException.class,()->new MongoCallTerminalStore.Request(kind,"R","U","C","A",null,null,"session",false,null,null));
    }
    static Document row(){return new Document("status","progress").append("used_for","session");}
    static Map<String,String> call(String phase){return Map.of("userId","U","consultantId","C","status",phase);}
}
