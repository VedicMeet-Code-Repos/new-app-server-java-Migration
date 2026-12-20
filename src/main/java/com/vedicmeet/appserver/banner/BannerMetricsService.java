package com.vedicmeet.appserver.banner;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * Faithful port of the consultant home-banner metric helpers in Node banner.js
 * (CONSULTANT_BANNER_CONFIG, day range, waitlist pipelines, loadConsultantBannerMetrics,
 * buildConsultantBannerData + formatting helpers). Read-only (waitlists, stats,
 * seed_masters).
 */
@Service
public class BannerMetricsService {

    // CONSULTANT_BANNER_CONFIG
    private static final int GOAL_PERCENTAGE = 15;
    private static final int ONLINE_GOAL_HOURS = 24;
    private static final int CONVERSION_MIN_COMPLETIONS = 3;

    private final MongoTemplate mongo;

    public BannerMetricsService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** { dayStart: UTC 00:00:00.000, dayEnd: UTC 23:59:59.999 }. */
    private Date[] dayRange() {
        Calendar s = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        s.set(Calendar.HOUR_OF_DAY, 0); s.set(Calendar.MINUTE, 0); s.set(Calendar.SECOND, 0); s.set(Calendar.MILLISECOND, 0);
        Calendar e = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        e.set(Calendar.HOUR_OF_DAY, 23); e.set(Calendar.MINUTE, 59); e.set(Calendar.SECOND, 59); e.set(Calendar.MILLISECOND, 999);
        return new Date[]{s.getTime(), e.getTime()};
    }

    private Document todayFilter(String consultantIdStr, Date dayStart, Date dayEnd) {
        return new Document("consultant_id", consultantIdStr)
                .append("createdAt", new Document("$gte", dayStart).append("$lt", dayEnd));
    }

    private long aggregateCount(List<Document> pipeline) {
        List<Document> rows = mongo.getCollection(Collections.WAITLISTS)
                .aggregate(pipeline).into(new ArrayList<>());
        if (rows.isEmpty()) return 0;
        Number t = rows.get(0).get("total", Number.class);
        return t == null ? 0 : t.longValue();
    }

    private int percentOf(long numerator, long denominator) {
        if (denominator == 0) return 0;
        return (int) Math.round((numerator / (double) denominator) * 100);
    }

    private String formatOnlineDurationSeconds(long totalSeconds) {
        if (totalSeconds < 60) return totalSeconds + "s";
        if (totalSeconds < 3600) return oneDp(totalSeconds / 60.0) + "m";
        if (totalSeconds < 86400) return oneDp(totalSeconds / 3600.0) + "h";
        return oneDp(totalSeconds / 86400.0) + "d";
    }

    private String oneDp(double v) {
        return String.format("%.1f", v);
    }

    /** Parallel-in-Node reads done sequentially here (same queries, same results). */
    public Map<String, Object> loadConsultantBannerMetrics(String consultantIdStr, ObjectId userId) {
        Date[] range = dayRange();
        Date dayStart = range[0], dayEnd = range[1];
        Document today = todayFilter(consultantIdStr, dayStart, dayEnd);

        long totalAttempts = mongo.getCollection(Collections.WAITLISTS).countDocuments(today);

        // missed-by-consultant pipeline
        List<Object> actionByIn = new ArrayList<>();
        if (consultantIdStr != null) actionByIn.add(consultantIdStr);
        if (userId != null) actionByIn.add(userId);
        List<Document> missedPipeline = Arrays.asList(
                new Document("$match", new Document(today).append("logs", new Document("$elemMatch",
                        new Document("callStatus", "missed").append("actionBy", new Document("$in", actionByIn))))),
                new Document("$count", "total"));
        long missedCalls = aggregateCount(missedPipeline);

        // conversions: users whose 3rd completion today falls within the day
        int thirdIndex = CONVERSION_MIN_COMPLETIONS - 1;
        List<Document> convPipeline = Arrays.asList(
                new Document("$match", new Document(today).append("status", "completed")),
                new Document("$sort", new Document("user_id", 1).append("createdAt", 1)),
                new Document("$group", new Document("_id", "$user_id")
                        .append("completionDates", new Document("$push", "$createdAt"))),
                new Document("$match", new Document("$expr",
                        new Document("$gte", Arrays.asList(new Document("$size", "$completionDates"), CONVERSION_MIN_COMPLETIONS)))),
                new Document("$project", new Document("thirdCompletionAt",
                        new Document("$arrayElemAt", Arrays.asList("$completionDates", thirdIndex)))),
                new Document("$match", new Document("thirdCompletionAt",
                        new Document("$gte", dayStart).append("$lt", dayEnd))),
                new Document("$count", "total"));
        long conversions = aggregateCount(convPipeline);

        // online time from stats
        List<Document> onlineStats = mongo.getCollection(Collections.STATS)
                .find(new Document("userType", "cons").append("userID", userId).append("for", "app_online")
                        .append("updatedAt", new Document("$gte", dayStart).append("$lte", dayEnd)))
                .projection(new Document("totalTime", 1))
                .into(new ArrayList<>());
        long totalOnlineTime = 0;
        for (Document row : onlineStats) {
            Number tt = row.get("totalTime", Number.class);
            if (tt != null) totalOnlineTime += tt.longValue();
        }

        int progressMissed = percentOf(missedCalls, totalAttempts);
        int progressConv = percentOf(conversions, totalAttempts);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalAttempts", totalAttempts);
        m.put("missedCalls", missedCalls);
        m.put("conversions", conversions);
        m.put("totalOnlineTime", totalOnlineTime);
        m.put("progressMissed", progressMissed);
        m.put("progressConv", progressConv);
        m.put("missedGoalLabel", Math.max(0, progressMissed - GOAL_PERCENTAGE));
        m.put("conversionGoalLabel", Math.min(100, progressConv + GOAL_PERCENTAGE));
        m.put("onlineGoalHours", ONLINE_GOAL_HOURS);
        m.putAll(loadConsultantQueryMetrics(consultantIdStr, dayStart, dayEnd));
        return m;
    }

    /**
     * loadConsultantQueryMetrics (Node 554e0d9): quick-query counters for the "Daily Queries" card.
     *
     * <p>FAITHFUL(node-bug): the Node find() literal has two {@code $or} keys, so the second wins and
     * the first (today's dayKey / createdAt / updatedAt filter) is silently dropped. The counters are
     * therefore taken over every query the consultant was dispatched or accepted, not only today's.
     * Kept as Node serves it so Java and Node show the same numbers; the later conversion count does
     * keep its day filter.</p>
     */
    @SuppressWarnings("unchecked")
    Map<String, Object> loadConsultantQueryMetrics(String consId, Date dayStart, Date dayEnd) {
        String todayKey = java.time.Instant.now().toString().substring(0, 10);
        List<Document> queries = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("used_for", "query").append("$or", Arrays.asList(
                        new Document("consultant_id", consId),
                        new Document("logs.consultantId", consId))))
                .projection(new Document("consultant_id", 1).append("logs", 1).append("user_id", 1)
                        .append("session_info", 1).append("createdAt", 1))
                .into(new ArrayList<>());

        long queryGiven = 0, queryAccepted = 0, queryMissed = 0;
        double totalResponseSeconds = 0;
        long responseCount = 0;
        java.util.Set<String> acceptedUserIds = new java.util.LinkedHashSet<>();
        for (Document q : queries) {
            boolean acceptedByMe = consId.equals(String.valueOf(q.get("consultant_id")));
            List<Document> logs = documents(q.get("logs"));
            boolean dispatchedToMe = false, missedByMe = false;
            Document firstMessage = null;
            for (Document l : logs) {
                String status = l.get("callStatus") == null ? null : String.valueOf(l.get("callStatus"));
                boolean mine = consId.equals(String.valueOf(l.get("consultantId")));
                if ("query dispatched to consultant".equals(status) && mine) dispatchedToMe = true;
                if ("consultant missed/timed out".equals(status) && mine) missedByMe = true;
                if (firstMessage == null && "consultant first message sent".equals(status)) firstMessage = l;
            }
            if (dispatchedToMe || acceptedByMe) queryGiven++;
            if (acceptedByMe) {
                queryAccepted++;
                if (q.get("user_id") != null) acceptedUserIds.add(String.valueOf(q.get("user_id")));
                Object rt = firstMessage == null ? null : firstMessage.get("responseTimeSeconds");
                Object queryChat = q.get("session_info") instanceof Document si ? si.get("queryChat") : null;
                Object fallback = queryChat instanceof Document qc ? qc.get("firstMessageResponseTimeSeconds") : null;
                if (rt instanceof Number n) {
                    totalResponseSeconds += n.doubleValue();
                    responseCount++;
                } else if (fallback instanceof Number n && n.doubleValue() != 0) {
                    totalResponseSeconds += n.doubleValue();
                    responseCount++;
                }
            }
            if (missedByMe) queryMissed++;
        }

        long totalIncomingTried = Math.max(queryGiven, queryAccepted + queryMissed);

        // users who took a query with this consultant and then completed a private_call (today)
        long queryConversions = 0;
        if (!acceptedUserIds.isEmpty()) {
            queryConversions = mongo.getCollection(Collections.WAITLISTS).countDocuments(
                    new Document("used_for", "private_call").append("consultant_id", consId)
                            .append("user_id", new Document("$in", new ArrayList<>(acceptedUserIds)))
                            .append("status", "completed")
                            .append("$or", Arrays.asList(
                                    new Document("session_info.dayKey", todayKey),
                                    new Document("createdAt", new Document("$gte", dayStart).append("$lte", dayEnd)))));
        }

        String avg = "0s";
        if (responseCount > 0) {
            long avgSeconds = Math.round(totalResponseSeconds / responseCount);
            if (avgSeconds < 60) avg = avgSeconds + "s";
            else {
                long mins = avgSeconds / 60, secs = avgSeconds % 60;
                avg = secs > 0 ? mins + "m " + secs + "s" : mins + "m";
            }
        }
        long acceptanceRate = totalIncomingTried > 0
                ? Math.round(queryAccepted / (double) totalIncomingTried * 100) : 100;
        long conversionPct = queryAccepted > 0 ? Math.round(queryConversions / (double) queryAccepted * 100) : 0;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("queryGiven", queryGiven);
        out.put("queryAccepted", queryAccepted);
        out.put("queryMissed", queryMissed);
        out.put("totalIncomingTried", totalIncomingTried);
        out.put("queryConversions", queryConversions);
        out.put("conversionPct", conversionPct);
        out.put("avgResponseTimeFormatted", avg);
        out.put("queryAcceptanceRate", acceptanceRate);
        return out;
    }

    private static List<Document> documents(Object value) {
        List<Document> out = new ArrayList<>();
        if (value instanceof List<?> list) for (Object o : list) if (o instanceof Document d) out.add(d);
        return out;
    }

    private String todaySummaryFromConversionProgress(int progressConv) {
        int p = Math.min(100, Math.max(0, progressConv));
        if (p < 25) return "Very low conversions";
        if (p < 50) return "Keep improving conversions";
        if (p < 75) return "Good conversion progress";
        return "Excellent conversions today";
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> buildConsultantBannerData(Map<String, Object> metrics) {
        Document seed = mongo.getCollection(Collections.SEED_MASTERS)
                .find(new Document("for", "consultant_home_banner_data")).first();
        Document data = seed == null ? null : (Document) seed.get("data");

        int progressConv = ((Number) metrics.get("progressConv")).intValue();
        int progressMissed = ((Number) metrics.get("progressMissed")).intValue();

        Map<String, Object> missed = new LinkedHashMap<>();
        missed.put("id", "missed-opportunity");
        missed.put("title", "Missed\nOpportunity");
        missed.put("goal", "Today's Goal : " + metrics.get("missedGoalLabel") + "%");
        missed.put("progress", progressMissed);
        missed.put("content", data == null ? null : data.get("missed_opportunity"));
        missed.put("details", Arrays.asList(
                detail("Total Attempts", metrics.get("totalAttempts")),
                detail("Total Missed Calls", metrics.get("missedCalls"))));

        Map<String, Object> conv = new LinkedHashMap<>();
        conv.put("id", "today-conversions");
        conv.put("title", "Today's\nConversions");
        conv.put("goal", "Today's Goal : " + metrics.get("conversionGoalLabel") + "%");
        conv.put("progress", progressConv);
        conv.put("content", data == null ? null : data.get("today_conversions"));
        conv.put("details", Arrays.asList(
                detail("Total Attempts", metrics.get("totalAttempts")),
                detail("Total Conversions", metrics.get("conversions"))));

        Map<String, Object> online = new LinkedHashMap<>();
        online.put("id", "online-time");
        online.put("title", "Online\nTime");
        online.put("type", "show-text");
        online.put("goal", "Today's Goal : " + metrics.get("onlineGoalHours") + "Hours");
        online.put("progress", formatOnlineDurationSeconds(((Number) metrics.get("totalOnlineTime")).longValue()));
        online.put("content", data == null ? null : data.get("online_time"));

        Object queryContent = data == null ? null : data.get("query_performance");
        long given = num(metrics.get("queryGiven")), accepted = num(metrics.get("queryAccepted")),
                missedQ = num(metrics.get("queryMissed")), tried = num(metrics.get("totalIncomingTried")),
                conversions = num(metrics.get("queryConversions")), conversionPct = num(metrics.get("conversionPct"));
        Object avg = metrics.get("avgResponseTimeFormatted");
        Map<String, Object> queries = new LinkedHashMap<>();
        queries.put("id", "query-performance");
        queries.put("title", "Daily\nQueries");
        queries.put("goal", "Today's Goal : 100%");
        queries.put("progress", num(metrics.get("queryAcceptanceRate")));
        queries.put("content", jsTruthy(queryContent) ? queryContent
                : "Track your daily quick queries, acceptance rate, conversions to private calls, and average response time.");
        queries.put("details", Arrays.asList(
                detail("Query Given", given + " / " + tried),
                detail("Query Accepted", accepted + " / " + tried),
                detail("Query Missed", missedQ + " / " + tried),
                detail("Query Conversion", conversions + " (" + conversionPct + "%)"),
                detail("Query Response Time", jsTruthy(avg) ? avg : "0s")));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("todaySummary", todaySummaryFromConversionProgress(progressConv));
        out.put("bannerList", Arrays.asList(missed, conv, online, queries));
        return out;
    }

    private static long num(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
    }

    private static boolean jsTruthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0;
        return !String.valueOf(value).isEmpty();
    }

    private Map<String, Object> detail(String label, Object value) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("label", label);
        d.put("value", value);
        return d;
    }
}
