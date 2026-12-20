package com.vedicmeet.appserver.notification;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.consultant.ConsultantSessionAssignmentService;
import com.vedicmeet.appserver.consultant.ConsultantSessionAssignmentService.AssignmentResult;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Notification-open callbacks of the consultant app's incoming-query screen. Port of Node
 * {@code notification-open-routes.js} (production 554e0d9): {@code consultant-accepting-query} claims a quick
 * query for the consultant (same rules as {@code /cons/session/accept-query}) and {@code consultant-replied-query}
 * posts a reply from the notification into the query chat thread.
 */
@Service
public class QuickQueryNotificationOpenService {

    public record RouteResult(int status, Map<String, Object> body) {}

    private static final Logger log = LoggerFactory.getLogger(QuickQueryNotificationOpenService.class);
    private static final String ICON_100 = "https://dummyjson.com/image/100";
    private static final String ICON_150 = "https://dummyjson.com/image/150";
    private static final String FIRST_MESSAGE_LOG = "consultant first message sent";
    private static final String BAD_OBJECT_ID =
            "input must be a 24 character hex string, 12 byte Uint8Array, or an integer";

    private final MongoTemplate mongo;
    private final ConsultantSessionAssignmentService assignments;
    private final PushNotificationService push;
    private final ChatServerClient chat;
    private final QuickQueryChatGroups chatGroups;

    public QuickQueryNotificationOpenService(MongoTemplate mongo, ConsultantSessionAssignmentService assignments,
                                             PushNotificationService push, ChatServerClient chat,
                                             QuickQueryChatGroups chatGroups) {
        this.mongo = mongo;
        this.assignments = assignments;
        this.push = push;
        this.chat = chat;
        this.chatGroups = chatGroups;
    }

    // ------------------------------------------------------------ GET /consultant-accepting-query

    /** Node always answers HTTP 200 with {@code success} in the body. */
    public RouteResult accept(String consultantIdParam, String queryIdParam) {
        String consultantId = consultantIdParam == null ? "" : consultantIdParam;
        String queryId = queryIdParam == null ? "" : queryIdParam;
        if (queryId.isEmpty() || !ObjectId.isValid(queryId)) {
            return ok(failure("Valid waitlistId is required", null));
        }
        if (consultantId.isEmpty() || !ObjectId.isValid(consultantId)) {
            return ok(failure("Valid consultantId is required", null));
        }
        try {
            Document consultant = mongo.getCollection(Collections.CONSULTANTS)
                    .find(new Document("_id", new ObjectId(consultantId))).first();
            if (consultant == null) return ok(failure("Consultant account not found.", null));

            AssignmentResult result = assignments.acceptQuery(consultant, queryId);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", result.success());
            body.put("message", result.message());
            if (result.code() != null) body.put("code", result.code());
            if (result.data() != null) body.put("data", result.data());
            if (result.success() && result.code() == null) {
                Object waitlist = result.data() instanceof Document data ? data.get("waitlist") : null;
                sendQueryChatNotification(consultant, queryId,
                        waitlist instanceof Document document ? document : new Document());
            }
            return ok(body);
        } catch (RuntimeException error) {
            return ok(failure(error.getMessage() == null ? "Internal server error" : error.getMessage(), null));
        }
    }

    /** Node: chat-type notification after a fresh accept; non-fatal if the push cannot be prepared. */
    private void sendQueryChatNotification(Document consultant, String queryId, Document waitlist) {
        try {
            Document form = doc(waitlist.get("request_form"));
            String concern = text(form.get("concern"));
            String firstName = text(form.get("firstName"));
            long now = System.currentTimeMillis();
            List<Map<String, Object>> chats = new ArrayList<>();
            chats.add(QuickQueryChatGroups.message("Vedicmeet", now - 600_000, "Vedicmee User", ICON_100));
            chats.add(QuickQueryChatGroups.message(concern, now, firstName, ICON_150));
            chatGroups.replace(queryId, chats);

            String consultantId = text(consultant.get("_id"));
            for (String token : tokens(consultant)) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("type", "query_chat");
                data.put("consultantId", consultantId);
                data.put("queryId", queryId);
                data.put("chatTitle", firstName);
                data.put("chatBody", concern);
                data.put("chatPersonName", "You");
                data.put("chatPersonIcon", ICON_150);
                data.put("chatReplyActionTitle", "Reply");
                data.put("chatMessages", chatGroups.messages(queryId));
                push.send("cons", token, "Chat test (fallback title)", "Chat test (fallback body)", data,
                        null, false, Map.of());
            }
        } catch (RuntimeException error) {
            log.warn("query_chat notification not prepared query={}", queryId);
        }
    }

    // ------------------------------------------------------------ GET /consultant-replied-query

    public RouteResult replied(String consultantIdParam, String queryIdParam, String messageParam) {
        String message = messageParam == null ? "" : messageParam;
        try {
            // appendMessageToGroup runs before any lookup in Node.
            if (queryIdParam != null) {
                chatGroups.append(queryIdParam, message, System.currentTimeMillis(), "You", ICON_100);
            }
            Document query = findById(Collections.WAITLISTS, queryIdParam);
            Document consultant = findById(Collections.CONSULTANTS, consultantIdParam);
            String queryId = queryIdParam;
            String consultantId = consultantIdParam;
            if (query == null) throw new IllegalStateException("Cannot read properties of null (reading 'session_info')");
            if (consultant == null) throw new IllegalStateException("Cannot read properties of null (reading 'accountName')");
            Document sessionInfo = doc(query.get("session_info"));

            if (messageLimitReached(sessionInfo)) {
                chatGroups.remove(queryId);
                for (String token : tokens(consultant)) {
                    push.send("cons", token, "Great, Job Done", "Let's move on to next query",
                            Map.of("type", "query_chat_remove", "consultantId", consultantId, "queryId", queryId),
                            null, false, Map.of());
                }
                return new RouteResult(400, failure("Message limit reached", null));
            }

            String consultantName = firstNonBlank(text(consultant.get("accountName")), text(consultant.get("name")),
                    "Consultant");
            Map<String, Object> from = new LinkedHashMap<>();
            from.put("id", consultantId);
            from.put("name", consultantName);
            from.put("profileImg", firstNonBlank(text(consultant.get("profileImage")), text(consultant.get("photo")), ""));
            Map<String, Object> chatMessage = new LinkedHashMap<>();
            chatMessage.put("threadId", query.get("threadId"));
            chatMessage.put("from", from);
            chatMessage.put("content", message);
            chatMessage.put("type", "message");
            Map<String, Object> sent = chat.sendMessageUsingRestApi(Map.of("message", chatMessage));

            if (sent != null && Boolean.TRUE.equals(sent.get("success"))) recordReply(query);

            List<Map<String, Object>> groupMessages = chatGroups.messages(queryId);
            String body = message.isEmpty() ? "Reply sent" : message;
            for (String token : tokens(consultant)) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("type", "query_chat");
                data.put("consultantId", consultantId);
                data.put("queryId", queryId);
                data.put("chatTitle", consultantName);
                data.put("chatBody", body);
                data.put("chatPersonName", "You");
                data.put("chatPersonIcon", ICON_100);
                data.put("chatReplyActionTitle", "Reply");
                data.put("chatMessages", groupMessages);
                push.send("cons", token, "Chat update", body, data, null, false, Map.of());
            }

            Document user = findById(Collections.USERS, query.get("user_id"));
            if (user != null) {
                for (String token : tokens(user)) {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("type", "query_chat");
                    data.put("consultantId", consultantId);
                    data.put("queryId", queryId);
                    data.put("chatTitle", "You");
                    data.put("chatBody", body);
                    data.put("chatPersonName", text(consultant.get("accountName")));
                    data.put("chatPersonIcon", ICON_100);
                    data.put("chatReplyActionTitle", "Open");
                    data.put("chatMessages", groupMessages);
                    push.send("user", token, "Chat update", body, data, null, true, Map.of());
                }
            }

            Map<String, Object> responseData = new LinkedHashMap<>();
            responseData.put("consultantId", consultantId);
            responseData.put("queryId", queryId);
            responseData.put("totalMessages", groupMessages.size());
            responseData.put("messages", groupMessages);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("success", true);
            response.put("message", "Query replied successfully");
            response.put("data", responseData);
            return ok(response);
        } catch (RuntimeException error) {
            Map<String, Object> response = failure("Internal server error", null);
            response.put("error", error.getMessage());
            return new RouteResult(500, response);
        }
    }

    /**
     * Node: after the chat server accepted the message, one counter update (messageLimit and the query /
     * post-session consultant counters) plus, for the first reply only, the response-time log. The first-reply
     * log is applied with a not-yet-logged filter so two concurrent first replies cannot both record it.
     */
    private void recordReply(Document query) {
        Object id = query.get("_id");
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", id),
                new Document("$inc", new Document("session_info.messageLimit", -1)
                        .append("session_info.queryChat.consultantSent", 1)
                        .append("session_info.postSessionChat.consultantSent", 1)));

        Object logsValue = query.get("logs");
        List<?> logs = logsValue instanceof List<?> list ? list : List.of();
        boolean hasFirstMessageLog = false;
        Long acceptedAt = null;
        for (Object entry : logs) {
            if (!(entry instanceof Map<?, ?> log)) continue;
            Object status = log.get("callStatus");
            if (FIRST_MESSAGE_LOG.equals(status)) hasFirstMessageLog = true;
            if (acceptedAt == null && "query accepted by consultant".equals(status)
                    && log.get("timestamp") instanceof Number n && n.longValue() != 0) {
                acceptedAt = n.longValue();
            }
        }
        if (hasFirstMessageLog) return;

        long accepted = acceptedAt != null ? acceptedAt
                : query.get("updatedAt") instanceof java.util.Date updated ? updated.getTime()
                : System.currentTimeMillis();
        long responseTimeSeconds = Math.max(0, Math.round((System.currentTimeMillis() - accepted) / 1000.0));
        mongo.getCollection(Collections.WAITLISTS).updateOne(
                new Document("_id", id).append("logs.callStatus", new Document("$ne", FIRST_MESSAGE_LOG)),
                new Document("$push", new Document("logs", new Document("callStatus", FIRST_MESSAGE_LOG)
                        .append("timestamp", System.currentTimeMillis())
                        .append("responseTimeSeconds", responseTimeSeconds)
                        .append("consultantId", text(query.get("consultant_id")))))
                        .append("$set", new Document("session_info.queryChat.firstMessageResponseTimeSeconds",
                                responseTimeSeconds)));
    }

    /** JS {@code existing.session_info.messageLimit <= 0}: missing is undefined (false), null coerces to 0. */
    private static boolean messageLimitReached(Document sessionInfo) {
        if (!sessionInfo.containsKey("messageLimit")) return false;
        Object limit = sessionInfo.get("messageLimit");
        return limit == null || (limit instanceof Number n && n.doubleValue() <= 0);
    }

    // ------------------------------------------------------------ helpers

    private Document findById(String collection, Object id) {
        String value = id == null ? "" : String.valueOf(id);
        if (!ObjectId.isValid(value)) throw new IllegalArgumentException(BAD_OBJECT_ID);
        return mongo.getCollection(collection).find(new Document("_id", new ObjectId(value))).first();
    }

    private static RouteResult ok(Map<String, Object> body) {
        return new RouteResult(200, body);
    }

    private static Map<String, Object> failure(String message, String code) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        if (code != null) body.put("code", code);
        return body;
    }

    private static List<String> tokens(Document actor) {
        Object raw = doc(actor.get("device")).get("fcmToken");
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream().filter(value -> value != null && !String.valueOf(value).isBlank())
                .map(String::valueOf).toList();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value;
        return "";
    }

    private static Document doc(Object raw) {
        return raw instanceof Document document ? document : new Document();
    }

    private static String text(Object raw) {
        return raw == null ? "" : String.valueOf(raw);
    }
}
