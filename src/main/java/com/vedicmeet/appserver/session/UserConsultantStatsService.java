package com.vedicmeet.appserver.session;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Port of Node {@code utils/classes/user-consultant-stats-service.js} {@code recordConsultation}
 * and {@code refreshUserSegments} (production 554e0d9, babfc48 / 50ef736): the per user-consultant
 * relationship row (minutes, count, spend, tier) in {@code user_consultant_stats} plus the user's
 * monthly spend map and spend segments. The collections are shared with Node.
 *
 * <p>Idempotent: one atomic claim on {@code waitlist.isStatsRecorded} gates the whole recording,
 * and the claim is released if a later step throws so a retry can complete it.</p>
 */
@Service
public class UserConsultantStatsService {

    private static final Logger log = LoggerFactory.getLogger(UserConsultantStatsService.class);

    /** Node CONFIG. */
    public static final double MIN_MINUTES = 15;
    public static final int MOST_REPEAT_N = 5;
    public static final double POWER_AMOUNT = 1000;
    public static final double POTENTIAL_AMOUNT = 2000;

    private final MongoTemplate mongo;

    public UserConsultantStatsService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Result of a recording attempt; {@code skipped} carries the Node reason code. */
    public record Result(boolean ok, String skippedReason) {
        public boolean skipped() { return skippedReason != null; }
    }

    public Result recordConsultation(String consultationId, String userId, String consultantId,
                                     double durationMin, double amount, Date endedAt) {
        ObjectId consultId = oid(consultationId);
        ObjectId uId = oid(userId);
        ObjectId cId = oid(consultantId);
        Date ended = endedAt == null ? new Date() : endedAt;
        double minutes = round2(Math.max(0, finite(durationMin)));
        double spent = round2(Math.max(0, finite(amount)));

        if ((uId == null || cId == null) && consultId != null) {
            Document row = mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", consultId))
                    .projection(new Document("user_id", 1).append("consultant_id", 1)).first();
            if (row != null) {
                if (uId == null) uId = oid(row.get("user_id"));
                if (cId == null) cId = oid(row.get("consultant_id"));
            }
        }
        if (uId == null || cId == null) {
            log.warn("[UserConsultantStats] skipped: missing userId or consultantId");
            return new Result(false, "missing_ids");
        }

        // Idempotency guard on the waitlist (a single atomic claim; never read-then-write).
        boolean claimed = false;
        if (consultId != null) {
            Document claim = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(
                    new Document("_id", consultId).append("isStatsRecorded", new Document("$ne", true)),
                    new Document("$set", new Document("isStatsRecorded", true).append("statsRecordedAt", ended)));
            if (claim == null) {
                long already = mongo.getCollection(Collections.WAITLISTS).countDocuments(
                        new Document("_id", consultId).append("isStatsRecorded", true));
                if (already > 0) return new Result(false, "already_recorded");
            } else {
                claimed = true;
            }
        }

        try {
            mongo.getCollection(Collections.USER_CONSULTANT_STATS).updateOne(
                    new Document("userId", uId).append("consultantId", cId),
                    recordPipeline(minutes, spent, ended), new UpdateOptions().upsert(true));

            String key = monthKey(ended.toInstant(), 0);
            Document user = mongo.getCollection(Collections.USERS).findOneAndUpdate(
                    new Document("_id", uId),
                    new Document("$inc", new Document("spendByMonth." + key, spent)),
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER)
                            .projection(new Document("spendByMonth", 1)));
            if (user != null) writeSegments(uId, user.get("spendByMonth"), ended.toInstant());
            return new Result(true, null);
        } catch (RuntimeException failure) {
            // Release the claim so a retry can finish the recording.
            if (claimed) {
                mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", consultId),
                        new Document("$unset", new Document("isStatsRecorded", 1).append("statsRecordedAt", 1)));
            }
            log.error("[UserConsultantStats] recordConsultation failed", failure);
            throw failure;
        }
    }

    /** Node refreshUserSegments: recompute the segment flags from the user's spendByMonth map. */
    public void refreshUserSegments(String userId) {
        ObjectId uId = oid(userId);
        if (uId == null) return;
        Document user = mongo.getCollection(Collections.USERS).find(new Document("_id", uId))
                .projection(new Document("spendByMonth", 1)).first();
        if (user == null) return;
        writeSegments(uId, user.get("spendByMonth"), Instant.now());
    }

    private void writeSegments(ObjectId userId, Object spendByMonth, Instant now) {
        double[] windows = sumWindows(spendByMonth, now);
        mongo.getCollection(Collections.USERS).updateOne(new Document("_id", userId),
                new Document("$set", new Document("segments.spend3m", windows[0])
                        .append("segments.spend6m", windows[1])
                        .append("segments.isPower", windows[0] > POWER_AMOUNT)
                        .append("segments.isPotential", windows[1] > POTENTIAL_AMOUNT)
                        .append("segments.computedAt", new Date())));
    }

    /**
     * The atomic upsert pipeline of Node recordConsultation: totals and the tier computed in one
     * aggregation-pipeline update so concurrent sessions cannot lose an increment.
     */
    static List<Document> recordPipeline(double minutes, double spent, Date endedAt) {
        Document totals = new Document("totalMinutes", new Document("$round", List.of(
                        new Document("$add", List.of(new Document("$ifNull", List.of("$totalMinutes", 0)), minutes)), 2)))
                .append("consultationCount", new Document("$add",
                        List.of(new Document("$ifNull", List.of("$consultationCount", 0)), 1)))
                .append("totalSpent", new Document("$round", List.of(
                        new Document("$add", List.of(new Document("$ifNull", List.of("$totalSpent", 0)), spent)), 2)))
                .append("firstConsultAt", new Document("$ifNull", List.of("$firstConsultAt", endedAt)))
                .append("lastConsultAt", endedAt)
                .append("updatedAt", "$$NOW");
        return List.of(new Document("$set", totals), new Document("$set", new Document("tier", tierExpression())));
    }

    /** Tier: <=15 total minutes -> none; >=5 consultations -> most_repeat; >=2 -> repeat; else loyal. */
    static Document tierExpression() {
        return new Document("$switch", new Document("branches", List.of(
                new Document("case", new Document("$lte", List.of("$totalMinutes", MIN_MINUTES)))
                        .append("then", "none"),
                new Document("case", new Document("$gte", List.of("$consultationCount", MOST_REPEAT_N)))
                        .append("then", "most_repeat"),
                new Document("case", new Document("$gte", List.of("$consultationCount", 2)))
                        .append("then", "repeat")))
                .append("default", "loyal"));
    }

    /** Node monthKey: "YYYY-MM" in UTC, {@code monthsBack = 0} is the current month. */
    static String monthKey(Instant at, int monthsBack) {
        ZonedDateTime d = at.atZone(ZoneOffset.UTC).withDayOfMonth(1).minusMonths(monthsBack);
        return String.format("%04d-%02d", d.getYear(), d.getMonthValue());
    }

    /** Node sumWindows: {3-month, 6-month} spend, current month included. */
    static double[] sumWindows(Object spendByMonth, Instant now) {
        String since3 = monthKey(now, 2);
        String since6 = monthKey(now, 5);
        double spend3 = 0;
        double spend6 = 0;
        if (spendByMonth instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                double value = entry.getValue() instanceof Number n ? n.doubleValue() : 0;
                String key = String.valueOf(entry.getKey());
                if (key.compareTo(since6) >= 0) spend6 += value;
                if (key.compareTo(since3) >= 0) spend3 += value;
            }
        }
        return new double[]{round2(spend3), round2(spend6)};
    }

    private static double round2(double value) { return Math.round(value * 100.0) / 100.0; }

    private static double finite(double value) { return Double.isFinite(value) ? value : 0; }

    private static ObjectId oid(Object value) {
        if (value == null) return null;
        if (value instanceof ObjectId id) return id;
        String text = String.valueOf(value);
        return ObjectId.isValid(text) ? new ObjectId(text) : null;
    }
}
