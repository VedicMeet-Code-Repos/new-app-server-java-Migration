package com.vedicmeet.appserver.offer;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only analytics for the offer module, mounted by Node at /v1/offers (offer.routes.js ->
 * couponV2Controller). Faithful port of utils/classes/coupon-v2.service.js analyticsCouponOffer /
 * analyticsConsultantCoupon and couponV2Controller.getConsultantCoupons.
 *
 * The summary / perCoupon / overall / couponBreakdown $group stages are byte-identical to
 * AdminSessionBreakdownService (session-breakdown.js) — verified field-by-field — but the offer module
 * differs in three faithful ways preserved here:
 *   1. analyticsCouponOffer adds a couponCode -> 'coupon.code' match filter (session-breakdown lacks it).
 *   2. analyticsConsultantCoupon double-wraps its payload under { data: {...} } (coupon-v2.service.js).
 *   3. the controller envelopes/messages differ (see OfferController).
 * Kept self-contained (not sharing admin's package-private builders) so the offer module stays a
 * faithful mirror of coupon-v2.service.js rather than of the admin session-breakdown copy.
 */
@Service
public class OfferAnalyticsService {

    private final MongoTemplate mongo;

    public OfferAnalyticsService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    // GET /v1/offers/analytics/coupon-offer (couponV2Controller.getAnalyticsCouponOffer)
    public Map<String, Object> analyticsCouponOffer(Map<String, String> query) {
        Map<String, String> q = query == null ? Map.of() : query;
        Document match = new Document("status", "completed");
        String consultantId = q.get("consultantId");
        // FAITHFUL(node-quirk): coupon-v2.controller.js assigns the raw string; native aggregate does NOT cast to ObjectId.
        if (truthy(consultantId) && ObjectId.isValid(consultantId)) {
            match.append("consultant_id", consultantId);
        }
        // FAITHFUL: coupon-v2.controller.js adds the coupon.code filter only when couponCode is truthy.
        if (truthy(q.get("couponCode"))) {
            match.append("coupon.code", q.get("couponCode"));
        }
        appendDateRange(match, q);

        int limit = qNumber(q, "limit", 10);
        int page = qNumber(q, "page", 0);

        // FAITHFUL: coupon-v2.service.js wraps both aggregations in try/catch -> {summary:{}, perCoupon:[]}.
        try {
            List<Document> summary = mongo.getCollection(Collections.WAITLISTS)
                    .aggregate(summaryPipeline(match)).into(new ArrayList<>());
            Document matchCoupon = new Document(match).append("coupon", new Document("$ne", null));
            List<Document> perCoupon = mongo.getCollection(Collections.WAITLISTS)
                    .aggregate(perCouponPipeline(matchCoupon, page, limit)).into(new ArrayList<>());
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("summary", summary.isEmpty() ? new LinkedHashMap<>() : summary.get(0)); // summary[0] || {}
            data.put("perCoupon", perCoupon);
            return data;
        } catch (RuntimeException error) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("summary", new LinkedHashMap<>());
            data.put("perCoupon", new ArrayList<>());
            return data;
        }
    }

    // GET /v1/offers/analytics/consultant-coupon (couponV2Controller.getAnalyticsConsultantCoupon)
    public Map<String, Object> analyticsConsultantCoupon(Map<String, String> query) {
        Map<String, String> q = query == null ? Map.of() : query;
        // FAITHFUL(node-quirk): consultant_id kept as the raw string (controller already validated ObjectId format).
        Document match = new Document("status", "completed").append("consultant_id", q.get("consultantId"));
        appendDateRange(match, q);

        List<Document> overall = mongo.getCollection(Collections.WAITLISTS)
                .aggregate(overallPipeline(match)).into(new ArrayList<>());
        Document matchCoupon = new Document(match).append("coupon", new Document("$ne", null));
        List<Document> couponBreakdown = mongo.getCollection(Collections.WAITLISTS)
                .aggregate(couponBreakdownPipeline(matchCoupon)).into(new ArrayList<>());
        List<Document> recent = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document(match).append("coupon", new Document("$ne", null)))
                .projection(new Document("user_id", 1).append("coupon", 1).append("onCompletion", 1)
                        .append("timeLap", 1).append("session_info", 1))
                .sort(new Document("timeLap.endTime", -1))
                .limit(10)
                .into(new ArrayList<>());

        List<Map<String, Object>> recentSessions = new ArrayList<>();
        for (Document s : recent) {
            Document oc = doc(s.get("onCompletion"));
            Document tl = doc(s.get("timeLap"));
            Document si = doc(s.get("session_info"));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.get("_id"));
            m.put("coupon", s.get("coupon"));
            // FAITHFUL: coupon-v2.service.js uses `|| 0`, so any falsy earned/revenue collapses to 0.
            m.put("earned", truthy(oc.get("consultantAmount")) ? oc.get("consultantAmount") : 0);
            m.put("revenue", truthy(oc.get("baseAmount")) ? oc.get("baseAmount") : 0);
            m.put("durationMins", round1(numberOr(oc.get("callDurationInSeconds"), 0) / 60.0));
            // FAITHFUL(node-quirk): endedAt/mode have no `|| fallback`; a missing value is JS undefined (dropped
            // by res.json); Java emits null instead.
            m.put("endedAt", tl.get("endTime"));
            m.put("mode", si.get("mode"));
            recentSessions.add(m);
        }

        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("overall", overall.isEmpty() ? new LinkedHashMap<>() : overall.get(0)); // overall[0] || {}
        inner.put("couponBreakdown", couponBreakdown);
        inner.put("recentSessions", recentSessions);
        // FAITHFUL(node-quirk): coupon-v2.service.js returns { data: {...} } — a second `data` nested under the
        // controller's own `data`, so the wire response is data.data.{overall,couponBreakdown,recentSessions}.
        Map<String, Object> wrapped = new LinkedHashMap<>();
        wrapped.put("data", inner);
        return wrapped;
    }

    // GET /v1/offers/consultant/coupons (couponV2Controller.getConsultantCoupons)
    public List<Document> consultantCoupons(String consultantId) {
        // FAITHFUL: coupon-v2.controller.js does new ObjectId(consultantId); a bad id throws -> controller 500 catch.
        ObjectId id = new ObjectId(consultantId);
        return mongo.getCollection(Collections.V2_COUPONS)
                .find(new Document("consultantId", id).append("type", "CONSULTANT"))
                .into(new ArrayList<>());
    }

    // ── Aggregation pipeline builders (package-private for shape tests) ───
    List<Document> summaryPipeline(Document match) {
        return List.of(
                new Document("$match", match),
                new Document("$group", new Document("_id", null)
                        .append("totalSessions", sum(1))
                        .append("sessionsWithCoupon", sum(cond(ne("$coupon", null), 1, 0)))
                        .append("sessionsWithOffer", sum(cond(eq("$coupon.type", "OFFERS"), 1, 0)))
                        .append("totalRevenue", sum(ifNull("$onCompletion.baseAmount", 0)))
                        .append("totalConsultantEarned", sum(ifNull("$onCompletion.consultantAmount", 0)))
                        .append("totalPlatformFee", sum(ifNull("$onCompletion.platformAmount", 0)))
                        .append("totalExtensionAmount", sum(ifNull("$onCompletion.extraDurationAmount", 0)))
                        .append("avgDurationSecs", new Document("$avg", ifNull("$onCompletion.callDurationInSeconds", 0)))));
    }

    List<Document> perCouponPipeline(Document matchCoupon, int page, int limit) {
        return List.of(
                new Document("$match", matchCoupon),
                new Document("$group", new Document("_id", "$coupon.couponCode")
                        .append("type", first("$coupon.type"))
                        .append("title", first("$coupon.title"))
                        .append("discount", first("$coupon.couponDiscount"))
                        .append("usageCount", sum(1))
                        .append("totalRevenue", sum(ifNull("$onCompletion.baseAmount", 0)))
                        .append("consultantEarned", sum(ifNull("$onCompletion.consultantAmount", 0)))
                        .append("avgDurSecs", new Document("$avg", ifNull("$onCompletion.callDurationInSeconds", 0)))),
                new Document("$sort", new Document("usageCount", -1)),
                new Document("$skip", page * limit),
                new Document("$limit", limit));
    }

    List<Document> overallPipeline(Document match) {
        return List.of(
                new Document("$match", match),
                new Document("$group", new Document("_id", null)
                        .append("totalSessions", sum(1))
                        .append("withCoupon", sum(cond(ne("$coupon", null), 1, 0)))
                        .append("withOffer", sum(cond(eq("$coupon.type", "OFFERS"), 1, 0)))
                        .append("totalEarned", sum(ifNull("$onCompletion.consultantAmount", 0)))
                        .append("totalRevenue", sum(ifNull("$onCompletion.baseAmount", 0)))
                        .append("totalExtensionRevenue", sum(ifNull("$onCompletion.extraDurationAmount", 0)))
                        .append("avgDurMins", new Document("$avg", divide(ifNull("$onCompletion.callDurationInSeconds", 0), 60)))));
    }

    List<Document> couponBreakdownPipeline(Document matchCoupon) {
        return List.of(
                new Document("$match", matchCoupon),
                new Document("$group", new Document("_id", "$coupon.couponCode")
                        .append("type", first("$coupon.type"))
                        .append("title", first("$coupon.title"))
                        .append("discount", first("$coupon.couponDiscount"))
                        .append("usageCount", sum(1))
                        .append("earned", sum(ifNull("$onCompletion.consultantAmount", 0)))
                        .append("revenue", sum(ifNull("$onCompletion.baseAmount", 0)))
                        .append("avgDurMins", new Document("$avg", divide(ifNull("$onCompletion.callDurationInSeconds", 0), 60)))),
                new Document("$sort", new Document("usageCount", -1)),
                new Document("$limit", 20));
    }

    private void appendDateRange(Document match, Map<String, String> q) {
        String from = q.get("from");
        String to = q.get("to");
        // FAITHFUL: coupon-v2.controller.js builds timeLap.endTime only when from or to is present.
        if (truthy(from) || truthy(to)) {
            Document range = new Document();
            if (truthy(from)) range.append("$gte", jsDate(from));
            if (truthy(to)) range.append("$lte", jsDate(to));
            match.append("timeLap.endTime", range);
        }
    }

    private static Document sum(Object expr) { return new Document("$sum", expr); }

    private static Document first(Object expr) { return new Document("$first", expr); }

    private static Document cond(Object ifExpr, Object thenVal, Object elseVal) {
        return new Document("$cond", Arrays.asList(ifExpr, thenVal, elseVal));
    }

    private static Document ne(Object a, Object b) { return new Document("$ne", Arrays.asList(a, b)); }

    private static Document eq(Object a, Object b) { return new Document("$eq", Arrays.asList(a, b)); }

    private static Document ifNull(Object a, Object b) { return new Document("$ifNull", Arrays.asList(a, b)); }

    private static Document divide(Object a, Object b) { return new Document("$divide", Arrays.asList(a, b)); }

    private static Document doc(Object value) {
        return value instanceof Document d ? d : new Document();
    }

    private static double numberOr(Object value, double fallback) {
        return truthy(value) ? number(value) : fallback;
    }

    private static int qNumber(Map<String, String> q, String key, int fallback) {
        if (q == null || !q.containsKey(key)) return fallback; // destructuring default applies only when undefined
        String v = q.get(key);
        if (v == null || v.isEmpty()) return v == null ? fallback : 0; // Number('') === 0
        try {
            return (int) Double.parseDouble(v.trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0.0 && !Double.isNaN(n.doubleValue());
        return !String.valueOf(value).isEmpty();
    }

    private static String value(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        return Double.parseDouble(value(value));
    }

    private static Date jsDate(Object value) {
        if (value instanceof Date d) return d;
        if (value instanceof Number n) return new Date(n.longValue());
        String text = value(value);
        try {
            return Date.from(Instant.parse(text));
        } catch (DateTimeParseException ignored) {
            try {
                return Date.from(Instant.parse(text + "T00:00:00Z"));
            } catch (DateTimeParseException ignoredAgain) {
                return new Date(0);
            }
        }
    }

    private static double round1(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return value;
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }
}
