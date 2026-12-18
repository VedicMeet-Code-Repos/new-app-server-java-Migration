package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/** Node 5c7e44d call.js resolveConsultantChatControlConfig / evaluateConsultantChatControl / settlement arithmetic. */
class ConsultantChatControlTest {
    private static final long NOW = 1_800_000_000_000L;

    @Test
    void missingMasterUsesNodeDefaults() {
        var config = ConsultantChatControl.resolve(null);
        assertTrue(config.isActive());
        assertEquals(25, config.maximumTime());
        assertEquals(10, config.graceSeconds());
        assertEquals(0, config.applicableForFirstSeconds());
        assertEquals(0, config.maxConsultationCount());
    }

    @Test
    void configuredValuesAreCoercedAndClampedLikeNode() {
        Document master = master(new Document("isActive", false).append("maximumTime", -4)
                .append("graceSeconds", "12").append("applicableForFirstSeconds", "")
                .append("maxConsultationCount", 2.9));
        var config = ConsultantChatControl.resolve(master);
        assertFalse(config.isActive());
        assertEquals(1, config.maximumTime(), "Math.max(1, Number(-4) || 25) is 1");
        assertEquals(12, config.graceSeconds());
        assertEquals(0, config.applicableForFirstSeconds(), "blank means the whole call");
        assertEquals(2, config.maxConsultationCount(), "floored");
    }

    @Test
    void eligibleOnlyForProgressingPrivateCallInsideTheWindowAndCountCap() {
        Document master = master(new Document("applicableForFirstSeconds", 300).append("maxConsultationCount", 1));
        Document waitlist = waitlist("private_call", "progress", NOW - 100_000);
        assertTrue(ConsultantChatControl.evaluate(master, waitlist, 0, null, false, NOW).isEligible());
        assertFalse(ConsultantChatControl.evaluate(master, waitlist, 1, null, false, NOW).isEligible(),
                "the user already completed the allowed number of private consultations");
        assertFalse(ConsultantChatControl.evaluate(master, waitlist("private_call", "progress", NOW - 400_000),
                0, null, false, NOW).isEligible(), "outside applicableForFirstSeconds");
        assertFalse(ConsultantChatControl.evaluate(master, waitlist("session", "progress", NOW - 1_000),
                0, null, false, NOW).isEligible(), "only private_call");
        assertFalse(ConsultantChatControl.evaluate(master, waitlist("private_call", "completed", NOW - 1_000),
                0, null, false, NOW).isEligible(), "status must be progress unless validating a disconnect");
    }

    @Test
    void disconnectValidationGrantsFiveSecondSlackAndIgnoresStatus() {
        Document master = master(new Document("applicableForFirstSeconds", 300));
        Document late = waitlist("private_call", "completed", NOW - 304_000);
        assertTrue(ConsultantChatControl.evaluate(master, late, 0, null, true, NOW).isEligible());
        assertFalse(ConsultantChatControl.evaluate(master, waitlist("private_call", "progress", NOW - 306_000),
                0, null, true, NOW).isEligible());
    }

    @Test
    void explicitElapsedOverridesStartTimeAndInactiveMasterDisables() {
        Document master = master(new Document("applicableForFirstSeconds", 60));
        Document noStart = new Document("used_for", "private_call").append("status", "progress");
        assertTrue(ConsultantChatControl.evaluate(master, noStart, 0, 10.0, false, NOW).isEligible());
        assertEquals(10, ConsultantChatControl.evaluate(master, noStart, 0, 10.0, false, NOW).sessionElapsedSeconds());
        assertFalse(ConsultantChatControl.evaluate(master(new Document("isActive", false)),
                waitlist("private_call", "progress", NOW - 1_000), 0, null, false, NOW).isEligible());
    }

    @Test
    void ackShapeCarriesTheEvaluatedControlFields() {
        var map = ConsultantChatControl.evaluate(null, waitlist("private_call", "progress", NOW - 5_000), 3, null,
                false, NOW).toMap();
        assertEquals(java.util.List.of("isActive", "maximumTime", "graceSeconds", "applicableForFirstSeconds",
                "maxConsultationCount", "sessionElapsedSeconds", "completedPrivateConsultationsCount", "isEligible"),
                new java.util.ArrayList<>(map.keySet()));
        assertEquals(5L, map.get("sessionElapsedSeconds"));
        assertEquals(3L, map.get("completedPrivateConsultationsCount"));
    }

    @Test
    void noResponseSecondsFallsBackToMaximumPlusGraceAndIsAtLeastOne() {
        var config = ConsultantChatControl.resolve(null);
        assertEquals(35, ConsultantChatControl.resolveNoResponseSeconds(0, config));
        assertEquals(40, ConsultantChatControl.resolveNoResponseSeconds(40, config));
        assertEquals(1, ConsultantChatControl.resolveNoResponseSeconds(0.2, config));
    }

    @Test
    void durationSplitNeverBillsMoreThanTheCallLasted() {
        assertArrayEquals(new double[]{35, 25}, ConsultantChatControl.splitDuration(60, 35));
        assertArrayEquals(new double[]{20, 0}, ConsultantChatControl.splitDuration(20, 35));
        assertArrayEquals(new double[]{0, 60}, ConsultantChatControl.splitDuration(60, -5));
    }

    @Test
    void creditIsBaseDifferenceWithRateFallbackWhenSettlementsMatch() {
        assertEquals(5.83, ConsultantChatControl.creditAmount(10, 4.17, 35, new Document(), new Document()), 0.0001);
        Document waitlist = new Document("session_info", new Document("price", 6));
        assertEquals(3.5, ConsultantChatControl.creditAmount(0, 0, 35, waitlist, new Document()), 0.0001,
                "fallback unserved/60 * price when the settlements are identical");
        Document consultant = new Document("price", new Document("default", 12));
        assertEquals(7, ConsultantChatControl.creditAmount(0, 0, 35, new Document("session_info", new Document()), consultant), 0.0001);
        assertEquals(0, ConsultantChatControl.creditAmount(0, 0, 0, waitlist, consultant));
    }

    private static Document master(Document props) {
        return new Document("consultantOnGoingSessionControlChatProps", props);
    }

    private static Document waitlist(String usedFor, String status, long startMillis) {
        return new Document("used_for", usedFor).append("status", status)
                .append("timeLap", new Document("startTime", new Date(startMillis)));
    }
}
