package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
/** Node 5c7e44d: a consultant no-response (35 s) completion keeps the offer and records the refund evidence. */
class NoResponseCompletionStoreTest {
    ScheduledTerminalMoneyStoreTest fixture;
    CallCompletionEvidence proof;

    @BeforeEach void setup() {
        fixture = new ScheduledTerminalMoneyStoreTest();
        fixture.setup();
        fixture.row.put("status", "progress");
        fixture.row.put("used_for", "private_call");
        fixture.row.put("coupon", new Document("couponId", "V2").append("code", "FAKE").append("type", "first_purchase"));
        proof = CallCompletionEvidence.from(fixture.row, new Date(100_000));
    }

    CallCompletionStore.Amounts amounts(CallCompletionStore.NoResponse noResponse) {
        return new CallCompletionStore.Amounts(4.17, 1.67, 2.5, 0, 0, 0, "NORMAL", 60, noResponse);
    }

    CallCompletionStore.ApplyResult execute(CallCompletionStore.Amounts amounts) {
        return fixture.store.claimBoundAndApply("R", "U", "C", "ended", "consultant", amounts, fixture.row,
                fixture.user, fixture.cons, fixture.policy, proof);
    }

    @Test void noResponseCompletionRecordsRefundEvidenceAndTheExtraLogLine() {
        execute(amounts(new CallCompletionStore.NoResponse(ConsultantChatControl.END_REASON, 35, 5.83, 25)));
        var update = ArgumentCaptor.forClass(Bson.class);
        verify(fixture.collection(Collections.WAITLISTS)).findOneAndUpdate(any(Bson.class), update.capture(),
                any(FindOneAndUpdateOptions.class));
        Document set = ((Document) update.getValue()).get("$set", Document.class);
        Document completion = set.get("onCompletion", Document.class);
        assertEquals(true, completion.get("isAmountRefunded"));
        assertEquals("consultant_no_response_35s", completion.get("endReason"));
        assertEquals(35.0, completion.get("noResponseSeconds"));
        assertEquals(5.83, completion.get("noResponseCreditAmount"));
        assertEquals(25.0, completion.get("effectiveDurationSeconds"));
        assertEquals(60.0, completion.get("callDurationInSeconds"));
        List<?> logs = (List<?>) ((Document) update.getValue()).get("$push", Document.class)
                .get("logs", Document.class).get("$each");
        assertEquals(2, logs.size());
        assertEquals("consultant didnt respond in 35 seconds", ((Document) logs.get(1)).get("reason"));
        assertEquals("ended", ((Document) logs.get(1)).get("callStatus"));
    }

    @Test void noResponseCompletionPreservesTheOfferAndCountsNoFirstPurchase() {
        execute(amounts(new CallCompletionStore.NoResponse(ConsultantChatControl.END_REASON, 35, 5.83, 25)));
        // No coupon finalisation: neither the per-user state, the global usage count nor a redemption log.
        verifyNoInteractions(fixture.collection(Collections.USER_COUPON_STATES),
                fixture.collection(Collections.V2_COUPONS),
                fixture.collection(Collections.V2_COUPON_REDEMPTION_LOGS));
        var update = ArgumentCaptor.forClass(Bson.class);
        verify(fixture.collection(Collections.CONSULTANTS)).updateOne(any(Bson.class), update.capture());
        Document inc = ((Document) update.getValue()).get("$inc", Document.class);
        assertEquals(2.5, inc.get("wallet"));
        assertFalse(inc.containsKey("quickStats.first_purchase"));
        // The user's other waiting bookings of the same coupon are not cancelled either.
        verify(fixture.collection(Collections.WAITLISTS), never()).updateMany(any(Bson.class), any(Bson.class));
    }

    @Test void ordinaryCompletionStillFinalizesTheCouponAndCountsFirstPurchase() {
        @SuppressWarnings("unchecked") com.mongodb.client.FindIterable<Document> found = mock(com.mongodb.client.FindIterable.class);
        when(fixture.collection(Collections.V2_COUPONS).find(any(Bson.class))).thenReturn(found);
        when(found.first()).thenReturn(new Document("_id", "V2").append("code", "FAKE"));
        execute(amounts(null));
        verify(fixture.collection(Collections.USER_COUPON_STATES)).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class));
        verify(fixture.collection(Collections.V2_COUPON_REDEMPTION_LOGS)).insertOne(any(Document.class));
        var update = ArgumentCaptor.forClass(Bson.class);
        verify(fixture.collection(Collections.CONSULTANTS)).updateOne(any(Bson.class), update.capture());
        assertEquals(1, ((Document) update.getValue()).get("$inc", Document.class).get("quickStats.first_purchase"));
        verify(fixture.collection(Collections.WAITLISTS)).updateMany(any(Bson.class), any(Bson.class));
        var completion = ArgumentCaptor.forClass(Bson.class);
        verify(fixture.collection(Collections.WAITLISTS)).findOneAndUpdate(any(Bson.class), completion.capture(),
                any(FindOneAndUpdateOptions.class));
        Document onCompletion = ((Document) completion.getValue()).get("$set", Document.class).get("onCompletion", Document.class);
        assertEquals(false, onCompletion.get("isAmountRefunded"));
        assertFalse(onCompletion.containsKey("endReason"));
    }
}
