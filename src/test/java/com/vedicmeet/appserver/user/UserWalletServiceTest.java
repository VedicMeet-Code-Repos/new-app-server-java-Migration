package com.vedicmeet.appserver.user;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.call.TimerWriteService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.payment.RazorpayOrderService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Branch + atomic-update tests for the pending-purchase port (Node modules/user/wallet.js).
 */
class UserWalletServiceTest {

    @Test
    void foundClearsFlagAndReturnsDocument() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        ObjectId userId = new ObjectId();
        Document previousPayment = new Document("_id", new ObjectId())
                .append("userId", userId).append("eventQueuedFired", false).append("status", "COMPLETED");

        MongoCollection<Document> transactions = collection(mongo, Collections.TRANSACTIONS);
        when(transactions.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(previousPayment);

        Map<String, Object> result = walletService(mongo)
                .pendingPurchase(new Document("_id", userId));

        assertEquals(true, result.get("success"));
        assertEquals("Pending purchase fetched successfully", result.get("message"));
        assertSame(previousPayment, result.get("data"));

        ArgumentCaptor<Bson> filterCap = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> updateCap = ArgumentCaptor.forClass(Bson.class);
        verify(transactions).findOneAndUpdate(filterCap.capture(), updateCap.capture(),
                any(FindOneAndUpdateOptions.class));

        Document filter = (Document) filterCap.getValue();
        assertEquals(userId, filter.get("userId"));
        assertEquals(true, filter.get("eventQueuedFired"));
        Document status = (Document) filter.get("status");
        assertEquals(List.of("COMPLETED", "paid"), status.get("$in"));

        Document set = (Document) ((Document) updateCap.getValue()).get("$set");
        assertEquals(false, set.get("eventQueuedFired"));
        assertTrue(set.containsKey("updatedAt"));
    }

    @Test
    void notFoundReturnsFailureEnvelope() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> transactions = collection(mongo, Collections.TRANSACTIONS);
        when(transactions.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(null);

        Map<String, Object> result = walletService(mongo)
                .pendingPurchase(new Document("_id", new ObjectId()));

        assertEquals(false, result.get("success"));
        assertEquals("No pending purchase found", result.get("message"));
        assertFalse(result.containsKey("data"));
    }

    @Test
    void createOrderRefusedWhenWalletExecutionDisabled() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        UserWalletService service = new UserWalletService(
                mongo, mock(RazorpayOrderService.class), mock(TimerWriteService.class), false);

        assertThrows(IllegalStateException.class,
                () -> service.createOrder(new Document("_id", new ObjectId()), Map.of("amount", 50)));
    }

    @Test
    void createOrderDelegatesToRazorpayWithReceipt() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        RazorpayOrderService razorpay = mock(RazorpayOrderService.class);
        ObjectId userId = new ObjectId();
        Map<String, Object> order = Map.of("id", "order_123", "amount", 5000);
        when(razorpay.createOrder(any(), any(), anyString())).thenReturn(order);

        Map<String, Object> result = new UserWalletService(
                mongo, razorpay, mock(TimerWriteService.class), true)
                .createOrder(new Document("_id", userId), Map.of("amount", 50));

        assertSame(order, result);
        verify(razorpay).createOrder(eq(50), isNull(), eq(userId.toString()));
    }

    @Test
    void playstoreNonAndroidReturnsFailureEnvelope() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        UserWalletService service = new UserWalletService(
                mongo, mock(RazorpayOrderService.class), mock(TimerWriteService.class), true);

        Map<String, Object> result = service.playstoreReviewAdded(new Document("_id", new ObjectId()), "ios");

        assertEquals(false, result.get("success"));
        assertEquals("This feature is only available for Android users!", result.get("message"));
        assertFalse(result.containsKey("data"));
    }

    @Test
    void playstoreAlreadyConsultedReturnsFailureEnvelope() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(1L);
        UserWalletService service = new UserWalletService(
                mongo, mock(RazorpayOrderService.class), mock(TimerWriteService.class), true);

        Map<String, Object> result = service.playstoreReviewAdded(new Document("_id", new ObjectId()), "android");

        assertEquals(false, result.get("success"));
        assertEquals("You have already taken a single consultation!", result.get("message"));
        assertFalse(result.containsKey("data"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void playstoreOngoingSessionExtendsTimeAndTimer() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        TimerWriteService timers = mock(TimerWriteService.class);
        ObjectId userId = new ObjectId();
        ObjectId sessionId = new ObjectId();
        Document ongoing = new Document("_id", sessionId).append("requested_time", 1200);
        WaitlistEntryTrackingService tracking = mock(WaitlistEntryTrackingService.class);
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(ongoing);

        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(0L);
        FindIterable<Document> find = mock(FindIterable.class);
        when(waitlists.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(ongoing);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class))).thenReturn(ongoing);

        UserWalletService service = new UserWalletService(
                mongo, mock(RazorpayOrderService.class), timers, true);
        service.setWaitlistTracking(tracking);
        Map<String, Object> result = service.playstoreReviewAdded(new Document("_id", userId), "android");

        assertEquals(true, result.get("success"));
        assertEquals("verified successfully", result.get("message"));
        assertTrue(result.containsKey("data"));
        assertNull(result.get("data"));

        ArgumentCaptor<Bson> filterCap = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> updateCap = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).findOneAndUpdate(filterCap.capture(), updateCap.capture());

        Document filter = (Document) filterCap.getValue();
        assertEquals(userId.toString(), filter.get("user_id"));
        assertEquals("progress", filter.get("status"));
        Document ne = (Document) filter.get("logs.callStatus");
        assertEquals("playstore_review_added", ne.get("$ne"));

        Document update = (Document) updateCap.getValue();
        Document set = (Document) update.get("$set");
        assertEquals(1500, set.get("requested_time"));
        Document log = (Document) ((Document) update.get("$push")).get("logs");
        assertEquals("playstore_review_added", log.get("callStatus"));
        assertEquals("user", log.get("actionBy"));
        assertEquals(300, log.get("actionValue"));
        assertTrue(log.get("timestamp") instanceof Long);

        verify(timers).extendTimer(sessionId.toString() + ":duration", 300L);
        verify(tracking).beforeUpdate(filterCap.getValue());
        verify(tracking).updated(ongoing, (Document) updateCap.getValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void playstoreNoOngoingSessionStillSucceedsWithoutWriting() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        TimerWriteService timers = mock(TimerWriteService.class);
        MongoCollection<Document> waitlists = collection(mongo, Collections.WAITLISTS);
        when(waitlists.countDocuments(any(Bson.class))).thenReturn(0L);
        FindIterable<Document> find = mock(FindIterable.class);
        when(waitlists.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(null);

        Map<String, Object> result = new UserWalletService(
                mongo, mock(RazorpayOrderService.class), timers, true)
                .playstoreReviewAdded(new Document("_id", new ObjectId()), "android");

        assertEquals(true, result.get("success"));
        assertEquals("verified successfully", result.get("message"));
        assertNull(result.get("data"));
        verify(waitlists, never()).findOneAndUpdate(any(Bson.class), any(Bson.class));
        verify(timers, never()).extendTimer(anyString(), anyLong());
    }

    private UserWalletService walletService(MongoTemplate mongo) {
        return new UserWalletService(
                mongo, mock(RazorpayOrderService.class), mock(TimerWriteService.class), false);
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }
}
