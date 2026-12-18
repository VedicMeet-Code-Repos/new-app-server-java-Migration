package com.vedicmeet.appserver.session;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.master.RechargeOptionsService;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

/** GET /user/session/waitlist-status as Node prod 554e0d9 answers it. */
class WaitlistStatusNodeProdTest {

    @Test
    void countsCompletedPrivateCallsByUserNotDevice() {
        assertEquals(new Document("user_id", "u1").append("status", "completed").append("used_for", "private_call"),
                UserSessionReadService.completedWaitlistQuery("u1"));
    }

    @Test
    void failureDataIsNodesDefaultBlockIncludingRechargeOptions() {
        Map<String, Object> data = UserSessionReadService.defaultWaitlistStatusData();
        assertEquals(Arrays.asList("totalWalletTransactions", "totalConsultationTaken",
                "isFirstChatAlreadyTakenAndCancelledByUser", "consultancyAccessbilities",
                "alreadyTakenConsultancies", "canceledORMissedConsultancies", "isUserOnCall",
                "userMasterSettings", "isUserAlreadyHasPlaystoreReview", "firstMinimumConsultancyMinutes",
                "rechargeOptions", "rechargeOptionsConfig"),
                new ArrayList<>(data.keySet()));
        assertEquals(0, data.get("totalWalletTransactions"));
        assertEquals(0, data.get("totalConsultationTaken"));
        assertEquals(false, data.get("isFirstChatAlreadyTakenAndCancelledByUser"));
        assertNull(data.get("consultancyAccessbilities"));
        assertEquals(new ArrayList<>(), data.get("alreadyTakenConsultancies"));
        assertEquals(new ArrayList<>(), data.get("canceledORMissedConsultancies"));
        assertEquals(false, data.get("isUserOnCall"));
        assertNull(data.get("userMasterSettings"));
        assertEquals(true, data.get("isUserAlreadyHasPlaystoreReview"));
        assertNull(data.get("firstMinimumConsultancyMinutes"));
        assertEquals(new ArrayList<>(), data.get("rechargeOptions"));
        assertEquals(RechargeOptionsService.defaultConfig(), data.get("rechargeOptionsConfig"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void statusExcludesRemedyRowsAndCarriesTheStageRechargeOptions() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        MongoCollection<Document> wallet = mock(MongoCollection.class);
        MongoCollection<Document> seed = mock(MongoCollection.class);
        MongoCollection<Document> reviews = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(wallet);
        when(mongo.getCollection(Collections.SEED_MASTERS)).thenReturn(seed);
        when(mongo.getCollection(Collections.PLAYSTORE_REVIEW_UPLOADS)).thenReturn(reviews);
        FindIterable<Document> none = mock(FindIterable.class);
        when(none.first()).thenReturn(null);
        when(seed.find(any(Bson.class))).thenReturn(none);
        when(reviews.find(any(Bson.class))).thenReturn(none);
        AggregateIterable<Document> empty = mock(AggregateIterable.class);
        when(empty.into(any(List.class))).thenAnswer(i -> i.getArgument(0));
        when(waitlists.aggregate(anyList())).thenReturn(empty);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(0L);
        RechargeOptionsService recharge = mock(RechargeOptionsService.class);
        Document config = RechargeOptionsService.defaultConfig();
        Document plan = new Document("_id", new ObjectId()).append("rechargeAmount", 99);
        when(recharge.resolve(eq(0L), eq("ios"), any())).thenReturn(
                new RechargeOptionsService.Resolved(config, List.of(plan)));
        UserSessionReadService service = new UserSessionReadService(mongo, new AppConstants("b", "r"),
                mock(ChatServerClient.class));
        service.setRechargeOptions(recharge);

        Map<String, Object> status = service.waitlistStatus(new Document("_id", "u1"), "ios");

        assertEquals(List.of(plan), status.get("rechargeOptions"));
        assertSame(config, status.get("rechargeOptionsConfig"));
        assertEquals(0L, status.get("totalConsultationTaken"));
        ArgumentCaptor<Bson> counts = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists, times(2)).countDocuments(counts.capture());
        assertTrue(counts.getAllValues().contains(
                new Document("user_id", "u1").append("status", "completed").append("used_for", "private_call")));
        assertTrue(counts.getAllValues().contains(new Document("user_id", "u1").append("status", "progress")
                .append("used_for", new Document("$ne", "remedy_session"))));
        ArgumentCaptor<List<Document>> pipelines = ArgumentCaptor.forClass(List.class);
        verify(waitlists, times(2)).aggregate(pipelines.capture());
        for (List<Document> pipeline : pipelines.getAllValues()) {
            assertEquals(new Document("$ne", "remedy_session"),
                    ((Document) pipeline.get(0).get("$match")).get("used_for"));
        }
    }

}
