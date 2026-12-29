package com.vedicmeet.appserver.remedystudio;

import com.vedicmeet.appserver.ecommerce.EcommerceCatalogModels;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.vedicmeet.appserver.ecommerce.EcommerceValues.first;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.truthy;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.*;

/** Suggestions: consultant share flow, the user's suggested list and the consultant's remedy history. */
@Service
public class RemedySuggestionService {
    private static final List<String> KINDS = List.of("ECOMMERCE_PRODUCT", "REMEDY_ITEM", "CUSTOM_REMEDY");
    static final String CONSULTANT_FIELDS = "name accountName profileImage";

    private final RemedyStudioStore store;
    private final RemedyModels models;
    private final RemedyCatalogService catalog;
    private final RemedyThreadService threads;
    private final RemedyNotifier notifier;

    public RemedySuggestionService(RemedyStudioStore store, RemedyModels models, RemedyCatalogService catalog,
                                   RemedyThreadService threads, RemedyNotifier notifier) {
        this.store = store;
        this.models = models;
        this.catalog = catalog;
        this.threads = threads;
        this.notifier = notifier;
    }

    // ---- share --------------------------------------------------------------------------------------------

    /** Item subdocuments carry no {@code held} flag (RemedySuggestionItemSchema.commissionSnapshot). */
    private static Document itemSnapshot(Document snapshot) {
        Document copy = new Document(snapshot);
        copy.remove("held");
        return copy;
    }

    List<Document> resolveAndValidateItems(Document consultant, List<Object> rawItems) {
        if (rawItems == null || rawItems.isEmpty()) throw new RemedyFailure("At least one remedy or product is required");
        Map<String, Object> customRange = catalog.customPriceGuardrails();
        double customMin = num(customRange.get("min"));
        double customMax = num(customRange.get("max"));
        List<Document> resolved = new ArrayList<>();

        for (Object rawObj : rawItems) {
            Map<String, Object> raw = map(rawObj);
            String kind = str(raw.get("itemKind")).toUpperCase();
            if (!KINDS.contains(kind)) throw new RemedyFailure("Invalid itemKind: " + kind);

            if ("ECOMMERCE_PRODUCT".equals(kind)) {
                String productId = oidHex(first(raw.get("sourceId"), raw.get("productId"), raw.get("_id")));
                if (productId == null) throw new RemedyFailure("Invalid ecommerce product ID");
                Document product = store.findOne(EcommerceCatalogModels.collection("product"),
                        new Document("_id", new ObjectId(productId)).append("status", true).append("isDeleted", false), null, null);
                if (product == null) throw new RemedyFailure("PRODUCT_NOT_FOUND");
                Document category = product.get("categoryId") == null ? null : store.byId(
                        EcommerceCatalogModels.collection("category"), product.get("categoryId"), RemedyStudioStore.fields("title"));
                double price = Math.max(0, round2(raw.get("quotedPrice") != null ? raw.get("quotedPrice") : product.get("price")));
                Document item = new Document("itemKind", "ECOMMERCE_PRODUCT")
                        .append("sourceId", product.get("_id"))
                        .append("remedyTypeId", null).append("remedyTypeTitle", "Best Sellers")
                        .append("remedyCategoryId", category != null ? category.get("_id") : product.get("categoryId"))
                        .append("remedyCategoryTitle", category == null ? "" : str(category.get("title")))
                        .append("title", product.get("title"))
                        .append("description", str(first(product.get("shortDescription"), product.get("description"), "")))
                        .append("coverImages", list(product.get("images")))
                        .append("tags", list(product.get("tags")))
                        .append("whatsIncluded", new ArrayList<>())
                        .append("noteTag", str(product.get("badge")))
                        .append("rating", "").append("reviews", "")
                        .append("applicableDays", zeroDays())
                        .append("minPrice", out(price)).append("maxPrice", out(price)).append("quotedPrice", out(price))
                        .append("performerMode", "NONE").append("performerConsultantId", null).append("performerName", "")
                        .append("commissionSnapshot", itemSnapshot(RemedyCommission.compute(price, null, null, "NONE")));
                resolved.add(item);
                continue;
            }

            String requestedPerformer = oidHex(raw.get("performerConsultantId"));
            String consultantId = String.valueOf(consultant.get("_id"));
            String mode = "OTHER".equals(raw.get("performerMode")) && requestedPerformer != null
                    && !requestedPerformer.equals(consultantId) ? "OTHER" : "SELF";
            Document performer = null;
            if ("OTHER".equals(mode)) {
                performer = store.findOne(RemedyStudioStore.CONSULTANTS, new Document("_id", new ObjectId(requestedPerformer))
                        .append("status", true).append("isDeleted", false), null,
                        RemedyCatalogService.consultantFields("name accountName price.remedyPlatformShare"));
                if (performer == null) throw new RemedyFailure("PERFORMER_CONSULTANT_NOT_FOUND");
            }
            String performerName = "OTHER".equals(mode)
                    ? str(first(performer.get("accountName"), performer.get("name")))
                    : str(first(consultant.get("accountName"), consultant.get("name")));
            Object performerId = "OTHER".equals(mode) ? performer.get("_id") : consultant.get("_id");

            if ("REMEDY_ITEM".equals(kind)) {
                String itemId = oidHex(first(raw.get("sourceId"), raw.get("remedyItemId"), raw.get("_id")));
                if (itemId == null) throw new RemedyFailure("Invalid remedy item ID");
                Document item = store.findOne(RemedyStudioStore.ITEMS, RemedyCatalogService.active().append("_id", new ObjectId(itemId)),
                        null, null);
                if (item == null) throw new RemedyFailure("REMEDY_ITEM_NOT_FOUND");
                Document type = store.byId(RemedyStudioStore.TYPES, item.get("remedyTypeId"), RemedyStudioStore.fields("title"));
                Document cat = store.byId(RemedyStudioStore.CATEGORIES, item.get("remedyCategoryId"), RemedyStudioStore.fields("title"));
                double quoted = round2(toNumber(raw.get("quotedPrice"),
                        toNumber(first(item.get("defaultPrice") != null ? item.get("defaultPrice") : null,
                                item.get("minPrice") != null ? item.get("minPrice") : null, 0), 0)));
                double min = num(item.get("minPrice"));
                double max = num(item.get("maxPrice"));
                if (quoted < min || quoted > max) {
                    throw new RemedyFailure("Price for \"" + str(item.get("title")) + "\" must be between \u20B9"
                            + jsNumber(item.get("minPrice")) + " and \u20B9" + jsNumber(item.get("maxPrice")));
                }
                Document snapshot = RemedyCommission.compute(quoted, consultant, performer, mode);
                resolved.add(new Document("itemKind", "REMEDY_ITEM").append("sourceId", item.get("_id"))
                        .append("remedyTypeId", type != null ? type.get("_id") : item.get("remedyTypeId"))
                        .append("remedyTypeTitle", type == null ? "" : str(type.get("title")))
                        .append("remedyCategoryId", cat != null ? cat.get("_id") : item.get("remedyCategoryId"))
                        .append("remedyCategoryTitle", cat == null ? "" : str(cat.get("title")))
                        .append("title", item.get("title")).append("description", str(item.get("description")))
                        .append("coverImages", list(item.get("coverImages"))).append("tags", list(item.get("tags")))
                        .append("whatsIncluded", list(item.get("whatsIncluded"))).append("noteTag", str(item.get("noteTag")))
                        .append("rating", str(item.get("rating"))).append("reviews", str(item.get("reviews")))
                        .append("applicableDays", item.get("applicableDays") == null ? zeroDays() : item.get("applicableDays"))
                        .append("minPrice", out(min)).append("maxPrice", out(max)).append("quotedPrice", out(quoted))
                        .append("performerMode", mode).append("performerConsultantId", performerId)
                        .append("performerName", performerName).append("commissionSnapshot", itemSnapshot(snapshot)));
                continue;
            }

            String title = str(raw.get("title")).strip();
            if (title.isEmpty()) throw new RemedyFailure("Custom remedy title is required");
            double quoted = round2(toNumber(raw.get("quotedPrice") != null ? raw.get("quotedPrice") : raw.get("price"), -1));
            if (quoted < customMin || quoted > customMax) {
                throw new RemedyFailure("Custom remedy price must be between \u20B9" + jsNumber(customRange.get("min"))
                        + " and \u20B9" + jsNumber(customRange.get("max")));
            }
            List<Object> covers = new ArrayList<>();
            if (truthy(raw.get("imageKey"))) covers.add(str(raw.get("imageKey")).strip());
            else if (raw.get("coverImages") instanceof List<?> l) for (Object o : l) if (truthy(o)) covers.add(str(o));
            List<Object> tags = new ArrayList<>();
            if (raw.get("tags") instanceof List<?> l) for (Object o : l) tags.add(str(o));
            else tags.add("Custom Remedy");
            List<Object> included = new ArrayList<>();
            if (raw.get("whatsIncluded") instanceof List<?> l) for (Object o : l) if (!str(o).isEmpty()) included.add(str(o));
            Document snapshot = RemedyCommission.compute(quoted, consultant, performer, mode);
            resolved.add(new Document("itemKind", "CUSTOM_REMEDY").append("sourceId", null)
                    .append("remedyTypeId", null).append("remedyTypeTitle", "Custom Remedy")
                    .append("remedyCategoryId", null).append("remedyCategoryTitle", "Personalised")
                    .append("title", title).append("description", str(raw.get("description")).strip())
                    .append("coverImages", covers).append("tags", tags).append("whatsIncluded", included)
                    .append("noteTag", str(raw.get("noteTag")).strip()).append("rating", "").append("reviews", "")
                    .append("applicableDays", zeroDays())
                    .append("minPrice", customRange.get("min")).append("maxPrice", customRange.get("max"))
                    .append("quotedPrice", out(quoted)).append("performerMode", mode)
                    .append("performerConsultantId", performerId).append("performerName", performerName)
                    .append("commissionSnapshot", itemSnapshot(snapshot)));
        }
        return resolved;
    }

    /** JS template-literal rendering of a number. */
    private static String jsNumber(Object value) {
        return String.valueOf(out(num(value)));
    }

    private Document newItem(Document resolved) {
        Document item = new Document("_id", new ObjectId());
        item.putAll(resolved);
        item.put("purchaseStatus", "SUGGESTED");
        item.put("purchasedAt", null);
        item.put("orderId", null);
        return item;
    }

    public Map<String, Object> shareRemedies(Document consultant, Object userId, Object waitlistId, Object threadId,
                                             Object deliveryNote, Object liveElapsedSeconds, List<Object> items) {
        String cleanUser = oidHex(userId);
        if (cleanUser == null) throw new RemedyFailure("User ID is required");
        Document user = store.byId(RemedyStudioStore.USERS, cleanUser, RemedyStudioStore.fields("name", "isDeleted"));
        if (user == null || truthy(user.get("isDeleted"))) throw new RemedyFailure("USER_NOT_FOUND");

        Map<String, Object> eligibility = catalog.checkEligibility(cleanUser, consultant.get("_id"), liveElapsedSeconds);
        if (!Boolean.TRUE.equals(eligibility.get("eligible"))) {
            long remainingMins = (long) Math.ceil(num(eligibility.get("remainingSeconds")) / 60.0);
            throw new RemedyFailure("Minimum 15 minutes consultation required. " + remainingMins + " minute(s) remaining.",
                    "MIN_15_MINUTES_REQUIRED", null, eligibility);
        }

        String resolvedThread = str(threadId).strip();
        String validWaitlist = oidHex(waitlistId);
        if (resolvedThread.isEmpty() && validWaitlist != null) {
            Document wl = store.byId(RemedyStudioStore.WAITLISTS, validWaitlist, RemedyStudioStore.fields("threadId"));
            resolvedThread = wl == null ? "" : str(wl.get("threadId")).strip();
        }
        if (resolvedThread.isEmpty() && consultant.get("_id") != null) {
            Document latest = store.findOne(RemedyStudioStore.WAITLISTS, new Document("user_id", cleanUser)
                    .append("consultant_id", String.valueOf(consultant.get("_id")))
                    .append("threadId", new Document("$exists", true).append("$nin", java.util.Arrays.asList("", null))),
                    new Document("createdAt", -1), RemedyStudioStore.fields("threadId"));
            resolvedThread = latest == null ? "" : str(latest.get("threadId")).strip();
        }

        Document fresh = store.byId(RemedyStudioStore.CONSULTANTS, consultant.get("_id"),
                RemedyCatalogService.consultantFields("name accountName profileImage price.remedyPlatformShare price.remedyPlatformReferShare"));
        Document active = new Document(consultant);
        if (fresh != null) active.putAll(fresh);

        List<Document> resolvedItems = resolveAndValidateItems(active, items);
        Date now = new Date();
        List<Object> itemDocs = new ArrayList<>();
        for (Document r : resolvedItems) itemDocs.add(newItem(r));
        Document suggestion = new Document("_id", new ObjectId()).append("userId", new ObjectId(cleanUser))
                .append("referringConsultantId", consultant.get("_id"))
                .append("waitlistId", validWaitlist == null ? null : new ObjectId(validWaitlist))
                .append("threadId", resolvedThread).append("chatMessageId", "")
                .append("deliveryNote", str(deliveryNote).strip()).append("items", itemDocs)
                .append("status", "ACTIVE").append("isDeleted", false)
                .append("createdAt", now).append("updatedAt", now).append("__v", 0);
        store.c(RemedyStudioStore.SUGGESTIONS).insertOne(suggestion);

        Document json = models.suggestion(suggestion);
        String consultantName = str(first(active.get("accountName"), active.get("name"), "Astrologer"));
        boolean chatSent = false;
        List<Object> messageIds = new ArrayList<>();
        if (!resolvedThread.isEmpty()) {
            List<Document> all = docs(json.get("items"));
            List<Document> products = new ArrayList<>();
            List<Document> services = new ArrayList<>();
            for (Document it : all) (("ECOMMERCE_PRODUCT".equals(it.get("itemKind"))) ? products : services).add(it);
            List<Object[]> groups = new ArrayList<>();
            if (!products.isEmpty()) groups.add(new Object[]{"remedy_product", products});
            if (!services.isEmpty()) groups.add(new Object[]{"remedy_service", services});
            for (Object[] group : groups) {
                String type = (String) group[0];
                @SuppressWarnings("unchecked") List<Document> list = (List<Document>) group[1];
                List<String> titles = new ArrayList<>();
                for (Document d : list.subList(0, Math.min(3, list.size()))) titles.add(str(d.get("title")));
                String summaryTitles = String.join(", ", titles);
                double total = 0;
                for (Document d : list) total = round2(total + num(d.get("quotedPrice")));
                List<Object> metaItems = new ArrayList<>();
                for (Document d : list) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("itemId", String.valueOf(d.get("_id")));
                    m.put("itemKind", d.get("itemKind"));
                    m.put("sourceId", d.get("sourceId") == null ? null : String.valueOf(d.get("sourceId")));
                    m.put("title", d.get("title"));
                    m.put("remedyTypeTitle", d.get("remedyTypeTitle"));
                    m.put("remedyCategoryTitle", d.get("remedyCategoryTitle"));
                    m.put("quotedPrice", d.get("quotedPrice"));
                    m.put("primaryImageUrl", truthy(d.get("primaryImageUrl")) ? d.get("primaryImageUrl")
                            : models.media(list(d.get("coverImages")).isEmpty() ? null : list(d.get("coverImages")).get(0)));
                    m.put("performerName", str(d.get("performerName")));
                    m.put("performerMode", d.get("performerMode"));
                    metaItems.add(m);
                }
                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("type", type);
                meta.put("suggestionId", String.valueOf(json.get("_id")));
                meta.put("consultantId", String.valueOf(active.get("_id")));
                meta.put("consultantName", consultantName);
                meta.put("deliveryNote", str(json.get("deliveryNote")));
                meta.put("itemCount", list.size());
                meta.put("totalQuotedPrice", out(total));
                meta.put("items", metaItems);
                Map<String, Object> from = new LinkedHashMap<>();
                from.put("id", String.valueOf(active.get("_id")));
                from.put("profileImg", str(active.get("profileImage")));
                from.put("profileImage", str(active.get("profileImage")));
                from.put("name", consultantName);
                Map<String, Object> message = new LinkedHashMap<>();
                message.put("threadId", resolvedThread);
                message.put("from", from);
                message.put("content", "remedy_product".equals(type)
                        ? consultantName + " suggested " + list.size() + " product(s): " + summaryTitles
                        : consultantName + " suggested " + list.size() + " remedy(s): " + summaryTitles);
                message.put("type", type);
                message.put("metadata", meta);
                Map<String, Object> reply = threads.sendChatMessage(Map.of("message", message));
                if (reply != null) {
                    if (Boolean.TRUE.equals(reply.get("success"))) chatSent = true;
                    Map<String, Object> data = map(reply.get("data"));
                    Object id = first(map(data.get("newMessage")).get("_id"), data.get("_id"), map(data.get("message")).get("_id"), "");
                    if (truthy(id)) messageIds.add(String.valueOf(id));
                }
            }
            if (!messageIds.isEmpty()) {
                String joined = String.join(",", messageIds.stream().map(String::valueOf).toList());
                store.c(RemedyStudioStore.SUGGESTIONS).updateOne(new Document("_id", suggestion.get("_id")),
                        new Document("$set", new Document("chatMessageId", joined).append("updatedAt", new Date())));
                suggestion.put("chatMessageId", joined);
                json = models.suggestion(suggestion);
            }
        }

        List<String> previewTitles = new ArrayList<>();
        for (Document d : docs(json.get("items"))) if (truthy(d.get("title"))) previewTitles.add(str(d.get("title")));
        int count = docs(json.get("items")).size();
        String previewText = String.join(", ", previewTitles.subList(0, Math.min(2, previewTitles.size())))
                + (previewTitles.size() > 2 ? " +" + (previewTitles.size() - 2) + " more" : "");
        String notifTitle = consultantName + " suggested " + (count > 1 ? "Remedies" : "a Remedy");
        String notifBody = !previewText.isEmpty()
                ? consultantName + " suggested " + previewText + ". Tap to view & book."
                : consultantName + " has suggested new remedies for you. Tap to view & book.";
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("type", "remedy_suggested");
        data.put("screen", "SuggestedRemedies");
        data.put("suggestionId", String.valueOf(json.get("_id")));
        data.put("consultantId", String.valueOf(active.get("_id")));
        data.put("consultantName", consultantName);
        data.put("waitlistId", validWaitlist == null ? "" : validWaitlist);
        data.put("threadId", resolvedThread);
        notifier.sendPushAndInApp("user", cleanUser, notifTitle, notifBody, data, "remedy_suggested", true);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("suggestion", json);
        result.put("chatSent", chatSent);
        result.put("chatMessageIds", messageIds);
        result.put("eligibility", eligibility);
        return result;
    }

    // ---- user list ----------------------------------------------------------------------------------------

    /** formatUserSuggestionRow: {@code referrer} is the populated consultant (name/accountName/profileImage) or null. */
    public Map<String, Object> formatUserSuggestionRow(Document suggestion, Document item, Document referrer) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("suggestionId", String.valueOf(suggestion.get("_id")));
        row.put("itemId", String.valueOf(item.get("_id")));
        row.put("itemKind", item.get("itemKind"));
        row.put("sourceId", item.get("sourceId") == null ? null : String.valueOf(item.get("sourceId")));
        row.put("remedyTypeTitle", str(item.get("remedyTypeTitle")));
        row.put("remedyCategoryTitle", str(item.get("remedyCategoryTitle")));
        row.put("title", item.get("title"));
        row.put("description", str(item.get("description")));
        row.put("coverImageUrls", models.mediaList(item.get("coverImages")));
        row.put("primaryImageUrl", models.media(list(item.get("coverImages")).isEmpty() ? null : list(item.get("coverImages")).get(0)));
        row.put("tags", item.get("tags") == null ? new ArrayList<>() : item.get("tags"));
        row.put("whatsIncluded", item.get("whatsIncluded") == null ? new ArrayList<>() : item.get("whatsIncluded"));
        row.put("noteTag", str(item.get("noteTag")));
        row.put("rating", str(item.get("rating")));
        row.put("reviews", str(item.get("reviews")));
        row.put("applicableDays", item.get("applicableDays") == null ? zeroDays() : item.get("applicableDays"));
        row.put("quotedPrice", out(num(item.get("quotedPrice"))));
        row.put("performerMode", item.get("performerMode") == null ? "NONE" : item.get("performerMode"));
        row.put("performerName", str(item.get("performerName")));
        row.put("purchaseStatus", item.get("purchaseStatus") == null ? "SUGGESTED" : item.get("purchaseStatus"));
        row.put("purchasedAt", item.get("purchasedAt"));
        Map<String, Object> by = null;
        if (referrer != null) {
            by = new LinkedHashMap<>();
            by.put("_id", referrer.get("_id"));
            by.put("name", str(first(referrer.get("accountName"), referrer.get("name"), "Astrologer")));
            by.put("profileImage", str(referrer.get("profileImage")));
        }
        row.put("suggestedBy", by);
        row.put("deliveryNote", str(suggestion.get("deliveryNote")));
        row.put("suggestedAt", suggestion.get("createdAt"));
        return row;
    }

    public Map<String, Object> userSuggested(Object userId, Map<String, Object> query) {
        ObjectId uid = oid(userId);
        if (uid == null) throw new RemedyFailure("USER_NOT_FOUND");
        List<Document> docs = store.find(RemedyStudioStore.SUGGESTIONS,
                new Document("userId", uid).append("status", "ACTIVE").append("isDeleted", false),
                new Document("createdAt", -1), 0, null);
        List<Document> paidOrders = store.find(RemedyStudioStore.ORDERS, new Document("userId", uid)
                .append("paymentStatus", "PAID").append("suggestionId", new Document("$ne", null))
                .append("suggestionItemId", new Document("$ne", null)), null, 0,
                RemedyStudioStore.fields("suggestionId", "suggestionItemId", "paidAt", "createdAt"));
        Map<String, Document> paid = new HashMap<>();
        for (Document o : paidOrders) paid.put(o.get("suggestionId") + "_" + o.get("suggestionItemId"), o);
        Map<String, Document> referrers = store.byIds(RemedyStudioStore.CONSULTANTS,
                docs.stream().map(d -> d.get("referringConsultantId")).toList(),
                RemedyCatalogService.consultantFields(CONSULTANT_FIELDS));

        boolean includePurchased = "true".equals(str(first(query == null ? null : query.get("includePurchased"), "true")).toLowerCase());
        List<Object> list = new ArrayList<>();
        for (Document doc : docs) {
            Document referrer = referrers.get(String.valueOf(doc.get("referringConsultantId")));
            for (Document item : docs(doc.get("items"))) {
                Document paidOrder = paid.get(doc.get("_id") + "_" + item.get("_id"));
                if (paidOrder != null && !"PURCHASED".equals(item.get("purchaseStatus"))) {
                    Object purchasedAt = first(paidOrder.get("paidAt"), paidOrder.get("createdAt"));
                    if (!truthy(purchasedAt)) purchasedAt = new Date();
                    item.put("purchaseStatus", "PURCHASED");
                    item.put("orderId", paidOrder.get("_id"));
                    item.put("purchasedAt", purchasedAt);
                    try {
                        store.c(RemedyStudioStore.SUGGESTIONS).updateOne(
                                new Document("_id", doc.get("_id")).append("items._id", item.get("_id")),
                                new Document("$set", new Document("items.$.purchaseStatus", "PURCHASED")
                                        .append("items.$.orderId", paidOrder.get("_id")).append("items.$.purchasedAt", purchasedAt)));
                    } catch (RuntimeException ignored) {
                        // Node: .catch(() => {})
                    }
                }
                if (!includePurchased && "PURCHASED".equals(item.get("purchaseStatus"))) continue;
                list.add(formatUserSuggestionRow(doc, item, referrer));
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", list.size());
        return result;
    }

    // ---- consultant history -------------------------------------------------------------------------------

    private static Document selfOrPerformer(ObjectId cons) {
        return new Document("$or", List.of(new Document("performerConsultantId", cons),
                new Document("performerMode", "SELF").append("referringConsultantId", cons)));
    }

    private Map<String, Document> userCards(List<Object> ids) {
        return store.byIds(RemedyStudioStore.USERS, ids, RemedyStudioStore.fields("name", "details.name", "details.phone", "profileImage"));
    }

    public Map<String, Object> consultantHistory(Object consultantId, Object limitRaw, RemedyUsageService usage) {
        ObjectId cons = oid(consultantId);
        if (cons == null) throw new RemedyFailure("CONSULTANT_NOT_FOUND");
        int limit;
        try {
            limit = (int) Math.min(200, Math.max(1, (long) Double.parseDouble(str(first(limitRaw, "100")))));
        } catch (NumberFormatException bad) {
            limit = 100;
        }

        Document orderFilter = new Document("paymentStatus", "PAID").append("$or", selfOrPerformer(cons).get("$or"));
        List<Document> myOrderDocs = store.find(RemedyStudioStore.ORDERS, orderFilter,
                new Document("paidAt", -1).append("createdAt", -1), limit, null);
        List<Document> myReferred = store.find(RemedyStudioStore.SUGGESTIONS,
                new Document("referringConsultantId", cons).append("isDeleted", false), new Document("createdAt", -1), limit, null);
        List<Document> assigned = store.find(RemedyStudioStore.SUGGESTIONS, new Document("isDeleted", false)
                .append("items", new Document("$elemMatch", new Document("purchaseStatus", "PURCHASED")
                        .append("itemKind", new Document("$ne", "ECOMMERCE_PRODUCT")).append("performerConsultantId", cons))),
                new Document("updatedAt", -1), limit, null);

        List<Object> linkedIds = new ArrayList<>();
        for (Document d : myReferred) for (Document it : docs(d.get("items"))) {
            if (it.get("orderId") != null && !"ECOMMERCE_PRODUCT".equals(it.get("itemKind"))) linkedIds.add(it.get("orderId"));
        }
        Map<String, Document> linkedOrders = store.byIds(RemedyStudioStore.ORDERS, linkedIds, null);

        threads.assignAll(myOrderDocs);
        RemedyUsageService.UsageMap usageMap = usage.usageMap(myOrderDocs.stream().map(d -> d.get("_id")).toList());

        List<Object> userIds = new ArrayList<>();
        List<Object> consIds = new ArrayList<>();
        myOrderDocs.forEach(d -> {
            userIds.add(d.get("userId"));
            consIds.add(d.get("referringConsultantId"));
        });
        myReferred.forEach(d -> userIds.add(d.get("userId")));
        assigned.forEach(d -> {
            userIds.add(d.get("userId"));
            consIds.add(d.get("referringConsultantId"));
        });
        Map<String, Document> users = userCards(userIds);
        Map<String, Document> refs = store.byIds(RemedyStudioStore.CONSULTANTS, consIds, RemedyCatalogService.consultantFields(CONSULTANT_FIELDS));

        List<Map<String, Object>> myRemedies = new ArrayList<>();
        for (Document o : myOrderDocs) {
            Document json = models.order(o);
            Document userObj = users.get(String.valueOf(o.get("userId")));
            Document refObj = refs.get(String.valueOf(o.get("referringConsultantId")));
            boolean isSelf = "SELF".equals(o.get("performerMode"));
            Document snap = o.get("commissionSnapshot") instanceof Document d ? d : new Document();
            double myEarning = isSelf ? num(snap.get("referrerAmount")) : num(snap.get("performerAmount"));
            double pct = isSelf ? num(snap.get("referrerSharePercent")) : num(snap.get("performerSharePercent"));
            double dailyLimit = num(o.get("dailyCallLimitMinutes")) != 0 ? num(o.get("dailyCallLimitMinutes")) : usageMap.defaultLimitMinutes();
            long used = usageMap.usedSeconds(String.valueOf(o.get("_id")));
            long remaining = (long) Math.max(0, dailyLimit * 60 - used);
            String orderStatus = str(first(o.get("orderStatus"), "CONFIRMED"));
            Document completion = o.get("completionRequest") instanceof Document d ? d : new Document();
            Document refund = o.get("refundSnapshot") instanceof Document d ? d : new Document();

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("_id", String.valueOf(o.get("_id")));
            row.put("orderId", String.valueOf(o.get("_id")));
            row.put("orderNo", str(o.get("orderNo")));
            row.put("threadId", o.get("threadId") == null ? "" : o.get("threadId"));
            row.put("sourceType", str(first(o.get("sourceType"), "DIRECT_STORE")));
            row.put("performerMode", str(first(o.get("performerMode"), "DIRECT_STORE")));
            row.put("title", str(first(o.get("title"), "Remedy Service")));
            row.put("description", str(o.get("description")));
            row.put("primaryImageUrl", json.get("primaryImageUrl"));
            row.put("remedyTypeTitle", str(o.get("remedyTypeTitle")));
            row.put("remedyCategoryTitle", str(o.get("remedyCategoryTitle")));
            row.put("tags", o.get("tags") == null ? new ArrayList<>() : o.get("tags"));
            row.put("whatsIncluded", o.get("whatsIncluded") == null ? new ArrayList<>() : o.get("whatsIncluded"));
            row.put("noteTag", str(o.get("noteTag")));
            row.put("applicableDays", json.get("applicableDays"));
            row.put("customerName", str(first(path(o, "devoteeDetails.devoteeName"), path(userObj, "details.name"),
                    userObj == null ? null : userObj.get("name"), "Customer")));
            row.put("customerPhone", str(first(path(o, "devoteeDetails.phone"), path(userObj, "details.phone"))));
            row.put("customerImage", userObj == null ? "" : str(userObj.get("profileImage")));
            row.put("userId", String.valueOf(userObj != null ? userObj.get("_id") : o.get("userId")));
            row.put("devoteeDetails", o.get("devoteeDetails") == null ? new Document() : o.get("devoteeDetails"));
            row.put("referredByName", refObj == null ? "" : str(first(refObj.get("accountName"), refObj.get("name"))));
            row.put("price", out(num(o.get("payableAmount") != null ? o.get("payableAmount") : o.get("price"))));
            row.put("myEarning", out(myEarning));
            row.put("commissionPercent", out(pct));
            row.put("commissionHeld", !Boolean.FALSE.equals(snap.get("held")) && !truthy(snap.get("settled")));
            row.put("commissionSettled", truthy(snap.get("settled")));
            row.put("purchaseStatus", "PURCHASED");
            row.put("orderStatus", orderStatus);
            row.put("isReadOnly", "COMPLETED".equals(orderStatus));
            row.put("canCallAudioVideo", "CONFIRMED".equals(orderStatus));
            Map<String, Object> cr = new LinkedHashMap<>();
            cr.put("status", str(first(completion.get("status"), "NONE")));
            cr.put("requestedAt", completion.get("requestedAt"));
            cr.put("note", str(completion.get("note")));
            cr.put("reviewedAt", completion.get("reviewedAt"));
            row.put("completionRequest", cr);
            row.put("refundPercent", out(num(refund.get("totalRefundPercent"))));
            row.put("dailyLimitMinutes", out(dailyLimit));
            row.put("usedSecondsToday", used);
            row.put("remainingSecondsToday", remaining);
            row.put("completedAt", o.get("completedAt"));
            row.put("paymentMethod", str(first(o.get("paymentMethod"), "UPI_NETBANKING")));
            row.put("paidAt", truthy(o.get("paidAt")) ? o.get("paidAt") : o.get("createdAt"));
            row.put("createdAt", o.get("createdAt"));
            myRemedies.add(row);
        }

        Set<String> existingOrderIds = new HashSet<>();
        for (Map<String, Object> r : myRemedies) existingOrderIds.add(String.valueOf(r.get("orderId")));
        Set<String> existingSugKeys = new HashSet<>();
        for (Document o : myOrderDocs) {
            if (o.get("suggestionId") != null && o.get("suggestionItemId") != null) {
                existingSugKeys.add(o.get("suggestionId") + "_" + o.get("suggestionItemId"));
            }
        }
        List<Document> merged = new ArrayList<>(myReferred);
        merged.addAll(assigned);
        Set<String> seen = new HashSet<>();
        for (Document doc : merged) {
            Document refObj = refs.get(String.valueOf(doc.get("referringConsultantId")));
            Document userObj = users.get(String.valueOf(doc.get("userId")));
            String refIdStr = String.valueOf(refObj != null ? refObj.get("_id") : doc.get("referringConsultantId"));
            for (Document item : docs(doc.get("items"))) {
                if ("ECOMMERCE_PRODUCT".equals(item.get("itemKind"))) continue;
                String key = doc.get("_id") + "_" + item.get("_id");
                if (seen.contains(key) || existingSugKeys.contains(key)) continue;
                seen.add(key);
                if (item.get("orderId") != null && existingOrderIds.contains(String.valueOf(item.get("orderId")))) continue;
                boolean selfByMe = "SELF".equals(item.get("performerMode")) && refIdStr.equals(String.valueOf(cons));
                boolean assignedPurchased = "PURCHASED".equals(item.get("purchaseStatus"))
                        && item.get("performerConsultantId") != null
                        && String.valueOf(item.get("performerConsultantId")).equals(String.valueOf(cons));
                if (!selfByMe && !assignedPurchased) continue;
                Document json = models.suggestionItem(item);
                boolean bought = "PURCHASED".equals(json.get("purchaseStatus"));
                Document snap = json.get("commissionSnapshot") instanceof Document d ? d : new Document();
                double quoted = num(json.get("quotedPrice"));
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("_id", key);
                row.put("suggestionId", String.valueOf(doc.get("_id")));
                row.put("itemId", String.valueOf(json.get("_id")));
                row.put("orderId", json.get("orderId") == null ? "" : String.valueOf(json.get("orderId")));
                row.put("orderNo", "");
                row.put("sourceType", "SUGGESTION");
                row.put("performerMode", str(first(json.get("performerMode"), "SELF")));
                row.put("title", str(first(json.get("title"), "Remedy Service")));
                row.put("description", str(json.get("description")));
                row.put("primaryImageUrl", json.get("primaryImageUrl"));
                row.put("remedyTypeTitle", str(json.get("remedyTypeTitle")));
                row.put("remedyCategoryTitle", str(json.get("remedyCategoryTitle")));
                row.put("tags", json.get("tags"));
                row.put("whatsIncluded", json.get("whatsIncluded"));
                row.put("noteTag", str(json.get("noteTag")));
                row.put("deliveryNote", str(doc.get("deliveryNote")));
                row.put("applicableDays", json.get("applicableDays"));
                row.put("customerName", str(first(path(userObj, "details.name"), userObj == null ? null : userObj.get("name"), "Customer")));
                row.put("customerPhone", str(path(userObj, "details.phone")));
                row.put("customerImage", userObj == null ? "" : str(userObj.get("profileImage")));
                row.put("devoteeDetails", new Document());
                row.put("referredByName", refObj == null ? "" : str(first(refObj.get("accountName"), refObj.get("name"))));
                row.put("price", out(quoted));
                row.put("myEarning", out(selfByMe ? num(snap.get("referrerAmount")) : num(snap.get("performerAmount"))));
                row.put("commissionPercent", out(selfByMe ? num(snap.get("referrerSharePercent")) : num(snap.get("performerSharePercent"))));
                row.put("purchaseStatus", str(first(json.get("purchaseStatus"), "SUGGESTED")));
                row.put("orderStatus", bought ? "CONFIRMED" : "SUGGESTED");
                row.put("paymentMethod", quoted == 0 ? "FREE" : "UPI_NETBANKING");
                row.put("paidAt", bought ? first(json.get("purchasedAt"), doc.get("updatedAt"), doc.get("createdAt")) : null);
                row.put("suggestedAt", doc.get("createdAt"));
                row.put("createdAt", bought ? first(json.get("purchasedAt"), doc.get("createdAt")) : doc.get("createdAt"));
                myRemedies.add(row);
            }
        }
        myRemedies.sort((a, b) -> {
            int ab = "PURCHASED".equals(a.get("purchaseStatus")) ? 1 : 0;
            int bb = "PURCHASED".equals(b.get("purchaseStatus")) ? 1 : 0;
            if (ab != bb) return Integer.compare(bb, ab);
            return Long.compare(time(first(b.get("paidAt"), b.get("createdAt"))), time(first(a.get("paidAt"), a.get("createdAt"))));
        });

        List<Map<String, Object>> referred = new ArrayList<>();
        Map<String, Document> performerCards = store.byIds(RemedyStudioStore.CONSULTANTS,
                myReferred.stream().flatMap(d -> docs(d.get("items")).stream()).map(i -> i.get("performerConsultantId")).toList(),
                RemedyCatalogService.consultantFields(CONSULTANT_FIELDS));
        for (Document doc : myReferred) {
            Document userObj = users.get(String.valueOf(doc.get("userId")));
            String customerName = str(first(path(userObj, "details.name"), userObj == null ? null : userObj.get("name"), "Customer"));
            for (Document item : docs(doc.get("items"))) {
                Document json = models.suggestionItem(item);
                boolean product = "ECOMMERCE_PRODUCT".equals(json.get("itemKind"));
                if (!product && !"OTHER".equals(json.get("performerMode"))) continue;
                Document linked = json.get("orderId") == null ? null : linkedOrders.get(String.valueOf(json.get("orderId")));
                Document perf = performerCards.get(String.valueOf(json.get("performerConsultantId")));
                Document snap = json.get("commissionSnapshot") instanceof Document d ? d : new Document();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("_id", doc.get("_id") + "_" + json.get("_id"));
                row.put("suggestionId", String.valueOf(doc.get("_id")));
                row.put("itemId", String.valueOf(json.get("_id")));
                row.put("itemKind", json.get("itemKind"));
                row.put("sourceId", json.get("sourceId") == null ? null : String.valueOf(json.get("sourceId")));
                row.put("title", str(first(json.get("title"), "Remedy")));
                row.put("description", str(json.get("description")));
                row.put("primaryImageUrl", json.get("primaryImageUrl"));
                row.put("remedyTypeTitle", str(first(json.get("remedyTypeTitle"), product ? "Product" : "Remedy")));
                row.put("remedyCategoryTitle", str(json.get("remedyCategoryTitle")));
                row.put("tags", json.get("tags"));
                row.put("whatsIncluded", json.get("whatsIncluded"));
                row.put("noteTag", str(json.get("noteTag")));
                row.put("deliveryNote", str(doc.get("deliveryNote")));
                row.put("applicableDays", json.get("applicableDays"));
                row.put("customerName", customerName);
                row.put("customerImage", userObj == null ? "" : str(userObj.get("profileImage")));
                row.put("performerMode", str(first(json.get("performerMode"), "OTHER")));
                row.put("performerName", str(first(json.get("performerName"), perf == null ? null : perf.get("accountName"),
                        perf == null ? null : perf.get("name"))));
                row.put("quotedPrice", out(num(json.get("quotedPrice"))));
                row.put("purchaseStatus", str(first(json.get("purchaseStatus"), "SUGGESTED")));
                row.put("orderNo", linked == null ? "" : str(linked.get("orderNo")));
                row.put("orderStatus", linked == null ? "" : str(linked.get("orderStatus")));
                row.put("referrerAmount", out(num(snap.get("referrerAmount"))));
                row.put("referrerSharePercent", out(num(snap.get("referrerSharePercent"))));
                row.put("settled", truthy(snap.get("settled")));
                row.put("suggestedAt", doc.get("createdAt"));
                Object purchasedAt = first(json.get("purchasedAt"), linked == null ? null : linked.get("paidAt"));
                row.put("purchasedAt", truthy(purchasedAt) ? purchasedAt : null);
                referred.add(row);
            }
        }
        referred.sort((a, b) -> {
            int ab = "PURCHASED".equals(a.get("purchaseStatus")) ? 1 : 0;
            int bb = "PURCHASED".equals(b.get("purchaseStatus")) ? 1 : 0;
            if (ab != bb) return Integer.compare(bb, ab);
            return Long.compare(time(first(b.get("purchasedAt"), b.get("suggestedAt"))), time(first(a.get("purchasedAt"), a.get("suggestedAt"))));
        });

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("myRemedies", myRemedies);
        result.put("referred", referred);
        result.put("myTotal", myRemedies.size());
        result.put("referredTotal", referred.size());
        return result;
    }

    private static long time(Object value) {
        return value instanceof Date d ? d.getTime() : 0L;
    }
}
