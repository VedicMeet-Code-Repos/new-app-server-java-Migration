package com.vedicmeet.appserver.remedystudio;

import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.*;

/**
 * Emulates the Mongoose layer of the seven remedy models: {@code toJSON({virtuals:true})} output
 * (id, imageUrl, coverImageUrls, primaryImageUrl) and schema defaults for newly created documents.
 */
@Component
public class RemedyModels {
    private final String media;

    @Autowired
    public RemedyModels(AppConstants constants) {
        this(constants.mediaUrl);
    }

    public RemedyModels(String mediaBase) {
        this.media = mediaBase == null ? "" : mediaBase;
    }

    public String media(Object value) {
        return mediaUrl(media, value);
    }

    public List<String> mediaList(Object value) {
        List<String> out = new ArrayList<>();
        for (Object o : list(value)) out.add(media(o));
        return out;
    }

    private static Document copyWithId(Document raw) {
        Document json = new Document();
        if (raw == null) return json;
        json.putAll(raw);
        if (raw.get("_id") != null) json.put("id", String.valueOf(raw.get("_id")));
        return json;
    }

    public Document type(Document raw) {
        Document json = copyWithId(raw);
        json.putIfAbsent("subtitle", "");
        json.putIfAbsent("description", "");
        json.putIfAbsent("icon", "");
        json.putIfAbsent("image", "");
        json.putIfAbsent("sortOrder", 0);
        json.putIfAbsent("status", true);
        json.putIfAbsent("isDeleted", false);
        json.put("imageUrl", media(json.get("image")));
        return json;
    }

    public Document category(Document raw) {
        Document json = type(raw);
        json.putIfAbsent("suggestedConsultants", new ArrayList<>());
        return json;
    }

    public Document item(Document raw) {
        Document json = copyWithId(raw);
        json.putIfAbsent("description", "");
        json.putIfAbsent("coverImages", new ArrayList<>());
        json.putIfAbsent("tags", new ArrayList<>());
        json.putIfAbsent("whatsIncluded", new ArrayList<>());
        json.putIfAbsent("minPrice", 0);
        json.putIfAbsent("maxPrice", 0);
        json.putIfAbsent("defaultPrice", 0);
        json.putIfAbsent("noteTag", "");
        json.putIfAbsent("rating", "");
        json.putIfAbsent("reviews", "");
        json.put("applicableDays", applicableDays(json.get("applicableDays")));
        json.putIfAbsent("sortOrder", 0);
        json.putIfAbsent("status", true);
        json.putIfAbsent("isDeleted", false);
        images(json);
        return json;
    }

    private void images(Document json) {
        List<Object> covers = list(json.get("coverImages"));
        json.put("coverImageUrls", mediaList(covers));
        json.put("primaryImageUrl", media(covers.isEmpty() ? null : covers.get(0)));
    }

    public Document order(Document raw) {
        Document json = copyWithId(raw);
        images(json);
        return json;
    }

    /** Suggestion sub-document (items[]) as Mongoose toJSON renders it. */
    public Document suggestionItem(Document raw) {
        Document json = copyWithId(raw);
        json.putIfAbsent("description", "");
        json.putIfAbsent("coverImages", new ArrayList<>());
        json.putIfAbsent("tags", new ArrayList<>());
        json.putIfAbsent("whatsIncluded", new ArrayList<>());
        json.putIfAbsent("noteTag", "");
        json.putIfAbsent("rating", "");
        json.putIfAbsent("reviews", "");
        json.put("applicableDays", applicableDays(json.get("applicableDays")));
        json.putIfAbsent("minPrice", 0);
        json.putIfAbsent("maxPrice", 0);
        json.putIfAbsent("quotedPrice", 0);
        json.putIfAbsent("performerMode", "NONE");
        json.putIfAbsent("performerName", "");
        json.putIfAbsent("purchaseStatus", "SUGGESTED");
        json.putIfAbsent("purchasedAt", null);
        json.putIfAbsent("orderId", null);
        images(json);
        return json;
    }

    public Document suggestion(Document raw) {
        Document json = copyWithId(raw);
        List<Object> items = new ArrayList<>();
        for (Document it : docs(raw.get("items"))) items.add(suggestionItem(it));
        json.put("items", items);
        return json;
    }

    // ---- Mongoose create() defaults -------------------------------------------------------------------------

    public static Document emptyCommission() {
        return new Document("price", 0).append("referrerSharePercent", 0).append("referrerAmount", 0)
                .append("remainingBase", 0).append("performerSharePercent", 0).append("performerAmount", 0)
                .append("platformAmount", 0).append("held", true).append("settled", false).append("settledAt", null);
    }

    public static Document commissionWithDefaults(Object given) {
        Document out = emptyCommission();
        for (Map.Entry<String, Object> e : map(given).entrySet()) {
            if (out.containsKey(e.getKey())) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /** New remedy_service_orders row with the schema defaults Mongoose would apply. */
    public Document newOrder(Map<String, Object> p, String orderNo, Date now) {
        Document devotee = map(p.get("devoteeDetails")).isEmpty() ? new Document() : new Document(map(p.get("devoteeDetails")));
        List<Object> family = new ArrayList<>();
        for (Object m : list(devotee.get("familyMembers"))) {
            family.add(new Document("name", trim(map(m).get("name"))).append("_id", new ObjectId()));
        }
        Document devoteeDetails = new Document("devoteeName", trim(devotee.get("devoteeName")))
                .append("gotra", trim(devotee.get("gotra"))).append("place", trim(devotee.get("place")))
                .append("phone", trim(devotee.get("phone"))).append("dateOfBirth", trim(devotee.get("dateOfBirth")))
                .append("familyMembers", family).append("sankalp", trim(devotee.get("sankalp")));
        Document order = new Document();
        order.append("userId", p.get("userId")).append("orderNo", orderNo)
                .append("sourceType", orDefault(p.get("sourceType"), "DIRECT_STORE"))
                .append("suggestionId", p.get("suggestionId")).append("suggestionItemId", p.get("suggestionItemId"))
                .append("itemKind", orDefault(p.get("itemKind"), "REMEDY_ITEM"))
                .append("remedyTypeId", p.get("remedyTypeId"))
                .append("remedyTypeTitle", trim(p.get("remedyTypeTitle")))
                .append("remedyCategoryId", p.get("remedyCategoryId"))
                .append("remedyCategoryTitle", trim(p.get("remedyCategoryTitle")))
                .append("remedyItemId", p.get("remedyItemId"))
                .append("title", trim(p.get("title")))
                .append("description", str(p.get("description")))
                .append("coverImages", stringList(p.get("coverImages")))
                .append("tags", stringList(p.get("tags")))
                .append("whatsIncluded", stringList(p.get("whatsIncluded")))
                .append("noteTag", trim(p.get("noteTag")))
                .append("applicableDays", applicableDays(p.get("applicableDays")))
                .append("performerMode", orDefault(p.get("performerMode"), "DIRECT_STORE"))
                .append("referringConsultantId", p.get("referringConsultantId"))
                .append("performerConsultantId", p.get("performerConsultantId"))
                .append("performerName", trim(p.get("performerName")))
                .append("price", p.get("price") == null ? 0 : p.get("price"))
                .append("payableAmount", p.get("payableAmount") == null ? 0 : p.get("payableAmount"))
                .append("devoteeDetails", devoteeDetails)
                .append("paymentMethod", orDefault(p.get("paymentMethod"), "UPI_NETBANKING"))
                .append("paymentGateway", str(p.get("paymentGateway")))
                .append("paymentStatus", orDefault(p.get("paymentStatus"), "PAID"))
                .append("orderStatus", orDefault(p.get("orderStatus"), "CONFIRMED"))
                .append("paymentIntentId", p.get("paymentIntentId"))
                .append("walletTransactionId", p.get("walletTransactionId"))
                .append("merchantOrderId", str(p.get("merchantOrderId")))
                .append("gatewayOrderId", str(p.get("gatewayOrderId")))
                .append("gatewayTransactionId", str(p.get("gatewayTransactionId")))
                .append("paidAt", p.get("paidAt"))
                .append("threadId", p.get("threadId"))
                .append("dailyCallLimitMinutes", p.get("dailyCallLimitMinutes") == null ? 120 : p.get("dailyCallLimitMinutes"))
                .append("completedAt", null).append("completedByAdminId", null)
                .append("reopenedAt", null).append("reopenedByAdminId", null)
                .append("completionRequest", new Document("status", "NONE").append("requestedAt", null)
                        .append("requestedByConsultantId", null).append("note", "").append("reviewedAt", null))
                .append("commissionSnapshot", commissionWithDefaults(p.get("commissionSnapshot")))
                .append("refundSnapshot", new Document("totalRefundPercent", 0).append("totalRefundedAmount", 0)
                        .append("refundedFromReferrer", 0).append("refundedFromPerformer", 0)
                        .append("lastRefundAt", null).append("refunds", new ArrayList<>()))
                .append("createdAt", now).append("updatedAt", now).append("__v", 0);
        return order;
    }

    /** New wallet_transactions row with the schema defaults of WalletTransactionSchema. */
    public static Document newWalletTx(Map<String, Object> p, Date now) {
        Document tx = new Document("_id", new ObjectId());
        for (String key : List.of("userId", "consultantId")) if (p.containsKey(key) && p.get(key) != null) tx.append(key, p.get(key));
        tx.append("transactionId", null);
        if (p.get("walletDeductReason") != null) tx.append("walletDeductReason", p.get("walletDeductReason"));
        if (p.get("walletAddReason") != null) tx.append("walletAddReason", p.get("walletAddReason"));
        tx.append("invoiceURI", "")
                .append("transactionFor", p.get("transactionFor"))
                .append("userType", p.get("userType"))
                .append("coins", p.get("coins") == null ? 0 : p.get("coins"))
                .append("totalAmountPayToPlateform", 0)
                .append("planDuration", "")
                .append("transactionType", p.get("transactionType"))
                .append("isConsTransfer", Boolean.TRUE.equals(p.get("isConsTransfer")))
                .append("isPayout", false)
                .append("payoutDate", new Document("startDate", null).append("endDate", null))
                .append("meta", p.get("meta"))
                .append("createdAt", now).append("updatedAt", now).append("__v", 0);
        return tx;
    }

    private static Object orDefault(Object value, Object fallback) {
        return value == null || "".equals(value) ? fallback : value;
    }

    public static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }
}
