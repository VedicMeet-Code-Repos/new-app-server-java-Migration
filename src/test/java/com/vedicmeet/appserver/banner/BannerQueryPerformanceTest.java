package com.vedicmeet.appserver.banner;

import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.collection;
import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Node 554e0d9 consultant home banner: the "Daily Queries" card (banner.js loadConsultantQueryMetrics). */
class BannerQueryPerformanceTest {

    private static final String ME = "64b0f0f0f0f0f0f0f0f0f0f1";
    private MongoCollection<Document> waitlists;
    private MongoCollection<Document> seeds;
    private BannerMetricsService service;

    @BeforeEach
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        waitlists = collection(mongo, Collections.WAITLISTS);
        seeds = collection(mongo, Collections.SEED_MASTERS);
        service = new BannerMetricsService(mongo);
    }

    private static Document log(String status, String consultantId) {
        return new Document("callStatus", status).append("consultantId", consultantId);
    }

    @Test
    void countsGivenAcceptedMissedAndTheAverageFirstReplyTime() {
        Document accepted = new Document("consultant_id", ME).append("user_id", "U1").append("logs", List.of(
                log("query dispatched to consultant", ME),
                new Document("callStatus", "consultant first message sent").append("responseTimeSeconds", 100)));
        Document acceptedFallback = new Document("consultant_id", ME).append("user_id", "U2")
                .append("session_info", new Document("queryChat", new Document("firstMessageResponseTimeSeconds", 50)));
        Document missed = new Document("consultant_id", "someone-else").append("logs", List.of(
                log("query dispatched to consultant", ME), log("consultant missed/timed out", ME)));
        Document otherConsultant = new Document("consultant_id", "x").append("logs", List.of(
                log("query dispatched to consultant", "not-me")));
        var stub1 = find(List.of(accepted, acceptedFallback, missed, otherConsultant));
        when(waitlists.find(any(Bson.class))).thenReturn(stub1);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(1L);

        Map<String, Object> m = service.loadConsultantQueryMetrics(ME, new Date(0), new Date());

        assertEquals(3L, m.get("queryGiven"));
        assertEquals(2L, m.get("queryAccepted"));
        assertEquals(1L, m.get("queryMissed"));
        assertEquals(3L, m.get("totalIncomingTried"));
        assertEquals(1L, m.get("queryConversions"));
        assertEquals(50L, m.get("conversionPct"));
        assertEquals(67L, m.get("queryAcceptanceRate"));
        assertEquals("1m 15s", m.get("avgResponseTimeFormatted"));
    }

    @Test
    void theFilterKeepsNodesSingleOrBranchBecauseTheDuplicateOrKeyDroppedTheDayFilter() {
        var stub2 = find(List.of());
        when(waitlists.find(any(Bson.class))).thenReturn(stub2);

        service.loadConsultantQueryMetrics(ME, new Date(0), new Date());

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).find(filter.capture());
        Document f = (Document) filter.getValue();
        assertEquals("query", f.get("used_for"));
        assertEquals(List.of(new Document("consultant_id", ME), new Document("logs.consultantId", ME)), f.get("$or"));
        assertEquals(2, f.size());
    }

    @Test
    void noQueriesIsAHundredPercentAcceptanceAndNoConversionLookup() {
        var stub3 = find(List.of());
        when(waitlists.find(any(Bson.class))).thenReturn(stub3);

        Map<String, Object> m = service.loadConsultantQueryMetrics(ME, new Date(0), new Date());

        assertEquals(100L, m.get("queryAcceptanceRate"));
        assertEquals("0s", m.get("avgResponseTimeFormatted"));
        assertEquals(0L, m.get("queryConversions"));
        assertEquals(0L, m.get("conversionPct"));
    }

    @Test
    void theBannerGetsAFourthDailyQueriesCard() {
        var noSeedRow = find(List.of());
        when(seeds.find(any(Bson.class))).thenReturn(noSeedRow);
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("progressConv", 10);
        metrics.put("progressMissed", 20);
        metrics.put("missedGoalLabel", 5);
        metrics.put("conversionGoalLabel", 25);
        metrics.put("onlineGoalHours", 24);
        metrics.put("totalOnlineTime", 30L);
        metrics.put("totalAttempts", 4L);
        metrics.put("missedCalls", 1L);
        metrics.put("conversions", 0L);
        metrics.put("queryGiven", 3L);
        metrics.put("queryAccepted", 2L);
        metrics.put("queryMissed", 1L);
        metrics.put("totalIncomingTried", 3L);
        metrics.put("queryConversions", 1L);
        metrics.put("conversionPct", 50L);
        metrics.put("avgResponseTimeFormatted", "1m");
        metrics.put("queryAcceptanceRate", 67L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cards = (List<Map<String, Object>>) service.buildConsultantBannerData(metrics).get("bannerList");

        assertEquals(4, cards.size());
        Map<String, Object> card = cards.get(3);
        assertEquals("query-performance", card.get("id"));
        assertEquals("Daily\nQueries", card.get("title"));
        assertEquals("Today's Goal : 100%", card.get("goal"));
        assertEquals(67L, card.get("progress"));
        assertTrue(String.valueOf(card.get("content")).startsWith("Track your daily quick queries"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> details = (List<Map<String, Object>>) card.get("details");
        assertEquals("2 / 3", details.get(1).get("value"));
        assertEquals("1 (50%)", details.get(3).get("value"));
        assertEquals("1m", details.get(4).get("value"));
    }
}
