package com.vedicmeet.appserver.remedystudio;

import com.mongodb.MongoWriteException;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.ecommerce.EcommerceWalletStore;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static com.vedicmeet.appserver.ecommerce.EcommerceValues.first;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.numeric;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.string;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.truthy;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.*;

/** Service orders: quote, free claim, wallet payment, online-payment proxy, order lists, threads, completion, sync. */
@Service
public class RemedyOrderService {
    private static final Logger log = LoggerFactory.getLogger(RemedyOrderService.class);
    private static final List<String> GATEWAYS = List.of("PHONEPE", "RAZORPAY", "PAYTM", "PAYU");

    private final RemedyStudioStore store;
    private final RemedyModels models;
    private final RemedyCatalogService catalog;
    private final RemedySuggestionService suggestions;
    private final RemedyUsageService usage;
    private final RemedyThreadService threads;
    private final RemedyNotifier notifier;
    private final RemedyPaymentClient payments;
    private final ObjectProvider<SocketEventPublisher> sockets;

    public RemedyOrderService(RemedyStudioStore store, RemedyModels models, RemedyCatalogService catalog,
                              RemedySuggestionService suggestions, RemedyUsageService usage, RemedyThreadService threads,
                              RemedyNotifier notifier, RemedyPaymentClient payments,
                              ObjectProvider<SocketEventPublisher> sockets) {
        this.store = store;
        this.models = models;
        this.catalog = catalog;
        this.suggestions = suggestions;
        this.usage = usage;
        this.threads = threads;
        this.notifier = notifier;
        this.payments = payments;
        this.sockets = sockets;
    }

    // ---- devotee details ----------------------------------------------------------------------------------

    public Document normalizeDevoteeDetails(Object rawDetails, Document userDoc) {
        Map<String, Object> details = map(rawDetails);
        List<Object> members = new ArrayList<>();
        for (Object m : list(details.get("familyMembers"))) {
            String name = string(first(map(m).get("name"), m)).strip();
            if (truthy(name) && !name.isEmpty()) members.add(new Document("name", name));
        }
        String phone = str(first(details.get("phone"), path(userDoc, "details.phone"), userDoc == null ? null : userDoc.get("phone")))
                .replaceAll("[^\\d]", "");
        if (phone.length() > 10) phone = phone.substring(phone.length() - 10);
        return new Document("devoteeName", str(first(details.get("devoteeName"), details.get("name"),
                userDoc == null ? null : userDoc.get("name"), path(userDoc, "details.name"))).strip())
                .append("gotra", str(details.get("gotra")).strip())
                .append("place", str(details.get("place")).strip())
                .append("phone", phone)
                .append("dateOfBirth", str(details.get("dateOfBirth")).strip())
                .append("familyMembers", members)
                .append("sankalp", str(details.get("sankalp")).strip());
    }

    static void assertDevoteeDetails(Document details) {
        if (!truthy(details.get("devoteeName"))) throw new RemedyFailure("DEVOTEE_NAME_REQUIRED");
        if (!str(details.get("phone")).matches("^\\d{10}$")) throw new RemedyFailure("VALID_PHONE_REQUIRED");
    }

    // ---- quote --------------------------------------------------------------------------------------------

    public static class Input {
        public Object serviceId = "";
        public Object suggestionId = "";
        public Object itemId = "";
        public Object performerConsultantId = "";
        public Object devoteeDetails = new LinkedHashMap<String, Object>();

        public static Input from(Map<String, Object> body) {
            Input in = new Input();
            in.serviceId = first(body.get("serviceId"), body.get("productId"), "");
            in.suggestionId = str(body.get("suggestionId"));
            in.itemId = str(body.get("itemId"));
            in.performerConsultantId = first(body.get("performerConsultantId"), body.get("consultantId"), "");
            Object details = body.get("devoteeDetails");
            in.devoteeDetails = truthy(details) ? details : body;
            return in;
        }
    }

    private static Object orNull(Object v) {
        return truthy(v) ? v : null;
    }

    public Map<String, Object> buildQuote(Document user, Input in, boolean requireDevotee) {
        ObjectId userId = oid(user == null ? null : user.get("_id"));
        if (userId == null) throw new RemedyFailure("USER_NOT_FOUND");
        Document userDoc = store.byId(RemedyStudioStore.USERS, userId,
                RemedyStudioStore.fields("name", "details", "phone", "email", "wallet", "isDeleted"));
        if (userDoc == null || truthy(userDoc.get("isDeleted"))) throw new RemedyFailure("USER_NOT_FOUND");

        Document devotee = normalizeDevoteeDetails(in.devoteeDetails, userDoc);
        if (requireDevotee) assertDevoteeDetails(devotee);

        ObjectId sugId = oid(in.suggestionId);
        ObjectId sugItemId = oid(in.itemId);

        if (sugId != null && sugItemId != null) {
            Document suggestion = store.findOne(RemedyStudioStore.SUGGESTIONS,
                    new Document("_id", sugId).append("userId", userId).append("isDeleted", false), null, null);
            if (suggestion == null) throw new RemedyFailure("SUGGESTION_NOT_FOUND");
            Document item = itemOf(suggestion, sugItemId);
            if (item == null) throw new RemedyFailure("SUGGESTION_ITEM_NOT_FOUND");
            if ("ECOMMERCE_PRODUCT".equals(item.get("itemKind"))) throw new RemedyFailure("ECOMMERCE_PRODUCT_REQUIRES_STORE_CHECKOUT");
            if ("PURCHASED".equals(item.get("purchaseStatus"))) throw new RemedyFailure("SERVICE_ALREADY_PURCHASED");
            Document existingPaid = store.findOne(RemedyStudioStore.ORDERS, new Document("userId", userId)
                    .append("suggestionId", sugId).append("suggestionItemId", sugItemId).append("paymentStatus", "PAID"),
                    null, RemedyStudioStore.fields("paidAt", "createdAt"));
            if (existingPaid != null) {
                try {
                    store.c(RemedyStudioStore.SUGGESTIONS).updateOne(
                            new Document("_id", sugId).append("items._id", sugItemId),
                            new Document("$set", new Document("items.$.purchaseStatus", "PURCHASED")
                                    .append("items.$.orderId", existingPaid.get("_id"))
                                    .append("items.$.purchasedAt", first(existingPaid.get("paidAt"), existingPaid.get("createdAt"), new Date()))));
                } catch (RuntimeException ignored) {
                    // Node: .catch(() => {})
                }
                throw new RemedyFailure("SERVICE_ALREADY_PURCHASED");
            }
            Document referrer = store.byId(RemedyStudioStore.CONSULTANTS, suggestion.get("referringConsultantId"),
                    RemedyCatalogService.consultantFields("name accountName price.remedyPlatformShare price.remedyPlatformReferShare"));
            double price = Math.max(0, round2(item.get("quotedPrice")));
            String mode = "OTHER".equals(item.get("performerMode")) ? "OTHER" : "SELF";
            Document performer = "OTHER".equals(mode) && item.get("performerConsultantId") != null
                    ? store.byId(RemedyStudioStore.CONSULTANTS, item.get("performerConsultantId"),
                    RemedyCatalogService.consultantFields("name accountName price.remedyPlatformShare")) : null;
            Document snapshot = RemedyCommission.compute(price, referrer, performer, mode);
            Object referrerId = referrer != null ? referrer.get("_id") : suggestion.get("referringConsultantId");

            Map<String, Object> quote = new LinkedHashMap<>();
            quote.put("sourceType", "SUGGESTION");
            quote.put("suggestionId", suggestion.get("_id"));
            quote.put("suggestionItemId", item.get("_id"));
            quote.put("itemKind", item.get("itemKind"));
            quote.put("remedyTypeId", item.get("remedyTypeId"));
            quote.put("remedyTypeTitle", str(item.get("remedyTypeTitle")));
            quote.put("remedyCategoryId", item.get("remedyCategoryId"));
            quote.put("remedyCategoryTitle", str(item.get("remedyCategoryTitle")));
            quote.put("remedyItemId", item.get("sourceId"));
            quote.put("title", item.get("title"));
            quote.put("description", str(item.get("description")));
            quote.put("coverImages", item.get("coverImages") == null ? new ArrayList<>() : item.get("coverImages"));
            quote.put("primaryImageUrl", models.media(list(item.get("coverImages")).isEmpty() ? null : list(item.get("coverImages")).get(0)));
            quote.put("tags", item.get("tags") == null ? new ArrayList<>() : item.get("tags"));
            quote.put("whatsIncluded", item.get("whatsIncluded") == null ? new ArrayList<>() : item.get("whatsIncluded"));
            quote.put("noteTag", str(item.get("noteTag")));
            quote.put("applicableDays", item.get("applicableDays") == null ? zeroDays() : item.get("applicableDays"));
            quote.put("performerMode", mode);
            quote.put("referringConsultantId", referrerId);
            quote.put("performerConsultantId", first(item.get("performerConsultantId"), referrerId));
            quote.put("performerName", str(first(item.get("performerName"), performer == null ? null : performer.get("accountName"),
                    performer == null ? null : performer.get("name"), referrer == null ? null : referrer.get("accountName"),
                    referrer == null ? null : referrer.get("name"), "Consultant")));
            quote.put("price", out(price));
            quote.put("payableAmount", out(price));
            quote.put("dailyCallLimitMinutes", catalog.dailyCallLimitMinutes());
            quote.put("devoteeDetails", devotee);
            quote.put("commissionSnapshot", snapshot);
            return quote;
        }

        ObjectId serviceId = oid(in.serviceId);
        if (serviceId == null) throw new RemedyFailure("SERVICE_ID_REQUIRED");
        Document item = store.findOne(RemedyStudioStore.ITEMS, RemedyCatalogService.active().append("_id", serviceId), null, null);
        if (item == null) throw new RemedyFailure("REMEDY_ITEM_NOT_FOUND");
        Document type = store.byId(RemedyStudioStore.TYPES, item.get("remedyTypeId"), RemedyStudioStore.fields("title", "slug"));
        Document cat = store.byId(RemedyStudioStore.CATEGORIES, item.get("remedyCategoryId"), RemedyStudioStore.fields("title", "slug", "suggestedConsultants"));
        double price = Math.max(0, round2(num(item.get("defaultPrice")) > 0 ? item.get("defaultPrice") : item.get("minPrice")));

        Document performer = null;
        ObjectId requestedPerformer = oid(in.performerConsultantId);
        if (requestedPerformer != null) {
            performer = store.findOne(RemedyStudioStore.CONSULTANTS, RemedyCatalogService.active().append("_id", requestedPerformer), null,
                    RemedyCatalogService.consultantFields("name accountName profileImage price.remedyPlatformShare"));
            if (performer == null) throw new RemedyFailure("CONSULTANT_NOT_FOUND");
        } else if (requireDevotee) {
            throw new RemedyFailure("CONSULTANT_REQUIRED");
        }
        double performerPct = performer != null
                ? Math.max(0, Math.min(100, toNumber(path(performer, "price.remedyPlatformShare"), 30))) : 0;
        double performerAmount = price > 0 && performer != null ? round2(price * performerPct / 100) : 0;

        Map<String, Object> quote = new LinkedHashMap<>();
        quote.put("sourceType", "DIRECT_STORE");
        quote.put("suggestionId", null);
        quote.put("suggestionItemId", null);
        quote.put("itemKind", "REMEDY_ITEM");
        quote.put("remedyTypeId", type != null ? type.get("_id") : item.get("remedyTypeId"));
        quote.put("remedyTypeTitle", type == null ? "" : str(type.get("title")));
        quote.put("remedyCategoryId", cat != null ? cat.get("_id") : item.get("remedyCategoryId"));
        quote.put("remedyCategoryTitle", cat == null ? "" : str(cat.get("title")));
        quote.put("remedyItemId", item.get("_id"));
        quote.put("title", item.get("title"));
        quote.put("description", str(item.get("description")));
        quote.put("coverImages", item.get("coverImages") == null ? new ArrayList<>() : item.get("coverImages"));
        quote.put("primaryImageUrl", models.media(list(item.get("coverImages")).isEmpty() ? null : list(item.get("coverImages")).get(0)));
        quote.put("tags", item.get("tags") == null ? new ArrayList<>() : item.get("tags"));
        quote.put("whatsIncluded", item.get("whatsIncluded") == null ? new ArrayList<>() : item.get("whatsIncluded"));
        quote.put("noteTag", str(item.get("noteTag")));
        quote.put("applicableDays", item.get("applicableDays") == null ? zeroDays() : item.get("applicableDays"));
        quote.put("performerMode", "DIRECT_STORE");
        quote.put("referringConsultantId", null);
        quote.put("performerConsultantId", performer == null ? null : performer.get("_id"));
        quote.put("performerName", performer == null ? "" : str(first(performer.get("accountName"), performer.get("name"), "Consultant")));
        quote.put("price", out(price));
        quote.put("payableAmount", out(price));
        quote.put("dailyCallLimitMinutes", catalog.dailyCallLimitMinutes());
        quote.put("devoteeDetails", devotee);
        quote.put("commissionSnapshot", new Document("price", out(price)).append("referrerSharePercent", 0)
                .append("referrerAmount", 0).append("remainingBase", out(price))
                .append("performerSharePercent", out(performerPct)).append("performerAmount", out(performerAmount))
                .append("platformAmount", out(round2(price - performerAmount))).append("held", true)
                .append("settled", false).append("settledAt", null));
        return quote;
    }

    private static Document itemOf(Document suggestion, ObjectId itemId) {
        for (Document it : docs(suggestion.get("items"))) if (itemId.equals(it.get("_id"))) return it;
        return null;
    }

    // ---- order records ------------------------------------------------------------------------------------

    public Document createServiceOrderRecord(Map<String, Object> payload) {
        for (int attempt = 1; ; attempt++) {
            String orderNo = "RMS-" + lastChars(String.valueOf(System.currentTimeMillis()), 6) + "-"
                    + (100 + ThreadLocalRandom.current().nextInt(900));
            Document order = models.newOrder(payload, orderNo, new Date());
            order.put("_id", new ObjectId());
            try {
                store.c(RemedyStudioStore.ORDERS).insertOne(order);
                return order;
            } catch (MongoWriteException error) {
                if (error.getCode() != 11000 || attempt >= 3) throw error;
            }
        }
    }

    private static String lastChars(String s, int n) {
        return s.length() <= n ? s : s.substring(s.length() - n);
    }

    private Map<String, Object> merge(Object userId, Map<String, Object> quote, Map<String, Object> extra) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userId", userId);
        payload.putAll(quote);
        payload.putAll(extra);
        return payload;
    }

    /** Atomic claim of a suggestion item (state guard Node lacks): null when it was already purchased. */
    private boolean claimSuggestionItem(ObjectId sugId, ObjectId itemId, Date now) {
        return store.c(RemedyStudioStore.SUGGESTIONS).updateOne(
                new Document("_id", sugId).append("items", new Document("$elemMatch",
                        new Document("_id", itemId).append("purchaseStatus", new Document("$ne", "PURCHASED")))),
                new Document("$set", new Document("items.$.purchaseStatus", "PURCHASED").append("items.$.purchasedAt", now)))
                .getModifiedCount() == 1;
    }

    private void releaseSuggestionItem(ObjectId sugId, ObjectId itemId) {
        try {
            store.c(RemedyStudioStore.SUGGESTIONS).updateOne(
                    new Document("_id", sugId).append("items", new Document("$elemMatch",
                            new Document("_id", itemId).append("orderId", null))),
                    new Document("$set", new Document("items.$.purchaseStatus", "SUGGESTED").append("items.$.purchasedAt", null)));
        } catch (RuntimeException ignored) {
            // best effort; the item stays claimable by an operator
        }
    }

    // ---- free claims --------------------------------------------------------------------------------------

    public Map<String, Object> claimFreeRemedy(Object userIdRaw, Object suggestionIdRaw, Object itemIdRaw) {
        ObjectId userId = oid(userIdRaw);
        ObjectId sugId = oid(suggestionIdRaw);
        ObjectId itemId = oid(itemIdRaw);
        if (userId == null || sugId == null || itemId == null) throw new RemedyFailure("Invalid user, suggestion, or item ID");
        Document suggestion = store.findOne(RemedyStudioStore.SUGGESTIONS,
                new Document("_id", sugId).append("userId", userId).append("isDeleted", false), null, null);
        if (suggestion == null) throw new RemedyFailure("SUGGESTION_NOT_FOUND");
        Document item = itemOf(suggestion, itemId);
        if (item == null) throw new RemedyFailure("SUGGESTION_ITEM_NOT_FOUND");
        Document referrer = store.byId(RemedyStudioStore.CONSULTANTS, suggestion.get("referringConsultantId"),
                RemedyCatalogService.consultantFields(RemedySuggestionService.CONSULTANT_FIELDS));
        if ("PURCHASED".equals(item.get("purchaseStatus"))) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("alreadyPurchased", true);
            result.put("remedy", suggestions.formatUserSuggestionRow(suggestion, item, referrer));
            return result;
        }
        if ("ECOMMERCE_PRODUCT".equals(item.get("itemKind"))) throw new RemedyFailure("ECOMMERCE_PRODUCT_REQUIRES_STORE_CHECKOUT");
        if (num(item.get("quotedPrice")) > 0) throw new RemedyFailure("PAID_REMEDY_REQUIRES_PAYMENT");

        Date now = new Date();
        if (!claimSuggestionItem(sugId, itemId, now)) {
            Document fresh = store.byId(RemedyStudioStore.SUGGESTIONS, sugId, null);
            Document freshItem = fresh == null ? item : itemOf(fresh, itemId);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("alreadyPurchased", true);
            result.put("remedy", suggestions.formatUserSuggestionRow(suggestion, freshItem == null ? item : freshItem, referrer));
            return result;
        }
        Document order;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("userId", userId);
            payload.put("sourceType", "SUGGESTION");
            payload.put("suggestionId", suggestion.get("_id"));
            payload.put("suggestionItemId", item.get("_id"));
            payload.put("itemKind", item.get("itemKind"));
            payload.put("remedyTypeId", item.get("remedyTypeId"));
            payload.put("remedyTypeTitle", item.get("remedyTypeTitle"));
            payload.put("remedyCategoryId", item.get("remedyCategoryId"));
            payload.put("remedyCategoryTitle", item.get("remedyCategoryTitle"));
            payload.put("remedyItemId", item.get("sourceId"));
            payload.put("title", item.get("title"));
            payload.put("description", item.get("description"));
            payload.put("coverImages", item.get("coverImages"));
            payload.put("tags", item.get("tags"));
            payload.put("whatsIncluded", item.get("whatsIncluded"));
            payload.put("noteTag", item.get("noteTag"));
            payload.put("applicableDays", item.get("applicableDays"));
            payload.put("performerMode", "OTHER".equals(item.get("performerMode")) ? "OTHER" : "SELF");
            payload.put("referringConsultantId", suggestion.get("referringConsultantId"));
            payload.put("performerConsultantId", item.get("performerConsultantId"));
            payload.put("performerName", item.get("performerName"));
            payload.put("price", 0);
            payload.put("payableAmount", 0);
            payload.put("devoteeDetails", normalizeDevoteeDetails(new LinkedHashMap<>(), null));
            payload.put("paymentMethod", "FREE");
            payload.put("paymentGateway", "FREE");
            payload.put("paidAt", now);
            payload.put("commissionSnapshot", settledFree());
            payload.put("dailyCallLimitMinutes", catalog.dailyCallLimitMinutes());
            order = createServiceOrderRecord(payload);
        } catch (RuntimeException error) {
            releaseSuggestionItem(sugId, itemId);
            throw error;
        }
        threads.assignRemedyThreadToOrder(order);
        store.c(RemedyStudioStore.SUGGESTIONS).updateOne(new Document("_id", sugId).append("items._id", itemId),
                new Document("$set", new Document("items.$.orderId", order.get("_id"))
                        .append("items.$.commissionSnapshot", settledFreeItem(now)).append("updatedAt", new Date())));
        notifier.notifyRemedyPurchase(order);

        Document purchasedItem = new Document(item).append("purchaseStatus", "PURCHASED").append("purchasedAt", now)
                .append("orderId", order.get("_id"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("alreadyPurchased", false);
        result.put("remedy", suggestions.formatUserSuggestionRow(suggestion, purchasedItem, referrer));
        result.put("order", models.order(order));
        return result;
    }

    private static Document settledFree() {
        return new Document("price", 0).append("referrerSharePercent", 0).append("referrerAmount", 0)
                .append("remainingBase", 0).append("performerSharePercent", 0).append("performerAmount", 0)
                .append("platformAmount", 0).append("held", false).append("settled", true).append("settledAt", new Date());
    }

    private static Document settledFreeItem(Date now) {
        Document d = settledFree();
        d.remove("held");
        d.put("settledAt", now);
        return d;
    }

    public Map<String, Object> claimFreeServiceOrder(Document user, Input in) {
        ObjectId sugId = oid(in.suggestionId);
        ObjectId itemId = oid(in.itemId);
        if (sugId != null && itemId != null && !truthy(in.serviceId) && !truthy(in.performerConsultantId)
                && !truthy(map(in.devoteeDetails).get("devoteeName"))) {
            return claimFreeRemedy(user.get("_id"), sugId, itemId);
        }
        Map<String, Object> details = map(in.devoteeDetails);
        Map<String, Object> quote = buildQuote(user, in, truthy(details.get("devoteeName")) || truthy(details.get("phone")));
        if (num(quote.get("payableAmount")) > 0) throw new RemedyFailure("PAID_SERVICE_REQUIRES_PAYMENT");

        Date now = new Date();
        ObjectId qSug = oid(quote.get("suggestionId"));
        ObjectId qItem = oid(quote.get("suggestionItemId"));
        if (qSug != null && qItem != null && !claimSuggestionItem(qSug, qItem, now)) {
            throw new RemedyFailure("SERVICE_ALREADY_PURCHASED");
        }
        Document order;
        try {
            Document snap = new Document(map(quote.get("commissionSnapshot")));
            snap.put("held", false);
            snap.put("settled", true);
            snap.put("settledAt", now);
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("paymentMethod", "FREE");
            extra.put("paymentGateway", "FREE");
            extra.put("paymentStatus", "PAID");
            extra.put("orderStatus", "CONFIRMED");
            extra.put("paidAt", now);
            extra.put("commissionSnapshot", snap);
            extra.put("dailyCallLimitMinutes", truthy(quote.get("dailyCallLimitMinutes"))
                    ? quote.get("dailyCallLimitMinutes") : catalog.dailyCallLimitMinutes());
            order = createServiceOrderRecord(merge(user.get("_id"), quote, extra));
        } catch (RuntimeException error) {
            if (qSug != null && qItem != null) releaseSuggestionItem(qSug, qItem);
            throw error;
        }
        threads.assignRemedyThreadToOrder(order);
        if (qSug != null && qItem != null) {
            Document itemSnap = new Document(map(quote.get("commissionSnapshot")));
            itemSnap.remove("held");
            itemSnap.put("settled", true);
            itemSnap.put("settledAt", now);
            store.c(RemedyStudioStore.SUGGESTIONS).updateOne(new Document("_id", qSug).append("items._id", qItem),
                    new Document("$set", new Document("items.$.orderId", order.get("_id"))
                            .append("items.$.commissionSnapshot", itemSnap)));
        }
        notifier.notifyRemedyPurchase(order);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("alreadyPurchased", false);
        result.put("order", models.order(order));
        return result;
    }

    // ---- wallet payment -----------------------------------------------------------------------------------

    public Map<String, Object> payWithWallet(Document user, Input in) {
        Map<String, Object> quote = buildQuote(user, in, true);
        double amount = round2(quote.get("payableAmount"));
        if (amount <= 0) return claimFreeServiceOrder(user, in);

        ObjectId userId = oid(user.get("_id"));
        ObjectId qSug = oid(quote.get("suggestionId"));
        ObjectId qItem = oid(quote.get("suggestionItemId"));
        Date claimedAt = new Date();
        boolean claimed = false;
        if (qSug != null && qItem != null) {
            if (!claimSuggestionItem(qSug, qItem, claimedAt)) throw new RemedyFailure("SERVICE_ALREADY_PURCHASED");
            claimed = true;
        }

        Document updatedUser;
        try {
            updatedUser = store.c(RemedyStudioStore.USERS).findOneAndUpdate(EcommerceWalletStore.debitFilter(userId, amount),
                    EcommerceWalletStore.debitPipeline(amount), new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        } catch (RuntimeException error) {
            if (claimed) releaseSuggestionItem(qSug, qItem);
            throw error;
        }
        if (updatedUser == null) {
            if (claimed) releaseSuggestionItem(qSug, qItem);
            Document current = store.byId(RemedyStudioStore.USERS, userId, RemedyStudioStore.fields("wallet"));
            double balance = round2(current == null ? 0 : current.get("wallet"));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("walletBalance", out(balance));
            result.put("required", out(amount));
            result.put("shortfall", out(round2(amount - balance)));
            throw new RemedyFailure("INSUFFICIENT_WALLET_BALANCE", "INSUFFICIENT_WALLET_BALANCE", result, null);
        }

        String merchantOrderId = "RMS-WALLET-" + System.currentTimeMillis() + "-" + lastChars(userId.toHexString(), 6);
        Document walletTx = null;
        Document order = null;
        try {
            Map<String, Object> txFields = new LinkedHashMap<>();
            txFields.put("userId", userId);
            txFields.put("userType", "user");
            txFields.put("transactionFor", "remedy_service");
            txFields.put("coins", numeric(amount));
            txFields.put("transactionType", 1);
            txFields.put("walletDeductReason", "Service booking: " + quote.get("title"));
            txFields.put("meta", new Document("source", "remedy_service_wallet").append("merchantOrderId", merchantOrderId)
                    .append("title", quote.get("title")));
            walletTx = RemedyModels.newWalletTx(txFields, new Date());
            store.c(RemedyStudioStore.WALLET_TX).insertOne(walletTx);

            Date now = new Date();
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("paymentMethod", "WALLET");
            extra.put("paymentGateway", "WALLET");
            extra.put("paymentStatus", "PAID");
            extra.put("orderStatus", "CONFIRMED");
            extra.put("walletTransactionId", walletTx.get("_id"));
            extra.put("merchantOrderId", merchantOrderId);
            extra.put("gatewayOrderId", String.valueOf(walletTx.get("_id")));
            extra.put("gatewayTransactionId", String.valueOf(walletTx.get("_id")));
            extra.put("paidAt", now);
            order = createServiceOrderRecord(merge(userId, quote, extra));

            try {
                store.c(RemedyStudioStore.WALLET_TX).updateOne(new Document("_id", walletTx.get("_id")),
                        new Document("$set", new Document("meta", new Document("source", "remedy_service_wallet")
                                .append("merchantOrderId", merchantOrderId).append("title", quote.get("title"))
                                .append("serviceOrderId", order.get("_id")).append("orderNo", order.get("orderNo")))
                                .append("walletDeductReason", "Service booking " + order.get("orderNo"))
                                .append("updatedAt", new Date())));
            } catch (RuntimeException ignored) {
                // Node: walletTx.save().catch(() => {})
            }
            if (qSug != null && qItem != null) {
                store.c(RemedyStudioStore.SUGGESTIONS).updateOne(new Document("_id", qSug).append("items._id", qItem),
                        new Document("$set", new Document("items.$.purchaseStatus", "PURCHASED")
                                .append("items.$.purchasedAt", now).append("items.$.orderId", order.get("_id"))));
            }
            threads.assignRemedyThreadToOrder(order);
            notifier.notifyRemedyPurchase(order);
            // Consultant commission remains HELD until Admin marks the order COMPLETED.
        } catch (RuntimeException error) {
            if (order == null) {
                try {
                    store.c(RemedyStudioStore.USERS).updateOne(new Document("_id", userId),
                            new Document("$inc", new Document("wallet", numeric(amount))));
                    Map<String, Object> refund = new LinkedHashMap<>();
                    refund.put("userId", userId);
                    refund.put("userType", "user");
                    refund.put("transactionFor", "refund");
                    refund.put("coins", numeric(amount));
                    refund.put("transactionType", 0);
                    refund.put("walletAddReason", "Service wallet payment reversed " + merchantOrderId);
                    refund.put("meta", new Document("source", "remedy_service_wallet_refund").append("merchantOrderId", merchantOrderId));
                    store.c(RemedyStudioStore.WALLET_TX).insertOne(RemedyModels.newWalletTx(refund, new Date()));
                } catch (RuntimeException refundError) {
                    log.error("remedy wallet refund failed merchantOrderId={}", merchantOrderId);
                }
                if (claimed) releaseSuggestionItem(qSug, qItem);
            }
            throw error;
        }
        Document json = models.order(order);
        json.put("walletBalance", out(round2(updatedUser.get("wallet"))));
        return new LinkedHashMap<>(json);
    }

    // ---- online payment (payment-service proxy, default off) ---------------------------------------------

    private List<String> activeGateways() {
        List<String> defaults = List.of("paytm", "phonepe", "razorpay", "payu");
        Document seed = store.findOne(RemedyStudioStore.SEED_MASTERS, new Document("for", "userMasterSettings"), null,
                RemedyStudioStore.fields("data", "activePaymentGateways"));
        Object raw = first(path(seed, "data.activePaymentGateways"), seed == null ? null : seed.get("activePaymentGateways"));
        Object source = raw instanceof List<?> ? raw : defaults;
        List<String> out = new ArrayList<>();
        for (Object g : (List<?>) source) {
            String lower = String.valueOf(g).toLowerCase();
            if (defaults.contains(lower)) out.add(lower);
        }
        return out.isEmpty() ? defaults : out;
    }

    public Map<String, Object> initiateOnlinePayment(Document user, String userToken, Object gateway, Input in) {
        Map<String, Object> quote = buildQuote(user, in, true);
        double amount = round2(quote.get("payableAmount"));
        if (amount <= 0) throw new RemedyFailure("INVALID_PAYMENT_AMOUNT");
        String selected = str(first(gateway, "RAZORPAY")).toUpperCase();
        if (!GATEWAYS.contains(selected)) throw new RemedyFailure("INVALID_PAYMENT_GATEWAY");
        if (!activeGateways().contains(selected.toLowerCase())) throw new RemedyFailure("PAYMENT_GATEWAY_DISABLED");
        if (!payments.enabled()) throw new RemedyFailure("REMEDY_ONLINE_PAYMENT_DISABLED");

        ObjectId userId = oid(user.get("_id"));
        Date now = new Date();
        String merchantOrderId = "RMS-" + System.currentTimeMillis() + "-" + lastChars(userId.toHexString(), 6);
        Document intent = new Document("_id", new ObjectId()).append("userId", userId).append("merchantOrderId", merchantOrderId)
                .append("gatewayOrderId", "").append("gatewayTransactionId", "").append("gateway", selected)
                .append("status", "INITIATED").append("amount", out(amount)).append("amountPaise", Math.round(amount * 100))
                .append("currency", "INR").append("orderSnapshot", new Document(quote)).append("orderId", null)
                .append("paymentResponse", null).append("failureReason", "")
                .append("expiresAt", new Date(now.getTime() + 20 * 60 * 1000L))
                .append("createdAt", now).append("updatedAt", now).append("__v", 0);
        store.c(RemedyStudioStore.INTENTS).insertOne(intent);
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("paymentIntentId", String.valueOf(intent.get("_id")));
            body.put("gateway", selected);
            body.put("paymentGateway", selected);
            body.put("paymentMethod", selected.toLowerCase());
            return payments.create(body, userToken);
        } catch (RuntimeException error) {
            try {
                store.c(RemedyStudioStore.INTENTS).updateOne(new Document("_id", intent.get("_id")).append("orderId", null),
                        new Document("$set", new Document("status", "PAYMENT_FAILED")
                                .append("failureReason", str(first(error.getMessage(), "PAYMENT_INIT_FAILED")))
                                .append("updatedAt", new Date())));
            } catch (RuntimeException ignored) {
                // Node: .catch(() => {})
            }
            throw error;
        }
    }

    public Object confirmOnlinePayment(Document user, String userToken, Map<String, Object> input) {
        Map<String, Object> body = new LinkedHashMap<>(input);
        body.put("userId", String.valueOf(user.get("_id")));
        Map<String, Object> result = payments.confirm(body, userToken);
        if (!truthy(result.get("orderCreated")) || !truthy(result.get("order"))) {
            throw new RemedyFailure(truthy(result.get("pending")) ? "PAYMENT_PENDING"
                    : str(first(result.get("message"), "PAYMENT_FAILED")));
        }
        Object orderId = first(map(result.get("order")).get("_id"), result.get("orderId"));
        Document order = truthy(orderId) ? store.byId(RemedyStudioStore.ORDERS, orderId, null) : null;
        if (order != null) {
            threads.assignRemedyThreadToOrder(order);
            notifier.notifyRemedyPurchase(order);
            return models.order(order);
        }
        return result.get("order");
    }

    public Map<String, Object> failOnlinePayment(Document user, String userToken, Map<String, Object> input) {
        Map<String, Object> body = new LinkedHashMap<>(input);
        body.put("userId", String.valueOf(user.get("_id")));
        return payments.fail(body, userToken);
    }

    // ---- order lists --------------------------------------------------------------------------------------

    private Map<String, Object> usageFields(Document json, RemedyUsageService.UsageMap map) {
        double limitMins = num(json.get("dailyCallLimitMinutes")) != 0 ? num(json.get("dailyCallLimitMinutes")) : map.defaultLimitMinutes();
        long used = map.usedSeconds(String.valueOf(json.get("_id")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dailyLimitMinutes", out(limitMins));
        out.put("usedSecondsToday", used);
        out.put("remainingSecondsToday", (long) Math.max(0, limitMins * 60 - used));
        return out;
    }

    public Map<String, Object> userServiceOrders(Object userId) {
        ObjectId uid = oid(userId);
        if (uid == null) throw new RemedyFailure("USER_NOT_FOUND");
        List<Document> orders = store.find(RemedyStudioStore.ORDERS, new Document("userId", uid).append("paymentStatus", "PAID"),
                new Document("createdAt", -1), 0, null);
        threads.assignAll(orders);
        RemedyUsageService.UsageMap usageMap = usage.usageMap(orders.stream().map(o -> o.get("_id")).toList());
        List<Object> list = new ArrayList<>();
        for (Document o : orders) {
            Document json = models.order(o);
            json.putAll(usageFields(json, usageMap));
            json.put("isReadOnly", "COMPLETED".equals(json.get("orderStatus")));
            list.add(json);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", orders.size());
        return result;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> userMyRemedies(Object userId) {
        ObjectId uid = oid(userId);
        if (uid == null) throw new RemedyFailure("USER_NOT_FOUND");
        Map<String, Object> orders = userServiceOrders(uid);
        List<Document> suggestionDocs = store.find(RemedyStudioStore.SUGGESTIONS, new Document("userId", uid)
                .append("isDeleted", false).append("items.purchaseStatus", "PURCHASED"), new Document("updatedAt", -1), 0, null);
        Map<String, Document> referrers = store.byIds(RemedyStudioStore.CONSULTANTS,
                suggestionDocs.stream().map(d -> d.get("referringConsultantId")).toList(),
                RemedyCatalogService.consultantFields(RemedySuggestionService.CONSULTANT_FIELDS));

        List<Document> orderRows = (List<Document>) (List<?>) orders.get("list");
        Set<String> orderIds = new HashSet<>();
        Set<String> sugItemIds = new HashSet<>();
        List<Map<String, Object>> combined = new ArrayList<>();
        for (Document o : orderRows) {
            orderIds.add(String.valueOf(o.get("_id")));
            if (truthy(o.get("suggestionItemId"))) sugItemIds.add(String.valueOf(o.get("suggestionItemId")));
            Map<String, Object> row = new LinkedHashMap<>(o);
            row.put("orderId", String.valueOf(o.get("_id")));
            row.put("quotedPrice", out(num(o.get("payableAmount") != null ? o.get("payableAmount") : o.get("price"))));
            row.put("purchaseStatus", "PURCHASED");
            row.put("purchasedAt", truthy(o.get("paidAt")) ? o.get("paidAt") : o.get("createdAt"));
            row.put("isServiceOrder", true);
            combined.add(row);
        }
        for (Document doc : suggestionDocs) {
            Document referrer = referrers.get(String.valueOf(doc.get("referringConsultantId")));
            for (Document item : docs(doc.get("items"))) {
                if (!"PURCHASED".equals(item.get("purchaseStatus"))) continue;
                if ("ECOMMERCE_PRODUCT".equals(item.get("itemKind"))) continue;
                if (item.get("orderId") != null && orderIds.contains(String.valueOf(item.get("orderId")))) continue;
                if (sugItemIds.contains(String.valueOf(item.get("_id")))) continue;
                combined.add(suggestions.formatUserSuggestionRow(doc, item, referrer));
            }
        }
        combined.sort((a, b) -> Long.compare(time(first(b.get("purchasedAt"), b.get("suggestedAt"), b.get("createdAt"))),
                time(first(a.get("purchasedAt"), a.get("suggestedAt"), a.get("createdAt")))));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", combined);
        result.put("total", combined.size());
        return result;
    }

    private static long time(Object v) {
        return v instanceof Date d ? d.getTime() : 0L;
    }

    // ---- threads ------------------------------------------------------------------------------------------

    private static Document selfOrPerformer(ObjectId cons) {
        return new Document("$or", List.of(new Document("performerConsultantId", cons),
                new Document("performerMode", "SELF").append("referringConsultantId", cons)));
    }

    public Map<String, Object> ensureUserServiceOrderThread(Object userIdRaw, Object orderId, Object suggestionId, Object itemId) {
        ObjectId userId = oid(userIdRaw);
        if (userId == null) throw new RemedyFailure("USER_NOT_FOUND");
        Document ongoing = store.findOne(RemedyStudioStore.WAITLISTS, new Document("user_id", userId.toHexString())
                .append("used_for", "private_call").append("status", "progress"), null, RemedyStudioStore.fields("_id"));
        if (ongoing != null) {
            throw new RemedyFailure("You cannot open this option until you end your current consultation", "ONGOING_PRIVATE_CALL");
        }
        Document order = null;
        ObjectId cleanOrder = oid(orderId);
        ObjectId sugId = oid(suggestionId);
        ObjectId sugItem = oid(itemId);
        if (cleanOrder != null) {
            order = store.findOne(RemedyStudioStore.ORDERS, new Document("_id", cleanOrder).append("userId", userId)
                    .append("paymentStatus", "PAID"), null, null);
        } else if (sugId != null && sugItem != null) {
            order = store.findOne(RemedyStudioStore.ORDERS, new Document("userId", userId).append("suggestionId", sugId)
                    .append("suggestionItemId", sugItem).append("paymentStatus", "PAID"), null, null);
        }
        if (order == null && sugId != null && sugItem != null) {
            Document sug = store.findOne(RemedyStudioStore.SUGGESTIONS,
                    new Document("_id", sugId).append("userId", userId).append("isDeleted", false), null, null);
            Document item = sug == null ? null : itemOf(sug, sugItem);
            if (item != null && "PURCHASED".equals(item.get("purchaseStatus"))) {
                Object consId = first(item.get("performerConsultantId"), sug.get("referringConsultantId"));
                String threadId = threads.resolveSharedThread(userId, consId, sugId, null, null);
                Document cons = truthy(consId) ? store.byId(RemedyStudioStore.CONSULTANTS, consId,
                        RemedyCatalogService.consultantFields("name accountName profileImage")) : null;
                int limit = catalog.dailyCallLimitMinutes();
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("order", null);
                result.put("threadId", threadId);
                result.put("orderStatus", "CONFIRMED");
                result.put("isReadOnly", false);
                result.put("dailyLimitMinutes", limit);
                result.put("usedSecondsToday", 0);
                result.put("remainingSecondsToday", limit * 60);
                result.put("performerName", str(first(item.get("performerName"), cons == null ? null : cons.get("accountName"),
                        cons == null ? null : cons.get("name"), "Consultant")));
                result.put("performerImage", cons == null ? "" : str(cons.get("profileImage")));
                result.put("title", str(first(item.get("title"), "Remedy Service")));
                return result;
            }
        }
        if (order == null) throw new RemedyFailure("SERVICE_ORDER_NOT_FOUND");
        String threadId = threads.assignRemedyThreadToOrder(order);
        Object performerId = first(order.get("performerConsultantId"), order.get("referringConsultantId"));
        Map<String, Object> dayUsage = usage.dailyUsage(order.get("_id"), order.get("dailyCallLimitMinutes"));
        Document cons = truthy(performerId) ? store.byId(RemedyStudioStore.CONSULTANTS, performerId,
                RemedyCatalogService.consultantFields("name accountName profileImage")) : null;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order", models.order(order));
        result.put("threadId", threadId);
        result.put("orderStatus", str(first(order.get("orderStatus"), "CONFIRMED")));
        result.put("isReadOnly", "COMPLETED".equals(order.get("orderStatus")));
        result.putAll(dayUsage);
        result.put("performerName", str(first(order.get("performerName"), cons == null ? null : cons.get("accountName"),
                cons == null ? null : cons.get("name"), "Consultant")));
        result.put("performerImage", cons == null ? "" : str(cons.get("profileImage")));
        result.put("title", str(first(order.get("title"), "Remedy Service")));
        return result;
    }

    public Map<String, Object> ensureConsultantRemedyThread(Object consultantId, Object orderId) {
        ObjectId cons = oid(consultantId);
        ObjectId cleanOrder = oid(orderId);
        if (cons == null || cleanOrder == null) throw new RemedyFailure("SERVICE_ORDER_NOT_FOUND");
        Document filter = new Document("_id", cleanOrder).append("paymentStatus", "PAID").append("$or", selfOrPerformer(cons).get("$or"));
        Document order = store.findOne(RemedyStudioStore.ORDERS, filter, null, null);
        if (order == null) throw new RemedyFailure("SERVICE_ORDER_NOT_FOUND");
        String threadId = threads.assignRemedyThreadToOrder(order);
        Map<String, Object> dayUsage = usage.dailyUsage(order.get("_id"), order.get("dailyCallLimitMinutes"));
        Document user = store.byId(RemedyStudioStore.USERS, order.get("userId"), RemedyStudioStore.fields("name", "details.name", "profileImage"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order", models.order(order));
        result.put("threadId", threadId);
        result.put("orderStatus", str(first(order.get("orderStatus"), "CONFIRMED")));
        result.put("isReadOnly", "COMPLETED".equals(order.get("orderStatus")));
        result.putAll(dayUsage);
        result.put("customerName", str(first(path(order, "devoteeDetails.devoteeName"), path(user, "details.name"),
                user == null ? null : user.get("name"), "Customer")));
        result.put("customerImage", user == null ? "" : str(user.get("profileImage")));
        result.put("title", str(first(order.get("title"), "Remedy Service")));
        return result;
    }

    // ---- completion request -------------------------------------------------------------------------------

    public Map<String, Object> requestCompletion(Object consultantId, Object orderId, Object note) {
        ObjectId cons = oid(consultantId);
        ObjectId cleanOrder = oid(orderId);
        if (cons == null || cleanOrder == null) throw new RemedyFailure("INVALID_REMEDY_ORDER_ID");
        Document filter = new Document("_id", cleanOrder).append("paymentStatus", "PAID").append("$or", selfOrPerformer(cons).get("$or"));
        Document order = store.findOne(RemedyStudioStore.ORDERS, filter, null, null);
        if (order == null) throw new RemedyFailure("SERVICE_ORDER_NOT_FOUND");
        if ("CANCELLED".equals(order.get("orderStatus"))) throw new RemedyFailure("CANCELLED_ORDER_CANNOT_REQUEST_COMPLETION");
        if (num(path(order, "refundSnapshot.totalRefundPercent")) >= 100) {
            throw new RemedyFailure("FULLY_REFUNDED_ORDER_CANNOT_REQUEST_COMPLETION");
        }
        if ("COMPLETED".equals(order.get("orderStatus")) && truthy(path(order, "commissionSnapshot.settled"))) {
            throw new RemedyFailure("ORDER_ALREADY_COMPLETED_AND_SETTLED");
        }
        if ("REQUESTED".equals(path(order, "completionRequest.status"))) return alreadyRequested(order);

        Date now = new Date();
        String cleanNote = str(note).strip();
        if (cleanNote.length() > 500) cleanNote = cleanNote.substring(0, 500);
        Document request = new Document("status", "REQUESTED").append("requestedAt", now)
                .append("requestedByConsultantId", cons).append("note", cleanNote).append("reviewedAt", null);
        // Conditional update: a concurrent request (or admin move to CANCELLED) cannot be overwritten blindly.
        Document updated = store.c(RemedyStudioStore.ORDERS).findOneAndUpdate(
                new Document("_id", order.get("_id")).append("completionRequest.status", new Document("$ne", "REQUESTED"))
                        .append("orderStatus", new Document("$ne", "CANCELLED")),
                new Document("$set", new Document("completionRequest", request).append("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (updated == null) {
            Document fresh = store.byId(RemedyStudioStore.ORDERS, order.get("_id"), null);
            if (fresh != null && "REQUESTED".equals(path(fresh, "completionRequest.status"))) return alreadyRequested(fresh);
            throw new RemedyFailure("CANCELLED_ORDER_CANNOT_REQUEST_COMPLETION");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("alreadyRequested", false);
        result.put("orderId", String.valueOf(order.get("_id")));
        result.put("orderNo", str(order.get("orderNo")));
        result.put("completionRequest", updated.get("completionRequest") == null ? request : updated.get("completionRequest"));
        return result;
    }

    private Map<String, Object> alreadyRequested(Document order) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("alreadyRequested", true);
        result.put("orderId", String.valueOf(order.get("_id")));
        result.put("orderNo", str(order.get("orderNo")));
        result.put("completionRequest", order.get("completionRequest"));
        return result;
    }

    // ---- admin sync ---------------------------------------------------------------------------------------

    /**
     * Node syncOrderStateFromAdmin. The socket fan-out is ported; closing live remedy waitlists
     * (CallManager.handleCallTimeout / cancelCall) is NOT: Java never creates remedy_session waitlists yet.
     */
    public Map<String, Object> syncOrderStateFromAdmin(Map<String, Object> input) {
        ObjectId orderId = oid(input.get("orderId"));
        Map<String, Object> result = new LinkedHashMap<>();
        if (orderId == null) {
            result.put("synced", false);
            return result;
        }
        Document order = store.byId(RemedyStudioStore.ORDERS, orderId, null);
        if (order == null) {
            result.put("synced", false);
            return result;
        }
        String status = str(first(order.get("orderStatus"), input.get("orderStatus"), "CONFIRMED"));
        String action = str(input.get("action"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", String.valueOf(order.get("_id")));
        payload.put("orderNo", str(order.get("orderNo")));
        payload.put("threadId", str(first(order.get("threadId"), input.get("threadId"))));
        payload.put("orderStatus", status);
        payload.put("isReadOnly", "COMPLETED".equals(status));
        payload.put("action", !action.isEmpty() ? action : ("COMPLETED".equals(status) ? "close_window" : "reopen_window"));

        List<String> rooms = new ArrayList<>();
        for (Object id : List.of(order.get("userId") == null ? "" : order.get("userId"),
                order.get("performerConsultantId") == null ? "" : order.get("performerConsultantId"),
                order.get("referringConsultantId") == null ? "" : order.get("referringConsultantId"))) {
            String room = String.valueOf(id);
            if (!room.isEmpty() && !rooms.contains(room)) rooms.add(room);
        }
        SocketEventPublisher publisher = notifier.outboundEnabled() ? sockets.getIfAvailable() : null;
        if (publisher != null) {
            for (String room : rooms) {
                try {
                    publisher.emitToRoom("app", room, "remedy_order_updated", payload);
                } catch (RuntimeException ignored) {
                    // Node: .catch(() => {})
                }
            }
        }
        result.put("synced", true);
        result.put("notifiedRooms", rooms.size());
        result.put("orderStatus", status);
        return result;
    }
}
