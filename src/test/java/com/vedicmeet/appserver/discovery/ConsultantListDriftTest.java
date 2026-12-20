package com.vedicmeet.appserver.discovery;

import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.aggregate;
import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.collection;
import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Node 554e0d9 consultant list: shuffled online consultants, isTop tie-break, remedy chats not busy. */
class ConsultantListDriftTest {

    private static Document c(String name, int sortPriority, int rankingPriority, Boolean isTop) {
        Document d = new Document("_id", new ObjectId()).append("name", name)
                .append("sortPriority", sortPriority).append("rankingPriority", rankingPriority);
        if (isTop != null) d.append("isTop", isTop);
        return d;
    }

    private static Map<String, Object> input() {
        Map<String, Object> input = new java.util.HashMap<>();
        input.put("page", 1);
        input.put("limit", 5);
        return input;
    }

    private ConsultantListService service(boolean drift) {
        return new ConsultantListService(mock(MongoTemplate.class), drift, new Random(7));
    }

    @Test
    void shuffleKeepsRankedFirstThenFiveTopThenTheRestOnlineThenOfflineAsSorted() {
        List<Document> list = new ArrayList<>();
        Document ranked = c("ranked", 0, 0, true);
        list.add(ranked);
        for (int i = 0; i < 7; i++) list.add(c("top" + i, 0, 1, true));
        for (int i = 0; i < 3; i++) list.add(c("other" + i, 0, 1, false));
        Document busy = c("busy", 1, 1, true);
        Document offline = c("offline", 2, 1, true);
        list.add(busy);
        list.add(offline);

        service(true).shuffleOnline(list);

        assertEquals(13, list.size());
        assertEquals(ranked, list.get(0));
        assertEquals(busy, list.get(11));
        assertEquals(offline, list.get(12));
        // the five after the ranked consultant are all isTop online consultants
        for (int i = 1; i <= 5; i++) assertTrue(list.get(i).getString("name").startsWith("top"), list.get(i).getString("name"));
        // the remaining online block mixes the two leftover top consultants with the three others
        List<String> middle = list.subList(6, 11).stream().map(d -> d.getString("name")).toList();
        assertEquals(5, middle.size());
        assertEquals(2, middle.stream().filter(n -> n.startsWith("top")).count());
        assertEquals(3, middle.stream().filter(n -> n.startsWith("other")).count());
    }

    @Test
    void emptyListIsLeftAlone() {
        List<Document> list = new ArrayList<>();
        service(true).shuffleOnline(list);
        assertTrue(list.isEmpty());
    }

    @Test
    void theNewSortDropsTheWeeklyStatisticsAndBreaksTiesOnIsTop() {
        ConsultantListQuery.Parameters p = ConsultantListQuery.parameters(input());
        Document sort = sortOf(ConsultantListQuery.pipeline(p, List.of(), true));
        assertEquals(List.of("sortPriority", "rankingPriority", "sortRank", "isTop", "languagePriority", "problemPriority"),
                new ArrayList<>(sort.keySet()));
        assertEquals(-1, sort.get("isTop"));
        Document fields = ConsultantListQuery.pipeline(p, List.of(), true).get(1).get("$addFields", Document.class);
        assertFalse(fields.containsKey("WeeklyCallOnline"));
        assertFalse(fields.containsKey("busyTimeMinutes"));
        // the pinned 735a12d ranking is untouched
        assertTrue(sortOf(ConsultantListQuery.pipeline(p, List.of())).containsKey("repeatCustomerCount"));
    }

    private static Document sortOf(List<Document> pipeline) {
        return pipeline.get(2).get("$facet", Document.class).getList("list", Document.class).get(0).get("$sort", Document.class);
    }

    @Test
    void remedyChatSessionsDoNotMakeAConsultantBusy() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        MongoCollection<Document> settings = collection(mongo, Collections.SEED_MASTERS);
        MongoCollection<Document> consultants = collection(mongo, Collections.CONSULTANTS);
        collection(mongo, Collections.REVIEW_AND_RATINGS);
        List<Bson> filters = new ArrayList<>();
        when(waitlists.find(any(Bson.class))).thenAnswer(i -> { filters.add(i.getArgument(0)); return find(List.of()); });
        var stub1 = find(List.of());
        when(settings.find(any(Bson.class))).thenReturn(stub1);
        var stub2 = aggregate(List.of());
        when(consultants.aggregate(anyList())).thenReturn(stub2);

        new ConsultantListService(mongo, true, new Random(1)).consultantList(input(), new Document());
        new ConsultantListService(mongo).consultantList(input(), new Document());

        Document drift = (Document) filters.get(0), legacy = (Document) filters.get(1);
        assertEquals("progress", drift.get("status"));
        assertEquals(List.of(
                new Document("used_for", new Document("$ne", "remedy_session")),
                new Document("used_for", "remedy_session").append("session_info.mode", new Document("$in", List.of("audio", "video")))),
                drift.get("$or"));
        assertEquals(new Document("status", "progress"), legacy);
    }
}
