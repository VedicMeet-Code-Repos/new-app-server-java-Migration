package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
class ConsultationDiscountFinalizerTest {
    private MongoTemplate mongo;
    private ConsultationDiscountFinalizer finalizer;
    private final Map<String, MongoCollection<Document>> collections = new HashMap<>();
    private final Map<String, Document> first = new HashMap<>();
    private final ObjectId userId = new ObjectId(), couponId = new ObjectId(), ruleId = new ObjectId();

    @BeforeEach
    void setup() {
        mongo = mock(MongoTemplate.class);
        when(mongo.getCollection(anyString())).thenAnswer(invocation -> collection(invocation.getArgument(0)));
        finalizer = new ConsultationDiscountFinalizer(mongo);
    }

    @Test
    void noSnapshotDoesNotChangeEligibility() {
        finalizer.finish(waitlist(new Document()), amounts());
        verifyNoInteractions(mongo);
    }

    @Test
    void deletedCouponDoesNotIncrementItsFormerState() {
        finalizer.finish(waitlist(couponSnapshot()), amounts());
        assertEquals(1, collections.size());
        verify(collection(Collections.V2_COUPONS), never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void completedCouponUpdatesPerUserAndGlobalUsageAndCreatesFinalizationLog() {
        first.put(Collections.V2_COUPONS, new Document("_id", couponId).append("code", "FAKE"));
        finalizer.finish(waitlist(couponSnapshot()), amounts());
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<FindOneAndUpdateOptions> options = ArgumentCaptor.forClass(FindOneAndUpdateOptions.class);
        verify(collection(Collections.USER_COUPON_STATES)).findOneAndUpdate(
                eq(new Document("userId", userId).append("couponCode", "FAKE")), update.capture(), options.capture());
        assertTrue(options.getValue().isUpsert());
        assertEquals(1, ((Document) update.getValue()).get("$inc", Document.class).get("timesUsed"));
        assertEquals(false, ((Document) update.getValue()).get("$set", Document.class).get("isActive"));
        assertFalse(((Document) update.getValue()).get("$set", Document.class).containsKey("isExhausted"),
                "Node 5b177ee marks the per-user state exhausted only after perUserLimit is reached");
        assertEquals(ReturnDocument.AFTER, options.getValue().getReturnDocument());
        verify(collection(Collections.V2_COUPONS)).updateOne(eq(new Document("_id", couponId)),
                eq(new Document("$inc", new Document("usageCount", 1))));
        verify(collection(Collections.V2_COUPON_REDEMPTION_LOGS)).insertOne(argThat(row ->
                "FINALIZE".equals(row.get("action")) && userId.equals(row.get("userId"))));
    }

    @Test
    void couponIsExhaustedOncePerUserLimitDefaultOneIsReached() {
        ObjectId state = new ObjectId();
        first.put(Collections.V2_COUPONS, new Document("_id", couponId).append("code", "FAKE"));
        when(collection(Collections.USER_COUPON_STATES).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id", state).append("timesUsed", 1));
        finalizer.finish(waitlist(couponSnapshot()), amounts());
        verify(collection(Collections.USER_COUPON_STATES)).updateOne(eq(new Document("_id", state)),
                eq(new Document("$set", new Document("isExhausted", true))));
    }

    @Test
    void couponWithHigherPerUserLimitStaysUsableUntilTheLimit() {
        ObjectId state = new ObjectId();
        first.put(Collections.V2_COUPONS, new Document("_id", couponId).append("code", "FAKE").append("perUserLimit", 3));
        when(collection(Collections.USER_COUPON_STATES).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id", state).append("timesUsed", 2));
        finalizer.finish(waitlist(couponSnapshot()), amounts());
        verify(collection(Collections.USER_COUPON_STATES), never()).updateOne(any(Bson.class), any(Bson.class));
        when(collection(Collections.USER_COUPON_STATES).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id", state).append("timesUsed", 3));
        finalizer.finish(waitlist(couponSnapshot()), amounts());
        verify(collection(Collections.USER_COUPON_STATES)).updateOne(eq(new Document("_id", state)),
                eq(new Document("$set", new Document("isExhausted", true))));
    }

    @Test
    void exhaustedOfferIsScopedToUserAndRuleNotVariant() {
        ObjectId variant = new ObjectId(), state = new ObjectId();
        first.put(Collections.OFFER_RULES, new Document("frequency", new Document("maxUseCount", 2)));
        when(collection(Collections.USER_OFFER_STATES).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id", state).append("timesUsed", 2));
        finalizer.finish(waitlist(new Document("offerId", ruleId).append("variantId", variant)), amounts());
        verify(collection(Collections.USER_OFFER_STATES)).findOneAndUpdate(
                eq(new Document("userId", userId).append("offerRuleId", ruleId)),
                any(Bson.class), any(FindOneAndUpdateOptions.class));
        verify(collection(Collections.USER_OFFER_STATES)).updateOne(eq(new Document("_id", state)),
                eq(new Document("$set", new Document("isExhausted", true))));
    }

    @Test
    void unlimitedTimeWindowOfferIsNotExhaustedByUsageCount() {
        first.put(Collections.OFFER_RULES, new Document("timeWindow", new Document("unlimitedUses", true)));
        when(collection(Collections.USER_OFFER_STATES).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id", "state").append("timesUsed", 99));
        finalizer.finish(waitlist(new Document("offerId", ruleId)), amounts());
        verify(collection(Collections.USER_OFFER_STATES), never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void influencerEarningMatchesPinnedNodeCallerAndWrapperArithmetic() {
        ObjectId influencer = new ObjectId();
        first.put(Collections.V2_COUPONS, new Document("_id", couponId).append("code", "FAKE")
                .append("type", "INFLUENCER").append("appliesOn", "CONSULTATION").append("influencerId", influencer));
        first.put(Collections.INFLUENCERS, new Document("_id", influencer).append("sharePercent", 20));
        finalizer.finish(waitlist(couponSnapshot()), amounts());
        verify(collection(Collections.INFLUENCER_LEDGERS)).insertOne(argThat(row ->
                Double.valueOf(16).equals(row.get("amount")) && Double.valueOf(80).equals(row.get("rechargeBaseAmount"))));
    }

    private Document couponSnapshot() { return new Document("couponId", couponId).append("code", "FAKE"); }
    private Document waitlist(Document coupon) { return new Document("user_id", userId.toHexString()).append("coupon", coupon); }
    private CallCompletionStore.Amounts amounts() { return new CallCompletionStore.Amounts(100, 40, 60, 0, 60, 10, "PERCENT", 360); }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(String name) {
        return collections.computeIfAbsent(name, key -> {
            MongoCollection<Document> result = mock(MongoCollection.class);
            FindIterable<Document> found = mock(FindIterable.class);
            when(result.find(any(Bson.class))).thenReturn(found);
            when(found.first()).thenAnswer(invocation -> first.get(key));
            return result;
        });
    }
}
