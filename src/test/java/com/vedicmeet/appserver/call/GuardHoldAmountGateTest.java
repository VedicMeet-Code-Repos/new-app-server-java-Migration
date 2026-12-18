package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Node 52abc61 initiateCall: a booked discount snapshot gates the call on its holdAmount. */
class GuardHoldAmountGateTest {
    private final ObjectId room = new ObjectId();

    @SuppressWarnings("unchecked")
    private MongoCallGuardStore store(Document waitlist) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class);
        FindIterable<Document> found = mock(FindIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(waitlists.find(any(Bson.class))).thenReturn(found);
        when(found.projection(any(Bson.class))).thenReturn(found);
        when(found.first()).thenReturn(waitlist);
        return new MongoCallGuardStore(mongo, null, null, null, null);
    }

    private Document waitlist(Object holdAmount) {
        Document info = new Document("bookType", "NORMAL");
        if (holdAmount != null) info.append("holdAmount", holdAmount);
        return new Document("_id", room).append("used_for", "private_call").append("requested_time", 300)
                .append("coupon", new Document("code", "SAVE10").append("type", "PER_MINUTE"))
                .append("session_info", info);
    }

    private boolean ok(Document waitlist, double wallet) {
        return store(waitlist).hasMinimumBalance(new Document("wallet", wallet),
                new Document("price", new Document("default", 10)), "chat", room.toHexString());
    }

    @Test void walletBelowTheBookedHoldAmountIsRejected() {
        assertFalse(ok(waitlist(40), 39.99));
    }

    @Test void walletAtOrAboveTheBookedHoldAmountPasses() {
        assertTrue(ok(waitlist(40), 40));
        assertTrue(ok(waitlist(40), 100));
    }

    @Test void discountWithoutAHoldAmountKeepsThePreviousBehaviour() {
        assertTrue(ok(waitlist(null), 0));
    }
}
