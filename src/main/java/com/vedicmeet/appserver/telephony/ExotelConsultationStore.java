package com.vedicmeet.appserver.telephony;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Date;
import java.util.List;

/** A provider POST is outside Mongo transactions; reserve before it, bind its SID afterwards. */
@Repository
public class ExotelConsultationStore {
    public record Reservation(boolean acquired, String state, String sid, double requestedSeconds) {}
    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    public ExotelConsultationStore(MongoTemplate mongo, CallIntegrationOutboxService outbox) {
        this.mongo = mongo; this.outbox = outbox;
    }

    public Document waitlist(String room) {
        return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", id(room))).first();
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public Reservation reserve(String room, String user, String consultant, String attempt) {
        Document binding = binding(room, attempt).append("user_id", user).append("consultant_id", consultant)
                .append("status", "initiated");
        Document current = mongo.getCollection(Collections.WAITLISTS).find(binding).first();
        if (current == null) throw new IllegalStateException("EXOTEL_CALL_NOT_AVAILABLE");
        Document session = doc(current.get("session_info"));
        double seconds = number(current.get("requested_time"));
        if (!Double.isFinite(seconds) || seconds <= 0) throw new IllegalArgumentException("EXOTEL_INVALID_REQUESTED_TIME");
        seconds = Math.min(seconds, 14_400);
        // Even a crash between reserve and POST is ambiguous on restart: never blindly dial again.
        Document existing = mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS)
                .find(new Document("_id", key(room, attempt))).first();
        if (existing != null) return new Reservation(false, existing.getString("state"), existing.getString("sid"), seconds);
        binding.append("session_info.exotelSubmissionState", new Document("$in", Arrays.asList(null, "REJECTED", "TERMINAL")));
        Document claimed = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(binding,
                new Document("$set", new Document("session_info.exotelSubmissionState", "SUBMITTING")
                        .append("session_info.exotelSubmissionAttempt", attempt)
                        .append("session_info.exotelCallSid", null).append("updatedAt", new Date())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (claimed == null) throw new IllegalStateException("EXOTEL_PRIOR_SUBMISSION_UNRESOLVED");
        mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).insertOne(new Document("_id", key(room, attempt))
                .append("owner", "java").append("roomId", room).append("attemptId", attempt)
                .append("userId", user).append("consultantId", consultant).append("state", "SUBMITTING")
                .append("sid", null).append("requestedSeconds", seconds).append("createdAt", new Date()).append("updatedAt", new Date()));
        return new Reservation(true, "SUBMITTING", null, seconds);
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public void submitted(String room, String attempt, String sid) {
        Document filter = binding(room, attempt).append("session_info.exotelSubmissionAttempt", attempt)
                .append("session_info.exotelSubmissionState", "SUBMITTING");
        if (mongo.getCollection(Collections.WAITLISTS).updateOne(filter,
                new Document("$set", new Document("session_info.exotelCallSid", sid)
                        .append("session_info.exotelSubmissionState", "SUBMITTED").append("updatedAt", new Date()))
                        .append("$push", new Document("logs", new Document("callStatus", "exotel_pstn_initiated")
                                .append("provider", "exotel").append("exotelCallSid", sid).append("timestamp", System.currentTimeMillis()))))
                .getModifiedCount() != 1) throw new IllegalStateException("EXOTEL_SID_BINDING_CONFLICT");
        if (mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).updateOne(
                new Document("_id", key(room, attempt)).append("state", "SUBMITTING"),
                new Document("$set", new Document("state", "SUBMITTED").append("sid", sid).append("updatedAt", new Date())))
                .getMatchedCount() != 1) throw new IllegalStateException("EXOTEL_SUBMISSION_AUDIT_CONFLICT");
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public void submissionFailed(String room, String attempt, boolean unknown, String knownSid) {
        String state = unknown ? "UNKNOWN" : "REJECTED";
        Document fields = new Document("session_info.exotelSubmissionState", state).append("updatedAt", new Date());
        if (!unknown) fields.append("status", "canceled");
        Document changed = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(binding(room, attempt)
                        .append("session_info.exotelSubmissionAttempt", attempt)
                        .append("session_info.exotelSubmissionState", "SUBMITTING"),
                new Document("$set", fields), new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        Document audit = new Document("state", state).append("updatedAt", new Date())
                .append("errorCode", unknown ? "EXOTEL_OUTCOME_UNKNOWN" : "EXOTEL_SUBMISSION_REJECTED");
        if (knownSid != null) audit.append("observedSid", knownSid);
        mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).updateOne(
                new Document("_id", key(room, attempt)).append("state", "SUBMITTING"), new Document("$set", audit));
        if (changed != null && !unknown) outbox.enqueue("EXOTEL_REJECTED:" + key(room, attempt), "EXOTEL_DIAL_REJECTED",
                new Document("roomId", room).append("consultantId", changed.get("consultant_id")).append("attemptId", attempt));
    }

    /** Receipt is durable before the provider gets success. Full tokens/phone-bearing payloads are not persisted. */
    @Transactional(transactionManager = "mongoTransactionManager")
    public void enqueueCallback(String room, String attempt, String sid, String eventId, Document event) {
        Document row = mongo.getCollection(Collections.WAITLISTS).find(binding(room, attempt)
                .append("session_info.exotelSubmissionAttempt", attempt)).first();
        if (row == null) throw new IllegalStateException("EXOTEL_CALLBACK_BINDING_CONFLICT");
        String activeSid = doc(row.get("session_info")).getString("exotelCallSid");
        if (activeSid != null && !sid.equals(activeSid)) throw new IllegalStateException("STALE_CALL_SID_IGNORED");
        outbox.enqueue(eventId, "EXOTEL_CONSULTATION_CALLBACK", event);
    }

    public String resolveBySid(String sid) {
        Document row = mongo.getCollection(Collections.WAITLISTS).find(new Document("session_info.callOwner", "java")
                .append("session_info.callModeCourier", "exotel").append("session_info.exotelCallSid", sid))
                .projection(new Document("_id", 1)).first();
        return row == null ? null : String.valueOf(row.get("_id"));
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public void terminal(String room, String attempt, String sid) {
        mongo.getCollection(Collections.WAITLISTS).updateOne(binding(room, attempt)
                        .append("session_info.exotelSubmissionAttempt", attempt).append("session_info.exotelCallSid", sid),
                new Document("$set", new Document("session_info.exotelSubmissionState", "TERMINAL")));
        mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).updateOne(new Document("_id", key(room, attempt))
                        .append("sid", sid).append("owner", "java"),
                new Document("$set", new Document("state", "TERMINAL").append("updatedAt", new Date())));
    }

    /** Only a timer-generated missed row may heal, never a user cancellation or another live room. */
    @Transactional(transactionManager = "mongoTransactionManager")
    public boolean healMissed(String room, String attempt, String sid, String user, String consultant) {
        Document other = mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", new Document("$ne", id(room)))
                .append("status", new Document("$in", List.of("initiated", "progress")))
                .append("$or", List.of(new Document("user_id", user), new Document("consultant_id", consultant)))).first();
        if (other != null) return false;
        return mongo.getCollection(Collections.WAITLISTS).updateOne(binding(room, attempt)
                        .append("session_info.exotelSubmissionAttempt", attempt).append("session_info.exotelCallSid", sid)
                        .append("session_info.terminalEffectsPending", new Document("$ne", true))
                        .append("status", "missed").append("session_info.firstMissedAt", new Document("$exists", true)),
                new Document("$set", new Document("status", "initiated").append("updatedAt", new Date())
                        .append("session_info.exotelHealAttemptId", attempt))
                        .append("$push", new Document("logs", new Document("callStatus", "exotel_healed_missed")
                                .append("timestamp", System.currentTimeMillis())))).getModifiedCount() == 1;
    }

    static Document binding(String room, String attempt) {
        return new Document("_id", id(room)).append("session_info.callOwner", "java")
                .append("session_info.callModeCourier", "exotel").append("session_info.callAttemptId", attempt);
    }
    private static String key(String room, String attempt) { return room + ":" + attempt; }
    private static Object id(String value) { return ObjectId.isValid(value) ? new ObjectId(value) : value; }
    static Document doc(Object value) { return value instanceof Document d ? d : new Document(); }
    static double number(Object value) { try { return Double.parseDouble(String.valueOf(value)); } catch (Exception ignored) { return 0; } }
}
