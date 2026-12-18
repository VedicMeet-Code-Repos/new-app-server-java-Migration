package com.vedicmeet.appserver.remedystudio;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
class RemedyOrderServiceTest {
    RemedyTestSupport t;
    RemedyStudioStore store;
    RemedyModels models = new RemedyModels("https://cdn.test/");
    RemedyCatalogService catalog = mock(RemedyCatalogService.class);
    RemedyUsageService usage = mock(RemedyUsageService.class);
    RemedyThreadService threads = mock(RemedyThreadService.class);
    RemedyNotifier notifier = mock(RemedyNotifier.class);
    RemedyPaymentClient payments = mock(RemedyPaymentClient.class);
    ObjectProvider<SocketEventPublisher> sockets = mock(ObjectProvider.class);
    SocketEventPublisher publisher = mock(SocketEventPublisher.class);
    RemedyOrderService service;

    ObjectId userId = new ObjectId();
    ObjectId sugId = new ObjectId();
    ObjectId itemId = new ObjectId();
    ObjectId refId = new ObjectId();

    @BeforeEach
    void setup() {
        t = new RemedyTestSupport();
        store = t.store;
        when(catalog.dailyCallLimitMinutes()).thenReturn(120);
        when(sockets.getIfAvailable()).thenReturn(publisher);
        when(notifier.outboundEnabled()).thenReturn(true);
        RemedySuggestionService suggestions = new RemedySuggestionService(store, models, catalog, threads, notifier);
        service = new RemedyOrderService(store, models, catalog, suggestions, usage, threads, notifier, payments, sockets);
    }

    private Document suggestion(double quoted, String status, String mode) {
        return new Document("_id", sugId).append("userId", userId).append("referringConsultantId", refId)
                .append("deliveryNote", "n").append("createdAt", new java.util.Date()).append("items", List.of(
                        new Document("_id", itemId).append("itemKind", "REMEDY_ITEM").append("title", "Puja")
                                .append("quotedPrice", quoted).append("purchaseStatus", status).append("performerMode", mode)
                                .append("coverImages", List.of("p.png"))));
    }

    private Map<String, Object> input(Object suggestion, Object item) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("suggestionId", suggestion == null ? "" : String.valueOf(suggestion));
        body.put("itemId", item == null ? "" : String.valueOf(item));
        return body;
    }

    // ---- free claim ---------------------------------------------------------------------------------------

    @Test
    void freeSuggestionIsClaimedAtomicallyBeforeTheOrderIsCreated() {
        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(suggestion(0, "SUGGESTED", "SELF"));
        when(store.byId(eq("consultants"), any(), any())).thenReturn(new Document("_id", refId).append("accountName", "Ref"));
        MongoCollection<Document> sugCol = t.col("remedy_suggestions");
        when(sugCol.updateOne(any(Bson.class), any(Bson.class))).thenReturn(RemedyTestSupport.modified(1));

        Map<String, Object> out = service.claimFreeRemedy(userId, sugId, itemId);

        assertEquals(false, out.get("alreadyPurchased"));
        ArgumentCaptor<Document> orderCap = ArgumentCaptor.forClass(Document.class);
        verify(t.col("remedy_service_orders")).insertOne(orderCap.capture());
        Document order = orderCap.getValue();
        assertEquals("FREE", order.get("paymentMethod"));
        assertEquals("PAID", order.get("paymentStatus"));
        assertEquals("SUGGESTION", order.get("sourceType"));
        assertEquals("SELF", order.get("performerMode"));
        assertEquals(refId, order.get("referringConsultantId"));
        assertTrue((Boolean) ((Document) order.get("commissionSnapshot")).get("settled"));
        assertFalse((Boolean) ((Document) order.get("commissionSnapshot")).get("held"));

        ArgumentCaptor<Bson> filters = ArgumentCaptor.forClass(Bson.class);
        verify(sugCol, times(2)).updateOne(filters.capture(), any(Bson.class));
        String claim = ((Document) filters.getAllValues().get(0)).toJson();
        assertTrue(claim.contains("$elemMatch") && claim.contains("$ne") && claim.contains("PURCHASED"), claim);
        InOrder sequence = inOrder(sugCol, t.col("remedy_service_orders"), notifier);
        sequence.verify(sugCol).updateOne(any(Bson.class), any(Bson.class));
        sequence.verify(t.col("remedy_service_orders")).insertOne(any(Document.class));
        sequence.verify(notifier).notifyRemedyPurchase(any());
        verify(threads).assignRemedyThreadToOrder(any());
        assertNotNull(((Map<?, ?>) out.get("remedy")).get("suggestedBy"));
    }

    @Test
    void lostClaimRaceReportsAlreadyPurchasedWithoutCreatingAnOrder() {
        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(suggestion(0, "SUGGESTED", "SELF"));
        when(store.byId(eq("remedy_suggestions"), any(), any())).thenReturn(suggestion(0, "PURCHASED", "SELF"));
        when(t.col("remedy_suggestions").updateOne(any(Bson.class), any(Bson.class))).thenReturn(RemedyTestSupport.modified(0));
        Map<String, Object> out = service.claimFreeRemedy(userId, sugId, itemId);
        assertEquals(true, out.get("alreadyPurchased"));
        verify(t.col("remedy_service_orders"), never()).insertOne(any(Document.class));
        verify(notifier, never()).notifyRemedyPurchase(any());
    }

    @Test
    void alreadyPurchasedItemShortCircuits() {
        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(suggestion(0, "PURCHASED", "SELF"));
        assertEquals(true, service.claimFreeRemedy(userId, sugId, itemId).get("alreadyPurchased"));
        verify(t.col("remedy_suggestions"), never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void paidSuggestionCannotBeClaimedFree() {
        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(suggestion(300, "SUGGESTED", "SELF"));
        assertEquals("PAID_REMEDY_REQUIRES_PAYMENT", assertThrows(RemedyFailure.class,
                () -> service.claimFreeRemedy(userId, sugId, itemId)).getMessage());
        verify(t.col("remedy_service_orders"), never()).insertOne(any(Document.class));
    }

    @Test
    void failedOrderInsertReleasesTheClaim() {
        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(suggestion(0, "SUGGESTED", "SELF"));
        when(t.col("remedy_suggestions").updateOne(any(Bson.class), any(Bson.class))).thenReturn(RemedyTestSupport.modified(1));
        MongoCollection<Document> ordersCol = t.col("remedy_service_orders");
        doThrow(new IllegalStateException("boom")).when(ordersCol).insertOne(any(Document.class));
        assertThrows(IllegalStateException.class, () -> service.claimFreeRemedy(userId, sugId, itemId));
        ArgumentCaptor<Bson> updates = ArgumentCaptor.forClass(Bson.class);
        verify(t.col("remedy_suggestions"), times(2)).updateOne(any(Bson.class), updates.capture());
        assertTrue(((Document) updates.getAllValues().get(1)).toJson().contains("SUGGESTED"));
    }

    // ---- quote --------------------------------------------------------------------------------------------

    @Test
    void quoteRejectsAlreadyPurchasedAndHealsPaidOrders() {
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("_id", userId).append("name", "Asha"));
        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(suggestion(300, "PURCHASED", "SELF"));
        Map<String, Object> body = input(sugId, itemId);
        assertEquals("SERVICE_ALREADY_PURCHASED", assertThrows(RemedyFailure.class, () ->
                service.buildQuote(new Document("_id", userId), RemedyOrderService.Input.from(body), false)).getMessage());

        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(suggestion(300, "SUGGESTED", "SELF"));
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(new Document("_id", new ObjectId()));
        assertEquals("SERVICE_ALREADY_PURCHASED", assertThrows(RemedyFailure.class, () ->
                service.buildQuote(new Document("_id", userId), RemedyOrderService.Input.from(body), false)).getMessage());
        verify(t.col("remedy_suggestions")).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void suggestionQuoteCarriesTheHeldCommissionSnapshot() {
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("_id", userId).append("name", "Asha Rao")
                .append("details", new Document("phone", "+91 98765-43210")));
        when(store.findOne(eq("remedy_suggestions"), any(), any(), any())).thenReturn(suggestion(1000, "SUGGESTED", "SELF"));
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(null);
        when(store.byId(eq("consultants"), any(), any())).thenReturn(new Document("_id", refId).append("accountName", "Ref")
                .append("price", new Document("remedyPlatformShare", 40)));
        Map<String, Object> quote = service.buildQuote(new Document("_id", userId), RemedyOrderService.Input.from(input(sugId, itemId)), true);
        assertEquals("SUGGESTION", quote.get("sourceType"));
        assertEquals(1000L, quote.get("payableAmount"));
        assertEquals("SELF", quote.get("performerMode"));
        assertEquals(refId, quote.get("performerConsultantId"));
        Document devotee = (Document) quote.get("devoteeDetails");
        assertEquals("Asha Rao", devotee.get("devoteeName"));
        assertEquals("9876543210", devotee.get("phone"));
        Document commission = (Document) quote.get("commissionSnapshot");
        assertEquals(400L, commission.get("referrerAmount"));
        assertEquals(true, commission.get("held"));
        assertEquals("https://cdn.test/p.png", quote.get("primaryImageUrl"));
    }

    @Test
    void quoteRequiresDevoteeNameAndTenDigitPhoneWhenPaying() {
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("_id", userId));
        Map<String, Object> body = input(null, null);
        body.put("serviceId", new ObjectId().toHexString());
        assertEquals("DEVOTEE_NAME_REQUIRED", assertThrows(RemedyFailure.class, () ->
                service.buildQuote(new Document("_id", userId), RemedyOrderService.Input.from(body), true)).getMessage());
        body.put("devoteeDetails", Map.of("devoteeName", "A", "phone", "123"));
        assertEquals("VALID_PHONE_REQUIRED", assertThrows(RemedyFailure.class, () ->
                service.buildQuote(new Document("_id", userId), RemedyOrderService.Input.from(body), true)).getMessage());
    }

    @Test
    void deletedUserCannotQuote() {
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("_id", userId).append("isDeleted", true));
        assertEquals("USER_NOT_FOUND", assertThrows(RemedyFailure.class, () ->
                service.buildQuote(new Document("_id", userId), RemedyOrderService.Input.from(new LinkedHashMap<>()), false)).getMessage());
    }

    // ---- wallet payment -----------------------------------------------------------------------------------

    private Map<String, Object> paidQuote(double amount) {
        Map<String, Object> quote = new LinkedHashMap<>();
        quote.put("sourceType", "DIRECT_STORE");
        quote.put("itemKind", "REMEDY_ITEM");
        quote.put("title", "Rudra Abhishek");
        quote.put("payableAmount", amount);
        quote.put("price", amount);
        quote.put("performerMode", "DIRECT_STORE");
        quote.put("devoteeDetails", new Document("devoteeName", "Asha").append("phone", "9876543210"));
        quote.put("commissionSnapshot", new Document("price", amount).append("held", true).append("settled", false));
        return quote;
    }

    private RemedyOrderService.Input emptyInput() {
        return RemedyOrderService.Input.from(new LinkedHashMap<>());
    }

    @Test
    void walletPaymentFailsCleanlyWhenBalanceIsShort() {
        RemedyOrderService spy = spy(service);
        doReturn(paidQuote(100)).when(spy).buildQuote(any(), any(), eq(true));
        when(t.col("users").findOneAndUpdate(any(Bson.class), anyList(), any(FindOneAndUpdateOptions.class))).thenReturn(null);
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("wallet", 20));
        RemedyFailure failure = assertThrows(RemedyFailure.class, () -> spy.payWithWallet(new Document("_id", userId), emptyInput()));
        assertEquals("INSUFFICIENT_WALLET_BALANCE", failure.code());
        assertEquals(20L, failure.result().get("walletBalance"));
        assertEquals(100L, failure.result().get("required"));
        assertEquals(80L, failure.result().get("shortfall"));
        verify(t.col("wallet_transactions"), never()).insertOne(any(Document.class));
        verify(t.col("remedy_service_orders"), never()).insertOne(any(Document.class));
    }

    @Test
    void walletPaymentDebitsThenLedgersThenCreatesTheOrder() {
        RemedyOrderService spy = spy(service);
        doReturn(paidQuote(100)).when(spy).buildQuote(any(), any(), eq(true));
        MongoCollection<Document> users = t.col("users");
        when(users.findOneAndUpdate(any(Bson.class), anyList(), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("_id", userId).append("wallet", 50.0));

        Map<String, Object> out = spy.payWithWallet(new Document("_id", userId), emptyInput());

        InOrder sequence = inOrder(users, t.col("wallet_transactions"), t.col("remedy_service_orders"), notifier);
        sequence.verify(users).findOneAndUpdate(any(Bson.class), anyList(), any(FindOneAndUpdateOptions.class));
        sequence.verify(t.col("wallet_transactions")).insertOne(any(Document.class));
        sequence.verify(t.col("remedy_service_orders")).insertOne(any(Document.class));
        sequence.verify(notifier).notifyRemedyPurchase(any());

        ArgumentCaptor<Document> txCap = ArgumentCaptor.forClass(Document.class);
        verify(t.col("wallet_transactions")).insertOne(txCap.capture());
        assertEquals("remedy_service", txCap.getValue().get("transactionFor"));
        assertEquals(1, txCap.getValue().get("transactionType"));
        assertEquals(100, txCap.getValue().get("coins"));
        ArgumentCaptor<Document> orderCap = ArgumentCaptor.forClass(Document.class);
        verify(t.col("remedy_service_orders")).insertOne(orderCap.capture());
        Document saved = orderCap.getValue();
        assertEquals("WALLET", saved.get("paymentMethod"));
        assertEquals("PAID", saved.get("paymentStatus"));
        assertTrue(String.valueOf(saved.get("merchantOrderId")).startsWith("RMS-WALLET-"));
        assertEquals(txCap.getValue().get("_id"), saved.get("walletTransactionId"));
        assertEquals(50L, out.get("walletBalance"));
        assertEquals(saved.get("orderNo"), out.get("orderNo"));
        verify(t.col("wallet_transactions")).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void walletDebitFilterGuardsTheBalanceInsideTheSameWrite() {
        RemedyOrderService spy = spy(service);
        doReturn(paidQuote(75.5)).when(spy).buildQuote(any(), any(), eq(true));
        when(t.col("users").findOneAndUpdate(any(Bson.class), anyList(), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("wallet", 10));
        spy.payWithWallet(new Document("_id", userId), emptyInput());
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);
        verify(t.col("users")).findOneAndUpdate(filter.capture(), pipeline.capture(), any(FindOneAndUpdateOptions.class));
        String json = ((Document) filter.getValue()).toJson();
        assertTrue(json.contains("$gte") && json.contains("75.5"), json);
        assertTrue(((Document) pipeline.getValue().get(0)).toJson().contains("$subtract"));
    }

    @Test
    void walletOrderFailureRefundsTheDebitAndReleasesTheClaim() {
        RemedyOrderService spy = spy(service);
        Map<String, Object> quote = paidQuote(100);
        quote.put("suggestionId", sugId);
        quote.put("suggestionItemId", itemId);
        doReturn(quote).when(spy).buildQuote(any(), any(), eq(true));
        when(t.col("remedy_suggestions").updateOne(any(Bson.class), any(Bson.class))).thenReturn(RemedyTestSupport.modified(1));
        when(t.col("users").findOneAndUpdate(any(Bson.class), anyList(), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document("wallet", 0));
        MongoCollection<Document> ordersCol = t.col("remedy_service_orders");
        doThrow(new IllegalStateException("db down")).when(ordersCol).insertOne(any(Document.class));

        assertThrows(IllegalStateException.class, () -> spy.payWithWallet(new Document("_id", userId), emptyInput()));

        verify(t.col("users")).updateOne(any(Bson.class), any(Bson.class));
        ArgumentCaptor<Document> ledger = ArgumentCaptor.forClass(Document.class);
        verify(t.col("wallet_transactions"), times(2)).insertOne(ledger.capture());
        Document refund = ledger.getAllValues().get(1);
        assertEquals("refund", refund.get("transactionFor"));
        assertEquals(0, refund.get("transactionType"));
        verify(t.col("remedy_suggestions"), times(2)).updateOne(any(Bson.class), any(Bson.class));
        verify(notifier, never()).notifyRemedyPurchase(any());
    }

    @Test
    void walletPaymentOfAnAlreadyClaimedItemNeverDebits() {
        RemedyOrderService spy = spy(service);
        Map<String, Object> quote = paidQuote(100);
        quote.put("suggestionId", sugId);
        quote.put("suggestionItemId", itemId);
        doReturn(quote).when(spy).buildQuote(any(), any(), eq(true));
        when(t.col("remedy_suggestions").updateOne(any(Bson.class), any(Bson.class))).thenReturn(RemedyTestSupport.modified(0));
        assertEquals("SERVICE_ALREADY_PURCHASED", assertThrows(RemedyFailure.class,
                () -> spy.payWithWallet(new Document("_id", userId), emptyInput())).getMessage());
        verify(t.col("users"), never()).findOneAndUpdate(any(Bson.class), anyList(), any(FindOneAndUpdateOptions.class));
    }

    @Test
    void zeroAmountWalletPaymentFallsThroughToFreeClaim() {
        RemedyOrderService spy = spy(service);
        doReturn(paidQuote(0)).when(spy).buildQuote(any(), any(), eq(true));
        Map<String, Object> free = Map.of("alreadyPurchased", false);
        doReturn(free).when(spy).claimFreeServiceOrder(any(), any());
        assertEquals(free, spy.payWithWallet(new Document("_id", userId), emptyInput()));
        verify(t.col("users"), never()).findOneAndUpdate(any(Bson.class), anyList(), any(FindOneAndUpdateOptions.class));
    }

    // ---- completion request -------------------------------------------------------------------------------

    private Document paidOrder(String status, String completion) {
        return new Document("_id", new ObjectId()).append("orderNo", "RMS-1").append("orderStatus", status)
                .append("paymentStatus", "PAID").append("completionRequest", new Document("status", completion))
                .append("refundSnapshot", new Document("totalRefundPercent", 0))
                .append("commissionSnapshot", new Document("settled", false));
    }

    @Test
    void completionRequestSetsRequestedWithTrimmedNoteViaConditionalUpdate() {
        Document order = paidOrder("CONFIRMED", "NONE");
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(order);
        when(t.col("remedy_service_orders").findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenAnswer(inv -> new Document(order).append("completionRequest",
                        ((Document) ((Document) inv.getArgument(1)).get("$set")).get("completionRequest")));
        String note = " " + "x".repeat(600);
        Map<String, Object> out = service.requestCompletion(new ObjectId(), order.get("_id"), note);
        assertEquals(false, out.get("alreadyRequested"));
        Document request = (Document) out.get("completionRequest");
        assertEquals("REQUESTED", request.get("status"));
        assertEquals(500, ((String) request.get("note")).length());
        assertNull(request.get("reviewedAt"));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(t.col("remedy_service_orders")).findOneAndUpdate(filter.capture(), any(Bson.class), any(FindOneAndUpdateOptions.class));
        assertTrue(((Document) filter.getValue()).toJson().contains("REQUESTED"));
    }

    @Test
    void completionRequestIsIdempotent() {
        Document order = paidOrder("CONFIRMED", "REQUESTED");
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(order);
        Map<String, Object> out = service.requestCompletion(new ObjectId(), order.get("_id"), "again");
        assertEquals(true, out.get("alreadyRequested"));
        verify(t.col("remedy_service_orders"), never()).findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class));
    }

    @Test
    void completionRequestRacingAnotherRequestReportsAlreadyRequested() {
        Document order = paidOrder("CONFIRMED", "NONE");
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(order);
        when(t.col("remedy_service_orders").findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class))).thenReturn(null);
        when(store.byId(eq("remedy_service_orders"), any(), any())).thenReturn(paidOrder("CONFIRMED", "REQUESTED"));
        assertEquals(true, service.requestCompletion(new ObjectId(), order.get("_id"), "").get("alreadyRequested"));
    }

    @Test
    void completionRequestGuards() {
        ObjectId cons = new ObjectId();
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(null);
        assertEquals("SERVICE_ORDER_NOT_FOUND", assertThrows(RemedyFailure.class,
                () -> service.requestCompletion(cons, new ObjectId(), "")).getMessage());
        assertEquals("INVALID_REMEDY_ORDER_ID", assertThrows(RemedyFailure.class,
                () -> service.requestCompletion(cons, "bad", "")).getMessage());

        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(paidOrder("CANCELLED", "NONE"));
        assertEquals("CANCELLED_ORDER_CANNOT_REQUEST_COMPLETION", assertThrows(RemedyFailure.class,
                () -> service.requestCompletion(cons, new ObjectId(), "")).getMessage());

        Document refunded = paidOrder("CONFIRMED", "NONE");
        refunded.put("refundSnapshot", new Document("totalRefundPercent", 100));
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(refunded);
        assertEquals("FULLY_REFUNDED_ORDER_CANNOT_REQUEST_COMPLETION", assertThrows(RemedyFailure.class,
                () -> service.requestCompletion(cons, new ObjectId(), "")).getMessage());

        Document settled = paidOrder("COMPLETED", "APPROVED");
        settled.put("commissionSnapshot", new Document("settled", true));
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(settled);
        assertEquals("ORDER_ALREADY_COMPLETED_AND_SETTLED", assertThrows(RemedyFailure.class,
                () -> service.requestCompletion(cons, new ObjectId(), "")).getMessage());
    }

    // ---- admin sync ---------------------------------------------------------------------------------------

    @Test
    void adminSyncNotifiesDistinctRoomsWithCloseWindowOnCompleted() {
        ObjectId perf = new ObjectId();
        Document order = new Document("_id", new ObjectId()).append("orderNo", "RMS-9").append("userId", userId)
                .append("performerConsultantId", perf).append("referringConsultantId", perf).append("orderStatus", "COMPLETED")
                .append("threadId", new ObjectId());
        when(store.byId(eq("remedy_service_orders"), any(), any())).thenReturn(order);
        Map<String, Object> out = service.syncOrderStateFromAdmin(Map.of("orderId", order.get("_id").toString()));
        assertEquals(true, out.get("synced"));
        assertEquals(2, out.get("notifiedRooms"));
        assertEquals("COMPLETED", out.get("orderStatus"));
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(publisher).emitToRoom(eq("app"), eq(userId.toHexString()), eq("remedy_order_updated"), payload.capture());
        verify(publisher).emitToRoom(eq("app"), eq(perf.toHexString()), eq("remedy_order_updated"), any());
        Map<?, ?> data = (Map<?, ?>) payload.getValue();
        assertEquals("close_window", data.get("action"));
        assertEquals(true, data.get("isReadOnly"));
        assertEquals("RMS-9", data.get("orderNo"));
    }

    @Test
    void adminSyncReopenAndUnknownOrders() {
        Document order = new Document("_id", new ObjectId()).append("userId", userId).append("orderStatus", "CONFIRMED");
        when(store.byId(eq("remedy_service_orders"), any(), any())).thenReturn(order);
        service.syncOrderStateFromAdmin(Map.of("orderId", order.get("_id").toString()));
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(publisher).emitToRoom(eq("app"), anyString(), eq("remedy_order_updated"), payload.capture());
        assertEquals("reopen_window", ((Map<?, ?>) payload.getValue()).get("action"));

        assertEquals(false, service.syncOrderStateFromAdmin(Map.of()).get("synced"));
        when(store.byId(eq("remedy_service_orders"), any(), any())).thenReturn(null);
        assertEquals(false, service.syncOrderStateFromAdmin(Map.of("orderId", new ObjectId().toHexString())).get("synced"));
    }

    @Test
    void adminSyncSkipsSocketsWhenOutboundIsOff() {
        when(notifier.outboundEnabled()).thenReturn(false);
        Document order = new Document("_id", new ObjectId()).append("userId", userId).append("orderStatus", "COMPLETED");
        when(store.byId(eq("remedy_service_orders"), any(), any())).thenReturn(order);
        Map<String, Object> out = service.syncOrderStateFromAdmin(Map.of("orderId", order.get("_id").toString()));
        assertEquals(true, out.get("synced"));
        verify(publisher, never()).emitToRoom(anyString(), anyString(), anyString(), any());
    }

    // ---- order lists --------------------------------------------------------------------------------------

    @Test
    void serviceOrdersCarryUsageAndReadOnlyFlags() {
        ObjectId done = new ObjectId(), open = new ObjectId();
        when(store.find(eq("remedy_service_orders"), any(), any(), anyInt(), any())).thenReturn(List.of(
                new Document("_id", done).append("orderStatus", "COMPLETED").append("dailyCallLimitMinutes", 10),
                new Document("_id", open).append("orderStatus", "CONFIRMED")));
        when(usage.usageMap(any())).thenReturn(new RemedyUsageService.UsageMap("2026-12-18", 120, Map.of(done.toHexString(), 100L)));
        Map<String, Object> out = service.userServiceOrders(userId);
        List<?> list = (List<?>) out.get("list");
        Map<?, ?> first = (Map<?, ?>) list.get(0);
        assertEquals(true, first.get("isReadOnly"));
        assertEquals(10L, first.get("dailyLimitMinutes"));
        assertEquals(100L, first.get("usedSecondsToday"));
        assertEquals(500L, first.get("remainingSecondsToday"));
        Map<?, ?> second = (Map<?, ?>) list.get(1);
        assertEquals(120L, second.get("dailyLimitMinutes"));
        assertEquals(7200L, second.get("remainingSecondsToday"));
        assertEquals(2, out.get("total"));
        verify(threads).assignAll(any());
    }

    @Test
    void ensureThreadIsBlockedDuringAnActivePrivateCall() {
        when(store.findOne(eq("waitlists"), any(), any(), any())).thenReturn(new Document("_id", new ObjectId()));
        RemedyFailure failure = assertThrows(RemedyFailure.class,
                () -> service.ensureUserServiceOrderThread(userId, new ObjectId(), "", ""));
        assertEquals("ONGOING_PRIVATE_CALL", failure.code());
        assertEquals("You cannot open this option until you end your current consultation", failure.getMessage());
    }

    @Test
    void ensureThreadReturnsSessionStateForAnOwnedOrder() {
        ObjectId orderId = new ObjectId(), perf = new ObjectId();
        Document order = new Document("_id", orderId).append("userId", userId).append("performerConsultantId", perf)
                .append("title", "Puja").append("orderStatus", "COMPLETED").append("dailyCallLimitMinutes", 60);
        when(store.findOne(eq("waitlists"), any(), any(), any())).thenReturn(null);
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(order);
        when(threads.assignRemedyThreadToOrder(any())).thenReturn("thread-1");
        when(usage.dailyUsage(any(), any())).thenReturn(new LinkedHashMap<>(Map.of("dailyLimitMinutes", 60)));
        when(store.byId(eq("consultants"), eq(perf), any())).thenReturn(new Document("accountName", "Perf").append("profileImage", "x.png"));
        Map<String, Object> out = service.ensureUserServiceOrderThread(userId, orderId, "", "");
        assertEquals("thread-1", out.get("threadId"));
        assertEquals(true, out.get("isReadOnly"));
        assertEquals("COMPLETED", out.get("orderStatus"));
        assertEquals("Perf", out.get("performerName"));
        assertEquals(60, out.get("dailyLimitMinutes"));
    }

    @Test
    void ensureThreadForUnknownOrderFails() {
        when(store.findOne(eq("waitlists"), any(), any(), any())).thenReturn(null);
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(null);
        assertEquals("SERVICE_ORDER_NOT_FOUND", assertThrows(RemedyFailure.class,
                () -> service.ensureUserServiceOrderThread(userId, new ObjectId(), "", "")).getMessage());
    }

    // ---- online payment proxy -----------------------------------------------------------------------------

    @Test
    void onlinePaymentIsRefusedWhenTheProxyIsDisabled() {
        RemedyOrderService spy = spy(service);
        doReturn(paidQuote(100)).when(spy).buildQuote(any(), any(), eq(true));
        when(store.findOne(eq("seed_masters"), any(), any(), any())).thenReturn(null);
        when(payments.enabled()).thenReturn(false);
        assertEquals("REMEDY_ONLINE_PAYMENT_DISABLED", assertThrows(RemedyFailure.class, () ->
                spy.initiateOnlinePayment(new Document("_id", userId), "tok", "RAZORPAY", new RemedyOrderService.Input())).getMessage());
        verify(t.col("remedy_service_payment_intents"), never()).insertOne(any(Document.class));
    }

    @Test
    void onlinePaymentValidatesGatewayAndIntentLifecycle() {
        RemedyOrderService spy = spy(service);
        doReturn(paidQuote(100)).when(spy).buildQuote(any(), any(), eq(true));
        when(store.findOne(eq("seed_masters"), any(), any(), any())).thenReturn(
                new Document("data", new Document("activePaymentGateways", List.of("razorpay"))));
        when(payments.enabled()).thenReturn(true);
        assertEquals("INVALID_PAYMENT_GATEWAY", assertThrows(RemedyFailure.class, () ->
                spy.initiateOnlinePayment(new Document("_id", userId), "tok", "STRIPE", new RemedyOrderService.Input())).getMessage());
        assertEquals("PAYMENT_GATEWAY_DISABLED", assertThrows(RemedyFailure.class, () ->
                spy.initiateOnlinePayment(new Document("_id", userId), "tok", "paytm", new RemedyOrderService.Input())).getMessage());

        when(payments.create(any(), eq("tok"))).thenReturn(new LinkedHashMap<>(Map.of("orderId", "order_1")));
        Map<String, Object> out = spy.initiateOnlinePayment(new Document("_id", userId), "tok", "razorpay", new RemedyOrderService.Input());
        assertEquals("order_1", out.get("orderId"));
        ArgumentCaptor<Document> intent = ArgumentCaptor.forClass(Document.class);
        verify(t.col("remedy_service_payment_intents")).insertOne(intent.capture());
        assertEquals("RAZORPAY", intent.getValue().get("gateway"));
        assertEquals(10000L, intent.getValue().get("amountPaise"));
        assertEquals("INITIATED", intent.getValue().get("status"));
        assertTrue(String.valueOf(intent.getValue().get("merchantOrderId")).startsWith("RMS-"));
    }

    @Test
    void failedPaymentServiceInitMarksTheIntentFailed() {
        RemedyOrderService spy = spy(service);
        doReturn(paidQuote(100)).when(spy).buildQuote(any(), any(), eq(true));
        when(store.findOne(eq("seed_masters"), any(), any(), any())).thenReturn(null);
        when(payments.enabled()).thenReturn(true);
        when(payments.create(any(), any())).thenThrow(new RemedyFailure("gateway down"));
        assertThrows(RemedyFailure.class, () ->
                spy.initiateOnlinePayment(new Document("_id", userId), "tok", "RAZORPAY", new RemedyOrderService.Input()));
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(t.col("remedy_service_payment_intents")).updateOne(any(Bson.class), update.capture());
        assertTrue(((Document) update.getValue()).toJson().contains("PAYMENT_FAILED"));
    }

    @Test
    void confirmRequiresACreatedOrder() {
        when(payments.confirm(any(), any())).thenReturn(new LinkedHashMap<>(Map.of("pending", true)));
        assertEquals("PAYMENT_PENDING", assertThrows(RemedyFailure.class, () ->
                service.confirmOnlinePayment(new Document("_id", userId), "tok", new LinkedHashMap<>())).getMessage());
        when(payments.confirm(any(), any())).thenReturn(new LinkedHashMap<>(Map.of("message", "declined")));
        assertEquals("declined", assertThrows(RemedyFailure.class, () ->
                service.confirmOnlinePayment(new Document("_id", userId), "tok", new LinkedHashMap<>())).getMessage());
        ObjectId orderId = new ObjectId();
        when(payments.confirm(any(), any())).thenReturn(new LinkedHashMap<>(
                Map.of("orderCreated", true, "order", Map.of("_id", orderId.toHexString()))));
        when(store.byId(eq("remedy_service_orders"), any(), any())).thenReturn(new Document("_id", orderId).append("title", "T"));
        Object out = service.confirmOnlinePayment(new Document("_id", userId), "tok", new LinkedHashMap<>());
        assertTrue(out instanceof Document);
        verify(notifier).notifyRemedyPurchase(any());
    }
}
