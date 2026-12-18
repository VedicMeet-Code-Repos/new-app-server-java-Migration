package com.vedicmeet.appserver.remedystudio;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemedyModelsTest {
    private final RemedyModels models = new RemedyModels("https://cdn.test/");

    @Test
    void itemJsonAddsMongooseVirtuals() {
        ObjectId id = new ObjectId();
        Document json = models.item(new Document("_id", id).append("title", "Puja")
                .append("coverImages", List.of("a.png", "https://x/b.png")));
        assertEquals(id.toHexString(), json.get("id"));
        assertEquals(List.of("https://cdn.test/a.png", "https://x/b.png"), json.get("coverImageUrls"));
        assertEquals("https://cdn.test/a.png", json.get("primaryImageUrl"));
        assertEquals(true, json.get("status"));
        assertEquals(false, json.get("isDeleted"));
    }

    @Test
    void typeAndCategoryJsonHaveImageUrl() {
        assertEquals("https://cdn.test/t.png", models.type(new Document("_id", new ObjectId()).append("image", "t.png")).get("imageUrl"));
        assertEquals("", models.category(new Document("_id", new ObjectId())).get("imageUrl"));
    }

    @Test
    void newOrderAppliesSchemaDefaultsLikeMongoose() {
        Map<String, Object> payload = new LinkedHashMap<>();
        ObjectId user = new ObjectId();
        payload.put("userId", user);
        payload.put("title", "  Rudra Abhishek ");
        payload.put("price", 500);
        payload.put("payableAmount", 500);
        payload.put("devoteeDetails", new Document("devoteeName", " Asha ").append("phone", "9876543210")
                .append("familyMembers", List.of(new Document("name", "Ravi"))));
        Date now = new Date();
        Document order = models.newOrder(payload, "RMS-123456-789", now);

        assertEquals("RMS-123456-789", order.get("orderNo"));
        assertEquals("Rudra Abhishek", order.get("title"));
        assertEquals("DIRECT_STORE", order.get("sourceType"));
        assertEquals("REMEDY_ITEM", order.get("itemKind"));
        assertEquals("DIRECT_STORE", order.get("performerMode"));
        assertEquals("PAID", order.get("paymentStatus"));
        assertEquals("CONFIRMED", order.get("orderStatus"));
        assertEquals("UPI_NETBANKING", order.get("paymentMethod"));
        assertEquals(120, order.get("dailyCallLimitMinutes"));
        assertNull(order.get("threadId"));
        assertEquals("NONE", ((Document) order.get("completionRequest")).get("status"));
        Document commission = (Document) order.get("commissionSnapshot");
        assertEquals(true, commission.get("held"));
        assertEquals(false, commission.get("settled"));
        Document refund = (Document) order.get("refundSnapshot");
        assertEquals(0, refund.get("totalRefundPercent"));
        assertEquals(List.of(), refund.get("refunds"));
        Document devotee = (Document) order.get("devoteeDetails");
        assertEquals("Asha", devotee.get("devoteeName"));
        Document member = (Document) ((List<?>) devotee.get("familyMembers")).get(0);
        assertEquals("Ravi", member.get("name"));
        assertNotNull(member.get("_id"));
        assertEquals(now, order.get("createdAt"));
        assertEquals(0, order.get("__v"));
        assertFalse(order.containsKey("primaryImageUrl"));
    }

    @Test
    void newOrderIgnoresUnknownCommissionKeys() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", "x");
        payload.put("commissionSnapshot", new Document("price", 10).append("referrerAmount", 3).append("bogus", 1));
        Document commission = (Document) models.newOrder(payload, "n", new Date()).get("commissionSnapshot");
        assertEquals(10, commission.get("price"));
        assertEquals(3, commission.get("referrerAmount"));
        assertFalse(commission.containsKey("bogus"));
        assertEquals(true, commission.get("held"));
    }

    @Test
    void walletTransactionDefaultsMatchSchema() {
        Map<String, Object> fields = new LinkedHashMap<>();
        ObjectId user = new ObjectId();
        fields.put("userId", user);
        fields.put("userType", "user");
        fields.put("transactionFor", "remedy_service");
        fields.put("coins", 250);
        fields.put("transactionType", 1);
        fields.put("walletDeductReason", "Service booking: X");
        Document tx = RemedyModels.newWalletTx(fields, new Date());
        assertEquals(user, tx.get("userId"));
        assertNull(tx.get("transactionId"));
        assertEquals("", tx.get("invoiceURI"));
        assertEquals(false, tx.get("isConsTransfer"));
        assertEquals(false, tx.get("isPayout"));
        assertEquals(0, tx.get("totalAmountPayToPlateform"));
        assertEquals("remedy_service", tx.get("transactionFor"));
        assertTrue(tx.get("payoutDate") instanceof Document);
        assertFalse(tx.containsKey("consultantId"));
    }

    @Test
    void suggestionJsonDecoratesItems() {
        Document sug = new Document("_id", new ObjectId()).append("items", List.of(
                new Document("_id", new ObjectId()).append("title", "Item").append("coverImages", List.of("k.png"))));
        Document json = models.suggestion(sug);
        Document item = (Document) ((List<?>) json.get("items")).get(0);
        assertEquals("https://cdn.test/k.png", item.get("primaryImageUrl"));
        assertEquals("SUGGESTED", item.get("purchaseStatus"));
    }
}
