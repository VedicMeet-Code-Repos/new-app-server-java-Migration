package com.vedicmeet.appserver.telephony;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExotelConsultationSafetyGuardTest {
    private ExotelConsultationSafetyGuard guard(boolean[] v,String token,String owner){
        return new ExotelConsultationSafetyGuard(v[0],v[1],v[2],v[3],v[4],v[5],v[6],v[7],v[8],v[9],token,owner);
    }
    private boolean[] enabled(){boolean[] v=new boolean[10];Arrays.fill(v,true);return v;}
    @Test void defaultOffNeedsNoCredentials(){assertDoesNotThrow(()->guard(new boolean[10],"","node").verify());}
    @Test void allExplicitlyReviewedGatesCanStart(){assertDoesNotThrow(()->guard(enabled(),"test-only-token-long-enough-0123456789","java").verify());}
    @TestFactory List<DynamicTest> noPartialEnablement(){
        List<DynamicTest> tests=new ArrayList<>();
        for(int i=0;i<10;i++){int missing=i;tests.add(DynamicTest.dynamicTest("required-gate-"+i,()->{
            boolean[] v=enabled();v[missing]=false;assertThrows(IllegalStateException.class,()->guard(v,"test-only-token-long-enough-0123456789","java").verify());}));}
        return tests;
    }
    @Test void sharedShortTokenOrNodeOwnerCannotEnableMoneySideEffects(){
        assertThrows(IllegalStateException.class,()->guard(enabled(),"short","java").verify());
        assertThrows(IllegalStateException.class,()->guard(enabled(),"test-only-token-long-enough-0123456789","node").verify());
    }
}
