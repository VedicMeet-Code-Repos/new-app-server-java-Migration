package com.vedicmeet.appserver.notification;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Port of Node notification-open-routes consultation-follow-up-message. */
@Service
public class ConsultationFollowUpNotificationService {

    public record RouteResult(int status, Map<String, Object> body) {}

    private final MongoTemplate mongo;
    private final PushNotificationService notifications;
    private final AppConstants constants;

    public ConsultationFollowUpNotificationService(MongoTemplate mongo,
                                                    PushNotificationService notifications,
                                                    AppConstants constants) {
        this.mongo = mongo;
        this.notifications = notifications;
        this.constants = constants;
    }

    public RouteResult send(Map<String, Object> body) {
        Map<String, Object> input = body == null ? Map.of() : body;
        Object rawThreadId = input.get("threadId");
        Object rawSenderId = input.get("senderId");
        Object rawRecipientId = input.get("recipientId");
        if (!truthy(rawThreadId) || !truthy(rawSenderId) || !truthy(rawRecipientId)) {
            return result(400, false, "threadId, senderId and recipientId are required");
        }

        try {
            String threadId = String.valueOf(rawThreadId);
            Document waitlist = mongo.getCollection(Collections.WAITLISTS)
                    .find(new Document("threadId", threadId)).first();
            if (waitlist == null) return result(200, false, "Waitlist not found for thread");

            Object recipientId = truthy(rawRecipientId) ? rawRecipientId : waitlist.get("user_id");
            Object senderId = truthy(rawSenderId) ? rawSenderId : waitlist.get("consultant_id");
            if (!truthy(recipientId) || !truthy(senderId)) {
                return result(400, false, "Could not resolve sender or recipient for thread");
            }
            if (!String.valueOf(waitlist.get("consultant_id")).equals(String.valueOf(senderId))) {
                return result(200, true, "Skipped: sender is not consultant");
            }
            if (!String.valueOf(waitlist.get("user_id")).equals(String.valueOf(recipientId))) {
                return result(200, false, "Recipient mismatch");
            }

            Document user = findById(Collections.USERS, recipientId);
            Document consultant = findById(Collections.CONSULTANTS, senderId);
            if (user == null) return result(200, false, "User not found");

            String consultantLabel = stringOr(input.get("senderName"),
                    stringOr(consultant == null ? null : consultant.get("accountName"),
                            stringOr(consultant == null ? null : consultant.get("name"), "Consultant")));
            Object rawMessage = input.get("message");
            String preview;
            if (!truthy(rawMessage)) {
                preview = "Sent you a follow-up message";
            } else if (rawMessage instanceof String text) {
                preview = text.substring(0, Math.min(180, text.length()));
            } else {
                throw new IllegalStateException("message.slice is not a function");
            }

            String profileImage = stringOr(input.get("senderProfileImg"),
                    stringOr(consultant == null ? null : consultant.get("profileImage"), ""));
            if (!profileImage.isEmpty() && !profileImage.matches("(?i)^https?://.*")) {
                profileImage = constants.mediaUrl + profileImage.replaceFirst("^/", "");
            }

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("type", "consultation_follow_up");
            data.put("threadId", threadId);
            data.put("consultantId", String.valueOf(senderId));
            data.put("chatTitle", consultantLabel);
            data.put("chatBody", preview);
            data.put("chatPersonName", consultantLabel);
            data.put("chatPersonIcon", profileImage);
            data.put("chatReplyActionTitle", "Open");

            List<?> tokens = list(document(user.get("device")).get("fcmToken"));
            for (Object token : tokens) {
                notifications.send("user", token == null ? null : String.valueOf(token),
                        consultantLabel, preview, data, null, true, Map.of());
            }
            return result(200, true, "Follow-up notification sent");
        } catch (RuntimeException error) {
            return new RouteResult(500, map("success", false, "message", "Internal server error",
                    "error", error.getMessage() == null ? "" : error.getMessage()));
        }
    }

    private Document findById(String collection, Object id) {
        String text = String.valueOf(id);
        if (!ObjectId.isValid(text)) throw new IllegalArgumentException("Invalid ObjectId");
        return mongo.getCollection(collection).find(new Document("_id", new ObjectId(text))).first();
    }

    private static RouteResult result(int status, boolean success, String message) {
        return new RouteResult(status, map("success", success, "message", message));
    }

    private static Map<String, Object> map(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) {
            result.put(String.valueOf(values[i]), values[i + 1]);
        }
        return result;
    }

    private static Document document(Object value) {
        if (value instanceof Document document) return document;
        if (value instanceof Map<?, ?> map) {
            Document result = new Document();
            map.forEach((key, item) -> result.put(String.valueOf(key), item));
            return result;
        }
        return new Document();
    }

    private static List<?> list(Object value) {
        return value instanceof List<?> values ? values : new ArrayList<>();
    }

    private static String stringOr(Object value, String fallback) {
        return truthy(value) ? String.valueOf(value) : fallback;
    }

    private static boolean truthy(Object value) {
        if (value == null || Boolean.FALSE.equals(value)) return false;
        if (value instanceof Number number) {
            double numeric = number.doubleValue();
            return numeric != 0 && !Double.isNaN(numeric);
        }
        return !(value instanceof String text) || !text.isEmpty();
    }
}
