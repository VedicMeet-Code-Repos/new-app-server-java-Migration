package com.vedicmeet.appserver.call;

import org.bson.Document;
import java.util.Date;
import java.util.Objects;

/** Original acceptance receipt, not permission inferred from a replayed job. */
public final class CallAcceptanceEvidence {
    public static final String TYPE = "CALL_ACCEPT_RECOVERY";
    public static final String POLICY = "acceptance-recovery-v2";
    private CallAcceptanceEvidence() {}

    public static final class ReviewRequired extends IllegalStateException {
        public ReviewRequired(String code) { super(code); }
    }

    public static String jobId(String room, String attempt) {
        if (!token(room) || !token(attempt)) throw new ReviewRequired("CALL_ACCEPT_IDENTITY_MISSING");
        return TYPE + ":" + room + ":" + attempt;
    }

    /** A retired A must not stop a replacement B. No automatic expiry while work may replay. */
    public static String retirementKey(String room, String attempt) {
        return "java:call-retired:" + room + ":" + (attempt == null ? "" : attempt);
    }

    public static Document payload(CallIntegrationOutboxService.ClaimedJob job, Document current) {
        if (current == null || !TYPE.equals(job.type()) || !TYPE.equals(current.get("type"))
                || !(current.get("payload") instanceof Document payload))
            throw new ReviewRequired("CALL_ACCEPT_WORK_EVIDENCE_INVALID");
        String room = text(payload, "roomId"), attempt = text(payload, "attemptId");
        String user = text(payload, "userId"), consultant = text(payload, "consultantId");
        String second = text(payload, "secondAcceptedBy");
        if (!job.id().equals(jobId(room, attempt)) || !POLICY.equals(payload.get("policy"))
                || !token(user) || !token(consultant) || Objects.equals(user, consultant)
                || !(Objects.equals(user, second) || Objects.equals(consultant, second))
                || !(payload.get("startTime") instanceof Date start) || start.getTime() <= 0)
            throw new ReviewRequired("CALL_ACCEPT_WORK_BINDING_INVALID");
        return new Document(payload);
    }

    /** A terminal/newer call is a safe no-op; a live but unbound receipt needs review. */
    public static boolean originalProgress(Document row, Document payload, String jobId) {
        if (row == null || !"progress".equals(row.get("status"))) return false;
        Document info = doc(row.get("session_info"));
        if (!Objects.equals(payload.get("roomId"), String.valueOf(row.get("_id")))
                || !"java".equals(info.get("callOwner")) || !Objects.equals(payload.get("attemptId"), info.get("callAttemptId"))
                || !Objects.equals(payload.get("userId"), row.get("user_id"))
                || !Objects.equals(payload.get("consultantId"), row.get("consultant_id"))
                || info.containsKey("scheduledRejoin") || Boolean.TRUE.equals(info.get("terminalEffectsPending"))) return false;
        if (!POLICY.equals(info.get("acceptanceRecoveryPolicy")) || !jobId.equals(info.get("acceptanceRecoveryId"))
                || !Objects.equals(info.get("acceptanceAttemptId"), payload.get("attemptId"))
                || !Objects.equals(info.get("acceptanceSecondBy"), payload.get("secondAcceptedBy"))
                || !Objects.equals(payload.get("startTime"), doc(row.get("timeLap")).get("startTime")))
            throw new ReviewRequired("CALL_ACCEPT_ORIGINAL_RECEIPT_MISMATCH");
        return true;
    }

    private static Document doc(Object value) { return value instanceof Document d ? d : new Document(); }
    private static String text(Document value, String key) { return value.get(key) instanceof String s ? s : null; }
    private static boolean token(String value) { return value != null && value.matches("[A-Za-z0-9:_-]{1,128}"); }
}
