package com.vedicmeet.appserver.telephony;

import com.vedicmeet.appserver.call.CallCompletionStore;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Authenticated controller receipt -> sanitized durable event; never run financial work on ingress. */
@Service
public class ExotelConsultationWebhookService {
    private final ExotelConsultationStore store;
    private final boolean enabled;
    public ExotelConsultationWebhookService(ExotelConsultationStore store,
            @Value("${vedicmeet.exotel.consultation-webhook-enabled:false}") boolean enabled) {
        this.store=store; this.enabled=enabled;
    }

    public Map<String,Object> receive(Map<String,Object> payload) {
        if (!enabled) return Map.of("success", false, "message", "Java Exotel consultation callbacks are disabled");
        String sid = first(payload, "CallSid", "Sid", "sid", "CallUUID", "call_sid");
        if (!ExotelConsultationDialService.validSid(sid)) throw new IllegalArgumentException("INVALID_EXOTEL_CALLBACK");
        String room = first(payload, "CustomField", "customField", "roomId", "RoomId", "waitlistId");
        if (room.isBlank()) room = store.resolveBySid(sid);
        if (room == null || !ObjectId.isValid(room)) {
            Map<String,Object> unresolved = new LinkedHashMap<>(); unresolved.put("success", true); unresolved.put("data", null);
            return unresolved;
        }
        Document row = store.waitlist(room);
        if (row == null) return rejected("EXOTEL_CALL_NOT_FOUND");
        Document session = ExotelConsultationStore.doc(row.get("session_info"));
        if (!"java".equals(session.get("callOwner")) || !"exotel".equals(session.get("callModeCourier"))) return rejected("NOT_JAVA_OWNED");
        String attempt = session.getString("callAttemptId");
        if (attempt == null || !attempt.matches("[A-Za-z0-9_-]{1,128}")
                || !attempt.equals(session.get("exotelSubmissionAttempt"))) return rejected("NO_CURRENT_EXOTEL_ATTEMPT");
        String boundSid = session.getString("exotelCallSid");
        if (boundSid != null && !sid.equals(boundSid)) return rejected("STALE_CALL_SID_IGNORED");
        Map<String,Object> safe = new LinkedHashMap<>();
        for (String field : new String[]{"EventType", "Status", "Legs[0][Status]", "Legs[1][Status]"}) {
            // Node 9711863: Legs may arrive as JSON (array/object) as well as flat Legs[i][Status] keys.
            Object value = field.startsWith("Legs[") ? ExotelDirectWebhookService.legValue(payload, field.charAt(5) - '0', "Status") : payload.get(field);
            if (value != null) {
                if (!(value instanceof String) || value.toString().length() > 80 || value.toString().chars().anyMatch(c -> c < 32)) {
                    throw new IllegalArgumentException("INVALID_EXOTEL_CALLBACK");
                }
                safe.put(field, value);
            }
        }
        Object rawDuration = payload.get("ConversationDuration");
        double seconds;
        try { seconds = rawDuration == null || "".equals(rawDuration) ? 0 : Double.parseDouble(String.valueOf(rawDuration)); }
        catch (RuntimeException malformed) { throw new IllegalArgumentException("INVALID_EXOTEL_CALLBACK"); }
        String recording = first(payload, "RecordingUrl", "recording_url");
        var evidence = new CallCompletionStore.ExotelCompletion(sid, seconds, recording);
        safe.put("ConversationDuration", seconds);
        // Recompute: never trust a callback/client's callStatus override (the old spread-order bug).
        String state = ExotelDirectWebhookService.classify(safe);
        String eventId = "EXOTEL_CB:" + attempt + ":" + hash(sid + "\n" + state + "\n" + seconds + "\n" + evidence.recordingUrl());
        Document event = new Document("roomId", room).append("attemptId", attempt).append("sid", sid)
                .append("callStatus", state).append("conversationSeconds", seconds).append("recordingUrl", evidence.recordingUrl())
                .append("receivedAt", new Date());
        store.enqueueCallback(room, attempt, sid, eventId, event);
        // Node's ordinary handler normally returns undefined, so JSON omits data.
        return Map.of("success", true);
    }
    private Map<String,Object> rejected(String reason) { return Map.of("success", true, "data", Map.of("success", false, "reason", reason)); }
    private String first(Map<String,Object> input, String... fields) {
        for (String field : fields) {
            Object value = input.get(field);
            if (value != null && !String.valueOf(value).isBlank()) {
                if (!(value instanceof String) || value.toString().length() > 4096) throw new IllegalArgumentException("INVALID_EXOTEL_CALLBACK");
                return value.toString();
            }
        }
        return "";
    }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
}
