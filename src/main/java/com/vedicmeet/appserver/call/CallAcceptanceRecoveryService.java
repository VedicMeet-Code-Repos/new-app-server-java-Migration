package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.springframework.stereotype.Service;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Repairs the original acceptance clock. Socket delivery remains at-least-once. */
@Service
public class CallAcceptanceRecoveryService {
    private final MongoRedisCallRuntimeStore runtime;
    private final CallIntegrationOutboxService outbox;

    public CallAcceptanceRecoveryService(MongoRedisCallRuntimeStore runtime, CallIntegrationOutboxService outbox) {
        this.runtime = runtime;
        this.outbox = outbox;
    }

    public void process(CallIntegrationOutboxService.ClaimedJob job) {
        Document current = outbox.currentClaim(job);
        Document payload = CallAcceptanceEvidence.payload(job, current);
        String room = payload.getString("roomId"), user = payload.getString("userId");
        String consultant = payload.getString("consultantId");
        if (!CallAcceptanceEvidence.originalProgress(runtime.findWaitlist(room), payload, job.id())) return;
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("userId", user);
        expected.put("consultantId", consultant);
        expected.put("attemptId", payload.getString("attemptId"));
        outbox.requireClaim(job);
        Document recovered = runtime.recoverCommittedProgress(room, expected);
        if (!CallAcceptanceEvidence.originalProgress(recovered, payload, job.id())) return;
        if (!CallAcceptanceEvidence.originalProgress(runtime.findWaitlist(room), payload, job.id())) return;
        outbox.requireClaim(job);
        // Child ACK work and JOIN_ENQUEUED commit together under the current lease.
        runtime.enqueueRecoveryJoin(job,user.equals(payload.getString("secondAcceptedBy"))?consultant:user,
                CallAcceptService.joinPayload(recovered,CallAcceptService.phase2Accessbilities(recovered)));
    }
}
