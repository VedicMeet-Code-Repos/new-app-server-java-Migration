package com.vedicmeet.appserver.content;

import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Shape + pipeline-validity tests for the faithful explore read ports
 * (getLikesAndComments / bookmarkList / getCommentAndLikesCount). Asserts structure and the
 * preserved Node quirks, not exact aggregation output.
 */
class ExploreServiceTest {

    private ExploreService service(MongoTemplate mongo) {
        return new ExploreService(mongo, mock(CacheService.class),
                new AppConstants("vedic-meet-bucket", "ap-south-1"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void commentBranchBuildsFacetAndEmbedsUserOid() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String exploreId = new ObjectId().toHexString();
        ObjectId userId = new ObjectId();

        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        FindIterable<Document> exploreFind = findReturning(List.of(new Document("_id", new ObjectId(exploreId))));
        when(explores.find(any(Bson.class))).thenReturn(exploreFind);

        Document facet = new Document("list", List.of(new Document("comment", "hi")))
                .append("total", List.of(new Document("total", 3)));
        MongoCollection<Document> comments = collection(mongo, Collections.COMMENTS);
        AggregateIterable<Document> commentAgg = aggregateReturning(List.of(facet));
        when(comments.aggregate(anyList())).thenReturn(commentAgg);

        Map<String, Object> data = service(mongo).getLikesAndComments(exploreId, null, null, "COMMENT", userId);
        assertEquals(3, data.get("total"));
        assertEquals(1, ((List<?>) data.get("list")).size());

        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);
        verify(comments).aggregate(pipeline.capture());
        List<?> stages = pipeline.getValue();
        assertDoesNotThrow(() -> stages.forEach(s -> ((Document) s).toJson()));
        // stage[0] = $match on exploreId as ObjectId
        Document match = (Document) ((Document) stages.get(0)).get("$match");
        assertEquals(new ObjectId(exploreId), match.get("exploreId"));
        // the facet's list carries an isLiked $addFields whose $in embeds the caller ObjectId
        Document facetStage = (Document) ((Document) stages.get(1)).get("$facet");
        List<Document> list = (List<Document>) facetStage.get("list");
        Document addFields = list.stream().filter(d -> d.containsKey("$addFields")).findFirst().orElseThrow();
        Document cond = (Document) ((Document) ((Document) addFields.get("$addFields")).get("isLiked")).get("$cond");
        List<?> in = (List<?>) ((Document) cond.get("if")).get("$in");
        assertEquals(userId, in.get(0));
    }

    @Test
    @SuppressWarnings("unchecked")
    void likeBranchIsPaginatedAndSortsByDateQuirk() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String exploreId = new ObjectId().toHexString();

        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        FindIterable<Document> exploreFind = findReturning(List.of(new Document("_id", new ObjectId(exploreId))));
        when(explores.find(any(Bson.class))).thenReturn(exploreFind);
        Document facet = new Document("list", List.of(new Document("x", 1)))
                .append("total", List.of(new Document("totalLikes", 7)));
        AggregateIterable<Document> agg = aggregateReturning(List.of(facet));
        when(explores.aggregate(anyList())).thenReturn(agg);

        Map<String, Object> data = service(mongo).getLikesAndComments(exploreId, "2", "5", "LIKE", new ObjectId());
        assertEquals(7, data.get("total"));

        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);
        verify(explores).aggregate(pipeline.capture());
        List<?> stages = pipeline.getValue();
        assertDoesNotThrow(() -> stages.forEach(s -> ((Document) s).toJson()));
        Document facetStage = (Document) ((Document) stages.get(2)).get("$facet");
        List<Document> list = (List<Document>) facetStage.get("list");
        Document skip = list.stream().filter(d -> d.containsKey("$skip")).findFirst().orElseThrow();
        Document limit = list.stream().filter(d -> d.containsKey("$limit")).findFirst().orElseThrow();
        assertEquals(5, skip.get("$skip")); // (page-1)*limit = (2-1)*5
        assertEquals(5, limit.get("$limit"));
        // FAITHFUL: projects `data` but sorts by the non-existent `date`.
        Document sort = list.stream().filter(d -> d.containsKey("$sort")).findFirst().orElseThrow();
        assertTrue(((Document) sort.get("$sort")).containsKey("date"));
        Document project = list.stream()
                .filter(d -> d.containsKey("$project") && ((Document) d.get("$project")).containsKey("data"))
                .findFirst().orElseThrow();
        assertEquals("$likes.date", ((Document) project.get("$project")).get("data"));
    }

    @Test
    void getLikesAndCommentsThrowsWhenExploreMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        FindIterable<Document> exploreFind = findReturning(List.of());
        when(explores.find(any(Bson.class))).thenReturn(exploreFind);

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                service(mongo).getLikesAndComments(new ObjectId().toHexString(), null, null, "COMMENT", new ObjectId()));
        assertEquals("EXPLORE_NOT_EXIST", ex.getMessage());
    }

    @Test
    void getLikesAndCommentsUnknownTypeReturnsEmptyObject() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        FindIterable<Document> exploreFind = findReturning(List.of(new Document("_id", new ObjectId())));
        when(explores.find(any(Bson.class))).thenReturn(exploreFind);

        Map<String, Object> data = service(mongo)
                .getLikesAndComments(new ObjectId().toHexString(), null, null, "FOO", new ObjectId());
        assertTrue(data.isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void bookmarkListBuildsMatchProjectCollisionAndFacet() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        ObjectId userId = new ObjectId();

        Document facet = new Document("list", List.of(new Document("title", "a")))
                .append("count", List.of(new Document("total", 2)));
        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        AggregateIterable<Document> agg = aggregateReturning(List.of(facet));
        when(explores.aggregate(anyList())).thenReturn(agg);

        Map<String, Object> result = service(mongo).bookmarkList(userId, "1", "10", "", "AUDIO");
        assertEquals(2L, result.get("total"));
        assertEquals(1, ((List<?>) result.get("list")).size());

        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);
        verify(explores).aggregate(pipeline.capture());
        List<?> stages = pipeline.getValue();
        assertDoesNotThrow(() -> stages.forEach(s -> ((Document) s).toJson()));
        Document match = (Document) ((Document) stages.get(0)).get("$match");
        assertEquals(true, match.get("status"));
        assertEquals("AUDIO", match.get("media.type"));
        assertEquals(userId, ((List<?>) ((Document) match.get("bookmark")).get("$in")).get(0));
        assertFalse(match.containsKey("$or")); // no search
        // FAITHFUL path-collision: project keeps both media:1 and "media.videoId":1
        Document project = (Document) ((Document) stages.get(2)).get("$project");
        assertTrue(project.containsKey("media"));
        assertTrue(project.containsKey("media.videoId"));
        // facet list has $skip/$limit
        Document facetStage = (Document) ((Document) stages.get(3)).get("$facet");
        List<Document> list = (List<Document>) facetStage.get("list");
        assertTrue(list.stream().anyMatch(d -> d.containsKey("$skip")));
        assertTrue(list.stream().anyMatch(d -> d.containsKey("$limit")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void bookmarkListAddsSearchOr() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        AggregateIterable<Document> agg = aggregateReturning(List.of(new Document()));
        when(explores.aggregate(anyList())).thenReturn(agg);

        service(mongo).bookmarkList(new ObjectId(), null, null, "  moon ", "VIDEO");

        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);
        verify(explores).aggregate(pipeline.capture());
        Document match = (Document) ((Document) pipeline.getValue().get(0)).get("$match");
        List<Document> or = (List<Document>) match.get("$or");
        assertEquals(2, or.size());
        // search trimmed; targets title and the misspelled `hastag`.
        assertTrue(or.get(0).containsKey("title"));
        assertTrue(or.get(1).containsKey("hastag"));
        assertEquals(".*moon.*", ((Document) or.get(0).get("title")).get("$regex"));
    }

    @Test
    void getCommentAndLikesCountReturnsCounts() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        String exploreId = new ObjectId().toHexString();

        Document explore = new Document("_id", new ObjectId(exploreId))
                .append("likes", List.of(new Document(), new Document(), new Document()));
        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        FindIterable<Document> exploreFind = findReturning(List.of(explore));
        when(explores.find(any(Bson.class))).thenReturn(exploreFind);
        MongoCollection<Document> comments = collection(mongo, Collections.COMMENTS);
        when(comments.countDocuments(any(Bson.class))).thenReturn(4L);

        Map<String, Object> data = service(mongo).getCommentAndLikesCount(exploreId);
        assertEquals(3, data.get("likesCounts"));
        assertEquals(4L, data.get("commentsCounts"));

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(comments).countDocuments(filter.capture());
        assertEquals(new ObjectId(exploreId), ((Document) filter.getValue()).get("exploreId"));
    }

    @Test
    void getCommentAndLikesCountZeroLikesWhenFieldAbsent() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        FindIterable<Document> exploreFind = findReturning(List.of(new Document("_id", new ObjectId())));
        when(explores.find(any(Bson.class))).thenReturn(exploreFind);
        MongoCollection<Document> comments = collection(mongo, Collections.COMMENTS);
        when(comments.countDocuments(any(Bson.class))).thenReturn(0L);

        Map<String, Object> data = service(mongo).getCommentAndLikesCount(new ObjectId().toHexString());
        assertEquals(0, data.get("likesCounts"));
        assertEquals(0L, data.get("commentsCounts"));
    }

    @Test
    void getCommentAndLikesCountThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, Collections.EXPLORES);
        FindIterable<Document> exploreFind = findReturning(List.of());
        when(explores.find(any(Bson.class))).thenReturn(exploreFind);

        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                service(mongo).getCommentAndLikesCount(new ObjectId().toHexString()));
        assertEquals("EXPLORE_NOT_EXIST", ex.getMessage());
    }

    // --- mock harness (mirrors UserConsServiceTest) ---

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }

    @SuppressWarnings("unchecked")
    private FindIterable<Document> findReturning(List<Document> rows) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(find.sort(any(Bson.class))).thenReturn(find);
        when(find.skip(anyInt())).thenReturn(find);
        when(find.limit(anyInt())).thenReturn(find);
        when(find.projection(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(find).into(any());
        return find;
    }

    @SuppressWarnings("unchecked")
    private AggregateIterable<Document> aggregateReturning(List<Document> rows) {
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(aggregate.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(aggregate).into(any());
        return aggregate;
    }
}
