package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ScheduledMoneyBoundaryTest {
    @TestFactory List<DynamicTest> roundingDoesNotSilentlySaturateJavaLongInsteadOfFollowingNode()throws Exception{
        var tests=new ArrayList<DynamicTest>();try(var stream=getClass().getResourceAsStream("/money-rounding-node-735a12d.json")){
            var source=new ObjectMapper().readTree(stream);assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",source.path("sourceCommit").asText());
            for(var c:source.path("cases"))tests.add(DynamicTest.dynamicTest("source-money-round-"+c.path("input").asText(),()->{
                double input=Double.parseDouble(c.path("input").asText()),expected=Double.parseDouble(c.path("expected").asText());
                double actual=CallTimeoutSettlementService.roundMoney(input);assertEquals(expected,actual);
                if(expected==0)assertEquals(Double.doubleToRawLongBits(expected),Double.doubleToRawLongBits(actual));
            }));
        }assertEquals(24,tests.size());return tests;
    }
    @Test void finiteInputWhoseMoneyRoundingOverflowsMustNeverReachScheduledWalletClaim(){
        var f=new ScheduledTerminalSettlementTest();f.setup();f.cons.get("price",org.bson.Document.class).put("default",1e308);
        f.row.get("timeLap",org.bson.Document.class).put("startTime",new Date(f.ended.getTime()-960_000));
        assertThrows(IllegalStateException.class,f::execute);verify(f.money,never()).claimTerminalAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any());
    }
    @Test void ordinaryCompletionAlsoRejectsOverflowBeforeItsWalletClaim(){
        var f=new ScheduledTerminalSettlementTest();f.setup();f.cons.get("price",org.bson.Document.class).put("default",1e308);
        f.row.get("timeLap",org.bson.Document.class).put("startTime",new Date(System.currentTimeMillis()-960_000));
        when(f.money.getCallHash("R")).thenReturn(java.util.Map.of("owner","java","status","accepted","userId","U","consultantId","C","attemptId","A"));
        when(f.money.findWaitlist("R")).thenReturn(f.row);
        var error=assertThrows(IllegalStateException.class,()->f.service.complete("R","U","C","completed","cons"));
        assertEquals("NONFINITE_CALL_SETTLEMENT",error.getMessage());verify(f.money,never()).claimAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any(),any());
    }
}
