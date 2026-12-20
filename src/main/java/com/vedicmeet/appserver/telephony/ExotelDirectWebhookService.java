package com.vedicmeet.appserver.telephony;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.List;
import java.util.Map;

/** Direct-call callbacks only. Ordinary Exotel consultation ownership remains on Node. */
@Service
public class ExotelDirectWebhookService {
    private final MongoTemplate mongo;
    private final StringRedisTemplate redis;
    public ExotelDirectWebhookService(MongoTemplate mongo, StringRedisTemplate redis) { this.mongo = mongo; this.redis = redis; }

    public Map<String, Object> handle(Map<String, Object> payload) {
        String sid = first(payload.get("CallSid"), payload.get("Sid"), payload.get("sid"), payload.get("CallUUID"), payload.get("call_sid"));
        String custom = first(payload.get("CustomField"), payload.get("customField"));
        String callId = custom.startsWith("direct_call:") ? custom.substring("direct_call:".length()).trim() : "";
        if (callId.isBlank() && !sid.isBlank()) {
            try { callId = first(redis.opsForValue().get("exotel_direct:" + sid)); }
            catch (RuntimeException cacheUnavailable) { /* Mongo SID lookup is authoritative fallback */ }
            if (callId.isBlank()) {
                Document record = mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS)
                        .find(new Document("callSid", sid).append("owner", "java")).first();
                if (record != null) callId = String.valueOf(record.get("_id"));
            }
        }
        if (!ObjectId.isValid(callId)) return Map.of("success", false, "reason", "EXOTEL_DIRECT_CALL_NOT_RESOLVED");
        String callStatus = classify(payload);
        double duration = number(first(payload.get("ConversationDuration"), payload.get("duration")));
        String target = "call_completed".equals(callStatus) || duration > 0 ? "completed"
                : List.of("user_missed", "consultant_missed", "consultant_declined", "user_declined").contains(callStatus)
                || callStatus.startsWith("terminal_") ? "unanswered" : "initiated";
        Document filter = new Document("_id", new ObjectId(callId)).append("owner", "java");
        if (!sid.isBlank()) filter.append("$or", List.of(new Document("callSid", null), new Document("callSid", sid)));
        if ("unanswered".equals(target)) filter.append("status", new Document("$ne", "completed"));
        if ("initiated".equals(target)) filter.append("status", "initiated");
        // Deliberately do not store callback tokens or full phone-bearing provider payloads.
        Document audit = new Document("EventType", payload.get("EventType")).append("Status", payload.get("Status"))
                .append("ConversationDuration", duration).append("CallSid", sid)
                .append("Legs[0][Status]", legValue(payload, 0, "Status")).append("Legs[1][Status]", legValue(payload, 1, "Status"));
        Document fields = new Document("metadata.callStatus", callStatus).append("metadata.lastWebhookPayload", audit).append("updatedAt", new Date());
        if (!"initiated".equals(target)) fields.append("status", target);
        if (!sid.isBlank()) fields.append("callSid", sid);
        String recording = first(payload.get("RecordingUrl"), payload.get("recording_url"));
        if (!recording.isBlank()) fields.append("recordingUrl", recording);
        Document updated = mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).findOneAndUpdate(filter,
                new Document("$set", fields).append("$max", new Document("duration", duration)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (updated == null) {
            // Duplicate/out-of-order events may be acknowledged, but a mismatched SID or a Node
            // record must never be changed by a Java callback.
            Document current = mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS)
                    .find(new Document("_id", new ObjectId(callId)).append("owner", "java")).first();
            if (current == null || !sid.isBlank() && current.get("callSid") != null && !sid.equals(current.get("callSid"))) {
                return Map.of("success", false, "reason", "NOT_JAVA_OWNED_OR_STALE_CALL_SID");
            }
            return Map.of("success", true, "directCallId", callId, "status", current.getString("status"));
        }
        return Map.of("success", true, "directCallId", callId, "status", updated.getString("status"));
    }

    /** Exact classification precedence from pinned Node webhook.js; no caller-supplied callStatus. */
    public static String classify(Map<String, Object> payload) {
        String event = norm(payload.get("EventType")), status = norm(payload.get("Status"));
        String consultant = norm(legValue(payload, 0, "Status")), user = norm(legValue(payload, 1, "Status"));
        if (number(payload.get("ConversationDuration")) > 0) return "call_completed";
        if ("terminal".equals(event)) {
            if (List.of("busy", "canceled", "cancelled").contains(consultant)) return "consultant_declined";
            if (List.of("no-answer", "noanswer").contains(consultant)) return "consultant_missed";
            if ("completed".equals(consultant) && List.of("canceled", "cancelled", "busy").contains(user)) return "user_declined";
            if ("completed".equals(consultant) && (user.isEmpty() || List.of("no-answer", "noanswer").contains(user))) return "user_missed";
            if ("completed".equals(consultant) && "completed".equals(user)) return "call_completed";
            return "terminal_" + (status.isEmpty() ? "unknown" : status);
        }
        if ("answered".equals(event) && "in-progress".equals(consultant) && "in-progress".equals(user)) return "user_answered";
        // Node 9711863: consultant_answered also fires while the user leg is ringing or queued.
        if ("answered".equals(event) && "in-progress".equals(consultant)
                && (user.isEmpty() || "ringing".equals(user) || "queued".equals(user))) return "consultant_answered";
        if ("ringing".equals(status) && "in-progress".equals(consultant) && "in-progress".equals(user)) return "user_ringing";
        if ("in-progress".equals(consultant) && user.isEmpty()) return "consultant_ringing";
        return !status.isEmpty() ? status : !event.isEmpty() ? event : "unknown";
    }
    /**
     * Node 9711863 getLegDetails: Exotel may send Legs as JSON (array, or an object keyed "0"/"1")
     * instead of the flat Legs[i][Field] keys. Returns the raw value, or null when absent.
     * Field is "Status" or "OnCallDuration"; the lower-camel alias is also accepted like Node.
     */
    public static Object legValue(Map<String, Object> payload, int index, String field) {
        Object legs = payload.get("Legs");
        Object leg = null;
        if (legs instanceof List<?> list) leg = index < list.size() ? list.get(index) : null;
        else if (legs instanceof Map<?, ?> map) leg = map.get(String.valueOf(index)) != null ? map.get(String.valueOf(index)) : map.get(index);
        if (leg instanceof Map<?, ?> fields) {
            Object value = fields.get(field);
            if (value == null) value = fields.get(Character.toLowerCase(field.charAt(0)) + field.substring(1));
            if (value != null) return value;
        }
        return payload.get("Legs[" + index + "][" + field + "]");
    }
    private static String first(Object... values) { for (Object value : values) if (value != null && !value.toString().isEmpty()) return value.toString(); return ""; }
    private static String norm(Object value) { return value == null ? "" : value.toString().trim().toLowerCase(java.util.Locale.ROOT); }
    private static double number(Object value) {
        try { double number = Double.parseDouble(String.valueOf(value)); return Double.isFinite(number) ? Math.max(0, number) : 0; }
        catch (NumberFormatException invalid) { return 0; }
    }
}
