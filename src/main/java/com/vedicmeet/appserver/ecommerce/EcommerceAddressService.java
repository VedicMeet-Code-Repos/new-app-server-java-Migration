package com.vedicmeet.appserver.ecommerce;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/**
 * Store delivery options and saved shipping addresses (Node 554e0d9 EcommerceService.listDeliveryOptions,
 * listAddresses, saveAddress; models ecommerce_deliveries and ecommerce_addresses). They run under the same
 * switches as the Java cart (ECOMMERCE_CART_ENABLED, ECOMMERCE_CART_REVIEW_APPROVED, writes on, and
 * ownership ecommerce-cart = java), so the store screens move to Java together. Nothing here touches money.
 */
@Service
public class EcommerceAddressService {

    static final String DELIVERIES = "ecommerce_deliveries";
    static final String ADDRESSES = "ecommerce_addresses";

    private final MongoTemplate mongo;
    private final boolean enabled, writes, approved;
    private final String owner;

    public EcommerceAddressService(MongoTemplate mongo,
            @Value("${vedicmeet.ecommerce.cart-enabled:false}") boolean enabled,
            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writes,
            @Value("${vedicmeet.ecommerce.cart-review-approved:false}") boolean approved,
            @Value("${vedicmeet.ownership.ecommerce-cart:}") String owner) {
        this.mongo = mongo;
        this.enabled = enabled;
        this.writes = writes;
        this.approved = approved;
        this.owner = owner;
    }

    void requireOwnership() {
        if (!(enabled && writes && approved && "java".equals(owner))) {
            throw new Rejected("Java e-commerce cart is disabled");
        }
    }

    /** listDeliveryOptions(): active options, by sortOrder then oldest first; Mongoose adds the id virtual. */
    public List<Document> listDeliveryOptions() {
        requireOwnership();
        List<Document> rows = mongo.getCollection(DELIVERIES)
                .find(new Document("status", true).append("isDeleted", false))
                .sort(new Document("sortOrder", 1).append("createdAt", 1)).into(new ArrayList<>());
        for (Document row : rows) {
            if (row.get("_id") instanceof ObjectId oid) row.put("id", oid.toHexString());
        }
        return rows;
    }

    /** listAddresses(userId): default address first, then most recently updated. A guest has none. */
    public List<Document> listAddresses(ObjectId userId) {
        requireOwnership();
        if (userId == null) return new ArrayList<>();
        return mongo.getCollection(ADDRESSES).find(new Document("userId", userId).append("isDeleted", false))
                .sort(new Document("isDefault", -1).append("updatedAt", -1)).into(new ArrayList<>());
    }

    /** normalizeShipping(input): top-level fields win over input.shipping.*; label must be HOME, WORK or OTHER. */
    static Document normalizeShipping(Map<String, Object> input) {
        Object nested = input.get("shipping");
        Map<?, ?> shipping = nested instanceof Map<?, ?> m ? m : Map.of();
        String label = text(first(input.get("label"), shipping.get("label"), "HOME")).toUpperCase(Locale.ROOT);
        return new Document("fullName", pick(input, shipping, "fullName"))
                .append("address", pick(input, shipping, "address"))
                .append("landmark", pick(input, shipping, "landmark"))
                .append("city", pick(input, shipping, "city"))
                .append("pincode", pick(input, shipping, "pincode"))
                .append("phone", pick(input, shipping, "phone"))
                .append("state", pick(input, shipping, "state"))
                .append("label", Arrays.asList("HOME", "WORK", "OTHER").contains(label) ? label : "HOME");
    }

    private static String pick(Map<String, Object> input, Map<?, ?> shipping, String key) {
        return text(first(input.get(key), shipping.get(key))).strip();
    }

    private static String text(Object value) {
        return string(value).strip();
    }

    /** toBoolean(value, fallback): empty means fallback, else the string "true" (any case). */
    static boolean toBoolean(Object value, boolean fallback) {
        if (value == null || "".equals(value)) return fallback;
        if (value instanceof Boolean b) return b;
        return "true".equals(String.valueOf(value).toLowerCase(Locale.ROOT));
    }

    /** saveAddress(input, user): update the caller's address by id, or add one; keep one default; list them back. */
    public List<Document> saveAddress(Map<String, Object> input, ObjectId userId) {
        requireOwnership();
        if (userId == null) throw new Rejected("USER_NOT_FOUND");
        Document shipping = normalizeShipping(input);
        if (text(shipping.get("fullName")).isEmpty() || text(shipping.get("address")).isEmpty()
                || text(shipping.get("city")).isEmpty() || text(shipping.get("pincode")).isEmpty()) {
            throw new Rejected("SHIPPING_DETAILS_REQUIRED");
        }
        Date now = new Date();
        Document payload = new Document(shipping).append("userId", userId)
                .append("isDefault", toBoolean(input.get("isDefault"), false));

        Document address = null;
        ObjectId id = id(input.get("id"));
        if (id != null) {
            Document set = new Document(payload).append("updatedAt", now);
            address = mongo.getCollection(ADDRESSES).findOneAndUpdate(
                    new Document("_id", id).append("userId", userId).append("isDeleted", false),
                    new Document("$set", set), new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        }
        if (address == null) {
            long existing = mongo.getCollection(ADDRESSES)
                    .countDocuments(new Document("userId", userId).append("isDeleted", false));
            if (existing == 0) payload.put("isDefault", true);
            address = new Document("userId", userId).append("label", payload.get("label"))
                    .append("fullName", payload.get("fullName")).append("phone", payload.get("phone"))
                    .append("address", payload.get("address")).append("landmark", payload.get("landmark"))
                    .append("city", payload.get("city")).append("state", payload.get("state"))
                    .append("pincode", payload.get("pincode")).append("isDefault", payload.get("isDefault"))
                    .append("isDeleted", false).append("_id", new ObjectId())
                    .append("createdAt", now).append("updatedAt", now).append("__v", 0);
            mongo.getCollection(ADDRESSES).insertOne(address);
        }
        if (Boolean.TRUE.equals(address.get("isDefault"))) {
            mongo.getCollection(ADDRESSES).updateMany(
                    new Document("userId", userId).append("_id", new Document("$ne", address.get("_id")))
                            .append("isDeleted", false),
                    new Document("$set", new Document("isDefault", false)));
        }
        return listAddresses(userId);
    }
}
