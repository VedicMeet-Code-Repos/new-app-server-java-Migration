package com.vedicmeet.appserver.content;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUserArgumentResolver;
import com.vedicmeet.appserver.web.GlobalExceptionHandler;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ExploreReportNodeParityTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final CacheService cache = mock(CacheService.class);
    @SuppressWarnings("unchecked")
    private final MongoCollection<Document> explores = mock(MongoCollection.class);
    private final ObjectId userId = new ObjectId();
    private final ObjectId exploreId = new ObjectId();
    private final ExploreService service = new ExploreService(mongo, cache,
            new AppConstants("test-only-bucket", "ap-south-1"));

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        when(mongo.getCollection(Collections.EXPLORES)).thenReturn(explores);
        FindIterable<Document> found = mock(FindIterable.class);
        when(explores.find(new Document("_id", exploreId))).thenReturn(found);
        when(found.first()).thenReturn(new Document("_id", exploreId));
    }

    @Test
    void reportReplacesOnlyTheCallersReportThenHidesThePostAndInvalidatesTheirFeed() {
        Date before = new Date();
        service.action(Map.of("actionType", "report", "exploreId", exploreId.toHexString(),
                "reason", "Harassment"), new Document("_id", userId));

        var filter = ArgumentCaptor.forClass(Bson.class);
        var update = ArgumentCaptor.forClass(Bson.class);
        var order = inOrder(explores, cache);
        order.verify(explores).find(new Document("_id", exploreId));
        order.verify(explores, times(2)).updateOne(filter.capture(), update.capture());
        order.verify(cache).invalidate("explore:list:" + userId.toHexString() + ":*");
        assertEquals(List.of(new Document("_id", exploreId), new Document("_id", exploreId)),
                filter.getAllValues());
        assertEquals(new Document("$pull", new Document("reports", new Document("userId", userId))),
                update.getAllValues().get(0));
        Document second = (Document) update.getAllValues().get(1);
        Document report = second.get("$push", Document.class).get("reports", Document.class);
        Date reportedAt = report.getDate("reportedAt");
        assertFalse(reportedAt.before(before));
        assertFalse(reportedAt.after(new Date()));
        assertEquals(new Document("$push", new Document("reports", new Document("userId", userId)
                        .append("reason", "Harassment").append("reportedAt", reportedAt)))
                .append("$addToSet", new Document("notRecommed", userId)), second);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void uncachedFeedStillExcludesReportsEvenIfNotRecommendedMembershipWasRemoved() {
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(explores.aggregate(anyList())).thenReturn(aggregate);
        when(aggregate.into(any())).thenReturn(List.of());

        service.listExplore(userId, 1, 10, "", null);

        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);
        verify(explores).aggregate(pipeline.capture());
        assertEquals(new Document("status", true)
                .append("notIntrest", new Document("$nin", List.of(userId)))
                .append("notRecommed", new Document("$nin", List.of(userId)))
                .append("reports.userId", new Document("$ne", userId)),
                ((Document) pipeline.getValue().get(0)).get("$match"));
    }

    @ParameterizedTest
    @ValueSource(strings = {",\"reason\":null", ",\"reason\":\"\"", ",\"reason\":5"})
    void reportReasonMustBeAStringAsNode554e0d9(String reasonField) throws Exception {
        // Node 554e0d9: reason is a free optional string for every action; only the type is validated
        ExploreService delegate = mock(ExploreService.class);
        mvc(delegate).perform(put("/v2/v1/explore/action").contentType("application/json")
                        .content("{\"actionType\":\"report\",\"exploreId\":\"" + exploreId + "\"" + reasonField + "}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(false))
                .andExpect(jsonPath("$.message").value(reasonField.contains("\"\"")
                        ? "\"reason\" is not allowed to be empty" : "\"reason\" must be a string"));
        verifyNoInteractions(delegate);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"reason\":\"spam\""})
    void reportWithoutAllowListedReasonIsAccepted(String reasonField) throws Exception {
        ExploreService delegate = mock(ExploreService.class);
        mvc(delegate).perform(put("/v2/v1/explore/action").contentType("application/json")
                        .content("{\"actionType\":\"report\",\"exploreId\":\"" + exploreId + "\"" + reasonField + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void acceptedReportReturnsNodeSuccessAndDelegatesReason() throws Exception {
        ExploreService delegate = mock(ExploreService.class);
        mvc(delegate).perform(put("/v2/v1/explore/action").contentType("application/json")
                        .content("{\"actionType\":\"report\",\"exploreId\":\"" + exploreId + "\",\"reason\":\"Spam\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Explore action performed successfully"));
        verify(delegate).action(eq(Map.of("actionType", "report", "exploreId", exploreId.toHexString(),
                "reason", "Spam")), any(Document.class));
    }

    private MockMvc mvc(ExploreService delegate) {
        AuthUserService auth = mock(AuthUserService.class);
        when(auth.load(any())).thenReturn(new Document("_id", userId));
        return MockMvcBuilders.standaloneSetup(new ExploreController(delegate, auth, mock(CryptoService.class)))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }
}
