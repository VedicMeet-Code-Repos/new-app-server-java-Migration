package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.call.CallExtendService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import org.bson.Document;
import org.springframework.stereotype.Service;

/** Retryable external work emitted by user-session commands. */
@Service
public class UserSessionIntegrationService {

    private final CallIntegrationOutboxService outbox;
    private final CallExtendService calls;
    private final QuickQueryDistributionService quickQueries;

    public UserSessionIntegrationService(CallIntegrationOutboxService outbox, CallExtendService calls,
                                         QuickQueryDistributionService quickQueries) {
        this.outbox = outbox;
        this.calls = calls;
        this.quickQueries = quickQueries;
    }

    public void extendTimer(CallIntegrationOutboxService.ClaimedJob job) {
        if (outbox.stepCompleted(job, "timer")) return;
        String waitlistId = required(job.payload(), "waitlistId");
        long seconds = number(job.payload().get("additionalSeconds"));
        if (seconds <= 0 || !calls.extendCall(waitlistId, seconds)) {
            throw new IllegalStateException("CALL_TIMER_EXTENSION_FAILED");
        }
        outbox.markStep(job.id(), "timer");
    }

    public void queryCreated(CallIntegrationOutboxService.ClaimedJob job) {
        if (outbox.stepCompleted(job, "distribution-started")) return;
        quickQueries.start(job);
        outbox.markStep(job, "distribution-started");
    }

    public void queryDistributionShift(CallIntegrationOutboxService.ClaimedJob job) {
        quickQueries.shift(job);
    }

    public void resumePendingQueries() { quickQueries.resumePendingQueries(); }

    private String required(Document payload, String key) {
        String value = text(payload.get(key));
        if (value.isBlank()) throw new IllegalStateException("USER_SESSION_JOB_MISSING_" + key.toUpperCase());
        return value;
    }

    private long number(Object value) {
        if (value instanceof Number n) return n.longValue();
        try { return value == null ? 0 : Long.parseLong(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return 0; }
    }
    private String text(Object value) { return value == null ? "" : String.valueOf(value); }
}
