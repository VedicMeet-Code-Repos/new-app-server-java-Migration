package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/** Mirrors the waitlist Mongoose save and findOneAndUpdate tracking hooks. */
@Service
public class WaitlistEntryTrackingService {
    private static final Logger log = LoggerFactory.getLogger(WaitlistEntryTrackingService.class);
    private final MongoTemplate mongo;
    private final AdminCountTrackingService tracking;
    private final boolean enabled;

    public WaitlistEntryTrackingService(MongoTemplate mongo, AdminCountTrackingService tracking,
                                        @Value("${vedicmeet.waitlist-tracking.enabled:false}") boolean trackingEnabled,
                                        @Value("${vedicmeet.migration.writes-enabled:false}") boolean migrationWritesEnabled) {
        this.mongo = mongo;
        this.tracking = tracking;
        this.enabled = trackingEnabled && migrationWritesEnabled;
    }

    public void saved(Document entry) {
        if (!enabled || entry == null) return;
        try {
            Object rawId = entry.get("_id");
            if (rawId == null) return;
            ObjectId adminId = activeAdminId();
            if (adminId != null) trackStatus(entry, adminId, String.valueOf(entry.get("status")), "created", false);
        } catch (RuntimeException failure) {
            // legacy behaviour kept: the Node post-save hook logs and swallows tracking errors.
            log.error("Waitlist post-save tracking failed", failure);
        }
    }

    public Document beforeUpdate(Bson filter) {
        if (!enabled) return null;
        return mongo.getCollection(Collections.WAITLISTS).find(filter).first();
    }

    public void updated(Document previous, Document update) {
        if (!enabled || previous == null || update == null) return;
        String oldStatus = string(previous.get("status"));
        Object rawNewStatus = null;
        Object setValue = object(update.get("$set")).get("status");
        if (setValue != null) rawNewStatus = setValue;
        else rawNewStatus = update.get("status");
        String newStatus = string(rawNewStatus);
        Object pushedLogs = object(update.get("$push")).get("logs");
        boolean logsPushed = truthy(pushedLogs);
        boolean statusChanged = truthy(rawNewStatus) && truthy(previous.get("status"))
                && !rawNewStatus.equals(previous.get("status"));
        if (!statusChanged && !logsPushed) return;

        try {
            ObjectId adminId = activeAdminId();
            if (adminId == null) return;
            if (statusChanged) {
                Document after = new Document(previous).append("status", rawNewStatus);
                trackStatusTransition(after, adminId, oldStatus, newStatus);
            }
            if (logsPushed) {
                // legacy behaviour kept: Node tracks the same status transition again when logs are pushed.
                trackStatusTransition(previous, adminId, oldStatus,
                        truthy(rawNewStatus) ? newStatus : oldStatus);
            }
        } catch (RuntimeException failure) {
            // legacy behaviour kept: the Node post-findOneAndUpdate hook logs and swallows tracking errors.
            log.error("Waitlist post-update tracking failed", failure);
        }
    }

    private ObjectId activeAdminId() {
        Document admin = mongo.getCollection(Collections.ADMINS)
                .find(new Document("status", true).append("role", "admin"))
                .projection(new Document("_id", 1)).first();
        Object id = admin == null ? null : admin.get("_id");
        return id instanceof ObjectId objectId ? objectId : null;
    }

    private void trackStatusTransition(Document entry, ObjectId adminId, String previousStatus, String newStatus) {
        if (previousStatus != null && !previousStatus.equals(newStatus)) {
            trackStatus(entry, adminId, previousStatus, "status_transition_previous", true);
        }
        trackStatus(entry, adminId, newStatus, "status_transition_new", true);
    }

    private void trackStatus(Document entry, ObjectId adminId, String status, String action, boolean transition) {
        String usedFor = string(entry.get("used_for"));
        String type;
        String trackingStatus;
        String priority;
        switch (status) {
            case "waiting" -> {
                type = "session".equals(usedFor) ? "booked_session" : "waitlist_management";
                trackingStatus = "new";
                priority = "medium";
            }
            case "progress" -> {
                type = "session".equals(usedFor) ? "booked_session" : "progress_call";
                trackingStatus = "in_progress";
                priority = "high";
            }
            case "completed" -> {
                type = "session".equals(usedFor) ? "booked_session" : "completed_call";
                trackingStatus = "resolved";
                priority = "low";
            }
            case "canceled" -> {
                type = "cancelled_consultation";
                trackingStatus = "cancelled";
                priority = "medium";
            }
            case "missed" -> {
                type = "missed_call";
                trackingStatus = "new";
                priority = "high";
            }
            case "blocked" -> {
                type = "cancelled_consultation";
                trackingStatus = "cancelled";
                priority = "high";
            }
            default -> { return; }
        }

        Date now = new Date();
        Document metadata = new Document("waitlistId", entry.get("_id"))
                .append("consultantId", entry.get("consultant_id"))
                .append("userId", entry.get("user_id"))
                .append("requestedTime", entry.get("requested_time"))
                .append("usedFor", entry.get("used_for"))
                .append("priority", entry.get("priority"))
                .append("orderId", entry.get("orderId"))
                .append("currentStatus", entry.get("status"))
                .append("action", action)
                .append("isSessionEntry", "session".equals(usedFor));
        if (transition) metadata.append("trackedStatus", status);
        else metadata.append("previousStatus", null);

        if ("waiting".equals(status)) {
            Object created = entry.get("createdAt");
            if (created instanceof Date createdAt) {
                metadata.append("waitingTime", now.getTime() - createdAt.getTime());
            }
            metadata.append("queuePosition", entry.get("priority"));
        } else if ("progress".equals(status)) {
            metadata.append("sessionStartTime", now).append("estimatedDuration", entry.get("requested_time"));
        } else if ("completed".equals(status)) {
            metadata.append("completedAt", now).append("totalDuration", entry.get("requested_time"));
        } else if ("canceled".equals(status)) {
            metadata.append("cancellationReason", "User cancelled").append("cancelledAt", now);
        } else if ("missed".equals(status)) {
            metadata.append("missedAt", now).append("reason", "User missed the session");
        } else if ("blocked".equals(status)) {
            metadata.append("blockedAt", now).append("reason", "User blocked");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        Object id = entry.get("_id");
        body.put("entryId", String.valueOf(id) + (transition ? "_" + status : ""));
        body.put("reference", id);
        body.put("metadata", metadata);
        body.put("status", trackingStatus);
        body.put("priority", priority);
        body.put("source", "system");
        tracking.trackEntry(adminId.toHexString(), body);
    }

    private static Document object(Object value) {
        if (value instanceof Document document) return document;
        if (value instanceof Map<?, ?> map) {
            Document result = new Document();
            map.forEach((key, item) -> result.put(String.valueOf(key), item));
            return result;
        }
        return new Document();
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean truthy(Object value) {
        if (value == null || Boolean.FALSE.equals(value)) return false;
        if (value instanceof Number number) return number.doubleValue() != 0 && !Double.isNaN(number.doubleValue());
        return !(value instanceof String text) || !text.isEmpty();
    }
}
