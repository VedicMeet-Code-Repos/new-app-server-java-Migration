package com.vedicmeet.appserver.session;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Node post-session-chat-service.js getSessionChatStatus (production 554e0d9). */
class PostSessionChatRulesTest {

    // 2026-12-18T10:00:00Z = 15:30 IST
    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");

    private static Document completed(Instant end) {
        return new Document("used_for", "private_call").append("status", "completed")
                .append("timeLap", new Document("endTime", Date.from(end)));
    }

    private static Document stats(String tier) {
        return new Document("tier", tier);
    }

    @Test
    void missingWaitlistIsSessionNotFound() {
        Map<String, Object> s = PostSessionChatRules.status(null, null, "cons", NOW);
        assertEquals(-2L, s.get("time"));
        assertEquals(false, s.get("canSend"));
        assertEquals("Session not found", s.get("reason"));
    }

    @Test
    void newTierLetsOnlyTheConsultantSendThreeInFourHours() {
        Document w = completed(NOW.minusSeconds(3600)).append("session_info",
                new Document("postSessionChat", new Document("consultantSent", 1)));
        Map<String, Object> cons = PostSessionChatRules.status(w, null, "cons", NOW);
        assertEquals(true, cons.get("canSend"));
        assertEquals("none", cons.get("tier"));
        assertEquals("New", cons.get("tierLabel"));
        assertEquals(3L * 3600, cons.get("time"));
        assertEquals(4, cons.get("windowHours"));
        assertEquals(false, cons.get("isDaily"));
        assertEquals(2L, cons.get("myMessagesRemaining"));
        assertEquals(3, cons.get("myMessageLimit"));
        assertEquals(1L, cons.get("myMessagesSent"));
        assertNull(cons.get("reason"));

        Map<String, Object> user = PostSessionChatRules.status(w, null, "user", NOW);
        assertEquals(false, user.get("canSend"));
        assertEquals(-2L, user.get("time"));
        assertEquals("Only consultant can send post-session messages in this tier", user.get("reason"));
        assertEquals(0, user.get("myMessagesRemaining"));
        assertEquals(0, user.get("myMessageLimit"));
    }

    @Test
    void legacyMessageLimitDerivesTheConsultantCountWhenTheNewCounterIsAbsent() {
        Document w = completed(NOW.minusSeconds(60)).append("session_info", new Document("messageLimit", 1));
        Map<String, Object> s = PostSessionChatRules.status(w, null, "cons", NOW);
        assertEquals(2L, s.get("myMessagesSent")); // 3 - 1
        assertEquals(1L, s.get("myMessagesRemaining"));
    }

    @Test
    void limitReachedKeepsTheWindowButBlocksSending() {
        Document w = completed(NOW.minusSeconds(60)).append("session_info",
                new Document("postSessionChat", new Document("consultantSent", 3)));
        Map<String, Object> s = PostSessionChatRules.status(w, null, "cons", NOW);
        assertEquals(false, s.get("canSend"));
        assertEquals("Message limit of 3 reached", s.get("reason"));
        assertTrue((Long) s.get("time") > 0);
    }

    @Test
    void windowExpiresPerTier() {
        Document fiveHoursAgo = completed(NOW.minusSeconds(5 * 3600));
        assertEquals("4-hour chat window has expired",
                PostSessionChatRules.status(fiveHoursAgo, null, "cons", NOW).get("reason"));
        // repeat = 3 h, trusted = 12 h
        assertEquals("3-hour chat window has expired",
                PostSessionChatRules.status(fiveHoursAgo, stats("repeat"), "user", NOW).get("reason"));
        Map<String, Object> trusted = PostSessionChatRules.status(fiveHoursAgo, stats("most_repeat"), "user", NOW);
        assertEquals(true, trusted.get("canSend"));
        assertEquals("Trusted", trusted.get("tierLabel"));
        assertEquals(12, trusted.get("windowHours"));
        assertEquals(7L * 3600, trusted.get("time"));
        assertEquals(5, trusted.get("myMessageLimit"));
    }

    @Test
    void repeatTierGivesBothSidesFourMessages() {
        Document w = completed(NOW.minusSeconds(600)).append("session_info", new Document("postSessionChat",
                new Document("consultantSent", 4).append("userSent", 1)));
        Map<String, Object> cons = PostSessionChatRules.status(w, stats("repeat"), "consultant", NOW);
        assertEquals(false, cons.get("canSend"));
        assertEquals("Message limit of 4 reached", cons.get("reason"));
        Map<String, Object> user = PostSessionChatRules.status(w, stats("repeat"), "user", NOW);
        assertEquals(true, user.get("canSend"));
        assertEquals(3L, user.get("myMessagesRemaining"));
        assertEquals(4, user.get("myMessageLimit"));
    }

    @Test
    void invalidEndTimeCannotSend() {
        Document w = new Document("used_for", "private_call").append("status", "completed");
        Map<String, Object> s = PostSessionChatRules.status(w, null, "cons", NOW);
        assertEquals("Invalid session end time", s.get("reason"));
        assertEquals(false, s.get("canSend"));
    }

    @Test
    void loyalTierIsDailyUntilIstMidnight() {
        Document w = completed(NOW.minusSeconds(3 * 86400));
        Document daily = stats("loyal").append("dailyChat", new Document("date", "2026-12-18")
                .append("consultantSent", 2).append("userSent", 5));
        Map<String, Object> cons = PostSessionChatRules.status(w, daily, "cons", NOW);
        assertEquals(true, cons.get("isDaily"));
        assertEquals(true, cons.get("canSend"));
        assertEquals(3L, cons.get("myMessagesRemaining"));
        // 15:30 IST -> 8.5 h to midnight
        assertEquals(8L * 3600 + 1800, cons.get("time"));
        Map<String, Object> user = PostSessionChatRules.status(w, daily, "user", NOW);
        assertEquals(false, user.get("canSend"));
        assertEquals("Daily limit of 5 messages reached", user.get("reason"));
    }

    @Test
    void loyalCounterFromAnotherDayCountsAsZero() {
        Document w = completed(NOW.minusSeconds(86400));
        Document old = stats("loyal").append("dailyChat", new Document("date", "2026-12-17")
                .append("consultantSent", 5).append("userSent", 5));
        Map<String, Object> s = PostSessionChatRules.status(w, old, "user", NOW);
        assertEquals(true, s.get("canSend"));
        assertEquals(0L, s.get("myMessagesSent"));
        assertEquals(5L, s.get("myMessagesRemaining"));
    }

    @Test
    void istDayKeyRollsOverAtIstMidnightNotUtc() {
        // IST midnight is 18:30 UTC.
        assertEquals("2026-12-17", PostSessionChatRules.todayKeyIst(Instant.parse("2026-12-17T18:29:59Z")));
        assertEquals("2026-12-18", PostSessionChatRules.todayKeyIst(Instant.parse("2026-12-17T18:30:00Z")));
        assertEquals(1L, PostSessionChatRules.secondsUntilMidnightIst(Instant.parse("2026-12-18T18:29:59Z")));
    }

    @Test
    void queryChatAllowsFiveEachWayTodayOnly() {
        Document q = new Document("used_for", "query").append("status", "completed")
                .append("timeLap", new Document("startTime", Date.from(Instant.parse("2026-12-18T01:00:00Z"))))
                .append("session_info", new Document("queryChat", new Document("consultantSent", 2).append("userSent", 5)));
        Map<String, Object> cons = PostSessionChatRules.status(q, null, "cons", NOW);
        assertEquals("query", cons.get("tier"));
        assertEquals(true, cons.get("isQuery"));
        assertEquals(true, cons.get("canSend"));
        assertEquals(3L, cons.get("myMessagesRemaining"));
        assertEquals(3L, cons.get("remainingMessages"));
        assertEquals(5, cons.get("messageLimit"));
        assertEquals(14L * 3600, cons.get("time")); // to 00:00 UTC
        Map<String, Object> user = PostSessionChatRules.status(q, null, "user", NOW);
        assertEquals(false, user.get("canSend"));
        assertEquals("Message limit of 5 reached", user.get("reason"));

        Document yesterday = new Document(q).append("timeLap",
                new Document("startTime", Date.from(Instant.parse("2026-12-17T10:00:00Z"))));
        Map<String, Object> ended = PostSessionChatRules.status(yesterday, null, "cons", NOW);
        assertEquals(-2L, ended.get("time"));
        assertEquals("Query day ended", ended.get("reason"));
        assertEquals(true, ended.get("isQuery"));
    }

    @Test
    void queryConsultantCountFallsBackToPostSessionThenLegacyLimit() {
        Document base = new Document("used_for", "query").append("status", "completed")
                .append("timeLap", new Document("startTime", Date.from(Instant.parse("2026-12-18T01:00:00Z"))));
        Document post = new Document(base).append("session_info",
                new Document("postSessionChat", new Document("consultantSent", 4)));
        assertEquals(4L, PostSessionChatRules.status(post, null, "cons", NOW).get("myMessagesSent"));
        Document legacy = new Document(base).append("session_info", new Document("messageLimit", 3));
        assertEquals(2L, PostSessionChatRules.status(legacy, null, "cons", NOW).get("myMessagesSent"));
    }

    @Test
    void queryUserLineLimitCountsJsSplit() {
        assertEquals(1, PostSessionChatRules.lineCount("one"));
        assertEquals(2, PostSessionChatRules.lineCount("a\nb"));
        assertEquals(3, PostSessionChatRules.lineCount("a\nb\n"));
        assertEquals(1, PostSessionChatRules.lineCount(null));
    }
}
