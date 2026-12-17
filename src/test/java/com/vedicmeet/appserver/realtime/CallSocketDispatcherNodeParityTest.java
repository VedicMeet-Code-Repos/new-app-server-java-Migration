package com.vedicmeet.appserver.realtime;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CallSocketDispatcherNodeParityTest {

    @Test
    void quickQueryRoomWindowUsesUtcDayBoundary() {
        Document waitlist = new Document("used_for", "query")
                .append("timeLap", new Document("startTime",
                        Date.from(Instant.parse("2026-05-01T01:00:00Z"))));

        assertEquals(1_800L, CallSocketDispatcher.completedRoomRemainingTime(
                waitlist, Instant.parse("2026-05-01T23:30:00Z")));
    }
}
