package com.vedicmeet.appserver.content;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExploreServiceTest {

    private static final ObjectId USER_ID = new ObjectId("507f1f77bcf86cd799439011");
    private static final ObjectId EXPLORE_ID = new ObjectId("507f1f77bcf86cd799439012");

    @Test
    void exploreFeedAppliesUserFiltersSearchAndReportedPostExclusionWithoutCaching() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, AppConstants.Collections.EXPLORES);
        aggregateReturning(explores, List.of(new Document("list", List.of(new Document("title", "Match")))
                .append("count", List.of(new Document("total", 1)))));
        ExploreService service = new ExploreService(mongo, new AppConstants("bucket", "ap-south-1"));

        Map<String, Object> first = service.listExplore(USER_ID, 1, 5, "  guru ", null);
        Map<String, Object> second = service.listExplore(USER_ID, 1, 5, "  guru ", null);

        verify(explores, times(2)).aggregate(anyList());
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Document>> pipeline = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(explores, times(2)).aggregate(pipeline.capture());
        Document match = (Document) pipeline.getAllValues().get(0).get(0).get("$match");
        assertEquals(true, match.get("status"));
        assertEquals(List.of(USER_ID), ((Document) match.get("notIntrest")).get("$nin"));
        assertEquals(List.of(USER_ID), ((Document) match.get("notRecommed")).get("$nin"));
        assertTrue(match.get("$expr") instanceof Document);
        assertTrue(match.toJson().contains("\"$size\""));
        assertTrue(match.toJson().contains("\"$regex\""));
        Document projection = (Document) pipeline.getAllValues().get(0).get(4).get("$project");
        assertTrue(projection.containsKey("media"));
        assertTrue(projection.containsKey("isLiked"));
        assertTrue(projection.containsKey("isBookmark"));
        assertTrue(!projection.containsKey("commentsList"));
        assertTrue(!projection.containsKey("totalLikes"));
        assertDoesNotThrow(() -> pipeline.getAllValues().get(0).forEach(Document::toJson));
        assertEquals(1L, first.get("total"));
        assertEquals(first, second);
    }

    @Test
    void commentsAndBookmarksExposeAndroidExpectedResultFieldsAndFilters() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, AppConstants.Collections.EXPLORES);
        FindIterable<Document> exploreFind = mock(FindIterable.class);
        when(explores.find(any(Bson.class))).thenReturn(exploreFind);
        when(exploreFind.first()).thenReturn(new Document("_id", EXPLORE_ID).append("likes", List.of(USER_ID)));

        MongoCollection<Document> comments = collection(mongo, AppConstants.Collections.COMMENTS);
        aggregateReturning(comments, List.of(new Document("list", List.of(new Document("comment", "hello")))
                .append("total", List.of(new Document("total", 1)))));
        aggregateReturning(explores, List.of(new Document("list", List.of(new Document("title", "Saved")))
                .append("count", List.of(new Document("total", 1)))));

        ExploreService service = new ExploreService(mongo, new AppConstants("bucket", "ap-south-1"));
        Map<String, Object> commentResult = service.getLikesAndComments(USER_ID, EXPLORE_ID.toHexString(), null, null, null);
        Map<String, Object> bookmarkResult = service.bookmarkList(USER_ID, "video", 1, 10, "guru");

        assertEquals(1L, commentResult.get("total"));
        assertEquals(commentResult.get("list"), commentResult.get("commentList"));
        assertEquals(1L, bookmarkResult.get("total"));
        assertEquals("Saved", ((Document) ((List<?>) bookmarkResult.get("list")).get(0)).get("title"));
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Document>> pipeline = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(explores).aggregate(pipeline.capture());
        Document match = (Document) pipeline.getValue().get(0).get("$match");
        assertEquals(true, match.get("status"));
        assertEquals(List.of(USER_ID), ((Document) match.get("bookmark")).get("$in"));
        assertEquals("video", match.get("media.type"));
        assertTrue(match.toJson().contains("guru"));
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Document>> commentPipeline =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(comments).aggregate(commentPipeline.capture());
        String commentPipelineJson = commentPipeline.getValue().toString();
        assertTrue(commentPipelineJson.contains("profileImage"));
        assertTrue(commentPipelineJson.contains("email"));
        assertTrue(!commentPipelineJson.contains("phoneNumber"));
    }

    @Test
    void countsReturnLikeAndCommentTotals() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, AppConstants.Collections.EXPLORES);
        FindIterable<Document> found = mock(FindIterable.class);
        when(explores.find(any(Bson.class))).thenReturn(found);
        when(found.first()).thenReturn(new Document("_id", EXPLORE_ID).append("likes", List.of(1, 2)));
        MongoCollection<Document> comments = collection(mongo, AppConstants.Collections.COMMENTS);
        when(comments.countDocuments(any(Bson.class))).thenReturn(3L);
        ExploreService service = new ExploreService(mongo, new AppConstants("bucket", "ap-south-1"));

        Map<String, Object> result = service.getCommentAndLikesCount(EXPLORE_ID.toHexString());

        assertEquals(2, result.get("likesCounts"));
        assertEquals(3L, result.get("commentsCounts"));
    }

    @Test
    void countsRejectUnknownExplorePost() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> explores = collection(mongo, AppConstants.Collections.EXPLORES);
        FindIterable<Document> found = mock(FindIterable.class);
        when(explores.find(any(Bson.class))).thenReturn(found);
        when(found.first()).thenReturn(null);

        RuntimeException failure = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> new ExploreService(mongo, new AppConstants("bucket", "ap-south-1"))
                        .getCommentAndLikesCount(EXPLORE_ID.toHexString()));

        assertEquals("EXPLORE_NOT_EXIST", failure.getMessage());
    }

    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        @SuppressWarnings("unchecked")
        MongoCollection<Document> collection = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(collection);
        return collection;
    }

    private void aggregateReturning(MongoCollection<Document> collection, List<Document> rows) {
        @SuppressWarnings("unchecked")
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        doAnswer(invocation -> {
            List<Document> target = invocation.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(aggregate).into(any());
        when(collection.aggregate(anyList())).thenReturn(aggregate);
    }
}
