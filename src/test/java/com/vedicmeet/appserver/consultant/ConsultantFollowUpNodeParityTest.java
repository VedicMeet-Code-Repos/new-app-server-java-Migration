package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsultantFollowUpNodeParityTest {
    static Stream<Map<String, Object>> cases() throws Exception {
        try (var input = ConsultantFollowUpNodeParityTest.class.getResourceAsStream("/followup-node-735a12d.json")) {
            assertNotNull(input);
            Map<String, Object> root = new ObjectMapper().readValue(input, new TypeReference<>() {});
            return ((List<Map<String, Object>>) root.get("cases")).stream();
        }
    }
    @ParameterizedTest @MethodSource("cases") @SuppressWarnings("unchecked")
    void historyMatchesActualProductionNodeFormatter(Map<String, Object> fixture) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Document call = Document.parse(mapper.writeValueAsString(fixture.get("input")));
        MongoTemplate mongo = mock(MongoTemplate.class); MongoCollection<Document> collection = mock(MongoCollection.class);
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS)).thenReturn(collection);
        when(collection.aggregate(anyList())).thenReturn(aggregate);
        when(aggregate.into(any())).thenAnswer(inv -> { java.util.Collection<Document> rows = inv.getArgument(0); rows.add(call); return rows; });
        var service = new ConsultantSessionReadService(mongo, mock(ChatServerClient.class));
        Document result = service.waitlistHistory(new Document("_id", new ObjectId()), "all", "follow_up").get(0);
        JSONAssert.assertEquals(mapper.writeValueAsString(fixture.get("expected")), result.toJson(), true);
    }
}
