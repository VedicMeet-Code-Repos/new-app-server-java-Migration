package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Port of two Node user-session reads added after 735a12d (production 554e0d9):
 * {@code POST /user/session/private_session-status} (a72f4b4, live call state for the booked
 * waitlist) and {@code GET /user/session/last-disconnected-consultant}. Read-only.
 */
@Service
public class UserSessionStatusService {

    static final String BLANK_PROFILE_IMAGE =
            "https://cdn.pixabay.com/photo/2015/10/05/22/37/blank-profile-picture-973460_1280.png";

    private final MongoTemplate mongo;
    private final StringRedisTemplate redis;

    public UserSessionStatusService(MongoTemplate mongo, StringRedisTemplate redis) {
        this.mongo = mongo;
        this.redis = redis;
    }

    /**
     * Node: {@code { ...redis hgetall(waitlistID), userPayload }}. {@code userPayload} is only attached
     * while the call is {@code initiated}: the stored callInitated payload, else one synthesised from the
     * consultant (autoAccept 'true' when the user started the call). Unlike Node the waitlist must belong to
     * the caller, so one user cannot read another user's call hash.
     *
     * @return the data map, or null when the waitlist is not the caller's
     */
    public Map<String, Object> privateSessionStatus(String userId, String waitlistId, long nowMillis) {
        if (!ObjectId.isValid(waitlistId)) return null;
        Document owned = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("_id", new ObjectId(waitlistId)).append("user_id", userId))
                .projection(new Document("_id", 1)).first();
        if (owned == null) return null;

        Map<Object, Object> raw = redis.opsForHash().entries(waitlistId);
        Map<String, Object> data = new LinkedHashMap<>();
        raw.forEach((key, value) -> data.put(String.valueOf(key), value));

        Object userPayload = null;
        if ("initiated".equals(data.get("status"))) {
            Document init = mongo.getCollection(Collections.CALL_INITIATED)
                    .find(new Document("userPayload.sessionId", waitlistId)).first();
            if (init != null && init.get("userPayload") != null) {
                userPayload = init.get("userPayload");
            } else if (data.get("consultantId") != null && ObjectId.isValid(String.valueOf(data.get("consultantId")))) {
                Document consultant = mongo.getCollection(Collections.CONSULTANTS)
                        .find(new Document("_id", new ObjectId(String.valueOf(data.get("consultantId")))))
                        .projection(new Document("accountName", 1).append("profileImage", 1)).first();
                Map<String, Object> synthesized = new LinkedHashMap<>();
                synthesized.put("sentAt", nowMillis);
                synthesized.put("type", "incoming_call");
                synthesized.put("callId", waitlistId);
                synthesized.put("callerName", present(consultant, "accountName", "Consultant"));
                synthesized.put("callerImage", present(consultant, "profileImage", BLANK_PROFILE_IMAGE));
                synthesized.put("sessionId", waitlistId);
                synthesized.put("callMode", "chat");
                synthesized.put("autoAccept", "user".equals(data.get("callBy")) ? "true" : "false");
                userPayload = synthesized;
            }
        }
        data.put("userPayload", userPayload);
        return data;
    }

    /** Node: the consultant of the user's most recent finished private_call/session, or null. */
    public Map<String, Object> lastDisconnectedConsultant(String userId) {
        Document latest = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("user_id", userId)
                        .append("used_for", new Document("$in", List.of("private_call", "session")))
                        .append("status", new Document("$in", List.of("completed", "canceled", "missed"))))
                .sort(new Document("timeLap.endTime", -1).append("updatedAt", -1).append("createdAt", -1))
                .projection(new Document("consultant_id", 1).append("status", 1).append("updatedAt", 1)
                        .append("timeLap.endTime", 1))
                .first();
        Object consultant = latest == null ? null : latest.get("consultant_id");
        if (consultant == null || String.valueOf(consultant).isEmpty()) return null;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("consultantId", String.valueOf(consultant));
        return result;
    }

    /** JS {@code value || fallback}. */
    private static Object present(Document doc, String key, String fallback) {
        Object value = doc == null ? null : doc.get(key);
        return value == null || String.valueOf(value).isEmpty() ? fallback : value;
    }
}
