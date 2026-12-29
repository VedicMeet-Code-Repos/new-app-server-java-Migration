package com.vedicmeet.appserver.notification;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Faithful port of Node NotificationService.listUser + countUser
 * (utils/classes/notification.js), served by GET /v1/notification and /count
 * (authed: user OR consultant).
 *
 * Node auth returns Mongoose documents, including on AuthCache.hydrate(). The default
 * virtual user.id exists and the notifications schema casts it back to ObjectId.
 * Never replace that audience predicate with an empty/broadcast branch.
 */
@Service
public class NotificationService {

    private final MongoTemplate mongo;
    private final Clock clock;
    private final ZoneId zone;

    public NotificationService(MongoTemplate mongo) {
        this(mongo, Clock.systemUTC(), ZoneOffset.UTC);
    }

    @Autowired
    public NotificationService(MongoTemplate mongo,
            @Value("${vedicmeet.node-server-time-zone:UTC}") String timeZone) {
        this(mongo, Clock.systemUTC(), ZoneId.of(timeZone));
    }

    NotificationService(MongoTemplate mongo, Clock clock, ZoneId zone) {
        this.mongo = mongo;
        this.clock = clock;
        this.zone = zone;
    }

    // ---- Writes (modules/notification.js mark_read + mark_all_read). ----

    /**
     * markRead (utils/classes/notification.js L543) — findOne by _id; if it exists, $push the
     * caller into readByReceiver. Returns the PRE-update document (Node returns isReadExit, the
     * pre-image, even though it uses findOneAndUpdate). Idempotency: none in Node — repeated calls
     * push the same id again (duplicates in readByReceiver); preserved (no guard added).
     */
    public Document markRead(Document user, String notificationId) {
        Document isReadExit = mongo.getCollection(Collections.NOTIFICATIONS)
                .find(new Document("_id", new ObjectId(notificationId))).first();
        if (isReadExit != null) {
            // Node 554e0d9: opening an inbox row is the first-open click, not a bare $push.
            registerFirstOpen(isReadExit, user.getObjectId("_id"));
        }
        return isReadExit;
    }

    private static final long TRACK_TITLE_WINDOW_MS = 7L * 24 * 60 * 60 * 1000;

    /**
     * _registerFirstOpen (Node 554e0d9): one atomic updateOne marks the row read + clicked by this
     * user ($addToSet, guarded by clickedByReceiver $ne). Only the call that actually flipped it
     * counts ONE unique click for the campaign (scheduled notification clickCount, automation
     * delivery openedAt, notification batch totalClicked), so concurrent calls never double count.
     */
    boolean registerFirstOpen(Document row, ObjectId userId) {
        UpdateResult res = mongo.getCollection(Collections.NOTIFICATIONS).updateOne(
                new Document("_id", row.get("_id")).append("clickedByReceiver", new Document("$ne", userId)),
                new Document("$addToSet", new Document("clickedByReceiver", userId)
                        .append("readByReceiver", userId)));
        if (res.getModifiedCount() <= 0) return false;

        Document data = row.get("data") instanceof Document d ? d : new Document();

        ObjectId scheduledId = validId(data.get("scheduledNotificationId"));
        if (scheduledId != null) {
            mongo.getCollection(Collections.SCHEDULED_NOTIFICATIONS).updateOne(
                    new Document("_id", scheduledId), new Document("$inc", new Document("clickCount", 1)));
        }

        ObjectId deliveryId = validId(data.get("automationDeliveryId"));
        if (deliveryId != null) {
            mongo.getCollection("vedicmeet_automation_deliveries").updateOne(
                    new Document("_id", deliveryId).append("userId", userId).append("openedAt", null),
                    new Document("$set", new Document("openedAt", new Date())));
        }

        ObjectId batchId = validId(data.get("batchId"));
        if (batchId != null) {
            UpdateResult tracked = mongo.getCollection("notification_trackings").updateOne(
                    new Document("batchId", batchId).append("userId", userId)
                            .append("clicked", new Document("$ne", true)),
                    new Document("$set", new Document("clicked", true).append("clickedAt", new Date())));
            if (tracked.getModifiedCount() > 0) {
                mongo.getCollection("notification_batches").updateOne(
                        new Document("_id", batchId), new Document("$inc", new Document("totalClicked", 1)));
            }
        }
        return true;
    }

    /**
     * trackClick (Node 554e0d9) behind POST /v1/notification/track_click: the app calls it when a push
     * is tapped. Resolves this user's inbox row for the campaign (notificationId, else a campaign id,
     * else title+body within 7 days) and counts a unique click. Every outcome is a normal result map.
     */
    public Map<String, Object> trackClick(Map<String, Object> input, Document user) {
        ObjectId userId = user.getObjectId("_id");
        Map<String, Object> in = input == null ? Map.of() : input;
        ObjectId notificationId = validId(in.get("notificationId"));
        ObjectId scheduledId = validId(in.get("scheduledNotificationId"));
        ObjectId deliveryId = validId(in.get("automationDeliveryId"));
        ObjectId batchId = validId(in.get("batchId"));
        Object title = in.get("title");
        Object body = in.get("body");

        Document query = new Document("receiverId", userId);
        String campaignField = null;
        if (notificationId != null) {
            query.append("_id", notificationId);
        } else if (scheduledId != null) {
            campaignField = "data.scheduledNotificationId";
            query.append(campaignField, scheduledId.toHexString());
        } else if (deliveryId != null) {
            campaignField = "data.automationDeliveryId";
            query.append(campaignField, deliveryId.toHexString());
        } else if (batchId != null) {
            campaignField = "data.batchId";
            query.append(campaignField, batchId.toHexString());
        } else if (truthy(title) && truthy(body)) {
            // admin push without a campaign id: same title + message, last 7 days
            query.append("title", String.valueOf(title)).append("message", String.valueOf(body))
                    .append("createdAt", new Document("$gte", new Date(clock.millis() - TRACK_TITLE_WINDOW_MS)));
        } else {
            return trackResult(false, "no_campaign_id");
        }

        // one click per user per campaign, even when several inbox rows exist for it
        if (campaignField != null) {
            Document already = mongo.getCollection(Collections.NOTIFICATIONS)
                    .find(new Document(query).append("clickedByReceiver", userId))
                    .projection(new Document("_id", 1)).first();
            if (already != null) return trackResult(false, "already_counted");
        }

        Document row = mongo.getCollection(Collections.NOTIFICATIONS).find(query)
                .sort(new Document("createdAt", -1)).projection(new Document("_id", 1).append("data", 1)).first();
        if (row == null) return trackResult(false, "inbox_row_not_found");

        boolean counted = registerFirstOpen(row, userId);
        return trackResult(counted, counted ? "counted" : "already_counted");
    }

    private static Map<String, Object> trackResult(boolean tracked, String reason) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tracked", tracked);
        result.put("reason", reason);
        return result;
    }

    /** mongoose.isValidObjectId on a truthy value; returns the ObjectId or null. */
    private static ObjectId validId(Object value) {
        if (value == null) return null;
        if (value instanceof ObjectId id) return id;
        String text = String.valueOf(value);
        return ObjectId.isValid(text) ? new ObjectId(text) : null;
    }

    /**
     * markAllAsRead (utils/classes/notification.js L352) — updateMany $addToSet (idempotent by
     * construction) over notifications the caller receives and hasn't read. Returns the driver
     * update result mirrored to Mongoose's {acknowledged, matchedCount, modifiedCount, ...} shape.
     */
    public Map<String, Object> markAllAsRead(Document user) {
        ObjectId userId = user.getObjectId("_id");
        UpdateResult result = mongo.getCollection(Collections.NOTIFICATIONS).updateMany(
                new Document("$or", Arrays.asList(
                        new Document("receiverId", userId),
                        new Document("adminReceiverId", new Document("$in", Arrays.asList(userId)))))
                        .append("readByReceiver", new Document("$nin", Arrays.asList(userId))),
                new Document("$addToSet", new Document("readByReceiver", userId)));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("acknowledged", result.wasAcknowledged());
        res.put("matchedCount", result.getMatchedCount());
        res.put("modifiedCount", result.getModifiedCount());
        res.put("upsertedId", result.getUpsertedId() == null ? null : result.getUpsertedId());
        res.put("upsertedCount", 0);
        return res;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listUser(Document user, Integer pageParam, Integer limitParam, String search) {
        int page = pageParam == null ? 1 : pageParam;
        int limit = limitParam == null ? 10 : limitParam;
        int skipIndex = (page - 1) * limit;
        ObjectId userId = user.getObjectId("_id");

        Date startDate = truthy(user.get("createdAt"))
                ? actorDate(user.get("createdAt")) : relativeDay(-1);
        Date endDate = relativeDay(1);

        List<Document> pipeline = Arrays.asList(
                new Document("$match", new Document("createdAt",
                        new Document("$gte", startDate).append("$lte", endDate))),
                new Document("$match", new Document("$or", Arrays.asList(
                        new Document("receiverId", userId),
                        new Document("adminReceiverId", new Document("$in", Arrays.asList(userId)))))),
                new Document("$addFields", new Document("isRead", new Document("$cond",
                        new Document("if", new Document("$in", Arrays.asList(userId,
                                new Document("$ifNull", Arrays.asList("$readByReceiver", List.of())))))
                                .append("then", true).append("else", false)))),
                new Document("$project", new Document("title", 1).append("message", 1)
                        .append("createdAt", 1).append("isRead", 1).append("data", 1)),
                new Document("$facet", new Document()
                        .append("list", Arrays.asList(
                                new Document("$sort", new Document("createdAt", -1)),
                                new Document("$skip", skipIndex),
                                new Document("$limit", limit)))
                        .append("count", Arrays.asList(new Document("$count", "total")))));

        List<Document> res = mongo.getCollection(Collections.NOTIFICATIONS).aggregate(pipeline).into(new ArrayList<>());
        List<Document> list = new ArrayList<>();
        long total = 0;
        if (!res.isEmpty()) {
            List<Document> l = (List<Document>) res.get(0).get("list");
            if (l != null) list = l;
            List<Document> count = (List<Document>) res.get(0).get("count");
            if (count != null && !count.isEmpty()) {
                Number t = count.get(0).get("total", Number.class);
                total = t == null ? 0 : t.longValue();
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total);
        return result;
    }

    public long countUser(Document user) {
        ObjectId userId = user.getObjectId("_id");
        Object rawStart = truthy(user.get("createdAt")) ? user.get("createdAt") : user.get("created_at");
        // Node new Date(undefined) is a Mongoose CastError, not a permission to scan all history.
        if (rawStart == null && !user.containsKey("created_at")) throw invalidActorDate();
        Date startDate = actorDate(rawStart);
        Date endDate = relativeDay(1);

        Document query = new Document("createdAt", new Document("$gte", startDate).append("$lte", endDate))
                .append("$and", Arrays.asList(
                        new Document("$or", Arrays.asList(
                                new Document("receiverId", userId),
                                new Document("adminReceiverId", new Document("$in", Arrays.asList(userId))))),
                        new Document("readByReceiver", new Document("$nin", Arrays.asList(userId)))));
        return mongo.getCollection(Collections.NOTIFICATIONS).countDocuments(query);
    }

    private Date relativeDay(int days) {
        // Node setDate(getDate()+/-1) uses calendar days, not 24 hours across DST.
        return Date.from(clock.instant().atZone(zone).toLocalDateTime().plusDays(days).atZone(zone).toInstant());
    }

    private Date actorDate(Object value) {
        if (value == null) return new Date(0); // explicit null -> Node new Date(null)
        if (value instanceof Date date) return new Date(date.getTime());
        if (value instanceof Number number) return new Date(number.longValue());
        if (value instanceof Boolean bool) return new Date(bool ? 1 : 0);
        if (value instanceof String text) {
            try { return Date.from(Instant.parse(text)); } catch (RuntimeException ignored) { }
            try { return Date.from(LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant()); }
            catch (RuntimeException ignored) { }
            try { return Date.from(LocalDateTime.parse(text).atZone(zone).toInstant()); }
            catch (RuntimeException ignored) { }
        }
        throw invalidActorDate();
    }

    private IllegalArgumentException invalidActorDate() {
        return new IllegalArgumentException("Cast to date failed for value \"Invalid Date\" (type Date) at path \"createdAt\" for model \"notifications\"");
    }

    private boolean truthy(Object value) {
        if (value == null || Boolean.FALSE.equals(value)) return false;
        if (value instanceof String text) return !text.isEmpty();
        return !(value instanceof Number number) || (number.doubleValue() != 0 && !Double.isNaN(number.doubleValue()));
    }
}
