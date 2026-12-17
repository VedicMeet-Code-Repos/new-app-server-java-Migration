package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Source-executed gate/duration oracle, not an end-to-end Node server comparison. */
class ExotelCompletionNodeParityTest {
    @TestFactory
    List<DynamicTest> sourceCompletionGateAndDuration() throws Exception {
        JsonNode root;
        try (var stream = getClass().getResourceAsStream("/exotel-completion-node-735a12d.json")) {
            assertNotNull(stream);
            root = new ObjectMapper().readTree(stream);
        }
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", root.path("sourceCommit").asText());
        assertEquals(360, root.path("cases").size());
        long now = root.path("now").asLong();
        List<DynamicTest> tests = new ArrayList<>();
        root.path("cases").forEach(c -> tests.add(DynamicTest.dynamicTest(c.path("name").asText(), () -> {
            CallCompletionStore store = mock(CallCompletionStore.class);
            String redisStatus = c.path("redisStatus").asText();
            when(store.getCallHash("R")).thenReturn("missing".equals(redisStatus) ? Map.of()
                    : Map.of("owner", "java", "status", redisStatus, "userId", "U", "consultantId", "C","attemptId","A"));
            String status = c.path("status").asText();
            Document row = new Document("_id", "R").append("user_id", "U").append("consultant_id", "C")
                    .append("status", status).append("session_info", new Document("callOwner", "java")
                            .append("callModeCourier", "exotel").append("exotelCallSid", "SID-test").append("callAttemptId","A"));
            if (!c.path("elapsedMillis").isNull()) row.append("timeLap", new Document("startTime",
                    new Date(now - c.path("elapsedMillis").asLong())));
            when(store.findWaitlist("R")).thenReturn("missing".equals(status) ? null : row);
            when(store.findUser("U")).thenReturn(new Document());
            when(store.findConsultant("C")).thenReturn(new Document());
            when(store.evaluateCompletionPolicy(anyString(), anyString(), any()))
                    .thenReturn(new CallCompletionStore.CompletionPolicy(false, false, null));
            var declined = new CallCompletionStore.ApplyResult(false, 0, null);
            when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                    any(), any(), any(), any(), any(),any())).thenReturn(declined);
            when(store.claimExotelAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                    any(), any(), any(), any(), any(), any())).thenReturn(declined);
            CallTimeoutSettlementService calculator = mock(CallTimeoutSettlementService.class);
            when(calculator.compute(any())).thenReturn(new CallTimeoutSettlementService.CallTimeoutSettlement());
            CallCompletionService service = new CallCompletionService(store, calculator,
                    Clock.fixed(Instant.ofEpochMilli(now), ZoneOffset.UTC));
            double forced = c.path("forced").asDouble();
            if (forced > 0) service.completeFromExotel("R", new CallCompletionStore.ExotelCompletion("SID-test", forced, null));
            else service.complete("R", "U", "C", "completed", "system");
            if (c.path("expectedDuration").isNull()) verifyNoInteractions(calculator);
            else verify(calculator).compute(argThat(input -> input.callDurationInSeconds
                    == c.path("expectedDuration").asDouble()));
        })));
        return tests;
    }
}
