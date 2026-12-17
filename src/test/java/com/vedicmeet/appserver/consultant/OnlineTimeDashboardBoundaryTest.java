package com.vedicmeet.appserver.consultant;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.consultant.ConsultantOnlineTimeDashboard.*;

class OnlineTimeDashboardBoundaryTest {
    static Date at(String s){return Date.from(Instant.parse(s));}
    @Test void todayBeginsAtIstMidnightNotUtc(){assertEquals(at("2026-11-15T18:30:00Z"),bounds("today",at("2026-11-16T12:00:00Z")).start());}
    @Test void instantAtIstMidnightHasOnlyOneDay(){var b=bounds("today",at("2026-11-15T18:30:00Z"));assertEquals(1,b.days());assertEquals(b.start(),b.end());}
    @Test void calendarMonthIsNotThirtyDayWindow(){Date now=at("2024-03-31T12:00:00Z");assertEquals(32,bounds("1m",now).days());assertEquals(30,bounds("30d",now).days());assertEquals(at("2024-02-28T18:30:00Z"),bounds("1m",now).start());}
    @Test void eachIstDayOverlapRoundsSeparately(){var days=acrossDays(at("2026-11-15T18:29:59.699Z"),at("2026-11-15T18:30:00.301Z"));assertEquals(Map.of("2026-11-15",0.01,"2026-11-16",0.01),days);assertEquals(0.01,minutes(602));}
    @Test void futureOrZeroIntervalsCannotBecomeNegative(){assertEquals(0,minutes(-1));assertEquals(0,minutes(0));assertTrue(acrossDays(at("2026-11-16T12:00:00Z"),at("2026-11-16T11:00:00Z")).isEmpty());}
    @Test void unboundedUnflushedHistoryFailsForReview(){assertThrows(IllegalStateException.class,()->acrossDays(at("2000-01-01T00:00:00Z"),at("2026-11-16T12:00:00Z")));}
    @Test void minuteLabelsUseSourceRounding(){assertEquals("1h 0m",format(59.5));assertEquals("0m",format(-1));assertEquals("2h 1m",format(120.5));}
    @Test void emptyHoursContainExplicitNullLabels(){Map<String,Object> h=hours(new int[24]);assertEquals(0,h.get("peakHour"));assertTrue(h.containsKey("peakHourLabel"));assertNull(h.get("peakHourLabel"));assertNull(h.get("averageHour"));assertEquals(List.of(),h.get("buckets"));}
    @Test void duplicateHourPeakUsesEarliestAndLinearAverage(){int[] hit=new int[24];hit[1]=1;hit[23]=1;var result=hours(hit);assertEquals(1,result.get("peakHour"));assertEquals(12,result.get("averageHour"));assertEquals("12:00 PM",result.get("averageHourLabel"));}
    @Test void rawRangeCoercionMatchesKnownStringsOnly(){assertEquals("7d",range(List.of("7d")));for(Object raw:List.of("7D",List.of("today","7d"),Map.of("x","7d"),0))assertEquals("today",range(raw));assertEquals("today",range(null));}
    @Test void storedInvalidDatesFailRatherThanEmitMisleadingZero(){assertThrows(IllegalStateException.class,()->date("not-a-date"));assertNull(date(null));assertNull(date(0));}
    @Test void sourceHasNoVideoBusySessionAverageOrRawIds(){var out=build("today",at("2026-11-16T12:00:00Z"),List.of(new Document("_id","private").append("type","BUSY_VIDEO").append("startTime",at("2026-11-16T11:00:00Z")).append("endTime",at("2026-11-16T12:00:00Z"))),List.of());assertFalse(((Map<?,?>)out.get("averages")).containsKey("videoBusySessionMinutes"));assertFalse(out.toString().contains("private"));assertEquals(480,out.get("goalMinutes"));}
}
