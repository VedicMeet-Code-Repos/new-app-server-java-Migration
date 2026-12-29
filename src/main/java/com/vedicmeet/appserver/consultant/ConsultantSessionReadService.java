package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read/query half of production {@code rest-apis/modules/consultant/session.js}. */
@Service
public class ConsultantSessionReadService {

    private static final Logger log = LoggerFactory.getLogger(ConsultantSessionReadService.class);
    private final MongoTemplate mongo;
    private final ChatServerClient chat;
    private final Clock clock;

    @Autowired
    public ConsultantSessionReadService(MongoTemplate mongo, ChatServerClient chat) {
        this(mongo, chat, Clock.systemUTC());
    }
    ConsultantSessionReadService(MongoTemplate mongo, ChatServerClient chat, Clock clock) {
        this.mongo = mongo;
        this.chat = chat;
        this.clock = clock;
    }

    /** Node GET /cons/session/init creates/reuses an admin chat thread and returns seed settings. */
    public Map<String, Object> initialize(Document actor) {
        Document settings = mongo.getCollection(Collections.SEED_MASTERS)
                .find(new Document("for", "consultantMasterSettings")).first();
        Map<String, Object> consultant = new LinkedHashMap<>();
        consultant.put("_id", actor.get("_id"));
        consultant.put("name", actor.get("accountName"));
        consultant.put("profileImage", actor.get("profileImage"));
        Map<String, Object> admin = new LinkedHashMap<>();
        admin.put("_id", "000000000000000000000000");
        admin.put("name", "Vedicmeet Admin");
        admin.put("profileImage", "https://vedicmeet.com/statics/vedic-meet_title-logo.webp");
        Map<String, Object> response = chat.createThreadAdmin(Map.of("user", consultant, "admin", admin));
        if (!Boolean.TRUE.equals(response.get("success"))) {
            throw new IllegalStateException("Failed to create thread!");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("threadId", response.get("data"));
        result.put("consultantMasterSettings", settings == null ? null : settings.get("data"));
        addLastSessionReminder(actor, result);
        return result;
    }

    private void addLastSessionReminder(Document actor, Map<String, Object> result) {
        Object consultantId = actor.get("_id");
        Document waitlist = mongo.getCollection(Collections.WAITLISTS).find(
                new Document("consultant_id", new Document("$in", MongoIds.variants(consultantId)))
                        .append("status", "completed")
                        .append("threadId", new Document("$exists", true).append("$nin", Arrays.asList(null, "")))
                        .append("createdAt", new Document("$gte", Date.from(clock.instant().minus(3, ChronoUnit.HOURS)))))
                .sort(new Document("timeLap.endTime", -1).append("updatedAt", -1).append("createdAt", -1)).first();
        boolean consultantLast = true;
        Map<String, Object> reminder = null;
        if (waitlist != null && !blank(text(waitlist.get("threadId")))) {
            Map<?, ?> message = lastThreadMessage(text(waitlist.get("threadId")));
            Object from = message.get("from");
            Object sender = from instanceof Map<?, ?> map ? map.get("id") : null;
            if (sender == null && from instanceof Map<?, ?> map) sender = map.get("_id");
            if (sender == null) sender = message.get("senderId");
            if (sender == null) sender = message.get("userId");
            consultantLast = sender != null && text(sender).equals(text(consultantId));
            Document session = doc(waitlist.get("session_info"));
            if (!consultantLast && !Boolean.FALSE.equals(session.get("canConsultantAccessHistory"))) {
                Document user = mongo.getCollection(Collections.USERS)
                        .find(new Document("_id", MongoIds.id(waitlist.get("user_id")))).first();
                if (user == null || !Boolean.TRUE.equals(user.get("isDeleted"))) {
                    Document form = doc(waitlist.get("request_form"));
                    String name = (text(form.get("firstName")) + " " + text(form.get("lastName"))).trim();
                    reminder = new LinkedHashMap<>();
                    reminder.put("waitlistId", text(waitlist.get("_id")));
                    reminder.put("threadId", text(waitlist.get("threadId")));
                    reminder.put("customerName", name.isEmpty() ? "Customer" : name);
                    reminder.put("status", waitlist.get("status"));
                    reminder.put("mode", blank(text(session.get("mode"))) ? "chat" : session.get("mode"));
                }
            }
        }
        result.put("isConsultantLeftLastMessage", consultantLast);
        result.put("lastSessionReminder", reminder);
    }

    private Map<?, ?> lastThreadMessage(String threadId) {
        if (chat.isNewServerReady()) {
            try {
                Map<?, ?> latest = lastMessage(chat.previousMessages(threadId), "chats");
                if (!latest.isEmpty()) return latest;
            } catch (ChatServerClient.ChatServerException failure) {
                log.warn("New chat server could not load last session message: {}", failure.getMessage());
            }
        }
        try {
            return lastMessage(chat.threadMessages(threadId, 1, 20), "messages");
        } catch (ChatServerClient.ChatServerException failure) {
            log.warn("Legacy chat server could not load last session message: {}", failure.getMessage());
            return Map.of();
        }
    }

    private Map<?, ?> lastMessage(Map<String, Object> response, String key) {
        if (response != null && Boolean.TRUE.equals(response.get("success")) && response.get("data") instanceof Map<?, ?> data
                && data.get(key) instanceof List<?> messages && !messages.isEmpty()
                && messages.get(messages.size() - 1) instanceof Map<?, ?> message) return message;
        return Map.of();
    }

    public Object liveEvent(Document actor, String eventId) {
        if (!blank(eventId)) {
            Document event = mongo.getCollection(Collections.CONSULTANT_LIVE_EVENTS)
                    .find(new Document("_id", id(eventId))).first();
            if (event == null) throw new IllegalArgumentException("Event not found");
            return event;
        }
        return mongo.getCollection(Collections.CONSULTANT_LIVE_EVENTS)
                .find(new Document("consultant_id", actor.get("_id"))).into(new ArrayList<>());
    }

    public List<Document> waitlistHistory(Document actor, String rawType, String rawConsultationType) {
        String consultantId = text(actor.get("_id"));
        String consultationType = rawConsultationType != null && List.of("private_call", "session", "query", "follow_up").contains(rawConsultationType)
                ? rawConsultationType : "private_call";
        if ("follow_up".equals(consultationType)) return followUpHistory(actor);
        String type = blank(rawType) ? "all" : rawType;
        Instant since = clock.instant().minus("query".equals(consultationType) ? 24 : 7 * 24, ChronoUnit.HOURS);
        Document match = new Document("createdAt", new Document("$gte", Date.from(since)));
        if ("boost".equals(type)) match.put("session_info.isBoosted", true);
        else if ("consultation".equals(type)) match.put("session_info.isBoosted", new Document("$ne", true));

        String collection = Collections.WAITLISTS;
        switch (consultationType) {
            case "query" -> match.append("used_for", "query")
                    .append("$or", List.of(new Document("consultant_id", consultantId),
                            new Document("$or", List.of(new Document("consultant_id", null), new Document("consultant_id", "")))
                                    .append("createdAt", new Document("$gte", Date.from(clock.instant().minusSeconds(10))))))
                    .append("status", "completed");
            case "session" -> {
                collection = Collections.FIXED_SESSION_WAITLISTS;
                match.append("for", "fixed_session")
                        .append("consultant_id", new Document("$in", Arrays.asList(null, actor.get("_id"))))
                        .append("status", "waiting");
            }
            default -> match.append("used_for", "private_call").append("consultant_id", consultantId)
                    .append("status", new Document("$in", List.of("completed", "canceled", "blocked")));
        }
        List<Document> rows = mongo.getCollection(collection).aggregate(List.of(
                new Document("$match", match),
                lookupUser(), lookupRelation(),
                new Document("$addFields", new Document("isUserDeleted", firstOr("$userDetails.isDeleted", false))
                        .append("isBlocked", firstOr("$userConsRel.forCons.isUserBlocked", false))),
                new Document("$project", new Document("userConsRel", 0).append("userDetails", 0)),
                new Document("$sort", new Document("createdAt", -1))
        )).into(new ArrayList<>());
        if ("private_call".equals(consultationType)) applyDirectCallAvailability(actor, rows);
        for (Document row : rows) {
            Document session = row.get("session_info", Document.class);
            if (session != null && "exotel".equalsIgnoreCase(text(session.get("callModeCourier")).trim())
                    && "chat".equals(session.get("mode"))) session.put("mode", "call");
        }
        return rows;
    }

    private void applyDirectCallAvailability(Document actor, List<Document> rows) {
        Document master = mongo.getCollection(Collections.MASTERS).find().projection(new Document("consultantDailyCallProps", 1)).first();
        Document limits = master == null ? new Document() : doc(master.get("consultantDailyCallProps"));
        double maximum = numberOr(limits.get("maximumCallsPerDay"), 5), perUser = numberOr(limits.get("callPerUser"), 1);
        String day = clock.instant().atZone(ZoneOffset.UTC).toLocalDate().toString();
        List<Document> calls = mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).find(new Document("consultantId", actor.get("_id"))
                .append("dayKey", day).append("status", new Document("$in", List.of("completed", "initiated")))).into(new ArrayList<>());
        boolean dailyBlocked = calls.stream().filter(call -> "completed".equals(call.get("status"))).count() >= maximum;
        Map<String, Long> counts = new java.util.HashMap<>();
        for (Document call : calls) {
            Date created = call.getDate("createdAt");
            boolean recent = "initiated".equals(call.get("status")) && created != null && clock.millis() - created.getTime() < 180000;
            if (("completed".equals(call.get("status")) || recent) && call.get("userId") != null) counts.merge(text(call.get("userId")), 1L, Long::sum);
        }
        for (Document row : rows) {
            boolean userBlocked = counts.getOrDefault(text(row.get("user_id")), 0L) >= perUser;
            boolean deleted = Boolean.TRUE.equals(row.get("isUserDeleted"));
            row.put("isCallNowBlocked", dailyBlocked || userBlocked || deleted);
            row.put("callNowBlockReason", dailyBlocked ? "Daily call limit reached" : userBlocked ? "Already called today" : deleted ? "User unavailable" : null);
        }
    }

    private List<Document> followUpHistory(Document actor) {
        List<Document> calls = mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).aggregate(List.of(
                new Document("$match", new Document("consultantId", actor.get("_id"))),
                new Document("$sort", new Document("createdAt", -1)), new Document("$limit", 100),
                new Document("$lookup", new Document("from", Collections.USERS).append("localField", "userId")
                        .append("foreignField", "_id").append("pipeline", List.of(new Document("$project", new Document("name", 1)
                                .append("image", 1).append("details.phone", 1).append("isDeleted", 1)))).append("as", "_followUser")),
                new Document("$lookup", new Document("from", Collections.WAITLISTS).append("localField", "waitlistId")
                        .append("foreignField", "_id").append("pipeline", List.of(new Document("$project", new Document("orderId", 1)
                                .append("request_form", 1).append("session_info", 1)))).append("as", "_followWaitlist"))
        )).into(new ArrayList<>());
        List<Document> result = new ArrayList<>();
        for (Document call : calls) {
            Document user = firstDoc(call.get("_followUser")), waitlist = firstDoc(call.get("_followWaitlist"));
            double seconds = numberOr(call.get("duration"), 0);
            String name = text(user.get("name")); String[] names = name.split(" ", -1);
            Document form = waitlist.get("request_form") instanceof Document value ? value
                    : new Document("firstName", name.isEmpty() || names[0].isEmpty() ? "Customer" : names[0])
                            .append("lastName", names.length <= 1 ? "" : String.join(" ", java.util.Arrays.copyOfRange(names, 1, names.length)))
                            .append("phoneNumber", text(doc(user.get("details")).get("phone")));
            String callId = text(call.get("_id")), recording = text(call.get("recordingUrl"));
            String status = blank(text(call.get("status"))) ? "completed" : text(call.get("status"));
            String durationText = seconds <= 0 ? "0 sec" : seconds >= 60 ? numeric(Math.floor(seconds / 60)) + " min " + numeric(seconds % 60) + " sec" : numeric(seconds) + " sec";
            result.add(new Document("_id", call.get("_id")).append("consultant_id", call.get("consultantId"))
                    .append("user_id", user.get("_id")).append("waitlistId", waitlist.get("_id"))
                    .append("orderId", blank(text(waitlist.get("orderId"))) ? (callId.isEmpty() ? "FOLLOWUP" : callId.substring(Math.max(0, callId.length() - 8)).toUpperCase(java.util.Locale.ROOT)) : waitlist.get("orderId"))
                    .append("callSid", call.get("callSid")).append("status", status).append("dayKey", call.get("dayKey"))
                    .append("duration", seconds).append("durationFormatted", durationText).append("totalUserUsedCallMinutes", Math.max(1, Math.floor(seconds / 60 + .5)))
                    .append("recordingUrl", recording.isEmpty() ? null : recording).append("recordingUrls", recording.isEmpty() ? List.of() : List.of(recording))
                    .append("recordings", recording.isEmpty() ? List.of() : List.of(new Document("url", recording)))
                    .append("createdAt", call.get("createdAt")).append("updatedAt", call.get("updatedAt"))
                    .append("typeOfConsult", "audio").append("consultationType", "Follow Up Call").append("isConsultantCompleted", status)
                    .append("request_form", form).append("session_info", waitlist.get("session_info") instanceof Document value ? value : new Document("mode", "call").append("price", 0))
                    .append("isUserDeleted", Boolean.TRUE.equals(user.get("isDeleted")))
                    .append("onCompletion", new Document("consultantAmount", 0).append("isAmountRefunded", false)).append("userDetails", List.of(user)));
        }
        return result;
    }

    private static Document doc(Object value) { return value instanceof Document document ? document : new Document(); }
    private static Document firstDoc(Object value) { return value instanceof List<?> list && !list.isEmpty() ? doc(list.get(0)) : new Document(); }
    private static double numberOr(Object value, double fallback) {
        try { double number = value == null ? 0 : Double.parseDouble(value.toString()); return Double.isFinite(number) && number != 0 ? number : fallback; }
        catch (NumberFormatException invalid) { return fallback; }
    }
    private static String numeric(double value) { return value == (long) value ? Long.toString((long) value) : Double.toString(value); }

    public List<Document> activeWaitlist(Document actor) {
        String consultantId = text(actor.get("_id"));
        return mongo.getCollection(Collections.WAITLISTS).aggregate(List.of(
                new Document("$match", new Document("consultant_id", consultantId)
                        .append("status", new Document("$in", List.of("waiting", "progress", "missed")))),
                lookupRelation(),
                new Document("$addFields", new Document("isBlocked",
                        firstOr("$userConsRel.forCons.isUserBlocked", false))),
                new Document("$project", new Document("userConsRel", 0)),
                new Document("$sort", new Document("createdAt", 1))
        )).into(new ArrayList<>());
    }

    private Document lookupUser() {
        return new Document("$lookup", new Document("from", Collections.USERS)
                .append("let", new Document("userId", convertObjectId("$user_id")))
                .append("pipeline", List.of(new Document("$match", new Document("$expr",
                        new Document("$eq", List.of("$_id", "$$userId"))))))
                .append("as", "userDetails"));
    }

    private Document lookupRelation() {
        return new Document("$lookup", new Document("from", Collections.USER_CONS_RELS)
                .append("let", new Document("userId", convertObjectId("$user_id"))
                        .append("consultantId", convertObjectId("$consultant_id")))
                .append("pipeline", List.of(new Document("$match", new Document("$expr",
                        new Document("$and", List.of(
                                new Document("$eq", List.of("$userId", "$$userId")),
                                new Document("$eq", List.of("$consId", "$$consultantId"))))))))
                .append("as", "userConsRel"));
    }

    private Document convertObjectId(String input) {
        return new Document("$convert", new Document("input", input).append("to", "objectId")
                .append("onError", null).append("onNull", null));
    }

    private Document firstOr(String path, Object fallback) {
        return new Document("$cond", new Document("if", new Document("$gt", List.of(
                new Document("$size", new Document("$ifNull", List.of(
                        path.substring(0, path.indexOf('.', 1)), List.of()))), 0)))
                .append("then", new Document("$arrayElemAt", List.of(path, 0)))
                .append("else", fallback));
    }

    private Object id(String value) { return ObjectId.isValid(value) ? new ObjectId(value) : value; }
    private String text(Object value) { return value == null ? "" : String.valueOf(value); }
    private boolean blank(String value) { return value == null || value.isBlank(); }
}
