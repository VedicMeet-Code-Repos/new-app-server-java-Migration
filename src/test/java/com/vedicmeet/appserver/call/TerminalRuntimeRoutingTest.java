package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;

/** Production composition must not keep the old direct-write terminal adapters reachable. */
class TerminalRuntimeRoutingTest {
    @Test void cancellationFacadeRequiresTheTransactionalIngressNotTheLegacyMutationPort(){
        var constructors=CallCancelService.class.getConstructors();assertEquals(1,constructors.length);
        assertEquals("CallTerminalEntryService",constructors[0].getParameterTypes()[0].getSimpleName());
    }
    @Test void missedFacadeCannotDirectlyOwnMongoRedisNotificationOrSettlementEffects(){
        var constructors=CallMissedService.class.getConstructors();assertEquals(1,constructors.length);
        assertEquals(1,constructors[0].getParameterCount());
        assertEquals("CallTerminalEntryService",constructors[0].getParameterTypes()[0].getSimpleName());
    }
    @Test void actualSpringCancellationBeanUsesTheSameTransactionalIngress(){
        var method=Arrays.stream(CallRuntimeConfiguration.class.getDeclaredMethods()).filter(m->m.getName().equals("callCancelService")).findFirst().orElseThrow();
        assertEquals(1,method.getParameterCount());assertEquals("CallTerminalEntryService",method.getParameterTypes()[0].getSimpleName());
    }
}
