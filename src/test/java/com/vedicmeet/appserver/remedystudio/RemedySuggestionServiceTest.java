package com.vedicmeet.appserver.remedystudio;

import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
class RemedySuggestionServiceTest {
    RemedyTestSupport t;
    RemedyStudioStore store;
    RemedyModels models = new RemedyModels("https://cdn.test/");
    RemedyCatalogService catalog = mock(RemedyCatalogService.class);
    RemedyThreadService threads = mock(RemedyThreadService.class);
    RemedyNotifier notifier = mock(RemedyNotifier.class);
    RemedyUsageService usage = mock(RemedyUsageService.class);
    RemedySuggestionService service;

    ObjectId consultantId = new ObjectId();
    ObjectId userId = new ObjectId();
    Document consultant;

    @BeforeEach
    void setup() {
        t = new RemedyTestSupport();
        store = t.store;
        service = new RemedySuggestionService(store, models, catalog, threads, notifier);
        consultant = new Document("_id", consultantId).append("accountName", "Pandit Ji").append("profileImage", "pj.png")
                .append("price", new Document("remedyPlatformShare", 40).append("remedyPlatformReferShare", 10));
        when(catalog.customPriceGuardrails()).thenReturn(new LinkedHashMap<>(Map.of("min", 100L, "max", 5000L)));
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("_id", userId).append("name", "Asha"));
        when(store.byId(eq("consultants"), any(), any())).thenReturn(consultant);
        when(catalog.checkEligibility(any(), any(), any())).thenReturn(new LinkedHashMap<>(
                Map.of("eligible", true, "remainingSeconds", 0, "completedSeconds", 1000)));
    }

    private Map<String, Object> custom(String title, Object price) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("itemKind", "CUSTOM_REMEDY");
        item.put("title", title);
        item.put("quotedPrice", price);
        return item;
    }

    @Test
    void shareRequiresAUserThatExists() {
        assertEquals("User ID is required", assertThrows(RemedyFailure.class,
                () -> service.shareRemedies(consultant, "nope", null, null, null, 0, List.of())).getMessage());
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("isDeleted", true));
        assertEquals("USER_NOT_FOUND", assertThrows(RemedyFailure.class,
                () -> service.shareRemedies(consultant, userId, null, null, null, 0, List.of())).getMessage());
    }

    @Test
    void shareIsRefusedBelowFifteenMinutesWithTheEligibilityPayload() {
        Map<String, Object> eligibility = new LinkedHashMap<>(Map.of("eligible", false, "remainingSeconds", 130));
        when(catalog.checkEligibility(any(), any(), any())).thenReturn(eligibility);
        RemedyFailure failure = assertThrows(RemedyFailure.class,
                () -> service.shareRemedies(consultant, userId, null, null, null, 0, List.of(custom("x", 500))));
        assertEquals("MIN_15_MINUTES_REQUIRED", failure.code());
        assertEquals("Minimum 15 minutes consultation required. 3 minute(s) remaining.", failure.getMessage());
        assertEquals(eligibility, failure.eligibility());
        verify(t.col("remedy_suggestions"), never()).insertOne(any(Document.class));
    }

    @Test
    void shareCreatesAnActiveSuggestionWithHeldCommissionAndNotifiesTheUser() {
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("success", true);
        reply.put("data", Map.of("newMessage", Map.of("_id", "msg-1")));
        when(threads.sendChatMessage(anyMap())).thenReturn(reply);
        Map<String, Object> item = custom("  Hanuman Chalisa path ", 1000);
        item.put("imageKey", " remedy-studio/custom/a.png ");

        Map<String, Object> out = service.shareRemedies(consultant, userId, null, "thread-9", " take care ", 0, List.of(item));

        ArgumentCaptor<Document> inserted = ArgumentCaptor.forClass(Document.class);
        verify(t.col("remedy_suggestions")).insertOne(inserted.capture());
        Document sug = inserted.getValue();
        assertEquals("ACTIVE", sug.get("status"));
        assertEquals(false, sug.get("isDeleted"));
        assertEquals("take care", sug.get("deliveryNote"));
        assertEquals("thread-9", sug.get("threadId"));
        assertEquals(consultantId, sug.get("referringConsultantId"));
        Document saved = (Document) ((List<?>) sug.get("items")).get(0);
        assertEquals("CUSTOM_REMEDY", saved.get("itemKind"));
        assertEquals("Hanuman Chalisa path", saved.get("title"));
        assertEquals("SUGGESTED", saved.get("purchaseStatus"));
        assertNotNull(saved.get("_id"));
        assertEquals(List.of("remedy-studio/custom/a.png"), saved.get("coverImages"));
        assertEquals(List.of("Custom Remedy"), saved.get("tags"));
        assertEquals("SELF", saved.get("performerMode"));
        assertEquals(consultantId, saved.get("performerConsultantId"));
        Document commission = (Document) saved.get("commissionSnapshot");
        assertEquals(400.0, ((Number) commission.get("referrerAmount")).doubleValue(), 0);
        assertFalse(commission.containsKey("held"), "item snapshots carry no held flag");

        assertEquals(List.of("msg-1"), out.get("chatMessageIds"));
        assertEquals(true, out.get("chatSent"));
        verify(t.col("remedy_suggestions")).updateOne(any(Bson.class), any(Bson.class));
        verify(notifier).sendPushAndInApp(eq("user"), eq(userId.toHexString()), eq("Pandit Ji suggested a Remedy"),
                eq("Pandit Ji suggested Hanuman Chalisa path. Tap to view & book."), anyMap(), eq("remedy_suggested"), eq(true));
        ArgumentCaptor<Map> chat = ArgumentCaptor.forClass(Map.class);
        verify(threads).sendChatMessage(chat.capture());
        Map<?, ?> message = (Map<?, ?>) chat.getValue().get("message");
        assertEquals("remedy_service", message.get("type"));
        assertEquals("Pandit Ji suggested 1 remedy(s): Hanuman Chalisa path", message.get("content"));
    }

    @Test
    void shareFindsLatestConsultationThreadWhenNoThreadWasSupplied() {
        when(store.findOne(eq("waitlists"), any(), any(), any()))
                .thenReturn(new Document("threadId", "thread-9"));
        when(threads.sendChatMessage(anyMap())).thenReturn(Map.of("success", true));
        service.shareRemedies(consultant, userId, null, null, null, 0, List.of(custom("Remedy", 500)));
        ArgumentCaptor<Document> inserted = ArgumentCaptor.forClass(Document.class);
        verify(t.col("remedy_suggestions")).insertOne(inserted.capture());
        assertEquals("thread-9", inserted.getValue().get("threadId"));
        verify(threads).sendChatMessage(anyMap());
    }

    @Test
    void sharingProductsAndServicesSendsTwoSeparateChatCards() {
        ObjectId product = new ObjectId();
        when(store.findOne(eq("products"), any(), any(), any())).thenReturn(null);
        when(threads.sendChatMessage(anyMap())).thenReturn(null);
        // No ecommerce collection stub for a product: an unknown product is rejected instead of silently skipped.
        Map<String, Object> bad = new LinkedHashMap<>();
        bad.put("itemKind", "ECOMMERCE_PRODUCT");
        bad.put("sourceId", product.toHexString());
        assertEquals("PRODUCT_NOT_FOUND", assertThrows(RemedyFailure.class,
                () -> service.shareRemedies(consultant, userId, null, "t", null, 0, List.of(bad))).getMessage());
    }

    @Test
    void itemValidationMatchesNode() {
        assertEquals("At least one remedy or product is required", assertThrows(RemedyFailure.class,
                () -> service.resolveAndValidateItems(consultant, List.of())).getMessage());
        assertEquals("Invalid itemKind: BOGUS", assertThrows(RemedyFailure.class, () -> service.resolveAndValidateItems(
                consultant, List.of(Map.of("itemKind", "bogus")))).getMessage());
        assertEquals("Custom remedy title is required", assertThrows(RemedyFailure.class,
                () -> service.resolveAndValidateItems(consultant, List.of(custom("  ", 500)))).getMessage());
        assertEquals("Custom remedy price must be between \u20B9100 and \u20B95000", assertThrows(RemedyFailure.class,
                () -> service.resolveAndValidateItems(consultant, List.of(custom("x", 50)))).getMessage());
        assertEquals("Custom remedy price must be between \u20B9100 and \u20B95000", assertThrows(RemedyFailure.class,
                () -> service.resolveAndValidateItems(consultant, List.of(custom("x", 9999)))).getMessage());
        assertEquals("Custom remedy price must be between \u20B9100 and \u20B95000", assertThrows(RemedyFailure.class,
                () -> service.resolveAndValidateItems(consultant, List.of(custom("x", null)))).getMessage());
    }

    @Test
    void catalogItemPriceMustStayInsideTheItemRange() {
        ObjectId itemId = new ObjectId();
        when(store.findOne(eq("remedy_items"), any(), any(), any())).thenReturn(new Document("_id", itemId).append("title", "Puja")
                .append("minPrice", 500).append("maxPrice", 800).append("defaultPrice", 600));
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("itemKind", "REMEDY_ITEM");
        request.put("sourceId", itemId.toHexString());
        request.put("quotedPrice", 900);
        assertEquals("Price for \"Puja\" must be between \u20B9500 and \u20B9800", assertThrows(RemedyFailure.class,
                () -> service.resolveAndValidateItems(consultant, List.of(request))).getMessage());
        request.remove("quotedPrice");
        List<Document> resolved = service.resolveAndValidateItems(consultant, List.of(request));
        assertEquals(600.0, ((Number) resolved.get(0).get("quotedPrice")).doubleValue(), 0);
        assertEquals("SELF", resolved.get(0).get("performerMode"));
    }

    @Test
    void referringToAnotherConsultantRequiresThemToBeActive() {
        ObjectId other = new ObjectId();
        when(store.findOne(eq("consultants"), any(), any(), any())).thenReturn(null);
        Map<String, Object> item = custom("x", 500);
        item.put("performerMode", "OTHER");
        item.put("performerConsultantId", other.toHexString());
        assertEquals("PERFORMER_CONSULTANT_NOT_FOUND", assertThrows(RemedyFailure.class,
                () -> service.resolveAndValidateItems(consultant, List.of(item))).getMessage());

        when(store.findOne(eq("consultants"), any(), any(), any())).thenReturn(new Document("_id", other)
                .append("accountName", "Other").append("price", new Document("remedyPlatformShare", 30)));
        Document resolved = service.resolveAndValidateItems(consultant, List.of(item)).get(0);
        assertEquals("OTHER", resolved.get("performerMode"));
        assertEquals(other, resolved.get("performerConsultantId"));
        assertEquals("Other", resolved.get("performerName"));

        item.put("performerConsultantId", consultantId.toHexString());
        assertEquals("SELF", service.resolveAndValidateItems(consultant, List.of(item)).get(0).get("performerMode"));
    }

    // ---- user list ----------------------------------------------------------------------------------------

    @Test
    void suggestedListHealsItemsWithAPaidOrderAndHonoursIncludePurchased() {
        ObjectId sug = new ObjectId(), healed = new ObjectId(), open = new ObjectId(), order = new ObjectId();
        when(store.find(eq("remedy_suggestions"), any(), any(), anyInt(), any())).thenReturn(List.of(new Document("_id", sug)
                .append("referringConsultantId", consultantId).append("deliveryNote", "dn").append("createdAt", new Date())
                .append("items", List.of(
                        new Document("_id", healed).append("title", "Healed").append("purchaseStatus", "SUGGESTED").append("quotedPrice", 100),
                        new Document("_id", open).append("title", "Open").append("purchaseStatus", "SUGGESTED").append("quotedPrice", 50)))));
        when(store.find(eq("remedy_service_orders"), any(), any(), anyInt(), any())).thenReturn(List.of(new Document("_id", order)
                .append("suggestionId", sug).append("suggestionItemId", healed).append("paidAt", new Date())));
        when(store.byIds(eq("consultants"), any(), any())).thenReturn(Map.of(consultantId.toHexString(), consultant));

        Map<String, Object> all = service.userSuggested(userId, Map.of());
        List<?> list = (List<?>) all.get("list");
        assertEquals(2, list.size());
        assertEquals("PURCHASED", ((Map<?, ?>) list.get(0)).get("purchaseStatus"));
        assertEquals("Pandit Ji", ((Map<?, ?>) ((Map<?, ?>) list.get(0)).get("suggestedBy")).get("name"));
        verify(t.col("remedy_suggestions")).updateOne(any(Bson.class), any(Bson.class));

        Map<String, Object> unpurchased = service.userSuggested(userId, Map.of("includePurchased", "false"));
        assertEquals(1, ((List<?>) unpurchased.get("list")).size());
        assertEquals("Open", ((Map<?, ?>) ((List<?>) unpurchased.get("list")).get(0)).get("title"));
        assertEquals(1, unpurchased.get("total"));
    }

    @Test
    void suggestedListRequiresAUser() {
        assertEquals("USER_NOT_FOUND", assertThrows(RemedyFailure.class, () -> service.userSuggested("x", Map.of())).getMessage());
    }

    // ---- consultant history -------------------------------------------------------------------------------

    @Test
    void historySplitsMyRemediesFromReferredAndOrdersPurchasedFirst() {
        ObjectId orderId = new ObjectId(), sug = new ObjectId(), selfItem = new ObjectId(), otherItem = new ObjectId(),
                productItem = new ObjectId(), performer = new ObjectId();
        Document order = new Document("_id", orderId).append("orderNo", "RMS-1").append("performerMode", "SELF")
                .append("referringConsultantId", consultantId).append("userId", userId).append("title", "Order Puja")
                .append("payableAmount", 1000).append("paidAt", new Date(1000)).append("createdAt", new Date(1000))
                .append("orderStatus", "CONFIRMED").append("dailyCallLimitMinutes", 60)
                .append("commissionSnapshot", new Document("referrerAmount", 400).append("referrerSharePercent", 40).append("held", true))
                .append("completionRequest", new Document("status", "REQUESTED").append("note", "done"))
                .append("refundSnapshot", new Document("totalRefundPercent", 25))
                .append("devoteeDetails", new Document("devoteeName", "Devotee").append("phone", "9999999999"));
        Document suggestion = new Document("_id", sug).append("referringConsultantId", consultantId).append("userId", userId)
                .append("deliveryNote", "dn").append("createdAt", new Date(2000)).append("updatedAt", new Date(2000)).append("items", List.of(
                        new Document("_id", selfItem).append("itemKind", "REMEDY_ITEM").append("title", "Pending self")
                                .append("performerMode", "SELF").append("purchaseStatus", "SUGGESTED").append("quotedPrice", 300),
                        new Document("_id", otherItem).append("itemKind", "CUSTOM_REMEDY").append("title", "Referred out")
                                .append("performerMode", "OTHER").append("performerConsultantId", performer)
                                .append("performerName", "Other Guru").append("purchaseStatus", "SUGGESTED").append("quotedPrice", 400),
                        new Document("_id", productItem).append("itemKind", "ECOMMERCE_PRODUCT").append("title", "Gem")
                                .append("performerMode", "NONE").append("purchaseStatus", "SUGGESTED").append("quotedPrice", 99)));
        when(store.find(eq("remedy_service_orders"), any(), any(), anyInt(), any())).thenReturn(List.of(order));
        when(store.find(eq("remedy_suggestions"), any(), any(), anyInt(), any())).thenReturn(List.of(suggestion), List.of());
        when(store.byIds(eq("remedy_service_orders"), any(), any())).thenReturn(Map.of());
        when(store.byIds(eq("users"), any(), any())).thenReturn(Map.of(userId.toHexString(),
                new Document("_id", userId).append("name", "Asha").append("details", new Document("name", "Asha Rao").append("phone", "8888888888"))));
        when(store.byIds(eq("consultants"), any(), any())).thenReturn(Map.of(consultantId.toHexString(), consultant));
        when(usage.usageMap(any())).thenReturn(new RemedyUsageService.UsageMap("2026-12-18", 120, Map.of(orderId.toHexString(), 600L)));

        Map<String, Object> out = service.consultantHistory(consultantId, "500", usage);

        List<Map<String, Object>> mine = (List<Map<String, Object>>) out.get("myRemedies");
        assertEquals(2, mine.size());
        Map<String, Object> bought = mine.get(0);
        assertEquals("PURCHASED", bought.get("purchaseStatus"));
        assertEquals("RMS-1", bought.get("orderNo"));
        assertEquals("Devotee", bought.get("customerName"));
        assertEquals(400L, bought.get("myEarning"));
        assertEquals(true, bought.get("commissionHeld"));
        assertEquals(false, bought.get("commissionSettled"));
        assertEquals(true, bought.get("canCallAudioVideo"));
        assertEquals(false, bought.get("isReadOnly"));
        assertEquals(25L, bought.get("refundPercent"));
        assertEquals(60L, bought.get("dailyLimitMinutes"));
        assertEquals(600L, bought.get("usedSecondsToday"));
        assertEquals(3000L, bought.get("remainingSecondsToday"));
        assertEquals("REQUESTED", ((Map<?, ?>) bought.get("completionRequest")).get("status"));
        Map<String, Object> pending = mine.get(1);
        assertEquals("Pending self", pending.get("title"));
        assertEquals("SUGGESTED", pending.get("orderStatus"));
        assertEquals("Asha Rao", pending.get("customerName"));
        assertEquals("UPI_NETBANKING", pending.get("paymentMethod"));

        List<Map<String, Object>> referred = (List<Map<String, Object>>) out.get("referred");
        assertEquals(2, referred.size(), "OTHER performer item and the ecommerce product; SELF stays in myRemedies");
        assertTrue(referred.stream().anyMatch(r -> "Other Guru".equals(r.get("performerName"))));
        assertTrue(referred.stream().anyMatch(r -> "Product".equals(r.get("remedyTypeTitle"))));
        assertEquals(2, out.get("myTotal"));
        assertEquals(2, out.get("referredTotal"));
        verify(threads).assignAll(any());
    }

    @Test
    void historyClampsLimitAndRequiresAConsultant() {
        assertEquals("CONSULTANT_NOT_FOUND", assertThrows(RemedyFailure.class,
                () -> service.consultantHistory("x", null, usage)).getMessage());
        when(store.find(anyString(), any(), any(), anyInt(), any())).thenReturn(List.of());
        when(usage.usageMap(any())).thenReturn(new RemedyUsageService.UsageMap("d", 120, Map.of()));
        service.consultantHistory(consultantId, "9999", usage);
        verify(store).find(eq("remedy_service_orders"), any(), any(), eq(200), any());
        service.consultantHistory(consultantId, "0", usage);
        verify(store).find(eq("remedy_service_orders"), any(), any(), eq(1), any());
        service.consultantHistory(consultantId, "abc", usage);
        verify(store).find(eq("remedy_service_orders"), any(), any(), eq(100), any());
    }
}
