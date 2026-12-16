package com.vedicmeet.appserver.banner;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.pricing.OfferService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BannerServiceTest {

    @Test
    void userHomeMatchesAndroidAndProductionFieldsAndFiltersExplorePreview() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> banners = aggregateCollection(mongo, Collections.BANNERS, List.of());
        MongoCollection<Document> consultants = aggregateCollection(mongo, Collections.CONSULTANTS, List.of());
        aggregateCollection(mongo, Collections.COMMUNITIES, List.of());
        MongoCollection<Document> explores = aggregateCollection(mongo, Collections.EXPLORES, List.of());
        aggregateCollection(mongo, Collections.COUPONS, List.of());
        aggregateCollection(mongo, Collections.FEEDBACKS, List.of());
        MongoCollection<Document> masterCollection = collection(mongo, Collections.MASTERS);
        @SuppressWarnings("unchecked")
        com.mongodb.client.FindIterable<Document> masterFind = mock(com.mongodb.client.FindIterable.class);
        when(masterCollection.find(any(Bson.class))).thenReturn(masterFind);
        when(masterFind.projection(any(Bson.class))).thenReturn(masterFind);
        when(masterFind.first()).thenReturn(new Document("masterCoupon", new Document()));
        MongoCollection<Document> requests = collection(mongo, Collections.CONSULTANT_FORM_REQUESTS);
        when(requests.countDocuments(any(Bson.class))).thenReturn(7L);

        ObjectId userId = new ObjectId("507f1f77bcf86cd799439011");
        BannerService service = new BannerService(mongo, mock(CacheService.class),
                new AppConstants("bucket", "ap-south-1"), mock(BoostTimeService.class),
                mock(OfferService.class), 5);

        Map<String, Object> response = service.home("user", "en", new Document("_id", userId));

        assertEquals(Set.of("list", "populatConsultant", "community", "explore", "promocode",
                "feedbackList", "totalCompleteOrder", "userMembership", "newUserInPlatform"),
                response.keySet());
        assertEquals(7L, response.get("totalCompleteOrder"));
        assertEquals(List.of(), response.get("community"));
        assertEquals(List.of(), response.get("feedbackList"));
        assertFalse(response.containsKey("textFeedbackList"));
        assertFalse(response.containsKey("introVideoUrl"));
        assertFalse(response.containsKey("bannerData"));

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Document>> pipeline = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(explores).aggregate(pipeline.capture());
        Document match = (Document) pipeline.getValue().get(0).get("$match");
        assertEquals(true, match.get("status"));
        assertEquals("$ne", ((Document) match.get("media.url")).keySet().iterator().next());
        assertTrue(match.get("$expr") instanceof Document);
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Document>> consultantPipeline =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(consultants).aggregate(consultantPipeline.capture());
        assertTrue(consultantPipeline.getValue().toString().contains("isVideoLive"));
        assertTrue(consultantPipeline.getValue().toString().contains("isOnline"));
        verify(requests).updateMany(any(Bson.class), any(Bson.class));
        verify(banners).aggregate(anyList());
    }

    private MongoCollection<Document> aggregateCollection(MongoTemplate mongo, String name, List<Document> rows) {
        MongoCollection<Document> collection = collection(mongo, name);
        @SuppressWarnings("unchecked")
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        doAnswer(invocation -> {
            List<Document> target = invocation.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(aggregate).into(any());
        when(collection.aggregate(anyList())).thenReturn(aggregate);
        return collection;
    }

    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        @SuppressWarnings("unchecked")
        MongoCollection<Document> collection = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(collection);
        return collection;
    }
}
