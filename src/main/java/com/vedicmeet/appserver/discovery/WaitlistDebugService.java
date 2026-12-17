package com.vedicmeet.appserver.discovery;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Faithful port of the debug waitlist scaffolding used by rest-apis/modules/waitlist.js
 * ({@code /add}, {@code /consultant-list}, {@code /user-list}) backed by
 * utils/classes/waitlist.js ({@code addToWaitlist} L13, {@code getConsultantWaitlist} L167,
 * {@code getUserWaitlists} L193-381).
 *
 * This is a separate service from {@link WaitlistStatusService} so the already-tested consultant
 * read paths stay untouched; {@code getConsultantWaitlist} is delegated to it. The route module
 * has NO auth middleware (debug endpoints), so the controller carries no {@code @RequireRole}.
 */
@Service
public class WaitlistDebugService {

    private final MongoTemplate mongo;
    private final TimerReadService timers;
    private final AppConstants constants;
    private final WaitlistStatusService waitlistStatus;
    private WaitlistEntryTrackingService waitlistTracking;

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    public WaitlistDebugService(MongoTemplate mongo, TimerReadService timers,
                                AppConstants constants, WaitlistStatusService waitlistStatus) {
        this.mongo = mongo;
        this.timers = timers;
        this.constants = constants;
        this.waitlistStatus = waitlistStatus;
    }

    /**
     * addToWaitlist(userData) — {@code new models.waitlist(userData).save()}. Applies the Mongoose
     * schema defaults for any path the caller did not set (utils/models/waitlist.js), generates
     * {@code _id} and {@code __v:0}, persists, and returns the saved document.
     *
     * The {@code post('save')} admin-tracking hook runs after persistence and is best-effort.
     */
    public Document addToWaitlist(Document userData) {
        Document doc = new Document(userData);
        // Schema defaults (only for absent paths — putIfAbsent preserves caller-provided values).
        doc.putIfAbsent("consultant_id", null);
        doc.putIfAbsent("coupon", null);
        doc.putIfAbsent("used_for", "private_call");
        doc.putIfAbsent("status", "waiting");
        doc.putIfAbsent("onCompletion", null);
        doc.putIfAbsent("logs", new ArrayList<>());
        doc.putIfAbsent("priority", 1);
        doc.putIfAbsent("threadId", null);
        doc.putIfAbsent("egressId", null);
        doc.putIfAbsent("recordingUrl", null);
        doc.putIfAbsent("deviceUsedToken", null);
        doc.putIfAbsent("trafficSource", null);
        Date now = new Date();
        doc.putIfAbsent("createdAt", now);
        doc.putIfAbsent("updatedAt", now);
        doc.putIfAbsent("__v", 0);
        // Paths with no schema default and not supplied (request_form, session_info, timeLap,
        // orderId) are omitted, exactly as Mongoose omits unset no-default paths on save().
        if (!doc.containsKey("_id")) {
            doc.put("_id", new ObjectId());
        }
        mongo.getCollection(Collections.WAITLISTS).insertOne(doc);
        if (waitlistTracking != null) waitlistTracking.saved(doc);
        return doc;
    }

    /** getConsultantWaitlist(consultantId) — delegates to the shared read (status ['waiting']). */
    public List<Document> getConsultantWaitlist(String consultantId) {
        return waitlistStatus.getConsultantWaitlist(consultantId);
    }

    /** getUserWaitlists(userId) — L193-381. Main aggregation + per-entry timer/queue enrichment. */
    public List<Document> getUserWaitlists(String userId) {
        List<Document> userWaitlists = mongo.getCollection(Collections.WAITLISTS)
                .aggregate(buildUserWaitlistPipeline(userId, constants.mediaUrl))
                .into(new ArrayList<>());

        List<Document> result = new ArrayList<>();
        for (Document entry : userWaitlists) {
            String consultantId = entry.getString("consultant_id");
            boolean isConsultantBusy = false;
            long currentSessionRemainingTime = 0;
            String currentSessionType = null;

            Object busyObj = entry.get("consultantBusySession");
            if (Boolean.TRUE.equals(entry.get("isConsultantBusy"))
                    && busyObj instanceof List<?> busy && !busy.isEmpty()) {
                Object first = busy.get(0);
                String waitlistId = null;
                if (first instanceof Document d && d.get("_id") != null) {
                    waitlistId = d.get("_id").toString();
                }
                String roomId = waitlistId + ":duration";
                boolean isActive = timers.isTimerActive(roomId);
                long remainingTime = timers.getRemainingTime(roomId);
                if (isActive && remainingTime > 0) {
                    isConsultantBusy = true;
                    currentSessionRemainingTime = remainingTime;
                    currentSessionType = entry.getString("used_for");
                }
            }

            // Optimized queue aggregation (same as getConsultantStatus). Note the Node quirk: the
            // queue excludes the user (user_id $ne userId), so the subsequent findIndex for the
            // user never matches -> userPosition stays 0 and the per-user wait loop never runs.
            List<Document> queueAgg = mongo.getCollection(Collections.WAITLISTS).aggregate(Arrays.asList(
                    new Document("$match", new Document("consultant_id", consultantId)
                            .append("status", new Document("$in", Arrays.asList("waiting")))
                            .append("used_for", new Document("$in", Arrays.asList("private_call", "session")))
                            .append("user_id", new Document("$ne", userId))),
                    new Document("$sort", new Document("priority", -1).append("createdAt", -1)),
                    new Document("$group", new Document("_id", null)
                            .append("entries", new Document("$push", "$$ROOT"))
                            .append("totalRequestedTime", new Document("$sum", "$requested_time")))
            )).into(new ArrayList<>());

            long userPosition = 0;
            double estimatedWaitTime = currentSessionRemainingTime;
            Object totalWaitlistTime = 0;
            int queueLength = 0;

            if (!queueAgg.isEmpty()) {
                Document waitlistData = queueAgg.get(0);
                List<Document> entries = waitlistData.getList("entries", Document.class, new ArrayList<>());
                totalWaitlistTime = waitlistData.get("totalRequestedTime");
                queueLength = entries.size();

                int userIndex = -1;
                for (int i = 0; i < entries.size(); i++) {
                    Object uid = entries.get(i).get("user_id");
                    if (uid != null && uid.toString().equals(userId)) {
                        userIndex = i;
                        break;
                    }
                }
                if (userIndex != -1) {
                    userPosition = userIndex + 1;
                    for (int i = 0; i < userIndex; i++) {
                        estimatedWaitTime += toNumber(entries.get(i).get("requested_time"));
                    }
                }
            }

            Document consultantInfo = entry.get("consultantInfo") instanceof Document ci ? ci : new Document();
            Object sessionsStatus = consultantInfo.get("sessionsStatus");

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("waitlistId", entry.get("_id") == null ? null : entry.get("_id").toString());
            row.put("consultant_id", consultantId);
            row.put("consultant_name", consultantInfo.get("accountName"));
            row.put("consultant_image", consultantInfo.get("profileImage"));
            row.put("consultant_sessionsStatus", sessionsStatus);
            row.put("status", entry.get("status"));
            row.put("used_for", entry.get("used_for"));
            row.put("requested_time", entry.get("requested_time"));
            row.put("session_info", entry.get("session_info"));
            row.put("threadId", entry.get("threadId"));
            row.put("position", userPosition);
            // Node: Math.round(estimatedWaitTime) + Math.round(currentSessionRemainingTime). Since
            // estimatedWaitTime was initialized to currentSessionRemainingTime, this double-counts
            // the current session once. Preserved verbatim.
            row.put("estimatedWaitTime", Math.round(estimatedWaitTime) + Math.round((double) currentSessionRemainingTime));
            row.put("currentSessionRemainingTime", currentSessionRemainingTime);
            row.put("totalWaitlistTime", totalWaitlistTime);
            row.put("isConsultantBusy", isConsultantBusy);
            row.put("queueLength", queueLength);

            Map<String, Object> detailed = new LinkedHashMap<>();
            detailed.put("hasActiveSession", isConsultantBusy);
            detailed.put("sessionType", currentSessionType);
            detailed.put("waitlistQueueLength", queueLength);
            detailed.put("estimatedWaitTime", jsonNumber(estimatedWaitTime));
            detailed.put("currentSessionTimeRemaining", currentSessionRemainingTime);
            detailed.put("userPositionInQueue", userPosition);
            row.put("detailedState", detailed);

            result.add(new Document(row));
        }
        return result;
    }

    /**
     * Builds the getUserWaitlists main aggregation (L195-290), injecting the media URL into the
     * consultant profileImage {@code $concat}. Package-private + static so a unit test can assert
     * the pipeline is valid and shape-check it without a Mongo connection.
     */
    static List<Document> buildUserWaitlistPipeline(String userId, String mediaUrl) {
        Document profileImageExpr = new Document("$cond", Arrays.asList(
                new Document("$eq", Arrays.asList("$profileImage", "")),
                "",
                new Document("$cond", Arrays.asList(
                        new Document("$regexMatch", new Document("input", "$profileImage").append("regex", "^https?://")),
                        "$profileImage",
                        new Document("$concat", Arrays.asList(mediaUrl, "$profileImage"))))));

        Document consultantProject = new Document("_id", 0)
                .append("accountName", 1)
                .append("profileImage", profileImageExpr)
                .append("isActive", 1)
                .append("sessionsStatus.isChatLive", 1)
                .append("sessionsStatus.isVoiceLive", 1)
                .append("sessionsStatus.isVideoLive", 1);

        Document consultantLookup = new Document("$lookup", new Document("from", Collections.CONSULTANTS)
                .append("let", new Document("consultantId", new Document("$toObjectId", "$consultant_id")))
                .append("pipeline", Arrays.asList(
                        new Document("$match", new Document("$expr",
                                new Document("$eq", Arrays.asList("$_id", "$$consultantId")))),
                        new Document("$project", consultantProject)))
                .append("as", "consultantDetails"));

        Document busyLookup = new Document("$lookup", new Document("from", Collections.WAITLISTS)
                .append("let", new Document("consultantId", "$consultant_id"))
                .append("pipeline", Arrays.asList(
                        new Document("$match", new Document("$expr", new Document("$and", Arrays.asList(
                                new Document("$eq", Arrays.asList("$consultant_id", "$$consultantId")),
                                new Document("$eq", Arrays.asList("$status", "progress")))))),
                        new Document("$project", new Document("_id", 1))))
                .append("as", "consultantBusySession"));

        Document project = new Document("$project", new Document("_id", 1)
                .append("consultant_id", 1)
                .append("status", 1)
                .append("used_for", 1)
                .append("requested_time", 1)
                .append("session_info", 1)
                .append("threadId", 1)
                .append("consultantBusySession", 1)
                .append("consultantInfo", new Document("$cond",
                        new Document("if", new Document("$gt", Arrays.asList(
                                new Document("$size", "$consultantDetails"), 0)))
                                .append("then", new Document("$arrayElemAt", Arrays.asList("$consultantDetails", 0)))
                                .append("else", new Document("accountName", null)
                                        .append("profileImage", null)
                                        .append("isActive", null))))
                .append("isConsultantBusy", new Document("$cond",
                        new Document("if", new Document("$gt", Arrays.asList(
                                new Document("$size", "$consultantBusySession"), 0)))
                                .append("then", true)
                                .append("else", false))));

        Document match = new Document("$match", new Document("user_id", userId)
                .append("status", new Document("$in", Arrays.asList("waiting", "blocked", "missed", "initiated")))
                .append("used_for", new Document("$in", Arrays.asList("private_call"))));

        return Arrays.asList(match, consultantLookup, busyLookup, project);
    }

    private static double toNumber(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s) {
            String trimmed = s.trim();
            if (trimmed.isEmpty()) {
                return 0;
            }
            try {
                return Double.parseDouble(trimmed);
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** Match JSON.stringify: integral JS numbers print without a trailing ".0". */
    private static Object jsonNumber(double v) {
        if (!Double.isNaN(v) && !Double.isInfinite(v) && v == Math.rint(v)
                && Math.abs(v) < 9.007199254740992E15) {
            return (long) v;
        }
        return v;
    }
}
