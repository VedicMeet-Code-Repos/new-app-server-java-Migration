package com.vedicmeet.appserver.remedystudio;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins Node RemedyStudioService.computeCommission (remedy-studio.js:88-141). */
class RemedyCommissionTest {
    private static void num(double expected, Object actual) {
        assertEquals(expected, ((Number) actual).doubleValue(), 1e-9);
    }

    private static Document consultant(Object share, Object refer) {
        Document price = new Document();
        if (share != null) price.append("remedyPlatformShare", share);
        if (refer != null) price.append("remedyPlatformReferShare", refer);
        return new Document("price", price);
    }

    @Test
    void selfModeGivesReferrerTheirShareAndHoldsMoney() {
        Document s = RemedyCommission.compute(1000, consultant(40, null), null, "SELF");
        num(1000, s.get("price"));
        num(40, s.get("referrerSharePercent"));
        num(400, s.get("referrerAmount"));
        num(1000, s.get("remainingBase"));
        num(0, s.get("performerAmount"));
        num(600, s.get("platformAmount"));
        assertTrue((Boolean) s.get("held"));
        assertFalse((Boolean) s.get("settled"));
        assertNull(s.get("settledAt"));
    }

    @Test
    void selfModeDefaultsToThirtyPercentWhenShareMissing() {
        Document s = RemedyCommission.compute(500, consultant(null, null), null, "SELF");
        num(30, s.get("referrerSharePercent"));
        num(150, s.get("referrerAmount"));
    }

    @Test
    void otherModePaysReferralThenPerformerFromRemainder() {
        Document s = RemedyCommission.compute(1000, consultant(30, 10), consultant(30, null), "OTHER");
        num(10, s.get("referrerSharePercent"));
        num(100, s.get("referrerAmount"));
        num(900, s.get("remainingBase"));
        num(30, s.get("performerSharePercent"));
        num(270, s.get("performerAmount"));
        num(630, s.get("platformAmount"));
    }

    @Test
    void otherModeRoundsToTwoDecimals() {
        Document s = RemedyCommission.compute(333.33, consultant(30, 10), consultant(33, null), "OTHER");
        num(33.33, s.get("referrerAmount"));
        num(300, s.get("remainingBase"));
        num(99, s.get("performerAmount"));
        num(201, s.get("platformAmount"));
    }

    @Test
    void sharesAreClampedToZeroToHundred() {
        Document high = RemedyCommission.compute(100, consultant(250, null), null, "SELF");
        num(100, high.get("referrerSharePercent"));
        num(100, high.get("referrerAmount"));
        Document low = RemedyCommission.compute(100, consultant(-5, null), null, "SELF");
        num(0, low.get("referrerSharePercent"));
        num(0, low.get("referrerAmount"));
    }

    @Test
    void noneModeAndZeroPriceGoEntirelyToPlatform() {
        Document none = RemedyCommission.compute(250, consultant(30, 10), null, "NONE");
        num(250, none.get("platformAmount"));
        num(0, none.get("referrerAmount"));
        Document free = RemedyCommission.compute(0, consultant(30, 10), null, "SELF");
        num(0, free.get("platformAmount"));
        num(0, free.get("referrerAmount"));
        Document negative = RemedyCommission.compute(-40, consultant(30, 10), null, "SELF");
        num(0, negative.get("price"));
    }
}
