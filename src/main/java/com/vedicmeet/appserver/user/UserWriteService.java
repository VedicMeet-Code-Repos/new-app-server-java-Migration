package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.pricing.OfferService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Faithful port of the UserService methods delegated from Node modules/user/index.js
 * (utils/classes/user.js): checkNumber, communityMember, ratingAndReviewList (reads) and
 * addReviewAndRating, sendUserNotification (writes). Reads treat the request body as plain JSON
 * (Node's validateRequest never reassigns req.body), mirroring UserConsController.consultantList.
 *
 * Native-driver note: like every write in this repo, inserts go through the raw Mongo driver, so
 * Mongoose schema validation (enum/required/cast) is NOT re-run. Review/notification documents are
 * built explicitly with their Node schema defaults so the persisted shape matches mongoose `.create`.
 */
@Service
public class UserWriteService {

    // utils/config/mobile-message.js L509.
    private static final String NOTIFICATION_RATING =
            "You have received a new rating and review from your customer. Check it out and reply to build their trust.";

    // checkNumber emailPattern: /^[^\s@]+@[^\s@]+\.[^\s@]+$/
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final MongoTemplate mongo;
    private final PushNotificationService push;
    private final AppConstants constants;
    private final OfferService offerService;

    public UserWriteService(MongoTemplate mongo, PushNotificationService push, AppConstants constants,
                            OfferService offerService) {
        this.mongo = mongo;
        this.push = push;
        this.constants = constants;
        this.offerService = offerService;
    }

    // -------------------------------------------------------------------------------------------
    // READS
    // -------------------------------------------------------------------------------------------

    /**
     * checkNumber(input) — read only. Takes ONLY input (ignores the 2nd user arg in Node). Looks up
     * `users` by details.email (when the value matches the email regex) else details.phone.
     * FAITHFUL(node-quirk): the found message is the literal "User already exists }" (stray trailing
     * " }"); key is `status` (not success). Ref utils/classes/user.js:6958.
     */
    public Map<String, Object> checkNumber(Map<String, Object> input) {
        Object value = input.get("phoneNumber"); // could be phone OR email
        boolean isEmail = EMAIL_PATTERN.matcher(value == null ? "null" : String.valueOf(value)).matches();
        Document query = isEmail
                ? new Document("details.email", value)
                : new Document("details.phone", value);
        Document userObj = mongo.getCollection(Collections.USERS).find(query).first();

        Map<String, Object> out = new LinkedHashMap<>();
        if (userObj != null) {
            out.put("status", true);
            out.put("message", "User already exists }"); // FAITHFUL(node-quirk): literal trailing " }". user.js:6972
        } else {
            out.put("status", false);
            out.put("message", "User not found");
        }
        return out;
    }

    /**
     * communityMember(input) — read only. find users by _id $in input.userId.map(ObjectId), projecting
     * {name, details.email, zodiac, details.phone}. FAITHFUL(node-bug): input.userId.map is unguarded,
     * so a null/non-array userId throws into the controller catch. `name` has NO default in Node (the
     * key is omitted when absent). email/mobile/zodiac default "". Ref utils/classes/user.js:6996.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> communityMember(Map<String, Object> input) {
        List<Object> rawIds = (List<Object>) input.get("userId");
        List<ObjectId> ids = new ArrayList<>();
        for (Object id : rawIds) { // NPE here if userId is null/not a list (faithful)
            ids.add(new ObjectId(String.valueOf(id)));
        }

        Document projection = new Document("name", 1)
                .append("details.email", 1).append("zodiac", 1).append("details.phone", 1);
        List<Document> users = new ArrayList<>();
        mongo.getCollection(Collections.USERS)
                .find(new Document("_id", new Document("$in", ids)))
                .projection(projection)
                .into(users);

        Map<String, Object> out = new LinkedHashMap<>();
        if (!users.isEmpty()) {
            List<Map<String, Object>> formatted = new ArrayList<>();
            for (Document u : users) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("_id", u.get("_id"));
                // FAITHFUL(node): `name: user.name` has no fallback; an absent name is undefined in JS
                // and dropped from the JSON, so only emit it when the stored doc carries the field.
                if (u.containsKey("name")) m.put("name", u.get("name"));
                Document details = u.get("details") instanceof Document ? (Document) u.get("details") : null;
                m.put("email", orDefault(details == null ? null : details.get("email"), ""));
                m.put("mobile", orDefault(details == null ? null : details.get("phone"), ""));
                m.put("zodiac", orDefault(u.get("zodiac"), ""));
                formatted.add(m);
            }
            out.put("status", true);
            out.put("message", "Community members found");
            out.put("data", formatted);
        } else {
            out.put("status", false);
            out.put("message", "No community members found");
            out.put("data", new ArrayList<>());
        }
        return out;
    }

    /**
     * ratingAndReviewList(input) — read only (POST /review in Node, but it only reads, so NOT gated).
     * Ports the full aggregation verbatim (Document.parse for the big lookup stages), injecting the
     * dynamic consultantId / finalSort / skip / limit and AWS MEDIA_URL. Then countDocuments + the
     * per-group "extraReviewsCount" padding. Returns {list, total}. Ref utils/classes/user.js:6342.
     */
    public Map<String, Object> ratingAndReviewList(Map<String, Object> input) {
        Object consultantIdRaw = input.get("consultantId"); // default null
        int page = intOr(input.get("page"), 1);
        int limit = intOr(input.get("limit"), 10);
        int skipIndex = (page - 1) * limit;

        Map<String, Object> sort = input.get("sort") instanceof Map
                ? (Map<String, Object>) input.get("sort") : new LinkedHashMap<>();

        Document finalSort;
        if (truthy(sort.get("rating"))) {
            finalSort = new Document("rating", -1).append("reviewLength", -1).append("displayDate", -1);
        } else if (truthy(sort.get("customDate"))) {
            finalSort = new Document("displayDate", -1);
        } else if (!sort.isEmpty()) {
            finalSort = new Document();
            for (Map.Entry<String, Object> e : sort.entrySet()) finalSort.put(e.getKey(), e.getValue());
            if (!finalSort.containsKey("displayDate")) finalSort.put("displayDate", -1);
        } else {
            finalSort = new Document("displayDate", -1);
        }

        // Node: new ObjectId(consultantId). A null/undefined id makes a fresh ObjectId (matches nothing);
        // an invalid string throws, exactly like the Mongoose cast.
        ObjectId consultantObjId = consultantIdRaw == null
                ? new ObjectId() : new ObjectId(String.valueOf(consultantIdRaw));
        String media = constants.mediaUrl;

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", new Document("consultantId", consultantObjId)
                .append("status", true).append("rating", new Document("$gte", 1))));
        pipeline.add(Document.parse("{ $addFields: { reviewLength: { $cond: [ { $ne: [\"$review\", null] }, "
                + "{ $strLenCP: { $ifNull: [\"$review\", \"\"] } }, 0 ] }, "
                + "displayDate: { $ifNull: [\"$customDate\", \"$createdAt\"] } } }"));
        pipeline.add(new Document("$sort", finalSort));
        pipeline.add(new Document("$skip", skipIndex));
        pipeline.add(new Document("$limit", limit));
        pipeline.add(Document.parse("{ $lookup: { from: \"users\", let: { userId: \"$userId\" }, pipeline: [ "
                + "{ $match: { $expr: { $and: [ { $ne: [\"$$userId\", null] }, { $eq: [\"$$userId\", \"$_id\"] } ] } } }, "
                + "{ $project: { name: 1, profileImage: { $cond: [ { $or: [ { $eq: [\"$profileImage\", \"\"] }, "
                + "{ $eq: [\"$profileImage\", null] } ] }, \"\", { $concat: [\"" + media + "\", \"$profileImage\"] } ] } } }, "
                + "{ $limit: 1 } ], as: \"userDetails\" } }"));
        pipeline.add(Document.parse("{ $unwind: { path: \"$userDetails\", preserveNullAndEmptyArrays: true } }"));
        pipeline.add(Document.parse("{ $lookup: { from: \"review_replies\", let: { reviewRatingId: \"$_id\", "
                + "consultantId: \"$consultantId\" }, pipeline: [ { $match: { $expr: { $eq: [\"$$reviewRatingId\", "
                + "\"$reviewRatingId\"] } } }, { $lookup: { from: \"consultants\", let: { consultantId: \"$$consultantId\" }, "
                + "pipeline: [ { $match: { $expr: { $eq: [\"$$consultantId\", \"$_id\"] } } }, { $project: { "
                + "name: { $cond: [ { $or: [ { $eq: [\"$userName\", \"\"] }, { $eq: [\"$userName\", null] } ] }, \"$name\", "
                + "\"$userName\" ] }, profileImage: { $cond: [ { $or: [ { $eq: [\"$image\", \"\"] }, "
                + "{ $eq: [\"$image\", null] } ] }, \"\", { $concat: [\"" + media + "\", \"$image\"] } ] } } }, "
                + "{ $limit: 1 } ], as: \"consultantDetails\" } }, { $unwind: { path: \"$consultantDetails\", "
                + "preserveNullAndEmptyArrays: true } }, { $project: { reply: 1, consultantDetails: 1, createdAt: 1 } }, "
                + "{ $limit: 1 } ], as: \"reviewReplyArray\" } }"));
        pipeline.add(Document.parse("{ $unwind: { path: \"$reviewReplyArray\", preserveNullAndEmptyArrays: true } }"));
        pipeline.add(Document.parse("{ $addFields: { displayName: { $cond: [ { $eq: [\"$isAdminCreated\", true] }, "
                + "\"$userName\", { $ifNull: [\"$userDetails.name\", \"---\"] } ] }, displayImage: { $cond: [ { $and: [ "
                + "{ $eq: [\"$isAdminCreated\", true] }, { $ne: [\"$userImage\", \"\"] }, { $ne: [\"$userImage\", null] } ] }, "
                + "{ $concat: [\"" + media + "\", \"$userImage\"] }, { $ifNull: [\"$userDetails.profileImage\", \"\"] } ] }, "
                + "reviewReply: { $ifNull: [\"$reviewReplyArray\", null] } } }"));
        pipeline.add(Document.parse("{ $project: { review: 1, rating: 1, userDetails: { name: \"$displayName\", "
                + "profileImage: \"$displayImage\" }, createdAt: 1, customDate: 1, displayDate: 1, reviewReply: 1 } }"));

        List<Document> list = new ArrayList<>();
        mongo.getCollection(Collections.REVIEW_AND_RATINGS).aggregate(pipeline).into(list);

        long total = mongo.getCollection(Collections.REVIEW_AND_RATINGS).countDocuments(
                new Document("consultantId", consultantObjId).append("status", true)
                        .append("rating", new Document("$gte", 1)));

        long extraReviewsCount = 100;
        if (truthy(consultantIdRaw)) {
            Document consultantDoc = mongo.getCollection(Collections.CONSULTANTS)
                    .find(new Document("_id", consultantObjId))
                    .projection(new Document("extras.group", 1)).first();
            Object group = null;
            if (consultantDoc != null && consultantDoc.get("extras") instanceof Document) {
                group = ((Document) consultantDoc.get("extras")).get("group");
            }
            if (truthy(group)) {
                Document settings = mongo.getCollection(Collections.SEED_MASTERS)
                        .find(new Document("for", "consultantMasterSettings")).first();
                Object dataObj = settings == null ? null : settings.get("data");
                Object addReviews = dataObj instanceof Document ? ((Document) dataObj).get("AddReviews") : null;
                if (addReviews instanceof Document) {
                    Document ar = (Document) addReviews;
                    String groupKey = String.valueOf(group);
                    if (ar.containsKey(groupKey)) { // AddReviews[group] !== undefined
                        double num = toNumber(ar.get(groupKey));
                        extraReviewsCount = Double.isNaN(num) ? 0 : (long) num; // Number(...) || 0
                    }
                }
            }
        }
        total += extraReviewsCount;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("list", list);
        out.put("total", total);
        return out;
    }

    // -------------------------------------------------------------------------------------------
    // WRITES
    // -------------------------------------------------------------------------------------------

    /**
     * addReviewAndRating(input, user) — WRITE.
     * Collections: waitlists (read), consultants (read), review_and_ratings (read + insert),
     * notifications (insert x2). NOT idempotent: a second call finds the existing review and throws
     * "ALREADY_GIVES_RATING". No transaction (Node fires the writes sequentially with no rollback, so a
     * later failure leaves the earlier notifications persisted — preserved verbatim).
     * FAITHFUL(node-bug): console.log(orderExist.consultant_id, ...) dereferences orderExist BEFORE the
     * null-check, so a missing order NPEs first and the ORDER_NOT_EXIST branch is unreachable.
     * Ref utils/classes/user.js:6074.
     */
    public Document addReviewAndRating(Map<String, Object> input, Document user) {
        Object consultantRequestFormIdRaw = input.get("consultantRequestFormId"); // default null in Node
        // waitlist.findOne({_id: consultantRequestFormId}) — Mongoose casts to ObjectId (invalid -> throw).
        ObjectId formObjId = new ObjectId(String.valueOf(consultantRequestFormIdRaw));
        Document orderExist = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("_id", formObjId)).first();

        // FAITHFUL(node-bug): reproduce the pre-null-check dereference (orderExist.consultant_id).
        Object unusedConsultantIdLog = orderExist.get("consultant_id");
        if (orderExist == null) throw new RuntimeException("ORDER_NOT_EXIST"); // unreachable (faithful)

        Document reviewExist = mongo.getCollection(Collections.REVIEW_AND_RATINGS)
                .find(new Document("userId", user.get("_id")).append("consultantRequestFormId", formObjId))
                .first();
        if (reviewExist != null) throw new RuntimeException("ALREADY_GIVES_RATING");

        input.put("userId", user.get("_id"));
        Object consultantId = orderExist.get("consultant_id");
        input.put("consultantId", consultantId);
        Object sessionInfo = orderExist.get("session_info");
        Object mode = sessionInfo instanceof Document ? ((Document) sessionInfo).get("mode") : null;
        String sessionMode = truthy(mode) ? String.valueOf(mode) : "chat"; // mode || 'chat'
        input.put("ratingType", "audio".equals(sessionMode) ? "call" : sessionMode);

        // Push to the consultant's devices. FAITHFUL(node): consultantDetails?.device?.fcmToken.forEach —
        // optional chain on consultantDetails & device only; .fcmToken.forEach is unguarded (NPE if device
        // present but fcmToken null).
        Document consultantDetails = mongo.getCollection(Collections.CONSULTANTS)
                .find(new Document("_id", toObjectId(consultantId))).first();
        if (consultantDetails != null && consultantDetails.get("device") instanceof Document) {
            @SuppressWarnings("unchecked")
            List<Object> fcmToken = (List<Object>) ((Document) consultantDetails.get("device")).get("fcmToken");
            for (Object token : fcmToken) { // NPE if fcmToken null (faithful)
                push.sendNotificationAndCons("cons", String.valueOf(token), NOTIFICATION_RATING);
            }
        }

        // FAITHFUL(node): consultantDetails._id is UNGUARDED -> NPE when the consultant is not found.
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("receiverId", consultantDetails.get("_id"));
        payload.put("message", NOTIFICATION_RATING);
        insertNotification(payload);

        Map<String, Object> adminPayload = new LinkedHashMap<>();
        adminPayload.put("userType", "admin");
        adminPayload.put("senderType", "system");
        adminPayload.put("message", "You Receive a new feedBack");
        insertNotification(adminPayload);

        Document response = buildReviewDoc(input, formObjId, consultantId);
        mongo.getCollection(Collections.REVIEW_AND_RATINGS).insertOne(response);
        return response;
    }

    /**
     * sendUserNotification(input, user) — WRITE (notifications only, via saveNotification).
     * Collections: notifications (insert, only when a template is selected). Idempotent per call in the
     * sense that each call re-inserts a fresh notification (no dedupe); calling twice inserts twice.
     * FAITHFUL(node-bug): `if (message) { notificationTemplate.body = message }` runs BEFORE the null
     * check, so a truthy message with no matching template NPEs here (the very common "plain message, no
     * type" path), is caught by the controller, and returns HTTP 500. Ref utils/classes/user.js:7041.
     */
    public Map<String, Object> sendUserNotification(Map<String, Object> input, Document user) {
        Object message = input.get("message");
        Object title = input.get("title");
        Object data = input.get("data");
        Object type = input.get("type");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("message", message);
        payload.put("title", title);
        payload.put("data", data);
        payload.put("userType", "user");
        payload.put("senderType", "system");
        payload.put("type", "other");
        payload.put("receiverId", user.get("_id"));

        Document notificationTemplate = null;
        if ("manifestation".equals(type)) {
            notificationTemplate = manifestationClaimed();
        } else if ("dailyGuidance".equals(type)) {
            notificationTemplate = dailyGuidanceMorning();
        } else if (data instanceof Map && "DailyGuidanceFeedback".equals(((Map<?, ?>) data).get("screen"))) {
            notificationTemplate = dailyGuidanceNightFeedback();
        }

        // FAITHFUL(node-bug): template.body assignment happens before the null guard below.
        if (truthy(message)) {
            notificationTemplate.put("body", message); // NPE if notificationTemplate == null (faithful)
        }

        if (notificationTemplate != null) {
            if (user.get("device") instanceof Document) {
                @SuppressWarnings("unchecked")
                List<Object> fcmToken = (List<Object>) ((Document) user.get("device")).get("fcmToken");
                for (Object token : fcmToken) { // NPE if fcmToken null (faithful)
                    push.sendNotificationAndCons("user", String.valueOf(token),
                            String.valueOf(notificationTemplate.get("body")),
                            asMap(notificationTemplate.get("data")),
                            String.valueOf(notificationTemplate.get("title")), "vastu");
                }
            }
            Map<String, Object> saveP = new LinkedHashMap<>(payload);
            saveP.put("message", notificationTemplate.get("body"));
            saveP.put("title", notificationTemplate.get("title"));
            // Node saveNotification wraps create() in try/catch and swallows failures (best-effort).
            try {
                insertNotification(saveP);
            } catch (RuntimeException ignored) {
                // FAITHFUL(node): utils/functions/firebase.js saveNotification logs and swallows.
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", true);
        out.put("message", "User notification sent successfully");
        out.put("data", payload);
        return out;
    }

    // -------------------------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------------------------

    /**
     * Build a review_and_ratings document the way mongoose `.create(input)` would: strip to schema
     * fields, cast the id refs to ObjectId, and apply the model defaults (review "", rating 0,
     * status true, isFlag/isPin/isLike false, flagReason "", timestamps, __v 0).
     */
    private Document buildReviewDoc(Map<String, Object> input, ObjectId formObjId, Object consultantId) {
        Date now = new Date();
        Document doc = new Document();
        doc.put("consultantRequestFormId", formObjId);
        doc.put("userId", input.get("userId"));
        doc.put("consultantId", toObjectId(consultantId));
        doc.put("review", input.get("review") != null ? input.get("review") : "");
        doc.put("rating", input.get("rating") != null ? input.get("rating") : 0);
        doc.put("status", true);
        doc.put("ratingType", input.get("ratingType"));
        doc.put("isFlag", false);
        doc.put("isPin", false);
        doc.put("isLike", false);
        doc.put("flagReason", "");
        doc.put("createdAt", now);
        doc.put("updatedAt", now);
        doc.put("__v", 0);
        return doc;
    }

    /** Mirror of mongoose `.create(payload)` on the notifications model (defaults + isRead:false). */
    private void insertNotification(Map<String, Object> payload) {
        Date now = new Date();
        Document doc = new Document();
        doc.putAll(payload);
        if (!doc.containsKey("title")) doc.put("title", "");
        if (doc.get("data") == null) doc.put("data", new Document());
        doc.put("isRead", false);
        if (!doc.containsKey("status")) doc.put("status", true);
        if (!doc.containsKey("expireAt")) doc.put("expireAt", new Date(now.getTime() + 24L * 60 * 60 * 1000));
        doc.put("createdAt", now);
        doc.put("updatedAt", now);
        doc.put("__v", 0);
        mongo.getCollection(Collections.NOTIFICATIONS).insertOne(doc);
    }

    // utils/templates/userNotifcationTemplate.js MANIFESTATION_CLAIMED (🎉 = U+1F389).
    private Document manifestationClaimed() {
        return new Document("title", "Vedic Meet")
                .append("body", "Someone just claimed a manifestation \uD83C\uDF89")
                .append("data", new Document("screen", "CommunityFrontScreen").append("tab", "Manifestations"));
    }

    // DAILY_GUIDANCE_MORNING — called with ({}) so guidanceId is undefined and omitted.
    private Document dailyGuidanceMorning() {
        return new Document("title", "Vedic Meet")
                .append("body", "Your guidance for the day is here. Tap to read.")
                .append("data", new Document("screen", "DailyGuidance"));
    }

    // DAILY_GUIDANCE_NIGHT_FEEDBACK — guidanceId undefined, omitted.
    private Document dailyGuidanceNightFeedback() {
        return new Document("title", "Vedic Meet")
                .append("body", "Tap to share your feedback about today's guidance.")
                .append("data", new Document("screen", "DailyGuidanceFeedback"));
    }

    /**
     * couponApplied(input, user) — WRITE (applied_coupons insert). Faithful port of
     * utils/classes/user.js:5727 couponApplied; gated by @MigrationWrite at the controller.
     *
     * REACHABILITY — three faithful ReferenceErrors narrow the non-throwing paths:
     *   - CONSULTANT_EMERGENCY_CALL_CHARGE_TIMES is an undefined identifier (referenced at
     *     user.js:5025/5069/5794, never declared/imported) -> the isEmergency branch ALWAYS throws
     *     "CONSULTANT_EMERGENCY_CALL_CHARGE_TIMES is not defined".
     *   - couponModel (user.js:5897) is never defined -> any non-empty couponCode that is not a valid
     *     bonus coupon throws "couponModel is not defined" before any later work (all code below that
     *     line, incl. appliedCouponModel.countDocuments and the undefined userModel, is unreachable).
     *   The only inserts that happen are therefore: couponCode == "" OR a valid bonus-coupon match
     *   (isBonusConsultancy == true); couponId stays null in both, so couponDiscount stays 0.
     *
     * FAITHFUL(node-bug): getConsOfferDiscountForUser is invoked with the raw price OBJECT
     * (consultant.price is the {default,privateCallOnLive,platformShare} subdocument), so when an
     * OFFERS coupon applies Node evaluates Number(priceObject) => NaN and the persisted charges become
     * NaN. We call OfferService purely for its status flag and reproduce the NaN here.
     */
    public Document couponApplied(Map<String, Object> input, Document user) {
        Object consultantIdRaw = input.get("consultantId"); // default null
        String couponCode = input.get("couponCode") == null ? "" : String.valueOf(input.get("couponCode"));
        boolean isEmergency = truthy(input.get("isEmergency"));
        boolean isConsOnline = false; // Node hardcodes false (isConsultantOnCall path commented out).

        // consultant.findById(consultantId): Mongoose findById(null) matches nothing -> null (no throw).
        ObjectId consultantOid = consultantIdRaw == null ? null : toObjectId(consultantIdRaw);
        Document consultantDetails = consultantOid == null ? null
                : mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id", consultantOid)).first();
        if (consultantDetails == null) throw new RuntimeException("CONSULTANT_NOT_EXIST");

        Object userId = user.get("_id");
        Object userMobile = user.get("mobile");
        Object lastDeviceToken = lastDeviceToken(user.get("deviceToken"));

        // ---- Block A: coupon-validity gate (only when a couponCode was supplied) ----
        if (!couponCode.isEmpty()) {
            Document couponExist = mongo.getCollection(Collections.COUPONS)
                    .find(new Document("couponCode", couponCode)).first();
            Document bonusConsultantCoupon = asDocument(user.get("bonusConsultantCoupon"));
            boolean bonusCouponExist = bonusConsultantCoupon != null
                    && Objects.equals(bonusConsultantCoupon.get("newCouponCode"), couponCode);
            Document masterData = mongo.getCollection(Collections.MASTERS)
                    .find(new Document()).projection(new Document("_id", 0).append("masterCoupon", 1)).first();
            Document consultnacyExist = mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS)
                    .find(new Document("$or", List.of(
                            new Document("deviceUsedToken", lastDeviceToken).append("isConsultantCompleted", "complete"),
                            new Document("isConsultantCompleted", "complete").append("mobileNumber", userMobile)))).first();
            Document liveconsultnacyExist = mongo.getCollection(Collections.WAITLISTS)
                    .find(new Document("userId", userId).append("status", 2)).first();
            boolean firstConsultancyFreeCouponExist = Objects.equals(couponCode, masterCouponCode(masterData))
                    && !(consultnacyExist != null || liveconsultnacyExist != null);
            if (couponExist == null && !bonusCouponExist && !firstConsultancyFreeCouponExist)
                throw new RuntimeException("COUPON_NOT_EXIST");
        }

        String planType = "";

        // consultantChargeCoinMin = price?.default ? price.default : (price ? price : 0)
        Object price = consultantDetails.get("price");
        Document priceDoc = asDocument(price);
        Object resolvedCharge;
        if (priceDoc != null && truthy(priceDoc.get("default"))) resolvedCharge = priceDoc.get("default");
        else if (truthy(price)) resolvedCharge = price;
        else resolvedCharge = 0;
        Object consultantChargeCoinMinInitail = resolvedCharge;
        double consultantChargeCoinMin = jsNumber(resolvedCharge);

        // FAITHFUL(ReferenceError): CONSULTANT_EMERGENCY_CALL_CHARGE_TIMES is never defined in Node.
        if (isEmergency) throw new RuntimeException("CONSULTANT_EMERGENCY_CALL_CHARGE_TIMES is not defined");

        // Offer discount — only the status flag is faithful (discountPrice is NaN in Node, see javadoc).
        ObjectId userOid = userId instanceof ObjectId ? (ObjectId) userId : toObjectId(userId);
        Map<String, Object> offerResponse =
                offerService.getConsOfferDiscountForUser(userOid, consultantOid, consultantChargeCoinMin);
        if (truthy(offerResponse.get("status"))) {
            consultantChargeCoinMin = Double.NaN; // FAITHFUL(node-bug): Number(priceObject) => NaN
        }

        // consultant.freeTrailOffer -> first-chat-free new-user check.
        boolean isFirstChatFreeWithConsultant = false;
        if (truthy(consultantDetails.get("freeTrailOffer"))) {
            Document consultnacyExist = mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS)
                    .find(new Document("$or", List.of(
                            new Document("deviceUsedToken", lastDeviceToken).append("isConsultantCompleted", "complete"),
                            new Document("isConsultantCompleted", "complete").append("mobileNumber", userMobile)))).first();
            Document liveconsultnacyExist = mongo.getCollection(Collections.WAITLISTS)
                    .find(new Document("userId", userId).append("status", 2)).first();
            if (consultnacyExist == null && liveconsultnacyExist == null) {
                Document masterData = mongo.getCollection(Collections.MASTERS)
                        .find(new Document()).projection(new Document("_id", 0).append("masterCoupon", 1)).first();
                if (Objects.equals(couponCode, masterCouponCode(masterData))) isFirstChatFreeWithConsultant = true;
            }
        }

        // bonus-coupon branch.
        boolean isBonusConsultancy = false;
        Object bonusConsultancyTimeDuration = 0;
        if (!couponCode.isEmpty()) {
            Document bonusConsultantCoupon = asDocument(user.get("bonusConsultantCoupon"));
            Object newCouponCode = bonusConsultantCoupon == null ? null : bonusConsultantCoupon.get("newCouponCode");
            Document bonusCouponApplied = mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS)
                    .find(new Document("userId", userId).append("isConsultantCompleted", "complete")
                            .append("couponCode", newCouponCode)).first();
            if (Objects.equals(newCouponCode, couponCode)) {
                if (bonusCouponApplied != null) throw new RuntimeException("BONUS_CONSULAT_APPLIED");
                isFirstChatFreeWithConsultant = true;
                bonusConsultancyTimeDuration = bonusConsultantCoupon == null ? null
                        : bonusConsultantCoupon.get("timeRemaining");
                isBonusConsultancy = true;
            }
        }

        // consultantChargeCoinMin = Number(consultantChargeCoinMin): identity here (already a double/NaN).
        Object membershipDiscount = 0; // persisted raw (Node: 0 | user.discountPercentage, which may be null)
        double couponDiscount = 0;

        boolean isMembership = truthy(user.get("isMembership"));
        if (isMembership) {
            Object userPlanType = user.get("planType");
            if ("GOLD".equals(userPlanType)) {
                membershipDiscount = user.get("discountPercentage");
                planType = String.valueOf(user.get("planType"));
            } else if ("SILVER".equals(userPlanType)) {
                Document walletTransactionData = mongo.getCollection(Collections.WALLET_TRANSACTIONS)
                        .find(new Document("_id", user.get("walletTransactionId"))).first();
                Object wtConsId = walletTransactionData == null ? null : walletTransactionData.get("consultantId");
                if (truthy(wtConsId) && Objects.equals(String.valueOf(wtConsId), String.valueOf(consultantIdRaw))) {
                    membershipDiscount = user.get("discountPercentage");
                    planType = String.valueOf(user.get("planType"));
                } else {
                    planType = "OTHERS";
                }
            } else if ("OTHERS".equals(userPlanType)) {
                planType = String.valueOf(user.get("planType"));
            }
        }

        // couponId block — FAITHFUL(ReferenceError): couponModel is never defined in Node, so any
        // non-bonus couponCode throws before the (unreachable) coupon validity/redeem logic runs.
        Object couponId = null;
        if (!couponCode.isEmpty() && !isBonusConsultancy) throw new RuntimeException("couponModel is not defined");

        double couponDiscountAmount = 0;
        Object membershipDiscountAmount = 0; // Node: 0, or toFixed(2) string later cast to Number by mongoose
        double consultantFinalCallChargeCoinMin = consultantChargeCoinMin;
        if (isMembership) {
            double mda = toFixed2((consultantFinalCallChargeCoinMin * jsNumber(membershipDiscount)) / 100);
            membershipDiscountAmount = mda;
            consultantFinalCallChargeCoinMin = consultantFinalCallChargeCoinMin - mda;
        }
        if (truthy(couponId)) { // unreachable (couponId always null) — kept for fidelity
            couponDiscountAmount = (consultantFinalCallChargeCoinMin * couponDiscount) / 100;
            consultantFinalCallChargeCoinMin = consultantFinalCallChargeCoinMin - couponDiscountAmount;
        }

        Date now = new Date();
        ObjectId newId = new ObjectId();
        Document paylod = new Document(); // Node's spelling preserved for traceability
        paylod.put("_id", newId);
        paylod.put("userId", userId);
        paylod.put("consultantId", consultantOid);
        paylod.put("couponId", couponId);
        paylod.put("couponCode", couponCode);
        paylod.put("isUserHaveActiveMembership", isMembership);
        paylod.put("membershipPlan", planType);
        paylod.put("couponDiscountAmount", couponDiscountAmount);
        paylod.put("membershipDiscountAmount", asPersistedNumber(membershipDiscountAmount));
        paylod.put("consultantFinalCallChargeCoinMin", toFixed2(consultantFinalCallChargeCoinMin));
        paylod.put("consultantChargeCoinMin", jsNumber(consultantChargeCoinMinInitail));
        paylod.put("isFirstChatFreeWithConsultant", isFirstChatFreeWithConsultant);
        paylod.put("isBonusConsultancy", isBonusConsultancy);
        paylod.put("bonusConsultancyTimeDuration", asPersistedNumber(bonusConsultancyTimeDuration));
        paylod.put("membershipDiscount", asPersistedNumber(membershipDiscount));
        paylod.put("isEmergency", isEmergency);
        paylod.put("isConsOnline", isConsOnline);
        paylod.put("status", true); // applied-coupon-model default (not in paylod; added by mongoose .create)
        paylod.put("createdAt", now);
        paylod.put("updatedAt", now);
        paylod.put("__v", 0);
        mongo.getCollection(Collections.APPLIED_COUPONS).insertOne(paylod);
        paylod.put("id", newId.toHexString()); // applied-coupon-model toJSON virtuals:true -> `id`
        return paylod;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    private ObjectId toObjectId(Object value) {
        if (value instanceof ObjectId) return (ObjectId) value;
        return new ObjectId(String.valueOf(value));
    }

    /** JS `value || default`: coerces falsy (null / "" / 0 / false) to the default. */
    private Object orDefault(Object v, Object def) {
        if (!truthy(v)) return def;
        return v;
    }

    /** JS truthiness: null/undefined, "", 0, false are falsy; everything else truthy. */
    private boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof String) return !((String) v).isEmpty();
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).doubleValue() != 0.0;
        return true;
    }

    private int intOr(Object v, int def) {
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            return v == null ? def : Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private double toNumber(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try {
            return Double.parseDouble(String.valueOf(v).trim());
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }

    private Document asDocument(Object v) {
        return v instanceof Document ? (Document) v : null;
    }

    /** masterData?.masterCoupon?.couponCode */
    private Object masterCouponCode(Document masterData) {
        Document masterCoupon = masterData == null ? null : asDocument(masterData.get("masterCoupon"));
        return masterCoupon == null ? null : masterCoupon.get("couponCode");
    }

    /** user?.deviceToken ? deviceToken[deviceToken.length-1] : "" (empty array -> JS undefined -> null). */
    private Object lastDeviceToken(Object deviceToken) {
        if (!truthy(deviceToken)) return "";
        if (deviceToken instanceof List) {
            List<?> l = (List<?>) deviceToken;
            return l.isEmpty() ? null : l.get(l.size() - 1);
        }
        return null;
    }

    /** JS Number(x): null/""->0, true->1, false->0, numeric string->value, Date->ms, bad string/object->NaN. */
    private double jsNumber(Object v) {
        if (v == null) return 0;
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        if (v instanceof Date) return ((Date) v).getTime();
        if (v instanceof String) {
            String s = ((String) v).trim();
            if (s.isEmpty()) return 0;
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException e) {
                return Double.NaN;
            }
        }
        return Double.NaN;
    }

    /** JS Number.prototype.toFixed(2) persisted as a number; NaN/Infinity preserved (mongoose casts). */
    private double toFixed2(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return v;
        return new java.math.BigDecimal(Double.toString(v)).setScale(2, java.math.RoundingMode.HALF_UP).doubleValue();
    }

    /** Mirror Mongoose storing Number paths as BSON Double; leave null (and non-numbers) untouched. */
    private Object asPersistedNumber(Object v) {
        return v instanceof Number ? ((Number) v).doubleValue() : v;
    }
}
