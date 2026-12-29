package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class ConsultantMobileReadRegressionTest {
    @Test
    @SuppressWarnings("unchecked")
    void reviewsAndRankingsBuildNullAwareMongoExpressions() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> collection = mock(MongoCollection.class);
        AggregateIterable<Document> results = mock(AggregateIterable.class);
        when(mongo.getCollection(any())).thenReturn(collection);
        when(collection.aggregate(anyList())).thenReturn(results);
        when(results.into(any())).thenAnswer(invocation -> invocation.getArgument(0));
        ConsultantMobileReadService service = new ConsultantMobileReadService(
                mongo, new AppConstants("bucket", "region"), new ObjectMapper());

        assertEquals(List.of(), service.reviews(new Document("_id", new ObjectId()), 1, 10, 0, "").get("list"));
        assertEquals(List.of(), service.onlineRanking(1, 10));
        assertEquals(List.of(), service.earningRanking(1, 10));
        verify(collection, times(4)).aggregate(anyList());
    }
}
