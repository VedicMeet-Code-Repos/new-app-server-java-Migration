package com.vedicmeet.appserver.consultant;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Node GET /cons/session/user_stats (production 554e0d9). */
class ConsultantUserStatsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private final ObjectId consultant = new ObjectId();

    @Test
    void timeframeAndTierFiltersMatchNodeAliases() {
        Document seven = ConsultantUserStatsService.matchStage(consultant, "7_days", "Trusted ", NOW);
        assertEquals(consultant, seven.get("consultantId"));
        assertEquals(new Document("$gte", Date.from(NOW.minusSeconds(7 * 86400L))), seven.get("lastConsultAt"));
        assertEquals("most_repeat", seven.get("tier"));
        assertEquals(new Document("$gte", Date.from(NOW.minusSeconds(30 * 86400L))),
                ConsultantUserStatsService.matchStage(consultant, "1m", "all", NOW).get("lastConsultAt"));
        assertEquals(new Document("$gte", Date.from(NOW.minusSeconds(90 * 86400L))),
                ConsultantUserStatsService.matchStage(consultant, "90d", "all", NOW).get("lastConsultAt"));
        Document all = ConsultantUserStatsService.matchStage(consultant, "all", "all", NOW);
        assertEquals(new Document("consultantId", consultant), all);
        assertEquals("none", ConsultantUserStatsService.matchStage(consultant, "all", "new", NOW).get("tier"));
        assertEquals("repeat", ConsultantUserStatsService.matchStage(consultant, "all", "REPEAT", NOW).get("tier"));
    }

    @Test
    void sortKeysAndDirection() {
        assertEquals(new Document("totalSpent", 1), ConsultantUserStatsService.sortStage("earned", 1));
        assertEquals(new Document("totalMinutes", -1), ConsultantUserStatsService.sortStage("duration", -1));
        assertEquals(new Document("consultationCount", 1), ConsultantUserStatsService.sortStage("count", 1));
        assertEquals(new Document("lastConsultAt", 1), ConsultantUserStatsService.sortStage("recent", 1));
        // unknown sortBy ignores the requested direction, like Node's default stage
        assertEquals(new Document("lastConsultAt", -1), ConsultantUserStatsService.sortStage("bogus", 1));
    }

    @Test
    void searchIsEscapedBeforeItBecomesARegex() {
        List<Document> pipeline = ConsultantUserStatsService.dataPipeline(new Document("consultantId", consultant),
                new Document("lastConsultAt", -1), 20, 20, " +91(98) ");
        Document search = (Document) pipeline.get(3).get("$match");
        Document regex = (Document) ((Document) ((List<?>) search.get("$or")).get(0)).get("user.name");
        assertEquals("\\+91\\(98\\)", regex.get("$regex"));
        assertEquals("i", regex.get("$options"));
        // no search -> match, lookup, unwind, facet only
        assertEquals(4, ConsultantUserStatsService.dataPipeline(new Document(), new Document(), 0, 20, "  ").size());
    }

    @Test
    void parseIsJsParseIntLenient() {
        assertEquals(12L, ConsultantUserStatsService.parse("12abc"));
        assertEquals(-5L, ConsultantUserStatsService.parse(" -5"));
        assertNull(ConsultantUserStatsService.parse("abc"));
        assertNull(ConsultantUserStatsService.parse(null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void responseShapeClampsPagingAndRoundsTheSummary() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> stats = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.USER_CONSULTANT_STATS)).thenReturn(stats);
        Document row = new Document("userName", "Asha").append("tier", "repeat");
        AggregateIterable<Document> facet = mock(AggregateIterable.class);
        when(facet.into(any(List.class))).thenAnswer(i -> {
            ((List<Document>) i.getArgument(0)).add(new Document("totalCount", List.of(new Document("count", 45)))
                    .append("data", List.of(row)));
            return i.getArgument(0);
        });
        AggregateIterable<Document> summary = mock(AggregateIterable.class);
        when(summary.first()).thenReturn(new Document("totalUsers", 45).append("totalSessions", 120)
                .append("totalEarned", 1234.5678).append("totalMinutes", 99.999).append("trusted", 3)
                .append("repeat", 10).append("loyal", 12).append("newUsers", 20));
        when(stats.aggregate(anyList())).thenReturn(facet, summary);

        Map<String, Object> data = new ConsultantUserStatsService(mongo).userStats(consultant,
                new ConsultantUserStatsService.Query("all", "all", "recent", null, "0", "500", ""), NOW);

        assertEquals(1, data.get("page"));
        assertEquals(100, data.get("limit"));     // capped
        assertEquals(45L, data.get("total"));
        assertEquals(1L, data.get("totalPages"));
        assertEquals(List.of(row), data.get("list"));
        Map<?, ?> s = (Map<?, ?>) data.get("summary");
        assertEquals(1234.57, s.get("totalEarned"));
        assertEquals(100.0, s.get("totalMinutes"));
        assertEquals(20L, s.get("newUsers"));
        assertEquals(3L, s.get("trusted"));

        ArgumentCaptor<List<Document>> sent = ArgumentCaptor.forClass(List.class);
        verify(stats, times(2)).aggregate(sent.capture());
        Document facetStage = sent.getAllValues().get(0).get(sent.getAllValues().get(0).size() - 1);
        Document data0 = (Document) ((Document) facetStage.get("$facet"));
        assertTrue(data0.containsKey("totalCount") && data0.containsKey("data"));
        assertEquals(new Document("$match", new Document("consultantId", consultant)),
                sent.getAllValues().get(1).get(0));
    }

    @Test
    @SuppressWarnings("unchecked")
    void emptyCollectionGivesZeroSummaryAndOnePage() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> stats = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.USER_CONSULTANT_STATS)).thenReturn(stats);
        AggregateIterable<Document> empty = mock(AggregateIterable.class);
        when(empty.into(any(List.class))).thenAnswer(i -> i.getArgument(0));
        when(empty.first()).thenReturn(null);
        when(stats.aggregate(anyList())).thenReturn(empty);

        Map<String, Object> data = new ConsultantUserStatsService(mongo).userStats(consultant,
                new ConsultantUserStatsService.Query("all", "all", "recent", "1", "3", "x", ""), NOW);

        assertEquals(0L, data.get("total"));
        assertEquals(1L, data.get("totalPages"));
        assertEquals(20, data.get("limit")); // "x" is NaN -> default
        assertEquals(3, data.get("page"));
        assertEquals(0L, ((Map<?, ?>) data.get("summary")).get("totalUsers"));
        assertEquals(List.of(), data.get("list"));
    }
}
