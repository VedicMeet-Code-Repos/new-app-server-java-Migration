package com.vedicmeet.appserver.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.call.CallTerminalEntryService;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** Runtime composition and the actual serialized end_call contract, not a second fake kernel. */
class ScheduledSocketSettlementRoutingTest {
    @Test void productionSocketBackendRequiresTheAtomicTerminalIngress() {
        assertTrue(Arrays.stream(MongoRedisCallSocketBackend.class.getConstructors()[0].getParameterTypes())
                .anyMatch(t -> t == CallTerminalEntryService.class));
    }
    @Test void socketPortCannotExposeAnUnfencedAcceptedStatusWrite() {
        assertFalse(Arrays.stream(CallSocketBackend.class.getMethods()).anyMatch(m -> m.getName().equals("hsetStatus")));
    }
    @Test void endCallAckMatchesPinnedNodeWithoutLeakingAnInternalSettlementResult() throws Exception {
        var ack = new CallSocketDispatcher.Ack(true, "Call ended", "internal-money-result");
        assertEquals(Map.of("success", true, "message", "Call ended"),
                new ObjectMapper().readValue(new ObjectMapper().writeValueAsString(ack), Map.class));
    }
}
