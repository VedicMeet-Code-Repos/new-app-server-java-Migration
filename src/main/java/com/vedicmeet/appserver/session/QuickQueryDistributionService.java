package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Durable quick-query distribution on the Java integration outbox. Port of Node
 * {@code utils/queues/query-distribution-queue.js} (production 554e0d9): one consultant at a time for
 * {@value #TIMEOUT_SECONDS} s, quota-balanced waves across CQ, BQ, AQ with a round-robin cursor,
 * a per-consultant Redis ringing lock, over-quota fallback from cycle 2, and waitlist.logs audit entries.
 * The BullMQ delayed job is an outbox row of type {@code USER_QUERY_DISTRIBUTION_SHIFT}; the Node 2-minute
 * watchdog is {@link #resumePendingQueries()} on the existing resume poll.
 */
@Service
public class QuickQueryDistributionService {

    /** Node VALID_SUB_GROUPS: NQ, null and empty sub-groups never receive quick queries. */
    private static final List<String> DEFAULT_GROUPS = List.of("CQ", "BQ", "AQ");
    public static final int TIMEOUT_SECONDS = 20;
    static final int RINGING_RETRY_DELAY_SECONDS = 4;
    private static final String SHIFT_JOB = "USER_QUERY_DISTRIBUTION_SHIFT";
    private static final Duration TWO_DAYS = Duration.ofDays(2);
    private static final Duration ACTIVE_JOB_TTL = Duration.ofSeconds(86400);
    private static final String RELEASE_LOCK_LUA =
            "if redis.call(\"get\", KEYS[1]) == ARGV[1] then return redis.call(\"del\", KEYS[1]) else return 0 end";
    private static final Logger log = LoggerFactory.getLogger(QuickQueryDistributionService.class);

    record DailyProperties(List<String> groups, int maximumPerDayQuery) {}

    /** A live, unbusy consultant together with today's accepted query count. */
    record Candidate(Document doc, String id, int acceptedCountToday) {}

    private record GroupState(String group, List<Candidate> eligible, String cursor) {}

    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    private final PushNotificationService push;
    private final StringRedisTemplate redis;
    private final Map<String, DailyProperties> dailyProperties = new ConcurrentHashMap<>();

    @Autowired
    public QuickQueryDistributionService(MongoTemplate mongo, CallIntegrationOutboxService outbox,
                                         PushNotificationService push, StringRedisTemplate redis) {
        this.mongo = mongo;
        this.outbox = outbox;
        this.push = push;
        this.redis = redis;
    }

    /** Without Redis (unit tests) locks and cursors are skipped, exactly like Node when its client is absent. */
    public QuickQueryDistributionService(MongoTemplate mongo, CallIntegrationOutboxService outbox,
                                         PushNotificationService push) {
        this(mongo, outbox, push, null);
    }

    public int maximumPerDayQuery(String dayKey) {
        return properties(dayKey).maximumPerDayQuery();
    }

    // ---------------------------------------------------------------- entry points

    /** Node startQueryDistribution (and the watchdog/startup restart of an unclaimed query). */
    public void start(CallIntegrationOutboxService.ClaimedJob job) {
        outbox.requireClaim(job);
        String queryId = required(job.payload(), "waitlistId");
        Document query = findQuery(queryId);
        if (query == null || assigned(query)) return;
        String dayKey = dayKey(query);
        String origin = text(job.payload().get("origin"));
        pushWaitlistLog(queryId, new Document("callStatus", "watchdog".equals(origin)
                ? "query distribution recovered by watchdog" : "query distribution started")
                .append("dayKey", dayKey).append("timestamp", System.currentTimeMillis()));
        advance(queryId, new ArrayList<>(), dayKey, 1);
    }

    /** The 20 s window of one consultant elapsed (or a retry delay): record the miss, then advance. */
    public void shift(CallIntegrationOutboxService.ClaimedJob job) {
        outbox.requireClaim(job);
        Document payload = job.payload();
        String queryId = required(payload, "waitlistId");
        String currentConsultantId = text(payload.get("currentConsultantId"));
        Document query = findQuery(queryId);

        if (query == null || assigned(query)) {
            if (!currentConsultantId.isBlank()) releaseRingingLock(currentConsultantId, queryId);
            cancelPendingJob(queryId);
            return;
        }

        String dayKey = text(payload.get("dayKey"));
        if (dayKey.isBlank()) dayKey = dayKey(query);

        // Shifts scheduled by the previous (whole-group wave) design carry notifiedConsultantIds.
        List<String> legacyNotified = strings(payload.get("notifiedConsultantIds"));
        if (!legacyNotified.isEmpty() && !outbox.stepCompleted(job, "timeout-handled")) {
            dismiss(legacyNotified, queryId);
        }

        if (!currentConsultantId.isBlank() && !outbox.stepCompleted(job, "timeout-handled")) {
            int cycle = integer(payload.get("cycleCount"), 1);
            releaseRingingLock(currentConsultantId, queryId);
            String name = text(payload.get("currentConsultantName"));
            String group = text(payload.get("currentGroupName"));
            pushWaitlistLog(queryId, new Document("callStatus", "consultant missed/timed out")
                    .append("consultantId", currentConsultantId)
                    .append("consultantName", name.isBlank() ? "Consultant" : name)
                    .append("group", group.isBlank() ? "UNKNOWN" : group)
                    .append("cycle", cycle).append("durationSeconds", TIMEOUT_SECONDS)
                    .append("timestamp", System.currentTimeMillis()));
            dismiss(List.of(currentConsultantId), queryId);
            handleMissedQuery(currentConsultantId, dayKey);
            outbox.markStep(job, "timeout-handled");
        }

        advance(queryId, new ArrayList<>(strings(payload.get("triedConsultantIdsInGroup"))), dayKey,
                integer(payload.get("cycleCount"), 1));
    }

    /**
     * Node cancelQueryDistribution (called when a consultant accepts): release that consultant's ringing
     * lock and drop the pending shift. Best effort; the shift also exits by itself once the query is claimed.
     */
    public void cancelDistribution(String waitlistId, String consultantId) {
        if (waitlistId == null || waitlistId.isBlank()) return;
        if (consultantId != null && !consultantId.isBlank()) releaseRingingLock(consultantId, waitlistId);
        cancelPendingJob(waitlistId);
    }

    /** Node watchdog + startup resume: requeue unclaimed queries of today that lost their scheduled shift. */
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
                    new Document("waitlistId", queryId).append("origin", "watchdog"));
        }
    }

    // ---------------------------------------------------------------- distribution

    /**
     * Node advanceQueryDistribution. Quota-balanced waves: tier N (consultants with N accepted queries today)
     * is finished across CQ, BQ, AQ before tier N + 1; inside a group the next untried consultant after the
     * dispatch cursor that is not ringing elsewhere is claimed with a Redis lock.
     */
    private void advance(String queryId, List<String> tried, String dayKey, int cycle) {
        Document query = findQuery(queryId);
        if (query == null || assigned(query)) {
            cancelPendingJob(queryId);
            return;
        }

        String effectiveDayKey = dayKey == null || dayKey.isBlank() ? dayKey(query) : dayKey;
        DailyProperties props = properties(effectiveDayKey);
        List<String> groups = props.groups();
        if (groups.isEmpty()) return;

        Set<String> triedSet = new HashSet<>(tried);
        boolean allowOverQuota = cycle > 1;

        List<GroupState> states = new ArrayList<>();
        for (String group : groups) {
            states.add(new GroupState(group,
                    eligibleConsultants(group, effectiveDayKey, props.maximumPerDayQuery(), allowOverQuota),
                    groupCursor(effectiveDayKey, group)));
        }

        TreeSet<Integer> tiers = new TreeSet<>();
        for (GroupState state : states) {
            for (Candidate candidate : state.eligible()) {
                if (!triedSet.contains(candidate.id())) tiers.add(candidate.acceptedCountToday());
            }
        }

        Candidate selected = null;
        int selectedGroupIndex = 0;
        boolean sawLocked = false;
        for (int tier : tiers) {
            for (int g = 0; g < states.size() && selected == null; g++) {
                GroupState state = states.get(g);
                for (Candidate candidate : circularAfterCursor(state.eligible(), state.cursor())) {
                    if (candidate.acceptedCountToday() != tier || triedSet.contains(candidate.id())) continue;
                    if (tryAcquireRingingLock(candidate.id(), queryId)) {
                        selected = candidate;
                        selectedGroupIndex = g;
                        break;
                    }
                    sawLocked = true;
                }
            }
            if (selected != null) break;
        }

        cancelPendingJob(queryId);

        if (selected == null) {
            if (sawLocked) {
                // Eligible consultants are ringing other queries: retry shortly without advancing the cycle.
                scheduleShift(queryId, effectiveDayKey, 0, null, null, null, tried, cycle,
                        RINGING_RETRY_DELAY_SECONDS);
                return;
            }
            pushWaitlistLog(queryId, new Document("callStatus", "all groups exhausted, retrying distribution cycle")
                    .append("cycle", cycle).append("nextCycle", cycle + 1)
                    .append("timestamp", System.currentTimeMillis()));
            scheduleShift(queryId, effectiveDayKey, 0, null, null, null, List.of(), cycle + 1, TIMEOUT_SECONDS);
            return;
        }

        if (allowOverQuota) {
            mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", query.get("_id")),
                    new Document("$set", new Document("session_info.isOverQuotaAllowed", true)));
        }

        String groupName = groups.get(selectedGroupIndex);
        setGroupCursor(effectiveDayKey, groupName, selected.id());
        String selectedName = text(selected.doc().get("accountName"));
        if (selectedName.isBlank()) selectedName = "Consultant";
        pushWaitlistLog(queryId, new Document("callStatus", "query dispatched to consultant")
                .append("consultantId", selected.id()).append("consultantName", selectedName)
                .append("group", groupName).append("cycle", cycle)
                .append("timeoutSeconds", TIMEOUT_SECONDS).append("timestamp", System.currentTimeMillis()));

        List<String> nextTried = new ArrayList<>(tried);
        nextTried.add(selected.id());
        if (sendQueryNotification(selected, query)) {
            scheduleShift(queryId, effectiveDayKey, selectedGroupIndex, selected.id(), selectedName, groupName,
                    nextTried, cycle, TIMEOUT_SECONDS);
        } else {
            log.warn("quick-query notification not accepted by any transport query={} consultant={}", queryId, selected.id());
            pushWaitlistLog(queryId, new Document("callStatus", "query notification delivery failed")
                    .append("consultantId", selected.id()).append("timestamp", System.currentTimeMillis()));
            releaseRingingLock(selected.id(), queryId);
            scheduleShift(queryId, effectiveDayKey, selectedGroupIndex, null, null, null,
                    nextTried, cycle, RINGING_RETRY_DELAY_SECONDS);
        }
    }

    /**
     * Node getEligibleConsultantsForGroup: live chat consultants of the sub-group who are not in a progress
     * session and (unless over-quota is allowed) have not reached today's maximum. NQ/empty never match.
     */
    private List<Candidate> eligibleConsultants(String group, String dayKey, int maximum, boolean allowOverQuota) {
        String upper = group == null ? "" : group.trim().toUpperCase();
        if (upper.isEmpty() || "NQ".equals(upper)) return List.of();

        List<Object> busyIds = mongo.getCollection(Collections.WAITLISTS)
                .distinct("consultant_id", new Document("status", "progress")
                        .append("consultant_id", new Document("$ne", null)), Object.class)
                .into(new ArrayList<>());
        List<Object> busyObjectIds = busyIds.stream().map(QuickQueryDistributionService::text)
                .filter(ObjectId::isValid).map(ObjectId::new).map(id -> (Object) id).toList();

        List<Document> live = mongo.getCollection(Collections.CONSULTANTS)
                .find(new Document("sessionsStatus.isChatLive", true).append("isDeleted", false)
                        .append("status", true).append("extras.sub_group", upper)
                        .append("_id", new Document("$nin", busyObjectIds)))
                .projection(new Document("_id", 1).append("accountName", 1).append("device", 1)
                        .append("extras.sub_group", 1).append("profileImage", 1))
                .into(new ArrayList<>());
        if (live.isEmpty()) return List.of();

        List<String> consultantIds = live.stream().map(row -> text(row.get("_id"))).toList();
        List<Document> acceptedCounts = mongo.getCollection(Collections.WAITLISTS).aggregate(List.of(
                new Document("$match", new Document("used_for", "query")
                        .append("session_info.dayKey", dayKey)
                        .append("consultant_id", new Document("$in", consultantIds))),
                new Document("$group", new Document("_id", "$consultant_id")
                        .append("count", new Document("$sum", 1)))))
                .into(new ArrayList<>());
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Document row : acceptedCounts) counts.put(text(row.get("_id")), integer(row.get("count"), 0));

        List<Candidate> eligible = new ArrayList<>();
        for (Document row : live) {
            String id = text(row.get("_id"));
            int count = counts.getOrDefault(id, 0);
            if (allowOverQuota || count < maximum) eligible.add(new Candidate(row, id, count));
        }
        // Deterministic by id so the per-group round-robin cursor stays stable.
        eligible.sort(Comparator.comparing(Candidate::id));
        return eligible;
    }

    /** Node getCircularCandidatesAfterCursor. */
    static List<Candidate> circularAfterCursor(List<Candidate> eligible, String cursorId) {
        if (eligible == null || eligible.isEmpty()) return List.of();
        int cursorIndex = -1;
        if (cursorId != null && !cursorId.isBlank()) {
            for (int i = 0; i < eligible.size(); i++) {
                if (eligible.get(i).id().equals(cursorId)) { cursorIndex = i; break; }
            }
        }
        List<Candidate> ordered = new ArrayList<>(eligible.size());
        for (int offset = 1; offset <= eligible.size(); offset++) {
            ordered.add(eligible.get(Math.floorMod(cursorIndex + offset, eligible.size())));
        }
        return ordered;
    }

    // ---------------------------------------------------------------- notifications

    /** Node sendQueryNotificationToConsultant: data-only FCM {@code incoming_query} (20 s ttl) plus iOS VoIP. */
    private boolean sendQueryNotification(Candidate consultant, Document query) {
        boolean accepted = false;
        try {
            String firstName = "User";
            String userImage = "";
            Object rawUserId = query.get("user_id");
            if (rawUserId != null && ObjectId.isValid(text(rawUserId))) {
                Document user = mongo.getCollection(Collections.USERS)
                        .find(new Document("_id", new ObjectId(text(rawUserId))))
                        .projection(new Document("name", 1).append("details.firstName", 1)
                                .append("profileImage", 1).append("image", 1)).first();
                if (user != null) {
                    firstName = firstNonBlank(text(user.get("name")), text(doc(user.get("details")).get("firstName")),
                            "User");
                    userImage = firstNonBlank(text(user.get("profileImage")), text(user.get("image")), "");
                }
            }

            String concern = text(doc(query.get("request_form")).get("concern"));
            if (concern.isBlank()) concern = "Query";
            if (concern.length() > 2000) concern = concern.substring(0, 2000);
            String cleanTitle = "New Daily Query";
            String cleanBody = firstName + ": " + concern.substring(0, Math.min(150, concern.length()));
            String queryId = text(query.get("_id"));
            String ttl = String.valueOf(TIMEOUT_SECONDS);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("type", "incoming_query");
            data.put("queryId", queryId);
            data.put("consultantId", consultant.id());
            data.put("userName", firstName);
            data.put("userImage", userImage);
            data.put("concern", concern);
            data.put("ttl", ttl);
            data.put("ringtone", "ringtone");
            data.put("styledTitle", cleanTitle);
            data.put("styledSubtitle", "\u26A1 QUICK QUERY (" + TIMEOUT_SECONDS + "s)");
            data.put("styledBody", cleanBody);
            data.put("styledColor", "#4caf50");
            data.put("styledActionPrimary", "<b>Accept Query</b>");
            data.put("styledActionSecondary", "<p style=\"color: #f44336;\"><b>Decline</b></p>");

            for (String token : new LinkedHashSet<>(tokens(consultant.doc()))) {
                accepted |= push.sendWithTtl("cons", token, cleanTitle, cleanBody, data, null, false, TIMEOUT_SECONDS);
            }

            String voipToken = text(doc(consultant.doc().get("device")).get("voipToken"));
            if (!voipToken.isBlank()) {
                Map<String, Object> voip = new LinkedHashMap<>();
                voip.put("sentAt", System.currentTimeMillis());
                voip.put("type", "incoming_query");
                voip.put("callId", queryId);
                voip.put("queryId", queryId);
                voip.put("waitlistId", queryId);
                voip.put("callerName", firstName + " (Quick Query)");
                voip.put("callerImage", userImage);
                voip.put("sessionId", queryId);
                voip.put("callMode", "chat");
                voip.put("userId", rawUserId == null ? "" : text(rawUserId));
                voip.put("userName", firstName);
                voip.put("userImage", userImage);
                voip.put("concern", concern);
                voip.put("consultantId", consultant.id());
                voip.put("ttl", ttl);
                accepted |= push.sendVoip(voipToken, "cons", voip);
            }
        } catch (RuntimeException error) {
            log.warn("quick-query notification failed query={} consultant={}", query.get("_id"), consultant.id(), error);
        }
        return accepted;
    }

    /** Node dismissNotificationsForConsultants: data-only {@code query_dismiss} (no VoIP: PushKit would revoke). */
    private void dismiss(List<String> consultantIds, String queryId) {
        try {
            List<Object> objectIds = consultantIds.stream().filter(ObjectId::isValid)
                    .map(ObjectId::new).map(id -> (Object) id).toList();
            if (objectIds.isEmpty()) return;
            List<Document> consultants = mongo.getCollection(Collections.CONSULTANTS)
                    .find(new Document("_id", new Document("$in", objectIds)))
                    .projection(new Document("_id", 1).append("device.fcmToken", 1).append("device.voipToken", 1))
                    .into(new ArrayList<>());
            for (Document consultant : consultants) {
                for (String token : tokens(consultant)) {
                    push.send("cons", token, "Query Shifted", "The query has been shifted to the next consultant.",
                            Map.of("type", "query_dismiss", "queryId", queryId,
                                    "acceptedByConsultantId", "shifted"), null, false, Map.of());
                }
            }
        } catch (RuntimeException error) {
            log.warn("quick-query dismiss failed query={}", queryId);
        }
    }

    /**
     * Node handleConsultantMissedQuery: a visible "Please try to accept" push on every miss and a Redis
     * daily miss counter (EX 2 days). The 3-miss group suspension is commented out in Node and not ported.
     */
    private void handleMissedQuery(String consultantId, String dayKey) {
        try {
            String effectiveDayKey = dayKey == null || dayKey.isBlank()
                    ? LocalDate.now(ZoneOffset.UTC).toString() : dayKey;
            if (ObjectId.isValid(consultantId)) {
                Document consultant = mongo.getCollection(Collections.CONSULTANTS)
                        .find(new Document("_id", new ObjectId(consultantId)))
                        .projection(new Document("device", 1).append("accountName", 1)
                                .append("extras.sub_group", 1)).first();
                if (consultant != null) {
                    for (String token : tokens(consultant)) {
                        push.send("cons", token, "Please try to accept",
                                "You missed an incoming query. Please try to accept upcoming queries.",
                                null, null, true, Map.of());
                    }
                }
            }
            if (redis != null) {
                String key = "query_miss_count:" + effectiveDayKey + ":" + consultantId;
                Long misses = redis.opsForValue().increment(key);
                if (misses != null && misses == 1L) redis.expire(key, TWO_DAYS);
            }
        } catch (RuntimeException error) {
            log.warn("quick-query miss handling failed consultant={}", consultantId);
        }
    }

    // ---------------------------------------------------------------- scheduling

    private void scheduleShift(String queryId, String dayKey, int groupIndex, String consultantId,
                               String consultantName, String groupName, List<String> tried, int cycle,
                               int delaySeconds) {
        // Node createJobId: every shift has a unique id, so outbox idempotency never collapses two windows.
        String jobId = "USER_QUERY_DISTRIBUTION:" + queryId + ":" + System.currentTimeMillis() + ":"
                + UUID.randomUUID().toString().substring(0, 5);
        if (redis != null) {
            try {
                redis.opsForValue().set(activeJobKey(queryId), jobId, ACTIVE_JOB_TTL);
            } catch (RuntimeException unavailable) {
                log.warn("quick-query active-job key not stored");
            }
        }
        Document payload = new Document("waitlistId", queryId).append("dayKey", dayKey)
                .append("groupIndex", groupIndex).append("currentConsultantId", consultantId)
                .append("currentConsultantName", consultantName).append("currentGroupName", groupName)
                .append("triedConsultantIdsInGroup", new ArrayList<>(tried)).append("cycleCount", cycle);
        outbox.enqueueDelayed(jobId, SHIFT_JOB, payload, Date.from(Instant.now().plusSeconds(delaySeconds)));
    }

    /** Node cancelPendingJob: drop any not-yet-started shift for this query (a RUNNING shift is left alone). */
    private void cancelPendingJob(String queryId) {
        if (queryId == null || queryId.isBlank()) return;
        try {
            mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateMany(
                    new Document("type", SHIFT_JOB).append("payload.waitlistId", queryId)
                            .append("status", new Document("$in", List.of("PENDING", "RETRY"))),
                    new Document("$set", new Document("status", "CANCELLED").append("updatedAt", new Date())));
            if (redis != null) redis.delete(activeJobKey(queryId));
        } catch (RuntimeException error) {
            log.warn("quick-query pending shift not cancelled query={}", queryId);
        }
    }

    private boolean hasPendingDistribution(String queryId) {
        return mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(
                new Document("payload.waitlistId", queryId)
                        .append("type", new Document("$in", List.of("USER_QUERY_CREATED", SHIFT_JOB)))
                        .append("status", new Document("$in", List.of("PENDING", "RETRY", "RUNNING"))))
                .first() != null;
    }

    // ---------------------------------------------------------------- redis (ringing lock, cursor)

    static String activeJobKey(String queryId) {
        return "query_dist_active_job:" + queryId.replaceAll("[^a-zA-Z0-9_-]", "_");
    }

    static String ringingLockKey(String consultantId) { return "query_dist_ringing:" + consultantId; }

    static String callRingingKey(String consultantId) { return "consultant_ringing_call:" + consultantId; }

    static String cursorKey(String dayKey, String group) {
        return "query_dist_cursor:" + dayKey + ":" + group.trim().toUpperCase();
    }

    /**
     * Node tryAcquireConsultantRingingLock: skip a consultant whose phone is ringing a consultation call, else
     * claim {@code query_dist_ringing:<id>} with NX EX 22. Redis errors fail open (Node returns true). A lock
     * already owned by this same query means an outbox retry of this step, so it still counts as acquired.
     */
    private boolean tryAcquireRingingLock(String consultantId, String queryId) {
        if (consultantId == null || consultantId.isBlank() || queryId == null || queryId.isBlank()) return false;
        if (redis == null) return true;
        try {
            if (redis.opsForValue().get(callRingingKey(consultantId)) != null) return false;
            Boolean acquired = redis.opsForValue().setIfAbsent(ringingLockKey(consultantId), queryId,
                    Duration.ofSeconds(TIMEOUT_SECONDS + 2L));
            if (Boolean.TRUE.equals(acquired)) return true;
            return queryId.equals(redis.opsForValue().get(ringingLockKey(consultantId)));
        } catch (RuntimeException unavailable) {
            log.warn("quick-query ringing lock unavailable consultant={}", consultantId);
            return true;
        }
    }

    /** Node RELEASE_LOCK_LUA: compare-and-delete so a later query's lock is never released. */
    private void releaseRingingLock(String consultantId, String queryId) {
        if (redis == null || consultantId == null || consultantId.isBlank() || queryId == null) return;
        try {
            redis.execute(new DefaultRedisScript<>(RELEASE_LOCK_LUA, Long.class),
                    List.of(ringingLockKey(consultantId)), queryId);
        } catch (RuntimeException unavailable) {
            log.warn("quick-query ringing lock not released consultant={}", consultantId);
        }
    }

    private String groupCursor(String dayKey, String group) {
        if (redis == null) return null;
        try {
            return redis.opsForValue().get(cursorKey(dayKey, group));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private void setGroupCursor(String dayKey, String group, String consultantId) {
        if (redis == null || consultantId == null || group == null) return;
        try {
            redis.opsForValue().set(cursorKey(dayKey, group), consultantId, TWO_DAYS);
        } catch (RuntimeException unavailable) {
            log.warn("quick-query cursor not stored group={}", group);
        }
    }

    // ---------------------------------------------------------------- persistence helpers

    /** Node pushWaitlistLog; failures never break distribution. */
    private void pushWaitlistLog(String queryId, Document entry) {
        if (queryId == null || !ObjectId.isValid(queryId)) return;
        try {
            mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", new ObjectId(queryId)),
                    new Document("$push", new Document("logs", entry)));
        } catch (RuntimeException error) {
            log.warn("quick-query waitlist log not written query={}", queryId);
        }
    }

    private Document findQuery(String queryId) {
        if (!ObjectId.isValid(queryId)) return null;
        return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", new ObjectId(queryId))
                .append("used_for", "query")).first();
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

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value;
        return "";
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
