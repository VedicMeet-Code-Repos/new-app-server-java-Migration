package com.vedicmeet.appserver.content;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.migration.MigrationWrite;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.aggregate;
import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.collection;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Node 554e0d9 explore changes: view counting, follow / refresh / following list, block, free-text report. */
class ExploreNodeDriftTest {

    private final ObjectId userId = new ObjectId();
    private MongoCollection<Document> explores;
    private MongoCollection<Document> follows;
    private CacheService cache;
    private ExploreService service;

    @BeforeEach
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        explores = collection(mongo, Collections.EXPLORES);
        follows = collection(mongo, Collections.FOLLOWS);
        cache = mock(CacheService.class);
        service = new ExploreService(mongo, cache, new AppConstants("test-bucket", "ap-south-1"));
    }

    @Test
    void viewIncrementsAtomicallyAndClearsOnlyThisUsersCachedLists() {
        ObjectId exploreId = new ObjectId();
        when(explores.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("_id", exploreId).append("views", 7));

        Map<String, Object> result = service.addView(exploreId.toHexString(), userId);

        assertEquals(exploreId.toHexString(), result.get("exploreId"));
        assertEquals(7L, result.get("views"));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(explores).findOneAndUpdate(filter.capture(), update.capture(), any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("_id", exploreId), filter.getValue());
        assertEquals(new Document("$inc", new Document("views", 1)), update.getValue());
        verify(cache).invalidate("explore:list:" + userId.toHexString() + ":*");
    }

    @Test
    void viewOfAMissingOrMalformedExploreFailsWithExploreNotExist() {
        when(explores.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(null);
        assertEquals("EXPLORE_NOT_EXIST", assertThrows(RuntimeException.class,
                () -> service.addView(new ObjectId().toHexString(), userId)).getMessage());
        assertEquals("EXPLORE_NOT_EXIST", assertThrows(RuntimeException.class,
                () -> service.addView("not-an-id", userId)).getMessage());
    }

    @Test
    void aCacheFailureDoesNotFailAViewThatIsAlreadySaved() {
        ObjectId exploreId = new ObjectId();
        when(explores.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("_id", exploreId));
        when(cache.invalidate(anyString())).thenThrow(new IllegalStateException("redis down"));

        assertEquals(0L, service.addView(exploreId.toHexString(), userId).get("views"));
    }

    @Test
    void viewRouteIsAWriteForUsersAndConsultants() throws Exception {
        var method = ExploreController.class.getMethod("view",
                com.vedicmeet.appserver.security.AuthPrincipal.class, Map.class);
        assertNotNull(method.getAnnotation(MigrationWrite.class));
        assertEquals(Set.of("user", "consultant"), Set.of(method.getAnnotation(
                com.vedicmeet.appserver.security.RequireRole.class).value()));
    }

    @Test
    void blockHidesEveryPostOfTheConsultantFromThisUser() {
        ObjectId exploreId = new ObjectId(), consultantId = new ObjectId();
        var stub1 = com.vedicmeet.appserver.testsupport.DriftMongoMocks.find(
                        List.of(new Document("_id", exploreId).append("consultantId", consultantId)));
        when(explores.find(new Document("_id", exploreId))).thenReturn(stub1);

        service.action(Map.of("actionType", "blockConsultant", "exploreId", exploreId.toHexString()),
                new Document("_id", userId));

        verify(explores).updateMany(new Document("consultantId", consultantId),
                new Document("$addToSet", new Document("notRecommed", userId)));
        verify(cache).invalidate("explore:list:" + userId.toHexString() + ":*");
    }

    @Test
    void blockOfAPostWithoutConsultantHidesOnlyThatPost() {
        ObjectId exploreId = new ObjectId();
        var stub2 = com.vedicmeet.appserver.testsupport.DriftMongoMocks.find(
                        List.of(new Document("_id", exploreId)));
        when(explores.find(new Document("_id", exploreId))).thenReturn(stub2);

        service.action(Map.of("actionType", "block", "exploreId", exploreId.toHexString()),
                new Document("_id", userId));

        verify(explores).findOneAndUpdate(new Document("_id", exploreId),
                new Document("$addToSet", new Document("notRecommed", userId)));
        verify(explores, never()).updateMany(any(Bson.class), any(Bson.class));
    }

    @Test
    void reportReasonIsFreeTextWithOtherAsTheDefault() {
        assertEquals("Other", ExploreService.reportReason(null));
        assertEquals("rude comments", ExploreService.reportReason("rude comments"));
    }

    @Test
    void refreshAndFollowingFlagsAreTheStringTrueOnly() {
        assertTrue(ExploreService.flag("true"));
        assertFalse(ExploreService.flag("false"));
        assertFalse(ExploreService.flag(null));
    }

    @Test
    void followingTabOfAUserWhoFollowsNobodyIsEmptyWithoutQueryingExplores() {
        AggregateIterable<Document> none = aggregate(List.of());
        when(follows.aggregate(anyList())).thenReturn(none);

        Map<String, Object> result = service.listExplore(userId, 1, 10, null, null, null, "true");

        assertEquals(List.of(), result.get("list"));
        assertEquals(0, result.get("total"));
        assertEquals(List.of(), result.get("followedConsultants"));
        verify(explores, never()).aggregate(anyList());
    }

    @Test
    void refreshClearsTheCacheAndSkipsReadingItThenStoresTheFreshPage() {
        ObjectId consultantId = new ObjectId();
        Document followed = new Document("_id", consultantId).append("name", "Acharya");
        var stub3 = aggregate(List.of(followed));
        when(follows.aggregate(anyList())).thenReturn(stub3);
        Document post = new Document("_id", new ObjectId()).append("consultantId", consultantId)
                .append("consultant", new Document("_id", consultantId));
        Document facet = new Document("list", new ArrayList<>(List.of(post)))
                .append("count", List.of(new Document("total", 1)));
        var stub4 = aggregate(List.of(facet));
        when(explores.aggregate(anyList())).thenReturn(stub4);

        Map<String, Object> result = service.listExplore(userId, 1, 10, "", null, "true", null);

        verify(cache).invalidate("explore:list:" + userId.toHexString() + ":*");
        verify(cache, never()).get(anyString(), any());
        verify(cache).set(eq("explore:list:" + userId.toHexString() + ":1:10"), any(), anyLong());
        assertEquals(1L, result.get("total"));
        assertEquals(List.of(followed), result.get("followedConsultants"));
        assertEquals(true, post.get("isFollowed"));
        assertEquals(true, ((Document) post.get("consultant")).get("isFollowed"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theListPageIsCutInsideTheFacetInRandomOrderAndNoLongerCarriesTheCommentList() {
        var stub5 = aggregate(List.of());
        when(follows.aggregate(anyList())).thenReturn(stub5);
        var stub6 = aggregate(List.of());
        when(explores.aggregate(anyList())).thenReturn(stub6);

        service.listExplore(userId, 2, 5, "", null, null, null);

        ArgumentCaptor<List<Document>> pipeline = ArgumentCaptor.forClass(List.class);
        verify(explores).aggregate(pipeline.capture());
        assertEquals(2, pipeline.getValue().size());
        Document facet = pipeline.getValue().get(1).get("$facet", Document.class);
        List<Document> list = facet.getList("list", Document.class);
        assertEquals(new Document("$sort", new Document("rand", 1)), list.get(1));
        assertEquals(new Document("$skip", 5), list.get(2));
        assertEquals(new Document("$limit", 5), list.get(3));
        String all = list.toString();
        assertTrue(all.contains("_commentsCount"));
        assertFalse(all.contains("commentsList"));
        assertTrue(all.contains("views"));
    }

    @Test
    void enrichmentMarksCachedItemsFromTheFreshFollowSet() {
        String followed = new ObjectId().toHexString();
        Map<String, Object> consultant = new HashMap<>(Map.of("_id", followed));
        Map<String, Object> hit = new LinkedHashMap<>();
        hit.put("consultantId", followed);
        hit.put("consultant", consultant);
        Map<String, Object> other = new LinkedHashMap<>();
        other.put("consultant", new HashMap<>(Map.of("_id", new ObjectId().toHexString())));

        ExploreService.enrichItems(List.of(hit, other), Set.of(followed));

        assertEquals(true, hit.get("isFollowed"));
        assertEquals(true, consultant.get("isFollowed"));
        assertEquals(false, other.get("isFollowed"));
        ExploreService.enrichItems(null, Set.of());
    }
}
