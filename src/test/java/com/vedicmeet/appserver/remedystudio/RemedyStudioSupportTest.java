package com.vedicmeet.appserver.remedystudio;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RemedyStudioSupportTest {
    @Test
    void round2MatchesJsMathRoundWithEpsilon() {
        assertEquals(1.01, RemedyStudioSupport.round2(1.005), 0);
        assertEquals(2.68, RemedyStudioSupport.round2(2.675), 0);
        assertEquals(0, RemedyStudioSupport.round2(null), 0);
        assertEquals(0, RemedyStudioSupport.round2("abc"), 0);
        assertEquals(12.35, RemedyStudioSupport.round2("12.345"), 0);
    }

    @Test
    void toNumberFallsBackOnEmptyAndNaN() {
        assertEquals(30, RemedyStudioSupport.toNumber(null, 30), 0);
        assertEquals(30, RemedyStudioSupport.toNumber("", 30), 0);
        assertEquals(30, RemedyStudioSupport.toNumber("x", 30), 0);
        assertEquals(0, RemedyStudioSupport.toNumber(0, 30), 0);
        assertEquals(12.5, RemedyStudioSupport.toNumber("12.5", 30), 0);
    }

    @Test
    void mediaUrlLeavesAbsoluteUrlsAndPrefixesKeys() {
        assertEquals("", RemedyStudioSupport.mediaUrl("https://cdn/", null));
        assertEquals("", RemedyStudioSupport.mediaUrl("https://cdn/", ""));
        assertEquals("https://x.io/a.png", RemedyStudioSupport.mediaUrl("https://cdn/", "https://x.io/a.png"));
        assertEquals("https://cdn/key/a.png", RemedyStudioSupport.mediaUrl("https://cdn/", "key/a.png"));
    }

    @Test
    void oidHexAcceptsOnlyValidObjectIds() {
        ObjectId id = new ObjectId();
        assertEquals(id.toHexString(), RemedyStudioSupport.oidHex(id));
        assertEquals(id.toHexString(), RemedyStudioSupport.oidHex(id.toHexString()));
        assertEquals(id.toHexString(), RemedyStudioSupport.oidHex(new Document("_id", id)));
        assertNull(RemedyStudioSupport.oidHex("nope"));
        assertNull(RemedyStudioSupport.oidHex(null));
        assertNull(RemedyStudioSupport.oid(""));
    }

    @Test
    void displayListHandlesArraysObjectsAndCsv() {
        // Node slices to the limit first, then drops blanks: ["a"," b ",""] -> [a, b]
        assertEquals(List.of("a", "b"), RemedyStudioSupport.toDisplayList(List.of("a", " b ", "", "c", "d"), 3));
        assertEquals(List.of("Vedic", "Tarot"), RemedyStudioSupport.toDisplayList(
                List.of(Map.of("title", "Vedic"), Map.of("name", "Tarot")), 3));
        assertEquals(List.of("Hindi", "English"), RemedyStudioSupport.toDisplayList("Hindi, English, ,Tamil,Telugu", 2));
        assertEquals(List.of(), RemedyStudioSupport.toDisplayList(null, 3));
    }

    @Test
    void istDayKeyShiftsByFiveThirty() {
        // 2026-12-17T20:00:00Z is already 2026-12-18 01:30 in IST.
        assertEquals("2026-12-18", RemedyStudioSupport.istDayKey(Date.from(java.time.Instant.parse("2026-12-17T20:00:00Z"))));
        assertEquals("2026-12-17", RemedyStudioSupport.istDayKey(Date.from(java.time.Instant.parse("2026-12-17T18:29:59Z"))));
    }

    @Test
    void outKeepsWholeNumbersAsIntegers() {
        assertEquals(30L, RemedyStudioSupport.out(30.0));
        assertEquals(30.5, RemedyStudioSupport.out(30.5));
    }
}
