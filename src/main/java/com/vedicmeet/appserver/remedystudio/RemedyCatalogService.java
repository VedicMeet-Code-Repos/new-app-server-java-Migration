package com.vedicmeet.appserver.remedystudio;

import com.vedicmeet.appserver.ecommerce.EcommerceCatalogService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static com.vedicmeet.appserver.ecommerce.EcommerceValues.first;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.truthy;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.*;

/** Catalog, eligibility, performers and commission preview: the read side of Remedy Studio (user + consultant). */
@Service
public class RemedyCatalogService {
    public static final int ELIGIBILITY_SECONDS = 900;
    public static final String BEST_SELLERS = "BEST_SELLERS";
    private static final int MAX_SEARCH = 256;
    private static final String SUGGESTED_FIELDS =
            "name accountName profileImage primarySkills language ratingAverage price.remedyPlatformShare status isDeleted";

    private final RemedyStudioStore store;
    private final RemedyModels models;
    private final EcommerceCatalogService ecommerce;

    public RemedyCatalogService(RemedyStudioStore store, RemedyModels models, EcommerceCatalogService ecommerce) {
        this.store = store;
        this.models = models;
        this.ecommerce = ecommerce;
    }

    static Document consultantFields(String space) {
        return RemedyStudioStore.fields(space.split(" "));
    }

    static Document active() {
        return new Document("status", true).append("isDeleted", false);
    }

    public Map<String, Object> bestSellersType() {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("_id", BEST_SELLERS);
        t.put("title", "Best Sellers");
        t.put("slug", "best-sellers");
        t.put("subtitle", "Store & Physical Remedies");
        t.put("description", "Vedic store crystals, rudraksha, yantras & energized products");
        t.put("icon", "best-sellers");
        t.put("image", "");
        t.put("imageUrl", "");
        t.put("isEcommerce", true);
        t.put("sortOrder", 0);
        return t;
    }

    public int dailyCallLimitMinutes() {
        Document master = store.findOne(RemedyStudioStore.MASTERS, new Document(), null,
                RemedyStudioStore.fields("remedy_dailyTimeLimitOfSession"));
        Object raw = master == null ? null : master.get("remedy_dailyTimeLimitOfSession");
        double limit = toNumber(raw, Double.NaN);
        return Double.isFinite(limit) && limit >= 1 ? (int) Math.floor(limit) : 120;
    }

    public Map<String, Object> customPriceGuardrails() {
        Document master = store.findOne(RemedyStudioStore.MASTERS, new Document(), null,
                RemedyStudioStore.fields("remedyCustomPriceRange"));
        double min = Math.max(0, toNumber(path(master, "remedyCustomPriceRange.min"), 0));
        double max = Math.max(min, toNumber(path(master, "remedyCustomPriceRange.max"), 5000));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("min", out(min));
        out.put("max", out(max));
        return out;
    }

    // ---- eligibility --------------------------------------------------------------------------------------

    /** Sum of completed consultation seconds between the pair (Node getCompletedConsultationSecondsByConsultant). */
    public long completedSeconds(String userId, String consultantId) {
        List<Object> users = List.of(userId, new ObjectId(userId));
        List<Object> consultants = List.of(consultantId, new ObjectId(consultantId));
        Document talk = new Document("$ifNull", List.of("$onCompletion.callDurationInSeconds", 0));
        Document fallback = new Document("$ifNull", List.of("$onCompletion.duration", 0));
        Document lap = new Document("$cond", List.of(
                new Document("$and", List.of("$$lapStart", "$$lapEnd")),
                new Document("$max", List.of(0, new Document("$divide", List.of(
                        new Document("$subtract", List.of("$$lapEnd", "$$lapStart")), 1000)))),
                0));
        Document duration = new Document("$let", new Document("vars", new Document("talkSeconds", talk)
                .append("fallbackSeconds", fallback).append("lapStart", "$timeLap.startTime")
                .append("lapEnd", "$timeLap.endTime"))
                .append("in", new Document("$cond", List.of(new Document("$gt", List.of("$$talkSeconds", 0)),
                        "$$talkSeconds", new Document("$cond", List.of(new Document("$gt", List.of("$$fallbackSeconds", 0)),
                                "$$fallbackSeconds", lap))))));
        List<Document> pipeline = List.of(
                new Document("$match", new Document("status", "completed").append("user_id", new Document("$in", users))
                        .append("consultant_id", new Document("$in", consultants))),
                new Document("$project", new Document("durationSeconds", duration)),
                new Document("$group", new Document("_id", null).append("totalSeconds", new Document("$sum", "$durationSeconds"))));
        List<Document> rows = store.c(RemedyStudioStore.WAITLISTS).aggregate(pipeline).into(new ArrayList<>());
        double total = rows.isEmpty() ? 0 : toNumber(rows.get(0).get("totalSeconds"), 0);
        return Math.max(0, Math.round(total));
    }

    public Map<String, Object> checkEligibility(Object userId, Object consultantId, Object liveElapsedSeconds) {
        String uid = oidHex(userId);
        String cid = oidHex(consultantId);
        Map<String, Object> out = new LinkedHashMap<>();
        if (uid == null || cid == null) {
            out.put("eligible", false);
            out.put("completedSeconds", 0);
            out.put("liveElapsedSeconds", 0);
            out.put("totalSeconds", 0);
            out.put("requiredSeconds", ELIGIBILITY_SECONDS);
            out.put("remainingSeconds", ELIGIBILITY_SECONDS);
            return out;
        }
        long completed = Math.max(0, completedSeconds(uid, cid));
        long live = Math.max(0, Math.round(toNumber(liveElapsedSeconds, 0)));
        long total = completed + live;
        out.put("eligible", total >= ELIGIBILITY_SECONDS);
        out.put("completedSeconds", completed);
        out.put("liveElapsedSeconds", live);
        out.put("totalSeconds", total);
        out.put("requiredSeconds", ELIGIBILITY_SECONDS);
        out.put("remainingSeconds", Math.max(0, ELIGIBILITY_SECONDS - total));
        return out;
    }

    // ---- consultant: home / catalog -----------------------------------------------------------------------

    public Map<String, Object> studioHome(Document consultant, Object userId, Object liveElapsedSeconds) {
        List<Document> types = store.find(RemedyStudioStore.TYPES, active(),
                new Document("sortOrder", 1).append("title", 1), 0, null);
        Document fresh = consultant == null ? null : store.byId(RemedyStudioStore.CONSULTANTS, consultant.get("_id"),
                RemedyStudioStore.fields("price.remedyPlatformShare", "price.remedyPlatformReferShare"));
        Map<String, Object> eligibility = truthy(userId)
                ? checkEligibility(userId, consultant == null ? null : consultant.get("_id"), liveElapsedSeconds) : null;
        List<Object> normalized = new ArrayList<>();
        normalized.add(bestSellersType());
        for (Document t : types) {
            Document json = models.type(t);
            json.put("isEcommerce", false);
            normalized.add(json);
        }
        Document source = fresh != null ? fresh : consultant;
        Map<String, Object> share = new LinkedHashMap<>();
        share.put("remedyPlatformShare", out(toNumber(path(source, "price.remedyPlatformShare"), 30)));
        share.put("remedyPlatformReferShare", out(toNumber(path(source, "price.remedyPlatformReferShare"), 10)));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("types", normalized);
        result.put("customPriceRange", customPriceGuardrails());
        result.put("eligibility", eligibility);
        result.put("shareConfig", share);
        return result;
    }

    /**
     * Node passes the caller's search straight in as a Mongo regex. Keep that behaviour, but refuse oversized or
     * uncompilable patterns up front instead of handing them to the database.
     */
    static Document searchRegex(Object search, String... fields) {
        String text = str(search).strip();
        if (text.length() > MAX_SEARCH) throw new RemedyFailure("INVALID_SEARCH");
        try {
            Pattern.compile(text);
        } catch (PatternSyntaxException invalid) {
            throw new RemedyFailure("INVALID_SEARCH");
        }
        List<Document> ors = new ArrayList<>();
        for (String f : fields) ors.add(new Document(f, new Document("$regex", text).append("$options", "i")));
        return new Document("$or", ors);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> categoriesAndItems(Object typeId, Object categoryId, Object search, Object userId,
                                                  Object platform) {
        if (BEST_SELLERS.equals(str(typeId))) {
            Map<String, Object> input = new LinkedHashMap<>();
            String cat = oidHex(categoryId);
            input.put("categoryId", cat == null ? "" : cat);
            input.put("search", str(search));
            input.put("platform", platform == null ? "default" : platform);
            Map<String, Object> storefront = ecommerce.storefront(input, oid(userId));
            List<Object> categories = new ArrayList<>();
            for (Object c : (List<Object>) storefront.getOrDefault("categories", List.of())) {
                Map<String, Object> json = map(c);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("_id", json.get("_id"));
                row.put("remedyTypeId", BEST_SELLERS);
                row.put("title", json.get("title"));
                row.put("slug", json.get("slug"));
                row.put("subtitle", str(json.get("subtitle")));
                row.put("imageUrl", truthy(json.get("imageUrl")) ? json.get("imageUrl") : models.media(json.get("image")));
                row.put("isEcommerce", true);
                categories.add(row);
            }
            List<Object> items = new ArrayList<>();
            for (Object p : (List<Object>) storefront.getOrDefault("products", List.of())) {
                Map<String, Object> product = map(p);
                Object cid = product.get("categoryId");
                Map<String, Object> cmap = cid instanceof Map<?, ?> m ? castMap(m) : null;
                double price = toNumber(first(product.get("finalPrice"), product.get("price"), 0), 0);
                List<Object> images = list(product.get("images"));
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("_id", product.get("_id"));
                row.put("itemKind", "ECOMMERCE_PRODUCT");
                row.put("remedyTypeId", BEST_SELLERS);
                row.put("remedyTypeTitle", "Best Sellers");
                row.put("remedyCategoryId", cmap != null ? cmap.get("_id") : (truthy(cid) ? cid : null));
                row.put("remedyCategoryTitle", cmap != null ? str(cmap.get("title")) : "");
                row.put("title", product.get("title"));
                row.put("description", first(product.get("shortDescription"), product.get("description"), ""));
                row.put("coverImages", images);
                row.put("coverImageUrls", product.get("imageUrls") != null ? product.get("imageUrls") : models.mediaList(images));
                row.put("primaryImageUrl", truthy(product.get("primaryImageUrl")) ? product.get("primaryImageUrl")
                        : models.media(images.isEmpty() ? null : images.get(0)));
                row.put("tags", product.get("tags") == null ? new ArrayList<>() : product.get("tags"));
                row.put("whatsIncluded", new ArrayList<>());
                row.put("minPrice", out(price));
                row.put("maxPrice", out(price));
                row.put("defaultPrice", out(price));
                row.put("compareAtPrice", out(num(product.get("compareAtPrice"))));
                row.put("noteTag", str(product.get("badge")));
                row.put("rating", "");
                row.put("reviews", "");
                row.put("applicableDays", zeroDays());
                row.put("isEcommerce", true);
                items.add(row);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("isEcommerce", true);
            result.put("type", bestSellersType());
            result.put("categories", categories);
            result.put("items", items);
            return result;
        }

        ObjectId validType = oid(typeId);
        if (validType == null) throw new RemedyFailure("Invalid Remedy Type ID");
        Document type = store.findOne(RemedyStudioStore.TYPES, active().append("_id", validType), null, null);
        List<Document> categories = store.find(RemedyStudioStore.CATEGORIES,
                active().append("remedyTypeId", validType), new Document("sortOrder", 1).append("title", 1), 0, null);
        if (type == null) throw new RemedyFailure("REMEDY_TYPE_NOT_FOUND");

        Document itemParams = active().append("remedyTypeId", validType);
        ObjectId cat = oid(categoryId);
        if (cat != null) itemParams.append("remedyCategoryId", cat);
        if (truthy(search)) itemParams.putAll(searchRegex(search, "title", "tags", "noteTag"));
        List<Document> rawItems = store.find(RemedyStudioStore.ITEMS, itemParams,
                new Document("sortOrder", 1).append("createdAt", -1), 0, null);
        Map<String, Document> cats = store.byIds(RemedyStudioStore.CATEGORIES,
                rawItems.stream().map(d -> d.get("remedyCategoryId")).toList(), RemedyStudioStore.fields("title", "slug"));

        List<Object> items = new ArrayList<>();
        for (Document raw : rawItems) {
            Document json = models.item(raw);
            Document c = cats.get(String.valueOf(raw.get("remedyCategoryId")));
            json.put("itemKind", "REMEDY_ITEM");
            json.put("remedyTypeTitle", str(type.get("title")));
            json.put("remedyCategoryId", c != null ? c.get("_id") : raw.get("remedyCategoryId"));
            json.put("remedyCategoryTitle", c == null ? "" : str(c.get("title")));
            json.put("isEcommerce", false);
            items.add(json);
        }
        Document typeJson = models.type(type);
        typeJson.put("isEcommerce", false);
        List<Object> categoryRows = new ArrayList<>();
        for (Document c : categories) {
            Document json = models.category(c);
            json.put("isEcommerce", false);
            categoryRows.add(json);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isEcommerce", false);
        result.put("type", typeJson);
        result.put("categories", categoryRows);
        result.put("items", items);
        return result;
    }

    // ---- performers ---------------------------------------------------------------------------------------

    private Map<String, Object> performerRow(Document c, String note, boolean adminSuggested) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("_id", c.get("_id"));
        row.put("name", str(first(c.get("accountName"), c.get("name"), "Consultant")));
        row.put("profileImage", str(c.get("profileImage")));
        row.put("skills", toDisplayList(c.get("primarySkills"), 3));
        row.put("languages", toDisplayList(c.get("language"), 3));
        Object avg = path(c, "ratingAverage.average");
        row.put("rating", truthy(avg) ? avg : 0);
        row.put("remedyPlatformShare", out(toNumber(path(c, "price.remedyPlatformShare"), 30)));
        row.put("note", note);
        row.put("isAdminSuggested", adminSuggested);
        return row;
    }

    public Map<String, Object> categoryPerformers(Object categoryId, Object search, Object referringConsultantId) {
        String referrer = oidHex(referringConsultantId);
        ObjectId cat = oid(categoryId);
        List<Object> suggested = new ArrayList<>();
        Set<String> suggestedIds = new LinkedHashSet<>();

        if (cat != null) {
            Document category = store.findOne(RemedyStudioStore.CATEGORIES,
                    new Document("_id", cat).append("isDeleted", false), null, null);
            List<Document> entries = category == null ? new ArrayList<>() : docs(category.get("suggestedConsultants"));
            Map<String, Document> consultants = store.byIds(RemedyStudioStore.CONSULTANTS,
                    entries.stream().map(e -> e.get("consultantId")).toList(), consultantFields(SUGGESTED_FIELDS));
            entries.sort(Comparator.comparingDouble(e -> num(e.get("priority"))));
            for (Document sc : entries) {
                Document c = consultants.get(String.valueOf(sc.get("consultantId")));
                if (c == null || truthy(c.get("isDeleted")) || Boolean.FALSE.equals(c.get("status"))) continue;
                if (referrer != null && String.valueOf(c.get("_id")).equals(referrer)) continue;
                suggestedIds.add(String.valueOf(c.get("_id")));
                suggested.add(performerRow(c, str(sc.get("note")), true));
            }
        }

        Document other = active();
        if (referrer != null || !suggestedIds.isEmpty()) {
            List<ObjectId> exclude = new ArrayList<>();
            for (String id : suggestedIds) exclude.add(new ObjectId(id));
            if (referrer != null) exclude.add(new ObjectId(referrer));
            other.append("_id", new Document("$nin", exclude));
        }
        if (truthy(search)) other.putAll(searchRegex(search, "accountName", "name", "primarySkills"));
        List<Document> others = store.find(RemedyStudioStore.CONSULTANTS, other,
                new Document("Ranking", 1).append("createdAt", -1), 30,
                consultantFields("name accountName profileImage primarySkills language ratingAverage price.remedyPlatformShare"));
        List<Object> otherRows = new ArrayList<>();
        for (Document c : others) otherRows.add(performerRow(c, "", false));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("suggestedConsultants", suggested);
        result.put("otherConsultants", otherRows);
        return result;
    }

    // ---- commission preview -------------------------------------------------------------------------------

    public Map<String, Object> previewCommission(Object referringConsultantId, List<Object> items) {
        Document referrer = store.byId(RemedyStudioStore.CONSULTANTS, referringConsultantId,
                consultantFields("name accountName price.remedyPlatformShare price.remedyPlatformReferShare"));
        if (referrer == null) throw new RemedyFailure("CONSULTANT_NOT_FOUND");
        List<Object> performerIds = new ArrayList<>();
        for (Object o : items) {
            Map<String, Object> it = map(o);
            if ("OTHER".equals(it.get("performerMode")) && oidHex(it.get("performerConsultantId")) != null) {
                performerIds.add(it.get("performerConsultantId"));
            }
        }
        Map<String, Document> performers = store.byIds(RemedyStudioStore.CONSULTANTS, performerIds,
                consultantFields("name accountName price.remedyPlatformShare"));
        double totalValue = 0, totalReferrer = 0, totalPerformer = 0, totalPlatform = 0;
        List<Object> breakdown = new ArrayList<>();
        for (Object o : items) {
            Map<String, Object> it = map(o);
            double price = Math.max(0, round2(it.get("quotedPrice") != null ? it.get("quotedPrice") : it.get("price")));
            String mode = "ECOMMERCE_PRODUCT".equals(it.get("itemKind")) ? "NONE" : str(first(it.get("performerMode"), "SELF"));
            Document performer = "OTHER".equals(mode) ? performers.get(str(it.get("performerConsultantId"))) : null;
            Document snap = RemedyCommission.compute(price, referrer, performer, mode);
            totalValue = round2(totalValue + price);
            if (!"NONE".equals(mode)) {
                totalReferrer = round2(totalReferrer + num(snap.get("referrerAmount")));
                totalPerformer = round2(totalPerformer + num(snap.get("performerAmount")));
                totalPlatform = round2(totalPlatform + num(snap.get("platformAmount")));
            }
            String performerName = "SELF".equals(mode) ? str(first(referrer.get("accountName"), referrer.get("name"), "You"))
                    : "OTHER".equals(mode) ? str(first(performer == null ? null : performer.get("accountName"),
                    performer == null ? null : performer.get("name"), "Consultant")) : "Store Delivery";
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("title", str(it.get("title")));
            row.put("itemKind", it.get("itemKind"));
            row.put("performerMode", mode);
            row.put("performerName", performerName);
            row.putAll(snap);
            breakdown.add(row);
        }
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("totalValue", out(totalValue));
        totals.put("totalReferrerEarning", out(totalReferrer));
        totals.put("totalPerformerEarning", out(totalPerformer));
        totals.put("totalPlatformShare", out(totalPlatform));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("breakdown", breakdown);
        result.put("totals", totals);
        return result;
    }

    // ---- user storefront / detail -------------------------------------------------------------------------

    public Map<String, Object> userStorefront(Object typeId, Object categoryId, Object search) {
        ObjectId type = oid(typeId);
        ObjectId cat = oid(categoryId);
        Document catParams = active();
        if (type != null) catParams.append("remedyTypeId", type);
        Document itemParams = active();
        if (type != null) itemParams.append("remedyTypeId", type);
        if (cat != null) itemParams.append("remedyCategoryId", cat);
        if (truthy(search)) itemParams.putAll(searchRegex(search, "title", "tags", "noteTag", "description"));

        List<Document> types = store.find(RemedyStudioStore.TYPES, active(),
                new Document("sortOrder", 1).append("title", 1), 0, null);
        List<Document> categories = store.find(RemedyStudioStore.CATEGORIES, catParams,
                new Document("sortOrder", 1).append("title", 1), 0, null);
        List<Document> rawItems = store.find(RemedyStudioStore.ITEMS, itemParams,
                new Document("sortOrder", 1).append("createdAt", -1), 0, null);

        List<Object> consultantIds = new ArrayList<>();
        for (Document c : categories) for (Document sc : docs(c.get("suggestedConsultants"))) consultantIds.add(sc.get("consultantId"));
        Map<String, Document> consultants = store.byIds(RemedyStudioStore.CONSULTANTS, consultantIds, consultantFields(SUGGESTED_FIELDS));
        Map<String, Document> itemTypes = store.byIds(RemedyStudioStore.TYPES,
                rawItems.stream().map(d -> d.get("remedyTypeId")).toList(), RemedyStudioStore.fields("title", "slug", "image"));
        Map<String, Document> itemCats = store.byIds(RemedyStudioStore.CATEGORIES,
                rawItems.stream().map(d -> d.get("remedyCategoryId")).toList(), RemedyStudioStore.fields("title", "slug", "image"));

        List<Object> typeRows = new ArrayList<>();
        for (Document t : types) {
            Document json = models.type(t);
            json.put("isRemedyService", true);
            typeRows.add(json);
        }

        List<Object> categoryRows = new ArrayList<>();
        for (Document c : categories) {
            Document json = models.category(c);
            List<Document> entries = docs(c.get("suggestedConsultants"));
            entries.sort(Comparator.comparingDouble(e -> num(e.get("priority"))));
            List<Object> activeSuggested = new ArrayList<>();
            for (Document sc : entries) {
                Document cons = consultants.get(String.valueOf(sc.get("consultantId")));
                if (cons == null || truthy(cons.get("isDeleted")) || Boolean.FALSE.equals(cons.get("status"))) continue;
                Map<String, Object> row = performerRow(cons, str(sc.get("note")), true);
                row.remove("remedyPlatformShare");
                activeSuggested.add(row);
            }
            json.put("suggestedConsultants", activeSuggested);
            json.put("isRemedyService", true);
            categoryRows.add(json);
        }

        List<Object> itemRows = new ArrayList<>();
        for (Document raw : rawItems) {
            Document json = models.item(raw);
            double display = num(json.get("defaultPrice")) > 0 ? num(json.get("defaultPrice")) : num(json.get("minPrice"));
            Document t = itemTypes.get(String.valueOf(raw.get("remedyTypeId")));
            Document c = itemCats.get(String.valueOf(raw.get("remedyCategoryId")));
            json.put("itemKind", "REMEDY_ITEM");
            json.put("sourceType", "DIRECT_STORE");
            json.put("isRemedyService", true);
            json.put("isBooking", true);
            json.put("remedyTypeId", t != null ? t.get("_id") : raw.get("remedyTypeId"));
            json.put("remedyTypeTitle", t == null ? "" : str(t.get("title")));
            json.put("remedyCategoryId", c != null ? c.get("_id") : raw.get("remedyCategoryId"));
            json.put("remedyCategoryTitle", c == null ? "" : str(c.get("title")));
            json.put("price", out(display));
            json.put("defaultPrice", out(num(json.get("defaultPrice"))));
            json.put("minPrice", out(num(json.get("minPrice"))));
            json.put("maxPrice", out(num(json.get("maxPrice"))));
            json.put("displayPrice", out(display));
            itemRows.add(json);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("types", typeRows);
        result.put("categories", categoryRows);
        result.put("items", itemRows);
        return result;
    }

    public Map<String, Object> userServiceDetail(Object serviceId, Object suggestionId, Object itemId, Object userId) {
        ObjectId sugId = oid(suggestionId);
        ObjectId sugItemId = oid(itemId);
        if (sugId != null && sugItemId != null) {
            ObjectId uid = oid(userId);
            Document filter = new Document("_id", sugId).append("isDeleted", false);
            if (uid != null) filter.append("userId", uid);
            Document suggestion = store.findOne(RemedyStudioStore.SUGGESTIONS, filter, null, null);
            if (suggestion == null) throw new RemedyFailure("SUGGESTION_NOT_FOUND");
            Document sugItem = null;
            for (Document it : docs(suggestion.get("items"))) {
                if (sugItemId.equals(it.get("_id"))) sugItem = it;
            }
            if (sugItem == null) throw new RemedyFailure("SUGGESTION_ITEM_NOT_FOUND");
            if ("ECOMMERCE_PRODUCT".equals(sugItem.get("itemKind"))) throw new RemedyFailure("ECOMMERCE_PRODUCT_NOT_A_SERVICE");

            Document performer = sugItem.get("performerConsultantId") == null ? null
                    : store.byId(RemedyStudioStore.CONSULTANTS, sugItem.get("performerConsultantId"),
                    consultantFields("name accountName profileImage primarySkills language ratingAverage price.remedyPlatformShare"));
            Document referrer = store.byId(RemedyStudioStore.CONSULTANTS, suggestion.get("referringConsultantId"),
                    consultantFields("name accountName profileImage ratingAverage"));
            Map<String, Object> locked = null;
            if (performer != null) {
                locked = performerRow(performer, "", true);
                locked.remove("remedyPlatformShare");
                locked.remove("note");
                locked.put("name", str(first(performer.get("accountName"), performer.get("name"),
                        sugItem.get("performerName"), "Consultant")));
                locked.put("isLockedPerformer", true);
            }
            Document service = models.suggestionItem(sugItem);
            service.put("_id", String.valueOf(sugItem.get("_id")));
            service.put("serviceId", sugItem.get("sourceId") == null ? null : String.valueOf(sugItem.get("sourceId")));
            service.put("suggestionId", String.valueOf(suggestion.get("_id")));
            service.put("suggestionItemId", String.valueOf(sugItem.get("_id")));
            service.put("sourceType", "SUGGESTION");
            service.put("displayPrice", out(num(sugItem.get("quotedPrice"))));
            service.put("price", out(num(sugItem.get("quotedPrice"))));
            service.put("performerLocked", locked != null);
            service.put("lockedPerformer", locked);
            Map<String, Object> suggestedBy = null;
            if (referrer != null) {
                suggestedBy = new LinkedHashMap<>();
                suggestedBy.put("_id", referrer.get("_id"));
                suggestedBy.put("name", str(first(referrer.get("accountName"), referrer.get("name"), "Astrologer")));
                suggestedBy.put("profileImage", str(referrer.get("profileImage")));
            }
            service.put("suggestedBy", suggestedBy);
            service.put("deliveryNote", str(suggestion.get("deliveryNote")));
            service.put("isRemedyService", true);
            service.put("isBooking", true);
            Map<String, Object> performers = new LinkedHashMap<>();
            List<Object> lockedList = new ArrayList<>();
            if (locked != null) lockedList.add(locked);
            performers.put("suggestedConsultants", lockedList);
            performers.put("otherConsultants", new ArrayList<>());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("service", service);
            result.put("performers", performers);
            return result;
        }

        ObjectId service = oid(serviceId);
        if (service == null) throw new RemedyFailure("Invalid service ID");
        Document item = store.findOne(RemedyStudioStore.ITEMS, active().append("_id", service), null, null);
        if (item == null) throw new RemedyFailure("REMEDY_ITEM_NOT_FOUND");
        Document json = models.item(item);
        Document type = store.byId(RemedyStudioStore.TYPES, item.get("remedyTypeId"), RemedyStudioStore.fields("title", "slug"));
        Document cat = store.byId(RemedyStudioStore.CATEGORIES, item.get("remedyCategoryId"), RemedyStudioStore.fields("title", "slug"));
        double display = num(json.get("defaultPrice")) > 0 ? num(json.get("defaultPrice")) : num(json.get("minPrice"));
        Map<String, Object> performers = categoryPerformers(item.get("remedyCategoryId"), "", "");
        json.put("serviceId", String.valueOf(item.get("_id")));
        json.put("itemKind", "REMEDY_ITEM");
        json.put("sourceType", "DIRECT_STORE");
        json.put("remedyTypeId", type != null ? type.get("_id") : item.get("remedyTypeId"));
        json.put("remedyTypeTitle", type == null ? "" : str(type.get("title")));
        json.put("remedyCategoryId", cat != null ? cat.get("_id") : item.get("remedyCategoryId"));
        json.put("remedyCategoryTitle", cat == null ? "" : str(cat.get("title")));
        json.put("displayPrice", out(display));
        json.put("price", out(display));
        json.put("performerLocked", false);
        json.put("lockedPerformer", null);
        json.put("isRemedyService", true);
        json.put("isBooking", true);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("service", json);
        result.put("performers", performers);
        return result;
    }
}
