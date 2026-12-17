package com.vedicmeet.appserver.offer;

import com.mongodb.client.FindIterable;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Faithful-port tests for UserSegmentService (Node user-segment.service.js getUserSegments).
 * Covers: missing user -> empty; wallet>200 -> WALLET_200_PLUS; recent signup -> REGISTRATION windows;
 * and the whole-body try/catch that swallows errors and returns whatever was collected.
 */
class UserSegmentServiceTest {

    private static final String USER_ID = "507f1f77bcf86cd799439011";

    @Test
    void returnsEmptyWhenUserMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        userReturns(mongo, null);

        assertEquals(List.of(), new UserSegmentService(mongo).getUserSegments(USER_ID));
    }

    @Test
    void walletOver200AddsWallet200PlusSegment() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        userReturns(mongo, new Document("_id", new ObjectId(USER_ID)).append("wallet", 250));
        walletTxnReturns(mongo, null); // no last recharge
        waitlistStats(mongo, 0L);      // source batched zero consultations / failures

        assertEquals(List.of("WALLET_200_PLUS"), new UserSegmentService(mongo).getUserSegments(USER_ID));
    }

    @Test
    void recentSignupAddsRegistrationWindowsAndNoWalletSegment() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        userReturns(mongo, new Document("_id", new ObjectId(USER_ID))
                .append("wallet", 0).append("createdAt", new Date()));
        walletTxnReturns(mongo, null);
        waitlistStats(mongo, 0L);

        List<String> segments = new UserSegmentService(mongo).getUserSegments(USER_ID);

        assertTrue(segments.contains("REGISTRATION_24H"));
        assertTrue(segments.contains("REGISTRATION_48H"));
        assertFalse(segments.contains("WALLET_200_PLUS"));
        assertFalse(segments.contains("INACTIVE_7D")); // no offline logs -> inactiveDays 0
    }

    @Test
    void swallowsErrorsAndReturnsCollectedSoFar() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        // bad hex -> ObjectId ctor throws inside the try -> caught -> empty list (faithful swallow).
        assertEquals(List.of(), new UserSegmentService(mongo).getUserSegments("not-a-hex"));
    }

    @SuppressWarnings("unchecked")
    private void userReturns(MongoTemplate mongo, Document user) {
        MongoCollection<Document> users = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        FindIterable<Document> find = mock(FindIterable.class);
        when(users.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(user);
    }

    @SuppressWarnings("unchecked")
    private void walletTxnReturns(MongoTemplate mongo, Document txn) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(coll);
        FindIterable<Document> find = mock(FindIterable.class);
        when(coll.find(any(Bson.class))).thenReturn(find);
        when(find.sort(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(txn);
    }

    @SuppressWarnings("unchecked")
    private void waitlistStats(MongoTemplate mongo, long n) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(coll);
        AggregateIterable<Document> stats=mock(AggregateIterable.class);
        when(coll.aggregate(anyList())).thenReturn(stats);
        when(stats.first()).thenReturn(new Document("completedByPhone",List.of(new Document("totalConsultations",n)
                .append("todayConsultations",n).append("last7dConsultations",n).append("last14dConsultations",n)
                .append("last21dConsultations",n).append("last30dConsultations",n)))
                .append("completedByPhonePrivateCall",List.of(new Document("count",n)))
                .append("completedByDevice",List.of(new Document("count",n))).append("failedIn24h",List.of(new Document("count",n))));
    }
}
