package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;

class RechargeClockPlanTest {
    static RechargeClockPlan plan(){return new RechargeClockPlan("R","U","C","A",null,"G",1,1,0,"GROUP",100_000,20_000,120_000);}
    @Test void actualPinnedNodeHelperPreservesFractionalSecondsAndBaseCoinsOnly() throws Exception {
        var root=new ObjectMapper().readTree(getClass().getResourceAsStream("/recharge-node-735a12d.json"));
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());
        assertEquals(8,root.path("cases").size());
        for(var c:root.path("cases")) {
            double seconds=RechargeClockPlan.seconds(c.path("coins").asDouble(),c.path("price").asDouble());
            assertEquals(c.at("/expected/timer/seconds").asDouble(),seconds,1e-12);
            assertEquals(c.at("/expected/update/$set/requested_time").asDouble(),c.path("requested").asDouble()+seconds,1e-12);
            assertEquals(c.at("/expected/update/$set/session_info.holdAmount").asDouble(),c.path("hold").asDouble()+c.path("coins").asDouble(),1e-12);
            assertEquals(Math.round(seconds*1000),RechargeClockPlan.millis(seconds));
            assertEquals("added_to_wallet",c.at("/expected/update/$push/logs/callStatus").asText());
        }
    }
    @ParameterizedTest @ValueSource(doubles={-1,0,Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.MAX_VALUE})
    void invalidCreditsOrRatesFailClosed(double invalid){assertThrows(IllegalStateException.class,()->RechargeClockPlan.seconds(invalid,20));assertThrows(IllegalStateException.class,()->RechargeClockPlan.seconds(20,invalid));}
    @ParameterizedTest @ValueSource(doubles={-1,0,Double.NaN,Double.POSITIVE_INFINITY,0.00001,Double.MAX_VALUE})
    void unrepresentableMillisecondsCannotGrantFreeSeconds(double invalid){assertThrows(IllegalStateException.class,()->RechargeClockPlan.millis(invalid));}
    @ParameterizedTest @ValueSource(strings={"1","NaN","null","-1","1.5","9007199254740992"})
    void integerAuthorityCannotComeFromStringsOrInvalidNumbers(String value){assertThrows(IllegalStateException.class,()->RechargeClockPlan.integer(value));}
    @Test void fractionalRatioIsNotRoundedToWholeSeconds(){double seconds=RechargeClockPlan.seconds(.01,7);assertEquals(.08571428571428572,seconds);assertEquals(86,RechargeClockPlan.millis(seconds));}
    @Test void planCannotOverflowOrWrapDeadline(){assertThrows(IllegalStateException.class,()->new RechargeClockPlan("R","U","C","A",null,"G",1,1,0,"GROUP",Long.MAX_VALUE,1,Long.MIN_VALUE));}
    @Test void sequenceCannotEqualItsBase(){assertThrows(IllegalStateException.class,()->new RechargeClockPlan("R","U","C","A",null,"G",1,1,1,"GROUP",100,1,101));}
    @Test void fromTimerRequiresActualDateAndConsistentDeadline(){Document d=new Document("dueAt","120000");assertThrows(IllegalStateException.class,()->RechargeClockPlan.from(d));}
    @Test void safePlanHasRedactedStringForm(){assertEquals("RechargeClockPlan[redacted]",plan().toString());}
    @Test void millisRoundingIsBoundedToHalfMillisecond(){assertEquals(1001,RechargeClockPlan.millis(1.0005));assertEquals(1000,RechargeClockPlan.millis(1.0004));}
}
