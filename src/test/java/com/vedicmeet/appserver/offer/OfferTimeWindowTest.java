package com.vedicmeet.appserver.offer;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfferTimeWindowTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    @Test
    void disabledOrInvalidWindowLeavesOfferAvailable() {
        assertTrue(OfferTimeWindow.isWithin(new Document(), at(2026, 11, 17, 8, 0)));
        assertTrue(OfferTimeWindow.isWithin(new Document("enabled", true)
                .append("start", "bad").append("end", "09:00"), at(2026, 11, 17, 8, 0)));
        assertTrue(OfferTimeWindow.isWithin(new Document("enabled", true)
                .append("start", "08:00").append("end", "08:00"), at(2026, 11, 17, 8, 0)));
    }

    @Test
    void dailyWindowUsesIstAndIncludesStartButExcludesEnd() {
        Document window = new Document("enabled", true).append("start", "09:00").append("end", "17:00");
        assertTrue(OfferTimeWindow.isWithin(window, at(2026, 11, 17, 9, 0)));
        assertTrue(OfferTimeWindow.isWithin(window, at(2026, 11, 17, 16, 59)));
        assertFalse(OfferTimeWindow.isWithin(window, at(2026, 11, 17, 17, 0)));
    }

    @Test
    void overnightWindowWrapsAcrossMidnight() {
        Document window = new Document("enabled", true).append("start", "22:00").append("end", "02:00");
        assertTrue(OfferTimeWindow.isWithin(window, at(2026, 11, 17, 23, 30)));
        assertTrue(OfferTimeWindow.isWithin(window, at(2026, 11, 18, 1, 59)));
        assertFalse(OfferTimeWindow.isWithin(window, at(2026, 11, 18, 2, 0)));
        assertFalse(OfferTimeWindow.isWithin(window, at(2026, 11, 18, 12, 0)));
    }

    @Test
    void unlimitedUsesIsEnabledOnlyByBooleanTrue() {
        assertTrue(OfferTimeWindow.ignoresUseLimit(new Document("timeWindow",
                new Document("unlimitedUses", true))));
        assertFalse(OfferTimeWindow.ignoresUseLimit(new Document("timeWindow",
                new Document("unlimitedUses", "true"))));
    }

    private Date at(int year, int month, int day, int hour, int minute) {
        return Date.from(LocalDateTime.of(year, month, day, hour, minute).atZone(INDIA).toInstant());
    }
}
