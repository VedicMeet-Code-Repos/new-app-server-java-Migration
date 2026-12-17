package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.realtime.MongoRedisCallSocketBackend;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class ScheduledRejoinRoutingTest {
    @Test void scheduledSocketBackendCannotCallOrdinaryInitiationForAnAlreadyProgressingSession(){
        assertFalse(Arrays.stream(MongoRedisCallSocketBackend.class.getDeclaredFields()).anyMatch(f->f.getType()==CallLifecycleService.class));
    }
    @Test void acceptancePortMustRequireRoomAndOriginalClaimNotOnlyAnActor(){
        var method=Arrays.stream(CallAcceptStore.class.getMethods()).filter(m->m.getName().equals("markAccepted")).findFirst().orElseThrow();
        assertEquals(4,method.getParameterCount());
    }
}
