package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.call.CallExtendService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class UserSessionIntegrationServiceTest {

    @Test
    void timerExtensionFailureRemainsRetryable() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        CallExtendService calls = mock(CallExtendService.class);
        UserSessionIntegrationService service = new UserSessionIntegrationService(
                outbox, calls, mock(QuickQueryDistributionService.class));
        CallIntegrationOutboxService.ClaimedJob job = job("CALL_TIMER_EXTEND",
                new Document("waitlistId", "W").append("additionalSeconds", 120));

        assertEquals("CALL_TIMER_EXTENSION_FAILED", assertThrows(IllegalStateException.class,
                () -> service.extendTimer(job)).getMessage());
        verify(outbox, never()).markStep(anyString(), anyString());
    }

    @Test
    void quickQueryCreatedJobStartsDurableDistribution() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        QuickQueryDistributionService quickQueries = mock(QuickQueryDistributionService.class);
        UserSessionIntegrationService service = new UserSessionIntegrationService(
                outbox, mock(CallExtendService.class), quickQueries);
        CallIntegrationOutboxService.ClaimedJob job = job("USER_QUERY_CREATED",
                new Document("waitlistId", "Q"));

        service.queryCreated(job);

        verify(quickQueries).start(job);
        verify(outbox).markStep(job, "distribution-started");
    }

    private CallIntegrationOutboxService.ClaimedJob job(String type, Document payload) {
        return new CallIntegrationOutboxService.ClaimedJob("J", type, payload, 1,
                List.of(), new Document("_id", "J"));
    }
}
