package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Durable, group-ordered quick-query distribution using the Java integration outbox. */
@Service
public class QuickQueryDistributionService {

    private static final List<String> DEFAULT_GROUPS = List.of("CQ", "BQ", "AQ", "NQ");
    private static final int WAVE_SECONDS = 60;
    private static final String SHIFT_JOB = "USER_QUERY_DISTRIBUTION_SHIFT";
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]*>");
    private static final Pattern DECIMAL_ENTITY = Pattern.compile("&#(\\d+);");

    record DailyProperties(List<String> groups, int maximumPerDayQuery) {}

    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    private final PushNotificationService push;
    private final Map<String, DailyProperties> dailyProperties = new ConcurrentHashMap<>();

    public QuickQueryDistributionService(MongoTemplate mongo, CallIntegrationOutboxService outbox,
                                         PushNotificationService push) {
        this.mongo = mongo;
        this.outbox = outbox;
        this.push = push;
    }

    public int maximumPerDayQuery(String dayKey) {
        return properties(dayKey).maximumPerDayQuery();
    }

    public void start(CallIntegrationOutboxService.ClaimedJob job) {
        outbox.requireClaim(job);
        String queryId = required(job.payload(), "waitlistId");
        Document query = findQuery(queryId);
        if (query == null || assigned(query)) return;
        String dayKey = dayKey(query);
        DailyProperties props = properties(dayKey);
        advance(queryId, 0, dayKey, props, 1);
    }

    public void shift(CallIntegrationOutboxService.ClaimedJob job) {
        outbox.requireClaim(job);
        Document payload = job.payload();
        String queryId = required(payload, "waitlistId");
        Document query = findQuery(queryId);
        if (query == null || assigned(query)) return;

        String dayKey = text(payload.get("dayKey"));
        if (dayKey.isBlank()) dayKey = dayKey(query);
        DailyProperties props = new DailyProperties(
                normalizeGroups(payload.get("groups")),
                positiveInteger(payload.get("maximumPerDayQuery"), properties(dayKey).maximumPerDayQuery()));
        List<String> notified = strings(payload.get("notifiedConsultantIds"));
        if (!notified.isEmpty()) dismiss(notified, queryId);

        int groupIndex = integer(payload.get("groupIndex"), 0);
        int nextIndex = Math.floorMod(groupIndex + 1, props.groups().size());
        advance(queryId, nextIndex, dayKey, props, integer(payload.get("wave"), 1) + 1);
    }

    /** Requeues unclaimed queries that predate the Java outbox or lost their scheduled shift. */
    public void resumePendingQueries() {
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        Document filter = new Document("used_for", "query").append("status", "completed")
                .append("session_info.dayKey", today)
                .append("$or", List.of(new Document("consultant_id", null),
                        new Document("consultant_id", "")));
        List<Document> pending = mongo.getCollection(Collections.WAITLISTS).find(filter)
                .projection(new Document("_id", 1)).into(new ArrayList<>());
        for (Document query : pending) {
            String queryId = text(query.get("_id"));
            if (hasPendingDistribution(queryId)) continue;
            // A completed outbox row is insert-only; each recovery attempt needs a fresh durable id.
            outbox.enqueue("USER_QUERY_RESUME:" + queryId + ":" + today + ":" + UUID.randomUUID(), "USER_QUERY_CREATED",
                    new Document("waitlistId", queryId));
        }
    }

    private void advance(String queryId, int startIndex, String dayKey,
                         DailyProperties props, int wave) {
        Document query = findQuery(queryId);
        if (query == null || assigned(query)) return;

        int targetIndex = Math.floorMod(startIndex, props.groups().size());
        List<Document> eligible = List.of();
        int checked = 0;
        while (checked < props.groups().size()) {
            eligible = eligibleConsultants(props.groups().get(targetIndex), dayKey,
                    props.maximumPerDayQuery());
            if (!eligible.isEmpty()) break;
            targetIndex = (targetIndex + 1) % props.groups().size();
            checked++;
        }

        List<String> notifiedIds = eligible.stream().map(row -> text(row.get("_id"))).toList();
        if (!eligible.isEmpty()) sendQueryNotifications(eligible, query);
        else {
            targetIndex = 0;
            notifiedIds = List.of();
        }
        scheduleShift(queryId, dayKey, props, targetIndex, notifiedIds, wave);
    }

    private List<Document> eligibleConsultants(String group, String dayKey, int maximum) {
        List<Object> busyIds = mongo.getCollection(Collections.WAITLISTS)
                .distinct("consultant_id", new Document("status", "progress")
                        .append("consultant_id", new Document("$ne", null)), Object.class)
                .into(new ArrayList<>());
        List<Object> busyObjectIds = busyIds.stream().map(QuickQueryDistributionService::text)
                .filter(ObjectId::isValid).map(ObjectId::new).map(id -> (Object) id).toList();

        List<Document> live = mongo.getCollection(Collections.CONSULTANTS)
                .find(new Document("sessionsStatus.isChatLive", true).append("isDeleted", false)
                        .append("status", true).append("extras.sub_group", group)
                        .append("_id", new Document("$nin", busyObjectIds)))
                .projection(new Document("_id", 1).append("accountName", 1)
                        .append("device.fcmToken", 1)).into(new ArrayList<>());
        if (live.isEmpty()) return List.of();

        List<String> consultantIds = live.stream().map(row -> text(row.get("_id"))).toList();
        List<Document> acceptedCounts = mongo.getCollection(Collections.WAITLISTS).aggregate(List.of(
                new Document("$match", new Document("used_for", "query")
                        .append("session_info.dayKey", dayKey)
                        .append("consultant_id", new Document("$in", consultantIds))),
                new Document("$group", new Document("_id", "$consultant_id")
                        .append("count", new Document("$sum", 1)))))
                .into(new ArrayList<>());
        Map<String, Integer> counts = new java.util.HashMap<>();
        for (Document row : acceptedCounts) {
            counts.put(text(row.get("_id")), integer(row.get("count"), 0));
        }
        return live.stream().filter(row -> counts.getOrDefault(text(row.get("_id")), 0) < maximum).toList();
    }

    private void sendQueryNotifications(List<Document> consultants, Document query) {
        String firstName = "User";
        Object rawUserId = query.get("user_id");
        if (rawUserId != null && ObjectId.isValid(text(rawUserId))) {
            Document user = mongo.getCollection(Collections.USERS)
                    .find(new Document("_id", new ObjectId(text(rawUserId))))
                    .projection(new Document("name", 1).append("details.firstName", 1)).first();
            if (user != null) {
                firstName = text(user.get("name"));
                if (firstName.isBlank()) firstName = text(doc(user.get("details")).get("firstName"));
                if (firstName.isBlank()) firstName = "User";
            }
        }

        String queryText = text(doc(query.get("request_form")).get("concern"));
        if (queryText.isBlank()) queryText = "Query";
        if (queryText.length() > 2000) queryText = queryText.substring(0, 2000);
        String title = stripHtml("<p style=\"color: #4caf50;\"><b>User raised daily query accept it soon & convert it and generate revenue baby</p>");
        String body = stripHtml("\n<b>Name</b> : " + firstName + "<br>\n<b>Concern</b> : " + queryText);
        String queryId = text(query.get("_id"));
        for (Document consultant : consultants) {
            for (String token : tokens(consultant)) {
                push.sendWithTtl("cons", token, title, body,
                        Map.of("type", "styled_test", "styledTitle", title,
                                "styledSubtitle", "&#129395; QUICK QUERY", "styledBody", body,
                                "styledColor", "#4caf50",
                                "styledActionPrimary", "<b>Accept the query</b> &#128111;",
                                "styledActionSecondary",
                                "<p style=\"color: #f44336;\"><b>Ignore (Dont have time)</b> &#128557;</p>",
                                "consultantId", text(consultant.get("_id")), "queryId", queryId),
                        null, false, WAVE_SECONDS);
            }
        }
    }

    private void dismiss(List<String> consultantIds, String queryId) {
        List<Object> objectIds = consultantIds.stream().filter(ObjectId::isValid)
                .map(ObjectId::new).map(id -> (Object) id).toList();
        if (objectIds.isEmpty()) return;
        List<Document> consultants = mongo.getCollection(Collections.CONSULTANTS)
                .find(new Document("_id", new Document("$in", objectIds)))
                .projection(new Document("_id", 1).append("device.fcmToken", 1)).into(new ArrayList<>());
        for (Document consultant : consultants) {
            for (String token : tokens(consultant)) {
                push.send("cons", token, "Query Shifted", "The query has been shifted to the next group.",
                        Map.of("type", "query_dismiss", "queryId", queryId,
                                "acceptedByConsultantId", "shifted"), null, false, Map.of());
            }
        }
    }

    private void scheduleShift(String queryId, String dayKey, DailyProperties props,
                               int groupIndex, List<String> notifiedIds, int wave) {
        Document payload = new Document("waitlistId", queryId).append("dayKey", dayKey)
                .append("groups", props.groups()).append("maximumPerDayQuery", props.maximumPerDayQuery())
                .append("groupIndex", groupIndex).append("notifiedConsultantIds", notifiedIds)
                .append("wave", wave);
        outbox.enqueueDelayed("USER_QUERY_DISTRIBUTION:" + queryId + ":" + wave,
                SHIFT_JOB, payload, Date.from(Instant.now().plusSeconds(WAVE_SECONDS)));
    }

    private Document findQuery(String queryId) {
        if (!ObjectId.isValid(queryId)) return null;
        return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", new ObjectId(queryId))
                .append("used_for", "query")).first();
    }

    private boolean hasPendingDistribution(String queryId) {
        return mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(
                new Document("payload.waitlistId", queryId)
                        .append("type", new Document("$in", List.of("USER_QUERY_CREATED", SHIFT_JOB)))
                        .append("status", new Document("$in", List.of("PENDING", "RETRY", "RUNNING"))))
                .first() != null;
    }

    private DailyProperties properties(String dayKey) {
        String key = dayKey == null || dayKey.isBlank()
                ? LocalDate.now(ZoneOffset.UTC).toString() : dayKey;
        return dailyProperties.computeIfAbsent(key, ignored -> readDailyProperties());
    }

    private DailyProperties readDailyProperties() {
        Document master = mongo.getCollection(Collections.MASTERS).find(new Document())
                .projection(new Document("dailyQueryProps", 1)).first();
        return parseDailyProperties(master);
    }

    static DailyProperties parseDailyProperties(Document master) {
        Document props = doc(master == null ? null : master.get("dailyQueryProps"));
        List<String> groups = normalizeGroups(props.get("groupOrderToSendQuery"));
        return new DailyProperties(groups,
                positiveInteger(props.get("maximumPerDayQuery"), 5));
    }

    private static List<String> normalizeGroups(Object raw) {
        Set<String> groups = new LinkedHashSet<>();
        if (raw instanceof List<?> values) {
            for (Object value : values) {
                if (!(value instanceof String text)) continue;
                String group = text.trim().toUpperCase();
                if (DEFAULT_GROUPS.contains(group)) groups.add(group);
            }
        }
        return groups.isEmpty() ? DEFAULT_GROUPS : List.copyOf(groups);
    }

    private static int positiveInteger(Object raw, int fallback) {
        if (raw instanceof Number number) {
            double value = number.doubleValue();
            return value > 0 && value == Math.rint(value) ? (int) value : fallback;
        }
        if (raw instanceof String value) {
            try {
                int parsed = Integer.parseInt(value);
                return parsed > 0 ? parsed : fallback;
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String stripHtml(String html) {
        String clean = HTML_TAG.matcher(html == null ? "" : html).replaceAll("")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"");
        Matcher matcher = DECIMAL_ENTITY.matcher(clean);
        StringBuffer decoded = new StringBuffer();
        while (matcher.find()) {
            int codePoint = Integer.parseInt(matcher.group(1));
            matcher.appendReplacement(decoded, Matcher.quoteReplacement(
                    new String(Character.toChars(codePoint))));
        }
        matcher.appendTail(decoded);
        return decoded.toString().trim();
    }

    private String dayKey(Document query) {
        String day = text(doc(query.get("session_info")).get("dayKey"));
        return day.isBlank() ? LocalDate.now(ZoneOffset.UTC).toString() : day;
    }

    private static boolean assigned(Document query) {
        String consultantId = text(query.get("consultant_id"));
        return !consultantId.isBlank();
    }

    private static List<String> tokens(Document consultant) {
        Object raw = doc(consultant.get("device")).get("fcmToken");
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream().filter(value -> value != null && !text(value).isBlank())
                .map(QuickQueryDistributionService::text).toList();
    }

    private static List<String> strings(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream().map(QuickQueryDistributionService::text).filter(value -> !value.isBlank()).toList();
    }

    private static String required(Document document, String key) {
        String value = text(document.get(key));
        if (value.isBlank()) throw new IllegalStateException("USER_QUERY_JOB_MISSING_" + key.toUpperCase());
        return value;
    }

    private static int integer(Object raw, int fallback) {
        return raw instanceof Number number ? number.intValue() : fallback;
    }

    private static String text(Object raw) {
        return raw == null ? "" : String.valueOf(raw);
    }

    private static Document doc(Object raw) {
        return raw instanceof Document document ? document : new Document();
    }
}
