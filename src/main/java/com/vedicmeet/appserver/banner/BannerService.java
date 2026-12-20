package com.vedicmeet.appserver.banner;

import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.discovery.ConsultantListService;
import com.vedicmeet.appserver.pricing.OfferService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Port of Node BannerService.home -> _fetchBannerHome (utils/classes/banner.js, prod 735a12d).
 *
 *   - The consultant branch WRITES boost state (consultant_boosts) via updateOne /
 *     BoostTimeService.updateTimeDuration. BannerController only lets it run with writes on.
 *   - The user branch only reads. Its consultant strip comes from the same consultantList
 *     Node calls (page 1, limit 5), then Node's per-card touch-ups: discountPrice from the
 *     offer engine, S3 profile image, name = accountName || name, live flags as booleans.
 *
 * Static aggregations are the exact Mongo JSON from Node, parsed via Document.parse with
 * placeholders substituted (__MEDIA_URL__, __USER_OID__ using MongoDB extended-JSON
 * {"$oid":...}). Dynamic reads/writes are built programmatically.
 */
@Service
public class BannerService {

    private static final long BANNER_LIST_TTL = 60 * 60; // 1h
    /** Node hardcodes this bucket for Home consultant images (banner.js, not MEDIA_URL). */
    static final String PROFILE_IMAGE_BASE = "https://vedic-meet-bucket.s3.ap-south-1.amazonaws.com/";

    private final MongoTemplate mongo;
    private final CacheService cache;
    private final AppConstants constants;
    private final BoostTimeService boostTimeService;
    private final BannerMetricsService metricsService;
    private final OfferService offerService;
    private final ConsultantListService consultantListService;
    private final int bannerCount;

    public BannerService(MongoTemplate mongo, CacheService cache, AppConstants constants,
                         BoostTimeService boostTimeService, BannerMetricsService metricsService,
                         OfferService offerService, ConsultantListService consultantListService,
                         @Value("${BANNER_COUNT:5}") int bannerCount) {
        this.mongo = mongo;
        this.cache = cache;
        this.constants = constants;
        this.boostTimeService = boostTimeService;
        this.metricsService = metricsService;
        this.offerService = offerService;
        this.consultantListService = consultantListService;
        this.bannerCount = bannerCount;
    }

    /** home() in Node early-returns _fetchBannerHome (the cache wrapper after it is dead code). */
    public Map<String, Object> home(String userType, String language, Document user) {
        Document params = new Document("userType", userType).append("status", true);
        return fetchBannerHome(userType, language, user, params);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fetchBannerHome(String userType, String language, Document user, Document params) {
        Map<String, Object> returnObject = new LinkedHashMap<>();
        long noticeCount = 0;

        // Banner list (populate categoryId), cached 1h under banner:list:{userType}:{status}
        String bannerCacheKey = "banner:list:" + userType + ":" + params.get("status");
        List<Document> list = cache.get(bannerCacheKey, List.class);
        if (list == null) {
            list = loadBannerList(params);
            cache.set(bannerCacheKey, list, BANNER_LIST_TTL);
        }

        if ("cons".equals(userType)) {
            ObjectId consId = user.getObjectId("_id");
            String consIdStr = consId.toHexString();

            // notice count
            Date startDate = user.get("createdAt") instanceof Date ? (Date) user.get("createdAt") : null;
            Date endDate = new Date(System.currentTimeMillis() + 24L * 60 * 60 * 1000);
            Document createdAtRange = new Document();
            if (startDate != null) createdAtRange.append("$gte", startDate);
            createdAtRange.append("$lte", endDate);
            Document noticeQuery = new Document("createdAt", createdAtRange)
                    .append("isRead", new Document("$nin", Arrays.asList(consId)))
                    .append("$and", Arrays.asList(new Document("$or", Arrays.asList(
                            new Document("consultantId", consId),
                            new Document("userType", "cons")))));
            noticeCount = mongo.getCollection(Collections.NOTICE_BOARDS).countDocuments(noticeQuery);

            Document masterData = mongo.getCollection(Collections.MASTERS).find(new Document())
                    .projection(new Document("_id", 0).append("applicationDetails", 1)).first();

            Date todayDate = utcMidnight();
            Date tomorrow = new Date(todayDate.getTime() + 24L * 60 * 60 * 1000);

            List<Document> consultantAvailable = mongo.getCollection(Collections.CONSULTANTS)
                    .find(new Document("consultantId", consId)
                            .append("date", new Document("$gte", todayDate).append("$lt", tomorrow)))
                    .projection(new Document("status", 0).append("_id", 0).append("__v", 0)
                            .append("updatedAt", 0).append("createdAt", 0))
                    .into(new ArrayList<>());

            long activeFixedSessions = mongo.getCollection(Collections.WAITLISTS).countDocuments(
                    new Document("consultant_id", consIdStr).append("used_for", "session").append("status", "waiting"));

            // boost (WRITE side-effects)
            Document boostForToday = mongo.getCollection(Collections.CONSULTANT_BOOSTS).find(
                    new Document("consultantId", consId)
                            .append("lastBoostDate", new Document("$gte", todayDate).append("$lt", tomorrow))).first();
            if (boostForToday == null) {
                mongo.getCollection(Collections.CONSULTANT_BOOSTS).updateOne(
                        new Document("consultantId", consId),
                        new Document("$set", new Document("callActive", false)
                                .append("chatActive", false).append("videoActive", false)));
            } else {
                boostForToday = boostTimeService.updateTimeDuration(boostForToday, null);
            }

            Document consDetails = mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id", consId))
                    .projection(new Document("emergencyCall", 1).append("freeTrailOffer", 1).append("price", 1)
                            .append("lastPriceChangeDate", 1).append("isChatLive", 1)
                            .append("isCallLive", 1).append("isVideoLive", 1)).first();

            Map<String, Object> metrics = metricsService.loadConsultantBannerMetrics(consIdStr, consId);
            returnObject.put("bannerData", metricsService.buildConsultantBannerData(metrics));

            returnObject.put("activeFixedSessions", activeFixedSessions);
            returnObject.put("list", list);
            returnObject.put("noticeCount", noticeCount);
            returnObject.put("applicationDetails",
                    masterData != null && masterData.get("applicationDetails") != null
                            ? masterData.get("applicationDetails") : new Document());
            returnObject.put("consultantAvailable", consultantAvailable);
            returnObject.put("boostData", boostForToday);
            returnObject.put("consDetails", consDetails);
            returnObject.put("waringCount", mongo.getCollection(Collections.WARNINGS).countDocuments(
                    new Document("consultantId", consId).append("warningStatus", false)));

        } else if ("user".equals(userType)) {
            ObjectId userId = user.getObjectId("_id");
            String userOid = userId.toHexString();

            Document userMasterSettings = mongo.getCollection(Collections.SEED_MASTERS)
                    .find(new Document("for", "userMasterSettings"))
                    .projection(new Document("data", 1).append("_id", 0)).first();
            Document settingsData = userMasterSettings != null && userMasterSettings.get("data") instanceof Document
                    ? (Document) userMasterSettings.get("data") : null;
            Object dynamicBannerList = settingsData == null ? null : settingsData.get("bannerList");
            // Node: `?.introVideoUrl || null` and `?.videoReviews || null`
            Object introVideoUrl = settingsData == null || !truthy(settingsData.get("introVideoUrl"))
                    ? null : settingsData.get("introVideoUrl");
            Object videoReviewsFromMaster = settingsData == null || !truthy(settingsData.get("videoReviews"))
                    ? null : settingsData.get("videoReviews");

            // Node 554e0d9: a non-empty banner list from the DB is used as-is; the dynamic list or the
            // problem-filtered fallback applies only when it is empty.
            if (!list.isEmpty()) {
                // keep the stored banner list
            } else if (dynamicBannerList instanceof List && !((List<?>) dynamicBannerList).isEmpty()) {
                list = (List<Document>) dynamicBannerList;
            } else {
                List<Object> problems = (List<Object>) user.get("problems");
                if (problems != null) {
                    java.util.Set<String> problemHex = new java.util.HashSet<>();
                    for (Object p : problems) problemHex.add(new ObjectId(p.toString()).toHexString());
                    List<Document> filtered = new ArrayList<>();
                    for (Document item : list) {
                        Object cat = item.get("categoryId");
                        if (cat instanceof Document c && c.get("_id") != null
                                && problemHex.contains(c.get("_id").toString())) {
                            filtered.add(item);
                        }
                    }
                    java.util.Collections.shuffle(filtered); // Node shuffleArray (non-deterministic)
                    list = filtered.subList(0, Math.min(bannerCount, filtered.size()));
                }
            }

            Document masterData = mongo.getCollection(Collections.MASTERS).find(new Document())
                    .projection(new Document("_id", 0).append("masterCoupon", 1)).first();

            // Node: UserService.consultantList({...input, page: 1, limit: 5, language}, 'user', user)
            Map<String, Object> listInput = new LinkedHashMap<>();
            listInput.put("userType", userType);
            listInput.put("language", language);
            listInput.put("page", 1);
            listInput.put("limit", 5);
            Object listed = consultantListService.consultantList(listInput, user).get("list");
            List<Document> populatConsultant = listed instanceof List ? (List<Document>) listed : new ArrayList<>();

            List<Document> explore = mongo.getCollection(Collections.EXPLORES)
                    .aggregate(parsePipeline(EXPLORE_ONE.replace("__USER_OID__", userOid)))
                    .into(new ArrayList<>());

            List<Document> promocodeList = mongo.getCollection(Collections.COUPONS)
                    .aggregate(parsePipeline(PROMOCODE)).into(new ArrayList<>());

            List<Document> textFeedbackList = mongo.getCollection(Collections.FEEDBACKS)
                    .aggregate(parsePipeline(TEXT_FEEDBACK)).into(new ArrayList<>());

            Map<String, Object> newUserInPlatform = new LinkedHashMap<>();
            newUserInPlatform.put("isNew", false);
            Object device = user.get("device");
            Object uuid = device instanceof Document ? ((Document) device).get("uuid") : null;
            // Node: if (user?.device?.uuid) — an empty uuid list still counts, and then the last token is undefined.
            if (truthy(uuid)) {
                Object lastToken = lastDeviceToken(uuid);
                Document existing = mongo.getCollection(Collections.WAITLISTS)
                        .find(new Document("deviceUsedToken", lastToken).append("status", "complete")).first();
                if (existing == null) {
                    Document masterCoupon = masterData != null && masterData.get("masterCoupon") instanceof Document
                            ? (Document) masterData.get("masterCoupon") : null;
                    newUserInPlatform.put("isNew", true);
                    newUserInPlatform.put("couponCode", masterCoupon != null && masterCoupon.get("couponCode") != null
                            ? masterCoupon.get("couponCode") : "");
                    newUserInPlatform.put("totalMinutes", masterCoupon != null && masterCoupon.get("totalMinutes") != null
                            ? masterCoupon.get("totalMinutes") : 0);
                }
            }

            // per-consultant offer discount (PRICING) + the fields the Home card reads
            for (Document element : populatConsultant) {
                Object basePrice = basePrice(element.get("price"));
                Map<String, Object> offerResponse;
                try {
                    offerResponse = offerService.getConsOfferDiscountForUser(
                            userId, objectId(element.get("_id")), number(basePrice));
                } catch (RuntimeException offerError) {
                    // Node's getConsOfferDiscountForUser swallows its errors; the card keeps its base price.
                    offerResponse = null;
                }
                decoratePopularConsultant(element, basePrice, offerResponse);
            }

            Map<String, Object> userMembership = new LinkedHashMap<>();
            userMembership.put("isMembership", false);
            if (truthy(user.get("isMembership"))) {
                userMembership.put("isMembership", true);
                userMembership.put("planType", user.get("planType"));
                userMembership.put("discountPercentage", user.get("discountPercentage"));
                userMembership.put("consultantId", user.get("consultantId"));
            }

            returnObject.put("list", list);
            returnObject.put("populatConsultant", populatConsultant);
            returnObject.put("community", new ArrayList<>());
            returnObject.put("explore", explore != null ? explore : new ArrayList<>());
            returnObject.put("promocode", promocodeList);
            returnObject.put("feedbackList", videoReviewsFromMaster);
            returnObject.put("textFeedbackList", textFeedbackList);
            returnObject.put("totalCompleteOrder", 0);
            if (introVideoUrl != null) {
                returnObject.put("introVideoUrl", introVideoUrl);
            }
            returnObject.put("userMembership", userMembership);
            returnObject.put("newUserInPlatform", newUserInPlatform);
        }

        return returnObject;
    }

    // ---- helpers ----

    private List<Document> loadBannerList(Document params) {
        // banner.find(params).populate({categoryId: {_id,title,status}}).sort({_id:-1}), as Node serializes
        // it: Mongoose toJSON with virtuals, so banners carry bannerImage + id and the populated category
        // carries categoryImage + id. Node and Java share the Redis key this result is cached under.
        List<Document> pipeline = Arrays.asList(
                new Document("$match", params),
                new Document("$sort", new Document("_id", -1)),
                new Document("$lookup", new Document("from", Collections.CATEGORIES)
                        .append("localField", "categoryId").append("foreignField", "_id").append("as", "_cat")),
                new Document("$addFields", new Document("categoryId", new Document("$cond", Arrays.asList(
                        new Document("$gt", Arrays.asList(new Document("$size", "$_cat"), 0)),
                        new Document("$let", new Document("vars", new Document("c",
                                new Document("$arrayElemAt", Arrays.asList("$_cat", 0))))
                                .append("in", new Document("_id", "$$c._id").append("title", "$$c.title")
                                        .append("status", "$$c.status")
                                        // image is not selected, so the categoryImage virtual is ""
                                        .append("categoryImage", "")
                                        .append("id", new Document("$toString", "$$c._id")))),
                        null)))
                        .append("bannerImage", new Document("$cond", Arrays.asList(
                                new Document("$eq", Arrays.asList(new Document("$ifNull", Arrays.asList("$image", "")), "")),
                                "",
                                new Document("$concat", Arrays.asList(constants.mediaUrl, "$image")))))
                        .append("id", new Document("$toString", "$_id"))),
                new Document("$project", new Document("_cat", 0)));
        return mongo.getCollection(Collections.BANNERS).aggregate(pipeline).into(new ArrayList<>());
    }

    private Date utcMidnight() {
        java.util.Calendar utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        utc.set(java.util.Calendar.HOUR_OF_DAY, 0);
        utc.set(java.util.Calendar.MINUTE, 0);
        utc.set(java.util.Calendar.SECOND, 0);
        utc.set(java.util.Calendar.MILLISECOND, 0);
        return utc.getTime();
    }

    /**
     * Node banner.js 921-948 for one Home card: discountPrice (offer price, else base price),
     * profileImage with the S3 base, name = accountName || name || '', and the live flags as
     * booleans from sessionsStatus. The Home card also reads sessionsStatus itself, which
     * consultantList already returns.
     */
    static void decoratePopularConsultant(Document element, Object basePrice, Map<String, Object> offerResponse) {
        boolean discounted = offerResponse != null && truthy(offerResponse.get("status"));
        element.put("discountPrice", jsNumber(discounted ? offerResponse.get("discountPrice") : basePrice));
        Object rawImage = element.get("profileImage");
        String image = rawImage instanceof String ? (String) rawImage : "";
        element.put("profileImage", image.isEmpty() ? ""
                : image.startsWith("http") ? image : PROFILE_IMAGE_BASE + image);
        Object accountName = element.get("accountName");
        Object name = element.get("name");
        element.put("name", truthy(accountName) ? accountName : truthy(name) ? name : "");
        Document sessions = element.get("sessionsStatus") instanceof Document
                ? (Document) element.get("sessionsStatus") : null;
        element.put("isChatLive", sessions != null && truthy(sessions.get("isChatLive")));
        element.put("isCallLive", sessions != null && truthy(sessions.get("isVoiceLive")));
    }

    /** Node: typeof price === 'object' ? (price.default ?? 0) : (price ?? 0). */
    static Object basePrice(Object price) {
        if (price instanceof Map) {
            Object value = ((Map<?, ?>) price).get("default");
            return value == null ? Integer.valueOf(0) : value;
        }
        if (price instanceof List) return Integer.valueOf(0);
        return price == null ? Integer.valueOf(0) : price;
    }

    /** JS-style numeric coercion for the offer engine; null when the value is not a number. */
    static Number number(Object value) {
        if (value instanceof Number) return (Number) value;
        if (value instanceof String) {
            try {
                return Double.valueOf(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /** A whole double prints as 10.0 in Java but 10 in Node; keep the JSON the app sees the same. */
    static Object jsNumber(Object value) {
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (!Double.isInfinite(d) && !Double.isNaN(d) && d == Math.rint(d) && Math.abs(d) < 9.007199254740992E15) {
                return (long) d;
            }
        }
        return value;
    }

    /** JavaScript truthiness for values read from Mongo documents. */
    static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) {
            double d = ((Number) value).doubleValue();
            return d != 0 && !Double.isNaN(d);
        }
        if (value instanceof String) return !((String) value).isEmpty();
        return true;
    }

    /** Node: user.device.uuid[uuid.length - 1]; an empty list gives no token (undefined in Node). */
    static Object lastDeviceToken(Object uuid) {
        if (uuid instanceof List) {
            List<?> tokens = (List<?>) uuid;
            return tokens.isEmpty() ? null : tokens.get(tokens.size() - 1);
        }
        if (uuid instanceof String && !((String) uuid).isEmpty()) {
            String text = (String) uuid;
            return text.substring(text.length() - 1);
        }
        return null;
    }

    private static ObjectId objectId(Object value) {
        if (value instanceof ObjectId) return (ObjectId) value;
        return value instanceof String && ObjectId.isValid((String) value) ? new ObjectId((String) value) : null;
    }

    private List<Document> parsePipeline(String json) {
        Document wrap = Document.parse("{\"p\":" + json.replace("__MEDIA_URL__", constants.mediaUrl) + "}");
        return wrap.getList("p", Document.class);
    }

    // ===== static aggregation pipelines (verbatim Mongo JSON from Node) =====

    private static final String EXPLORE_ONE = """
[
{ "$match": { "status": true, "consultantId": { "$exists": true }, "notIntrest": { "$nin": [ { "$oid": "__USER_OID__" } ] }, "notRecommed": { "$nin": [ { "$oid": "__USER_OID__" } ] } } },
{ "$lookup": { "from": "consultants", "localField": "consultantId",
          "foreignField": "_id", "as": "_consultantJoin" } },
{ "$addFields": { "consultant": { "$cond": [
          { "$gt": [ { "$size": { "$ifNull": ["$_consultantJoin", []] } }, 0 ] },
          { "$let": { "vars": { "c": { "$arrayElemAt": [ { "$ifNull": ["$_consultantJoin", []] }, 0 ] } },
            "in": {
              "_id": "$$c._id",
              "name": { "$ifNull": ["$$c.name", "$$c.accountName"] },
              "accountName": "$$c.accountName",
              "profileImage": { "$cond": [
                { "$eq": [ { "$ifNull": ["$$c.profileImage", ""] }, "" ] }, "",
                { "$cond": [
                  { "$or": [
                    { "$eq": [ { "$substrCP": [ { "$toString": "$$c.profileImage" }, 0, 7 ] }, "http://" ] },
                    { "$eq": [ { "$substrCP": [ { "$toString": "$$c.profileImage" }, 0, 8 ] }, "https://" ] }
                  ] },
                  { "$toString": "$$c.profileImage" },
                  { "$concat": ["__MEDIA_URL__", { "$toString": "$$c.profileImage" }] }
                ] }
              ] },
              "greenTick": { "$ifNull": ["$$c.greenTick", false] },
              "expertiseLine": { "$let": { "vars": { "ex": { "$ifNull": ["$$c.expertise", []] } },
                "in": { "$cond": [
                  { "$and": [ { "$isArray": "$$ex" }, { "$gt": [ { "$size": "$$ex" }, 0 ] } ] },
                  { "$arrayElemAt": ["$$ex", 0] },
                  { "$ifNull": ["$$c.PersonalDetails.tag", "Astrologer"] }
                ] } } }
            } } },
          null
        ] } } },
{ "$project": { "_consultantJoin": 0 } },
{ "$lookup": { "from": "comments", "let": { "exploreId": "$_id" },
          "pipeline": [
            { "$match": { "$expr": { "$eq": ["$$exploreId", "$exploreId"] } } },
            { "$lookup": { "from": "users", "localField": "userId", "foreignField": "_id", "as": "user" } },
            { "$unwind": "$user" },
            { "$project": { "_id": 1, "comment": 1, "createdAt": 1,
              "user": { "_id": 1, "name": 1, "profileImage": { "$cond": [
                { "$eq": ["$user.profileImage", ""] }, "",
                { "$concat": ["__MEDIA_URL__", "$user.profileImage"] }
              ] } } } },
            { "$sort": { "createdAt": -1 } }
          ], "as": "commentsList" } },
{ "$addFields": { "isLiked": { "$cond": { "if": { "$in": [ { "$oid": "__USER_OID__" }, "$likes.userId"] }, "then": true, "else": false } } } },
{ "$addFields": { "isBookmark": { "$cond": { "if": { "$in": [ { "$oid": "__USER_OID__" }, "$bookmark"] }, "then": true, "else": false } } } },
{ "$addFields": { "media": { "$let": {
          "vars": { "mediaItems": { "$cond": [
            { "$isArray": "$media" }, "$media",
            { "$cond": [ { "$ne": ["$media", null] }, ["$media"], [] ] }
          ] } },
          "in": { "$map": { "input": "$$mediaItems", "as": "m", "in": { "$mergeObjects": [ "$$m", {
            "url": { "$cond": [
              { "$eq": [ { "$toString": { "$ifNull": ["$$m.url", ""] } }, "" ] }, "",
              { "$cond": [
                { "$or": [
                  { "$eq": [ { "$substrCP": [ { "$toString": "$$m.url" }, 0, 7 ] }, "http://" ] },
                  { "$eq": [ { "$substrCP": [ { "$toString": "$$m.url" }, 0, 8 ] }, "https://" ] }
                ] },
                { "$toString": "$$m.url" },
                { "$concat": ["__MEDIA_URL__", { "$toString": "$$m.url" }] }
              ] }
            ] },
            "music": { "$let": { "vars": { "mu": { "$ifNull": ["$$m.music", ""] } },
              "in": { "$cond": [
                { "$eq": [ { "$toString": "$$mu" }, "" ] }, "",
                { "$cond": [
                  { "$or": [
                    { "$eq": [ { "$substrCP": [ { "$toString": "$$mu" }, 0, 7 ] }, "http://" ] },
                    { "$eq": [ { "$substrCP": [ { "$toString": "$$mu" }, 0, 8 ] }, "https://" ] }
                  ] },
                  { "$toString": "$$mu" },
                  { "$concat": ["__MEDIA_URL__", { "$toString": "$$mu" }] }
                ] }
              ] } } },
            "playlistUrl": { "$let": { "vars": { "pu": { "$ifNull": ["$$m.playlistUrl", ""] } },
              "in": { "$cond": [
                { "$eq": [ { "$toString": "$$pu" }, "" ] }, "",
                { "$cond": [
                  { "$or": [
                    { "$eq": [ { "$substrCP": [ { "$toString": "$$pu" }, 0, 7 ] }, "http://" ] },
                    { "$eq": [ { "$substrCP": [ { "$toString": "$$pu" }, 0, 8 ] }, "https://" ] }
                  ] },
                  { "$toString": "$$pu" },
                  { "$concat": ["__MEDIA_URL__", { "$toString": "$$pu" }] }
                ] }
              ] } } }
          } ] } } }
        } } } },
{ "$project": {
          "title": 1, "hastag": 1, "description": 1, "consultantId": 1, "consultant": 1,
          "exploreImage": { "$cond": [ { "$eq": ["$exploreImage", ""] }, "", { "$concat": ["__MEDIA_URL__", "$exploreImage"] } ] },
          "media": 1, "createdAt": 1, "isLiked": 1, "isBookmark": 1,
          "videoThumbnail": { "$cond": [ { "$eq": ["$videoThumbnail", ""] }, "", { "$concat": ["__MEDIA_URL__", "$videoThumbnail"] } ] },
          "totalLikes": { "$size": "$likes" },
          "totalComments": { "$size": "$commentsList" },
          "commentsList": 1,
          "views": { "$ifNull": ["$views", 0] }
        } },
{ "$sort": { "_id": -1 } },
{ "$limit": 1 }
]
        """;

    private static final String PROMOCODE = """
        [
          { "$match": { "status": true, "couponType": "PROMOCODE" } },
          { "$project": {
            "couponType": 1, "title": 1,
            "couponImage": { "$cond": [ { "$eq": ["$image", ""] }, "", { "$concat": ["__MEDIA_URL__", "$image"] } ] },
            "couponDiscount": 1, "couponStartDate": 1, "couponEndDate": 1
          } },
          { "$sort": { "createdAt": -1 } },
          { "$limit": 3 }
        ]
        """;

    private static final String TEXT_FEEDBACK = """
        [
          { "$match": { "rating": { "$in": [4, 5] }, "status": true, "userType": "user" } },
          { "$lookup": { "from": "users", "let": { "userId": "$userId" },
            "pipeline": [
              { "$match": { "$expr": { "$eq": ["$$userId", "$_id"] } } },
              { "$project": { "name": 1, "email": 1, "profileImage": 1, "address": 1, "city": 1, "country": 1 } }
            ], "as": "userDetails" } },
          { "$unwind": "$userDetails" },
          { "$sort": { "createdAt": -1 } },
          { "$limit": 6 }
        ]
        """;
}
