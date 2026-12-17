package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;

import java.util.List;
import java.util.Objects;

/** Server-only authority captured before provider IO; never deserialized from a request. */
public final class PaymentConfirmationSnapshot {
    private static final List<String> FIELDS = List.of("_id", "orderId", "userId", "paymentMethod", "gateway", "paymentGateway",
            "paidAmount", "currency", "coins", "baseAmount", "gstAmount", "couponCode", "couponId", "extraCoins");
    private static final JsonWriterSettings JSON = JsonWriterSettings.builder().outputMode(JsonMode.EXTENDED).build();
    private final Document fields;
    private final String sourceStatus;

    private PaymentConfirmationSnapshot(Document source) {
        Document protectedFields = new Document();
        for (String key : FIELDS) if (source.containsKey(key)) protectedFields.put(key, source.get(key));
        fields = Document.parse(protectedFields.toJson(JSON));
        sourceStatus = source.getString("status");
        if (fields.get("_id") == null || fields.get("userId") == null || fields.get("orderId") == null) {
            throw new IllegalArgumentException("Invalid stored payment");
        }
    }

    public static PaymentConfirmationSnapshot capture(Document source) { return new PaymentConfirmationSnapshot(source); }
    public String orderId() { return fields.getString("orderId"); }

    public boolean matches(Document row) {
        if (row == null) return false;
        for (String key : FIELDS) {
            if (fields.containsKey(key) != row.containsKey(key) || !Objects.equals(fields.get(key), row.get(key))) return false;
        }
        // An authority captured for a no-op must not later authorize a reopened order.
        return !"INITIATED".equals(row.get("status")) || "INITIATED".equals(sourceStatus);
    }

    public Document claimFilter() {
        Document filter = new Document("status", "INITIATED");
        for (String key : FIELDS) {
            filter.put(key, fields.containsKey(key)
                    ? new Document("$eq", fields.get(key)).append("$exists", true)
                    : new Document("$exists", false));
        }
        return Document.parse(filter.toJson(JSON));
    }
}
