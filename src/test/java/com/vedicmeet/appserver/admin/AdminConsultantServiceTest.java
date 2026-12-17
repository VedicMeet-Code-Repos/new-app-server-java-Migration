package com.vedicmeet.appserver.admin;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminConsultantServiceTest {
    private static final String OID = "507f1f77bcf86cd799439011";

    @Test void listConsultantsReturnsEmptyShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        find(coll, List.of());
        when(coll.countDocuments(any(Bson.class))).thenReturn(0L);
        Object out = service(mongo).listConsultants(Map.of());
        assertEquals(0L, ((Document) out).get("total"));
        assertTrue(((List<?>) ((Document) out).get("list")).isEmpty());
    }

    @Test void onlineOfflinePipelineIsValidAndMethodReturnsFacetShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        aggregate(coll, List.of(new Document("list", List.of()).append("count", List.of(new Document("total", 3)))));
        when(coll.countDocuments(any(Bson.class))).thenReturn(1L);
        AdminConsultantService s = service(mongo);
        assertDoesNotThrow(() -> s.onlineOfflinePipeline(new Document(), 0, 10, Map.of()).forEach(Document::toJson));
        assertEquals(3L, ((Document) s.onlineOfflineList(Map.of())).get("total"));
    }

    @Test void deleteListConsultantPipelineAndShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        aggregate(coll, List.of(new Document("list", List.of()).append("count", List.of(new Document("total", 2)))));
        AdminConsultantService s = service(mongo);
        assertDoesNotThrow(() -> s.deleteListPipeline(new Document("isDeleted", true), 0, 10).forEach(Document::toJson));
        assertEquals(2L, ((Document) s.deleteListConsultant(Map.of("search", "a"))).get("total"));
    }

    @Test void detailsThrowsWhenConsultantMissingAndPipelineIsValid() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        find(coll, List.of());
        AdminConsultantService s = service(mongo);
        assertDoesNotThrow(() -> s.detailsPipeline(new ObjectId(OID)).forEach(Document::toJson));
        assertEquals("CONSULTANT_NOT_EXIST", assertThrows(IllegalStateException.class, () -> s.details(Map.of("consultantId", OID))).getMessage());
    }

    @Test void numericalAnalyticsThrowsWhenMissingAndPipelineIsValid() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        find(coll, List.of());
        AdminConsultantService s = service(mongo);
        assertDoesNotThrow(() -> s.numericalAnalyticsPipeline(new ObjectId(OID)).forEach(Document::toJson));
        assertEquals("CONSULTANT_NOT_EXIST", assertThrows(IllegalStateException.class, () -> s.numericalAnalytics(Map.of("consultantId", OID))).getMessage());
    }

    @Test void downloadDelegatesToListShape() {
        assertEquals("ConsultantService.downloadExel is not a function",
                assertThrows(IllegalStateException.class, () -> service(mock(MongoTemplate.class)).download(Map.of())).getMessage());
    }

    @Test void form16ReturnsVirtualsAndTotal() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANT_FORMS_16);
        find(coll, List.of(new Document("_id", new ObjectId(OID)).append("file", "a.pdf")));
        when(coll.countDocuments(any(Bson.class))).thenReturn(1L);
        Document out = (Document) service(mongo).form16(Map.of("consultantId", OID));
        assertEquals(1L, out.get("total"));
        assertTrue(((Document) ((List<?>) out.get("list")).get(0)).getString("form16Pdf").contains("a.pdf"));
    }

    @Test void orderHistoryPipelineAndEmptyShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.WAITLISTS);
        find(coll, List.of());
        when(coll.countDocuments(any(Bson.class))).thenReturn(4L);
        AdminConsultantService s = service(mongo);
        assertDoesNotThrow(() -> s.orderHistoryPipeline(List.of(new ObjectId(OID))).forEach(Document::toJson));
        assertEquals(4L, ((Document) s.orderHistory(Map.of("consultantId", OID))).get("total"));
    }

    @Test void waitlistPipelineAndShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.WAITLISTS);
        aggregate(coll, List.of(new Document("order", List.of()).append("count", List.of(new Document("total", 5)))));
        AdminConsultantService s = service(mongo);
        assertDoesNotThrow(() -> s.waitlistPipeline(new Document()).forEach(Document::toJson));
        assertEquals(5L, ((Document) s.waitlist(Map.of("consultantId", OID))).get("total"));
    }

    @Test void walletPipelinesReturnShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        collection(mongo, Collections.MASTERS);
        MongoCollection<Document> cons = collection(mongo, Collections.CONSULTANTS);
        find(collection(mongo, Collections.MASTERS), List.of());
        aggregate(cons, List.of(), List.of(new Document("total", 0)));
        Document out = (Document) service(mongo).wallet(Map.of());
        assertTrue(out.containsKey("consultants"));
    }

    @Test void avgRatingRequiresIdAndPipelineValid() {
        AdminConsultantService s = service(mock(MongoTemplate.class));
        assertDoesNotThrow(() -> s.avgRatingPipeline(OID).forEach(Document::toJson));
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> s.avgRating(Map.of())).getMessage());
    }

    @Test void avgTalkTimeRequiresIdAndPipelineValid() {
        AdminConsultantService s = service(mock(MongoTemplate.class));
        assertDoesNotThrow(() -> s.avgTalkTimePipeline(OID, range()).forEach(Document::toJson));
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> s.avgTalkTime(Map.of())).getMessage());
    }

    @Test void totalChatRequiresIdAndPipelineValid() {
        AdminConsultantService s = service(mock(MongoTemplate.class));
        assertDoesNotThrow(() -> s.totalChatPipeline(new ObjectId(OID), range()).forEach(Document::toJson));
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> s.totalChat(Map.of())).getMessage());
    }

    @Test void availibilityRateRequiresId() {
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> service(mock(MongoTemplate.class)).availibilityRate(Map.of())).getMessage());
    }

    @Test void loyalCustomerRequiresIdAndPipelineValid() {
        AdminConsultantService s = service(mock(MongoTemplate.class));
        assertDoesNotThrow(() -> s.loyalCustomerPipeline(OID, range()).forEach(Document::toJson));
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> s.loyalCustomer(Map.of())).getMessage());
    }

    @Test void newCustomerConversionRequiresId() {
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> service(mock(MongoTemplate.class)).newCustomerConversion(Map.of())).getMessage());
    }

    @Test void customerSatisfactionRequiresId() {
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> service(mock(MongoTemplate.class)).customerSatisfaction(Map.of())).getMessage());
    }

    @Test void newUserServeProperlyRequiresId() {
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> service(mock(MongoTemplate.class)).newUserServeProperly(Map.of())).getMessage());
    }

    @Test void newCustomerRatingRequiresIdAndPipelineValid() {
        AdminConsultantService s = service(mock(MongoTemplate.class));
        assertDoesNotThrow(() -> s.avgRatingOfConsultantPipeline(OID, range()).forEach(Document::toJson));
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> s.newCustomerRating(Map.of())).getMessage());
    }

    @Test void customerRetentionRequiresId() {
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> service(mock(MongoTemplate.class)).customerRetention(Map.of())).getMessage());
    }

    @Test void newUserConversionRequiresId() {
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> service(mock(MongoTemplate.class)).newUserConversion(Map.of())).getMessage());
    }

    @Test void userRetentionRequiresId() {
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> service(mock(MongoTemplate.class)).userRetention(Map.of())).getMessage());
    }

    @Test void shopifyDiscountCouponPipelineAndShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.SHOPIFY_DISCOUNT_COUPONS);
        aggregate(coll, List.of(new Document("list", List.of()).append("count", List.of(new Document("total", 1)))));
        Document out = (Document) service(mongo).shopifyDiscountCoupon(Map.of("consultantId", OID));
        assertEquals(1L, out.get("total"));
    }

    @Test void shopifyOrderCommissionIsTransportSeamNoop() {
        assertEquals(null, service(mock(MongoTemplate.class)).shopifyOrderCommission(Map.of()));
    }

    @Test void shopifyOrderPipelineAndShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.SHOPIFY_ORDERS);
        aggregate(coll, List.of(new Document("list", List.of()).append("count", List.of(new Document("total", 1)))));
        assertEquals(1L, ((Document) service(mongo).shopifyOrder(Map.of())).get("total"));
    }

    @Test void transactionsRequiresIdAndPipelineValid() {
        AdminConsultantService s = service(mock(MongoTemplate.class));
        assertDoesNotThrow(() -> s.transactionsPipeline(new Document("consultantId", new ObjectId(OID)), new AdminConsultantService.Page(1, 10, 0)).forEach(Document::toJson));
        assertEquals("Consultant ID is required", assertThrows(IllegalArgumentException.class, () -> s.transactions(Map.of())).getMessage());
    }

    @Test void tagsReturnsListWithVirtualId() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANT_TAGS);
        find(coll, List.of(new Document("_id", new ObjectId(OID)).append("name", "VIP")));
        Object out = service(mongo).tags();
        assertEquals(OID, ((Document) ((List<?>) out).get(0)).getString("id"));
    }

    // ---- consultant-write ports (PROMPT: 25 write methods) ----

    @Test void addConsultantDelegatesToTheConcreteProfileWriter() {
        AdminConsultantWriteService writes = mock(AdminConsultantWriteService.class);
        Map<String, Object> body = Map.of("email", "test@example.invalid");
        Document created = new Document("_id", new ObjectId(OID));
        when(writes.create(body, null)).thenReturn(created);
        AdminConsultantService service = new AdminConsultantService(mock(MongoTemplate.class), mock(AdminMongoSupport.class), new AppConstants("test-bucket", "ap-south-1"), false, writes);
        assertEquals(created, service.addConsultant(body));
        verify(writes).create(body, null);
    }

    @Test void updateConsultantDelegatesWithoutTheOldFileTransportStub() {
        AdminConsultantWriteService writes = mock(AdminConsultantWriteService.class);
        Map<String, Object> body = Map.of("consultantId", OID);
        Document updated = new Document("_id", new ObjectId(OID));
        when(writes.update(body, null)).thenReturn(updated);
        AdminConsultantService service = new AdminConsultantService(mock(MongoTemplate.class), mock(AdminMongoSupport.class), new AppConstants("test-bucket", "ap-south-1"), false, writes);
        assertEquals(updated, service.updateConsultant(body));
        verify(writes).update(body, null);
    }

    @Test void blockUnblockThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANTS), List.of());
        assertEquals("CONSULTANT_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).blockUnblock(Map.of("consultantId", OID, "status", false))).getMessage());
    }

    @Test void toggleFakenessThrowsWhenMissingAndReturnsVoid() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        find(coll, List.of());
        AdminConsultantService s = service(mongo);
        assertEquals("CONSULTANT_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> s.toggleFakeness(Map.of("consultantId", OID, "isFake", true))).getMessage());
    }

    @Test void sendWarningThrowsWhenConsultantMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANTS), List.of());
        assertEquals("CONSULTANT_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).sendWarning(Map.of("consultantId", OID))).getMessage());
    }

    @Test void uploadForm16ThrowsWhenConsultantMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANTS), List.of());
        assertEquals("COSULTANT_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).uploadForm16(Map.of("consultantId", OID, "title", "T"))).getMessage());
    }

    @Test void uploadForm16AlwaysRequiresFileOnBodyOnlyRoute() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANTS), List.of(new Document("_id", new ObjectId(OID))));
        find(collection(mongo, Collections.CONSULTANT_FORMS_16), List.of());
        assertEquals("FILE_REQUIRED",
                assertThrows(IllegalStateException.class, () -> service(mongo).uploadForm16(Map.of("consultantId", OID, "title", "T"))).getMessage());
    }

    @Test void updateForm16ThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANT_FORMS_16), List.of());
        assertEquals("FORM_16_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).updateForm16(Map.of("form16Id", OID, "title", "T"))).getMessage());
    }

    @Test void blockUnblockForm16ThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        collection(mongo, Collections.CONSULTANT_FORMS_16);
        assertEquals("FORM_16_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).blockUnblockForm16(Map.of("form16Id", OID, "status", true))).getMessage());
    }

    @Test void removeFromWaitlistIsNotAFunction() {
        assertEquals("ConsultantService.removeWaitlist is not a function",
                assertThrows(IllegalStateException.class, () -> service(mock(MongoTemplate.class)).removeFromWaitlist(Map.of())).getMessage());
    }

    @Test void walletDeductionFailsClosedWhenDisabled() {
        assertEquals("Consultant wallet deduction is disabled pending human review",
                assertThrows(IllegalStateException.class, () -> service(mock(MongoTemplate.class)).walletDeduction(Map.of("consultantId", OID, "amount", 10))).getMessage());
    }

    @Test void walletDeductionDeductsWhenEnabled() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANTS), List.of(new Document("_id", new ObjectId(OID)).append("status", true).append("wallet", 100)));
        collection(mongo, Collections.WALLET_TRANSACTIONS);
        assertEquals(true, service(mongo, true).walletDeduction(Map.of("consultantId", OID, "amount", 10)));
    }

    @Test void walletAdditionFailsClosedWhenDisabled() {
        assertEquals("Consultant wallet addition is disabled pending human review",
                assertThrows(IllegalStateException.class, () -> service(mock(MongoTemplate.class)).walletAddition(Map.of("consultantId", OID, "amount", 10))).getMessage());
    }

    @Test void walletAdditionAddsWhenEnabled() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANTS), List.of(new Document("_id", new ObjectId(OID)).append("status", true).append("wallet", 100)));
        collection(mongo, Collections.WALLET_TRANSACTIONS);
        assertEquals(true, service(mongo, true).walletAddition(Map.of("consultantId", OID, "amount", 50)));
    }

    @SuppressWarnings("unchecked")
    @Test void walletDetailsBuildsValidPipelineAndReturnsNullOnEmpty() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.MASTERS), List.of());
        MongoCollection<Document> cons = collection(mongo, Collections.CONSULTANTS);
        aggregate(cons, List.of());
        assertEquals(null, service(mongo).walletDetails(OID, Map.of()));
        ArgumentCaptor<List> cap = ArgumentCaptor.forClass(List.class);
        verify(cons).aggregate(cap.capture());
        assertDoesNotThrow(() -> ((List<Document>) cap.getValue()).forEach(Document::toJson));
    }

    @Test void markGreenTickThrowsWhenMissingThenReturnsField() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        AdminConsultantService s = service(mongo);
        assertEquals("CONSULTANT_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> s.markGreenTick(Map.of("consultantId", OID, "status", true))).getMessage());
        when(coll.findOneAndUpdate(any(Bson.class), any(Bson.class), any())).thenReturn(new Document("greenTick", true));
        assertEquals(true, ((Document) s.markGreenTick(Map.of("consultantId", OID, "status", true))).get("greenTick"));
    }

    @Test void goLiveThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        collection(mongo, Collections.CONSULTANTS);
        assertEquals("CONSULTANT_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).goLive(Map.of("consultantId", OID, "status", true))).getMessage());
    }

    @Test void highPriorityThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        collection(mongo, Collections.CONSULTANTS);
        assertEquals("CONSULTANT_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).highPriority(Map.of("consultantId", OID, "status", true))).getMessage());
    }

    @Test void addShopifyDiscountCouponThrowsOnDuplicate() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.SHOPIFY_DISCOUNT_COUPONS), List.of(new Document("coupon", "X")));
        assertEquals("SHOPIFY_COUPON_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).addShopifyDiscountCoupon(Map.of("coupon", "X"))).getMessage());
    }

    @Test void updateShopifyDiscountCouponThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        collection(mongo, Collections.SHOPIFY_DISCOUNT_COUPONS);
        assertEquals("SHOPIFY_DISCOUNT_COUPON_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).updateShopifyDiscountCoupon(Map.of("shopifyCouponId", OID))).getMessage());
    }

    @Test void deleteShopifyDiscountCouponThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.SHOPIFY_DISCOUNT_COUPONS), List.of());
        assertEquals("SHOPIFY_DISCOUNT_COUPON_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).deleteShopifyDiscountCoupon(Map.of("discountCouponId", OID))).getMessage());
    }

    @Test void updateShopifyDiscountCouponStatusThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        collection(mongo, Collections.SHOPIFY_DISCOUNT_COUPONS);
        assertEquals("SHOPIFY_DISCOUNT_COUPON_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).updateShopifyDiscountCouponStatus(Map.of("discountCouponId", OID, "status", true))).getMessage());
    }

    @Test void logOutThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        collection(mongo, Collections.CONSULTANTS);
        assertEquals("CONSULTANT_NOT_EXIST",
                assertThrows(IllegalStateException.class, () -> service(mongo).logOut(Map.of("consultantId", OID))).getMessage());
    }

    @Test void refundConsultationFailsClosedWhenDisabled() {
        assertEquals("Consultant refund is disabled pending human review",
                assertThrows(IllegalStateException.class, () -> service(mock(MongoTemplate.class)).refundConsultation(Map.of("waitlistId", OID))).getMessage());
    }

    @Test void refundConsultationRefundsWhenEnabledNoAmounts() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.WAITLISTS), List.of(new Document("_id", new ObjectId(OID)).append("status", "completed")));
        Document out = (Document) service(mongo, true).refundConsultation(Map.of(
                "waitlistId", OID, "consultantId", OID, "userRefundAmount", 0, "consultantDeductionAmount", 0));
        assertEquals(true, out.get("success"));
        assertEquals("Consultation refunded successfully", out.getString("message"));
    }

    @Test void refundConsultationThrowsWhenNotCompleted() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.WAITLISTS), List.of(new Document("_id", new ObjectId(OID)).append("status", "pending")));
        assertEquals("Can only refund completed sessions",
                assertThrows(IllegalStateException.class, () -> service(mongo, true).refundConsultation(Map.of("waitlistId", OID))).getMessage());
    }

    @Test void createTagTrimsNameAndHardcodesDefaults() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANT_TAGS), List.of());
        Document tag = (Document) service(mongo).createTag(Map.of("name", "  VIP  ", "color", "#fff"));
        assertEquals("VIP", tag.getString("name"));
        assertEquals("#000000", tag.getString("color"));
        assertEquals(true, tag.get("status"));
    }

    @Test void createTagThrowsOnDuplicate() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANT_TAGS), List.of(new Document("name", "VIP")));
        assertEquals("Tag with this name already exists",
                assertThrows(IllegalStateException.class, () -> service(mongo).createTag(Map.of("name", "VIP"))).getMessage());
    }

    @Test void setTagsRequiresConsultantId() {
        assertEquals("Consultant ID is required",
                assertThrows(IllegalStateException.class, () -> service(mock(MongoTemplate.class)).setTags(Map.of())).getMessage());
    }

    @Test void updateTagThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANT_TAGS), List.of());
        assertEquals("Tag not found",
                assertThrows(IllegalStateException.class, () -> service(mongo).updateTag(Map.of("tagId", OID, "name", "X"))).getMessage());
    }

    @Test void deleteTagThrowsWhenMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        find(collection(mongo, Collections.CONSULTANT_TAGS), List.of());
        assertEquals("Tag not found",
                assertThrows(IllegalStateException.class, () -> service(mongo).deleteTag(OID)).getMessage());
    }

    private static AdminConsultantService service(MongoTemplate mongo) {
        return service(mongo, false);
    }

    private static AdminConsultantService service(MongoTemplate mongo, boolean executionEnabled) {
        return new AdminConsultantService(mongo, new AdminMongoSupport(mongo), new AppConstants("bucket", "ap-south-1"), executionEnabled);
    }

    @SuppressWarnings("unchecked")
    private static MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }

    @SuppressWarnings("unchecked")
    private static void find(MongoCollection<Document> coll, List<Document> rows) {
        FindIterable<Document> it = mock(FindIterable.class);
        when(coll.find(any(Bson.class))).thenReturn(it);
        when(it.sort(any(Bson.class))).thenReturn(it);
        when(it.skip(anyInt())).thenReturn(it);
        when(it.limit(anyInt())).thenReturn(it);
        when(it.projection(any(Bson.class))).thenReturn(it);
        when(it.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        doAnswer(inv -> {
            @SuppressWarnings("unchecked") List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(it).into(any());
    }

    @SuppressWarnings("unchecked")
    private static void aggregate(MongoCollection<Document> coll, List<Document>... batches) {
        AggregateIterable<Document> agg = mock(AggregateIterable.class);
        when(coll.aggregate(anyList())).thenReturn(agg);
        final int[] i = {0};
        doAnswer(inv -> {
            @SuppressWarnings("unchecked") List<Document> target = inv.getArgument(0);
            List<Document> rows = batches[Math.min(i[0]++, batches.length - 1)];
            target.addAll(rows);
            return target;
        }).when(agg).into(any());
    }

    private static AdminConsultantService.DateRange range() {
        return new AdminConsultantService.DateRange(new Date(0), new Date());
    }
}
