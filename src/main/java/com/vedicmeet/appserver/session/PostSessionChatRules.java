package com.vedicmeet.appserver.session;

import org.bson.Document;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure port of the status half of Node {@code utils/classes/post-session-chat-service.js}
 * (production 554e0d9, babfc48 / 50ef736): which post-session chat tier a user/consultant pair is
 * in, who may send, how many messages and until when. No I/O: the caller supplies the completed
 * waitlist row and the {@code user_consultant_stats} row, so the tier maths is unit-testable.
 */
public final class PostSessionChatRules {

    /** One row of Node TIER_RULES. {@code windowHours == null} means "daily until IST midnight". */
    public record Rule(String label, List<String> whoCanSend, int consultantLimit, int userLimit,
                       Integer windowHours, boolean daily) {
        public int limit(boolean consultant) { return consultant ? consultantLimit : userLimit; }
    }

    public static final String TIER_NONE = "none";
    public static final String TIER_LOYAL = "loyal";
    public static final String TIER_REPEAT = "repeat";
    public static final String TIER_MOST_REPEAT = "most_repeat";
    public static final int QUERY_MESSAGE_LIMIT = 5;
    public static final String QUERY_TWO_LINE_REJECTION = "Query messages cannot exceed 2 lines";

    private static final ZoneOffset IST = ZoneOffset.ofHoursMinutes(5, 30);
    private static final ZoneId QUERY_ZONE = ZoneOffset.UTC; // Java convention (see CallSocketDispatcher)

    private static final Rule NONE = new Rule("New", List.of("cons"), 3, 0, 4, false);
    private static final Map<String, Rule> RULES = Map.of(
            TIER_NONE, NONE,
            TIER_LOYAL, new Rule("Loyal", List.of("cons", "user"), 5, 5, null, true),
            TIER_REPEAT, new Rule("Repeat", List.of("cons", "user"), 4, 4, 3, false),
            TIER_MOST_REPEAT, new Rule("Trusted", List.of("cons", "user"), 5, 5, 12, false));

    private PostSessionChatRules() {}

    public static Rule rule(String tier) { return RULES.getOrDefault(tier, NONE); }

    /** Node senderType is 'cons' | 'consultant' (consultant) or anything else (user). */
    public static boolean isConsultant(String senderType) {
        return "cons".equals(senderType) || "consultant".equals(senderType);
    }

    /** {@code YYYY-MM-DD} of {@code now} in IST (Node getTodayKeyIST). */
    public static String todayKeyIst(Instant now) {
        return now.atZone(IST).toLocalDate().toString();
    }

    /** Seconds from {@code now} to the next IST midnight (Node getSecondsUntilMidnightIST). */
    public static long secondsUntilMidnightIst(Instant now) {
        ZonedDateTime istNow = now.atZone(IST);
        Instant midnight = istNow.toLocalDate().plusDays(1).atStartOfDay(IST).toInstant();
        return Math.max(0L, (midnight.toEpochMilli() - now.toEpochMilli()) / 1000L);
    }

    /**
     * Node getSessionChatStatus. {@code stats} may be null (no relation row yet, tier 'none').
     * The returned map is the exact socket callback shape.
     */
    public static Map<String, Object> status(Document waitlist, Document stats, String senderType, Instant now) {
        if (waitlist == null) return map("time", -2L, "canSend", false, "reason", "Session not found");

        boolean consultant = isConsultant(senderType);
        String role = consultant ? "cons" : "user";

        if ("query".equals(waitlist.get("used_for"))) return queryStatus(waitlist, consultant, now);

        String tier = stats != null && stats.get("tier") instanceof String t && !t.isEmpty() ? t : TIER_NONE;
        Rule rule = rule(tier);

        if (!rule.whoCanSend().contains(role)) {
            return map("time", -2L, "tier", tier, "tierLabel", rule.label(), "canSend", false,
                    "reason", "Only consultant can send post-session messages in this tier",
                    "myMessagesRemaining", 0, "myMessageLimit", 0);
        }

        if (rule.daily()) {
            String today = todayKeyIst(now);
            Document daily = stats != null && stats.get("dailyChat") instanceof Document d
                    && today.equals(d.get("date")) ? d : new Document();
            long sent = whole(daily.get(consultant ? "consultantSent" : "userSent"));
            int limit = rule.limit(consultant);
            long remaining = Math.max(0, limit - sent);
            long seconds = secondsUntilMidnightIst(now);
            boolean canSend = remaining > 0 && seconds > 0;
            return map("time", seconds, "tier", tier, "tierLabel", rule.label(), "isDaily", true,
                    "canSend", canSend, "myMessagesRemaining", remaining, "myMessageLimit", limit,
                    "myMessagesSent", sent,
                    "reason", canSend ? null : (remaining <= 0 ? "Daily limit of 5 messages reached" : "Day ended"));
        }

        Date end = endTime(waitlist);
        if (end == null) {
            return map("time", -2L, "tier", tier, "tierLabel", rule.label(), "canSend", false,
                    "reason", "Invalid session end time");
        }
        int hours = rule.windowHours() == null ? 4 : rule.windowHours();
        long remainingSeconds = Math.floorDiv(end.getTime() + hours * 3_600_000L - now.toEpochMilli(), 1000L);
        int limit = rule.limit(consultant);
        if (remainingSeconds <= 0) {
            return map("time", -2L, "tier", tier, "tierLabel", rule.label(), "canSend", false,
                    "reason", rule.windowHours() + "-hour chat window has expired",
                    "myMessagesRemaining", 0, "myMessageLimit", limit);
        }

        long sent = sessionSent(waitlist, consultant, 3);
        long remaining = Math.max(0, limit - sent);
        boolean canSend = remaining > 0;
        return map("time", remainingSeconds, "tier", tier, "tierLabel", rule.label(), "isDaily", false,
                "windowHours", rule.windowHours(), "canSend", canSend, "myMessagesRemaining", remaining,
                "myMessageLimit", limit, "myMessagesSent", sent,
                "reason", canSend ? null : "Message limit of " + limit + " reached");
    }

    private static Map<String, Object> queryStatus(Document waitlist, boolean consultant, Instant now) {
        Date start = nestedDate(waitlist, "timeLap", "startTime");
        if (start != null) {
            ZonedDateTime current = now.atZone(QUERY_ZONE);
            ZonedDateTime started = start.toInstant().atZone(QUERY_ZONE);
            if (started.toLocalDate().equals(current.toLocalDate())) {
                long seconds = Math.floorDiv(current.toLocalDate().plusDays(1).atStartOfDay(QUERY_ZONE)
                        .toInstant().toEpochMilli() - now.toEpochMilli(), 1000L);
                Document session = waitlist.get("session_info") instanceof Document d ? d : new Document();
                Document queryChat = session.get("queryChat") instanceof Document d ? d : new Document();
                Document post = session.get("postSessionChat") instanceof Document d ? d : new Document();
                long sent = 0;
                if (consultant) {
                    if (queryChat.get("consultantSent") instanceof Number n) sent = n.longValue();
                    else if (post.get("consultantSent") instanceof Number n) sent = n.longValue();
                    else if (session.get("messageLimit") instanceof Number n)
                        sent = Math.max(0, QUERY_MESSAGE_LIMIT - n.longValue());
                } else {
                    if (queryChat.get("userSent") instanceof Number n) sent = n.longValue();
                    else if (post.get("userSent") instanceof Number n) sent = n.longValue();
                }
                long remaining = Math.max(0, QUERY_MESSAGE_LIMIT - sent);
                boolean canSend = remaining > 0 && seconds > 0;
                return map("time", seconds, "tier", "query", "isQuery", true, "canSend", canSend,
                        "myMessagesRemaining", remaining, "myMessageLimit", QUERY_MESSAGE_LIMIT,
                        "myMessagesSent", sent, "remainingMessages", remaining,
                        "messageLimit", QUERY_MESSAGE_LIMIT,
                        "reason", canSend ? null
                                : (remaining <= 0 ? "Message limit of 5 reached" : "Query day ended"));
            }
        }
        return map("time", -2L, "tier", "query", "isQuery", true, "canSend", false, "reason", "Query day ended");
    }

    /** Sent count for the session-based tiers (Node: postSessionChat counter, else legacy messageLimit). */
    static long sessionSent(Document waitlist, boolean consultant, int legacyLimit) {
        Document session = waitlist.get("session_info") instanceof Document d ? d : new Document();
        Document post = session.get("postSessionChat") instanceof Document d ? d : new Document();
        if (consultant) {
            if (post.get("consultantSent") instanceof Number n) return n.longValue();
            if (session.get("messageLimit") instanceof Number n) return Math.max(0, legacyLimit - n.longValue());
            return 0;
        }
        return whole(post.get("userSent"));
    }

    /** Number of lines a query message spans (JS {@code split('\n').length}). */
    public static int lineCount(String message) {
        return (message == null ? "" : message).split("\n", -1).length;
    }

    private static Date endTime(Document waitlist) {
        return nestedDate(waitlist, "timeLap", "endTime");
    }

    private static Date nestedDate(Document root, String key, String child) {
        return root.get(key) instanceof Document d && d.get(child) instanceof Date date ? date : null;
    }

    private static long whole(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static Map<String, Object> map(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i + 1 < values.length; i += 2) result.put(String.valueOf(values[i]), values[i + 1]);
        return result;
    }
}
