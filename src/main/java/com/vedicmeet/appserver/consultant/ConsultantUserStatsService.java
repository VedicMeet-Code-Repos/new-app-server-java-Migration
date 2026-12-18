package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of Node {@code GET /cons/session/user_stats} (rest-apis/modules/consultant/session.js:529,
 * production 554e0d9): the consultant's per-user relationship list from {@code user_consultant_stats}
 * (tier, minutes, spend, last session) plus a summary card. Read-only.
 */
@Service
public class ConsultantUserStatsService {

    private final MongoTemplate mongo;

    public ConsultantUserStatsService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Node request query, with JS-compatible lenient parsing done by {@link #parse}. */
    public record Query(String timeframe, String tier, String sortBy, String sortOrder,
                        String page, String limit, String search) {}

    @SuppressWarnings("unchecked")
    public Map<String, Object> userStats(ObjectId consultantId, Query q, Instant now) {
        int page = (int) Math.max(1, orDefault(parse(q.page()), 1));
        int limit = (int) Math.min(100, Math.max(1, orDefault(parse(q.limit()), 20)));
        int skip = (page - 1) * limit;
        int direction = parse(q.sortOrder()) != null && parse(q.sortOrder()) == 1 ? 1 : -1;

        Document match = matchStage(consultantId, q.timeframe(), q.tier(), now);
        List<Document> pipeline = dataPipeline(match, sortStage(q.sortBy(), direction), skip, limit, q.search());

        List<Document> facetRows = mongo.getCollection(Collections.USER_CONSULTANT_STATS)
                .aggregate(pipeline).into(new ArrayList<>());
        Document summaryRow = mongo.getCollection(Collections.USER_CONSULTANT_STATS)
                .aggregate(summaryPipeline(consultantId)).first();

        Document facet = facetRows.isEmpty() ? new Document() : facetRows.get(0);
        List<Document> counts = facet.get("totalCount") instanceof List<?> l ? (List<Document>) l : List.of();
        long total = counts.isEmpty() ? 0 : number(counts.get(0).get("count")).longValue();
        List<Document> list = facet.get("data") instanceof List<?> l ? (List<Document>) l : List.of();

        Document s = summaryRow == null ? new Document() : summaryRow;
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalUsers", number(s.get("totalUsers")).longValue());
        summary.put("totalSessions", number(s.get("totalSessions")).longValue());
        summary.put("totalEarned", round2(number(s.get("totalEarned")).doubleValue()));
        summary.put("totalMinutes", round2(number(s.get("totalMinutes")).doubleValue()));
        summary.put("trusted", number(s.get("trusted")).longValue());
        summary.put("repeat", number(s.get("repeat")).longValue());
        summary.put("loyal", number(s.get("loyal")).longValue());
        summary.put("newUsers", number(s.get("newUsers")).longValue());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("summary", summary);
        data.put("list", list);
        data.put("total", total);
        data.put("page", page);
        data.put("limit", limit);
        data.put("totalPages", Math.max(1L, (total + limit - 1) / limit));
        return data;
    }

    /** Node match: consultant, optional last-consult window, optional tier. */
    static Document matchStage(ObjectId consultantId, String timeframe, String tier, Instant now) {
        Document match = new Document("consultantId", consultantId);
        Integer days = switch (timeframe == null ? "" : timeframe) {
            case "7d", "7_days", "7" -> 7;
            case "15d", "15_days", "15" -> 15;
            case "30d", "30_days", "30", "1m" -> 30;
            case "3m", "3_months", "90d" -> 90;
            default -> null;
        };
        if (days != null) {
            match.append("lastConsultAt", new Document("$gte", Date.from(now.minus(days, ChronoUnit.DAYS))));
        }
        String tierLower = tier == null ? "" : tier.toLowerCase().trim();
        switch (tierLower) {
            case "new" -> match.append("tier", "none");
            case "loyal" -> match.append("tier", "loyal");
            case "repeat" -> match.append("tier", "repeat");
            case "trusted", "most_repeat" -> match.append("tier", "most_repeat");
            default -> { }
        }
        return match;
    }

    static Document sortStage(String sortBy, int direction) {
        String by = sortBy == null ? "recent" : sortBy;
        return switch (by) {
            case "earned", "spent", "totalSpent" -> new Document("totalSpent", direction);
            case "time", "totalMinutes", "duration" -> new Document("totalMinutes", direction);
            case "consultations", "count", "consultationCount" -> new Document("consultationCount", direction);
            case "recent", "lastConsultAt" -> new Document("lastConsultAt", direction);
            default -> new Document("lastConsultAt", -1);
        };
    }

    static List<Document> dataPipeline(Document match, Document sort, int skip, int limit, String search) {
        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", match));
        pipeline.add(new Document("$lookup", new Document("from", Collections.USERS)
                .append("localField", "userId").append("foreignField", "_id").append("as", "user")));
        pipeline.add(new Document("$unwind", new Document("path", "$user").append("preserveNullAndEmptyArrays", true)));
        if (search != null && !search.isBlank()) {
            // Node feeds the raw text to RegExp (a stray "+" throws there); escape it so any text is a literal.
            Document regex = new Document("$regex", escapeRegex(search.trim())).append("$options", "i");
            pipeline.add(new Document("$match", new Document("$or", List.of(
                    new Document("user.name", regex), new Document("user.details.phone", regex)))));
        }
        Document lastSession = new Document("$lookup", new Document("from", Collections.WAITLISTS)
                .append("let", new Document("uStr", new Document("$toString", "$userId"))
                        .append("cStr", new Document("$toString", "$consultantId")))
                .append("pipeline", List.of(
                        new Document("$match", new Document("$expr", new Document("$and", List.of(
                                new Document("$eq", List.of("$user_id", "$$uStr")),
                                new Document("$eq", List.of("$consultant_id", "$$cStr")))))),
                        new Document("$sort", new Document("createdAt", -1)),
                        new Document("$limit", 1),
                        new Document("$project", new Document("_id", 1).append("threadId", 1).append("status", 1)
                                .append("canConsultantAccessHistory", "$session_info.canConsultantAccessHistory")
                                .append("callNowBlockReason", 1))))
                .append("as", "lastSession"));
        Document project = new Document("_id", 1).append("userId", 1).append("consultantId", 1)
                .append("totalMinutes", 1).append("consultationCount", 1).append("totalSpent", 1)
                .append("firstConsultAt", 1).append("lastConsultAt", 1).append("tier", 1).append("updatedAt", 1)
                .append("userName", ifNull("$user.name", "User"))
                .append("userImage", ifNull("$user.image", ""))
                .append("userPhone", ifNull("$user.details.phone", ""))
                .append("isPower", ifNull("$user.segments.isPower", false))
                .append("isPotential", ifNull("$user.segments.isPotential", false))
                .append("spend3m", ifNull("$user.segments.spend3m", 0))
                .append("spend6m", ifNull("$user.segments.spend6m", 0))
                .append("lastWaitlistId", "$lastSession._id")
                .append("threadId", "$lastSession.threadId")
                .append("lastStatus", "$lastSession.status")
                .append("canConsultantAccessHistory", ifNull("$lastSession.canConsultantAccessHistory", true))
                .append("callNowBlockReason", "$lastSession.callNowBlockReason");
        pipeline.add(new Document("$facet", new Document("totalCount", List.of(new Document("$count", "count")))
                .append("data", List.of(
                        new Document("$sort", sort), new Document("$skip", skip), new Document("$limit", limit),
                        lastSession,
                        new Document("$unwind", new Document("path", "$lastSession")
                                .append("preserveNullAndEmptyArrays", true)),
                        new Document("$project", project)))));
        return pipeline;
    }

    static List<Document> summaryPipeline(ObjectId consultantId) {
        Document group = new Document("_id", null)
                .append("totalUsers", new Document("$sum", 1))
                .append("totalSessions", new Document("$sum", "$consultationCount"))
                .append("totalEarned", new Document("$sum", "$totalSpent"))
                .append("totalMinutes", new Document("$sum", "$totalMinutes"))
                .append("trusted", tierCount("most_repeat"))
                .append("repeat", tierCount("repeat"))
                .append("loyal", tierCount("loyal"))
                .append("newUsers", tierCount("none"));
        return List.of(new Document("$match", new Document("consultantId", consultantId)),
                new Document("$group", group));
    }

    private static Document tierCount(String tier) {
        return new Document("$sum", new Document("$cond", List.of(new Document("$eq", List.of("$tier", tier)), 1, 0)));
    }

    private static Document ifNull(String path, Object fallback) {
        return new Document("$ifNull", java.util.Arrays.asList(path, fallback));
    }

    static String escapeRegex(String text) {
        return text.replaceAll("[\\\\^$.|?*+()\\[\\]{}/-]", "\\\\$0");
    }

    /** JS {@code parseInt(value, 10)}: the leading integer, or null for NaN. */
    static Long parse(String value) {
        if (value == null) return null;
        Matcher m = Pattern.compile("^\\s*([+-]?\\d+)").matcher(value);
        if (!m.find()) return null;
        try { return Long.parseLong(m.group(1)); } catch (NumberFormatException tooBig) { return null; }
    }

    /** JS {@code parseInt(x) || fallback}: NaN and 0 both fall back. */
    private static long orDefault(Long parsed, long fallback) {
        return parsed == null || parsed == 0 ? fallback : parsed;
    }

    private static Number number(Object value) { return value instanceof Number n ? n : 0; }

    private static double round2(double value) { return Math.round(value * 100.0) / 100.0; }
}
