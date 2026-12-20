package com.vedicmeet.appserver.offer;

import com.mongodb.MongoException;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.time.Clock;

/**
 * Faithful port of rest-apis/modules/offer/services/offer-consume.service.js.
 *
 * Only the four functions reachable from the HTTP offer routes are ported here: consumeOffer,
 * cancelActiveOffer, getActiveOffer and applyManualCoupon. The booking-flow helpers
 * (couponAppliedCoupon / consumeManualCoupon / cancelOfferFromWaitlist / getAppliedCoupon) are consumed
 * by the session path, which already has its own Mongo port (MongoSessionOfferStore).
 *
 * The Node model layer is Mongoose with ObjectId-typed userId / offerRuleId / variantId / couponId, so
 * every string id is cast to ObjectId here exactly as Mongoose would, and upserts replay Mongoose's
 * setDefaultsOnInsert + timestamps so the stored doc matches (annotated FAITHFUL below).
 *
 * FAITHFUL(node-quirk): the in-code {@code $inc:{timesUsed:1}} is COMMENTED OUT in consumeOffer, so a
 * consume never increments usage — it only flips isActive / lastUsedAt. Preserved verbatim.
 */
@Service
public class OfferConsumeService {

    private static final long LOCK_TTL = 10; // seconds

    private final MongoTemplate mongo;
    private final OfferLockService lock;
    private final UserSegmentService userSegmentService;
    private final AdminCouponsV2Service couponsV2Service;
    private final Clock clock;
    private final OfferCancellationStore cancellation;

    public OfferConsumeService(MongoTemplate mongo, OfferLockService lock,
                               UserSegmentService userSegmentService, AdminCouponsV2Service couponsV2Service) {
        this(mongo, lock, userSegmentService, couponsV2Service, Clock.systemUTC(), null);
    }

    public OfferConsumeService(MongoTemplate mongo, OfferLockService lock,
                               UserSegmentService userSegmentService, AdminCouponsV2Service couponsV2Service,
                               Clock clock) {
        this(mongo, lock, userSegmentService, couponsV2Service, clock, null);
    }

    @Autowired
    public OfferConsumeService(MongoTemplate mongo, OfferLockService lock,
                               UserSegmentService userSegmentService, AdminCouponsV2Service couponsV2Service,
                               OfferCancellationStore cancellation) {
        this(mongo, lock, userSegmentService, couponsV2Service, Clock.systemUTC(), cancellation);
    }

    private OfferConsumeService(MongoTemplate mongo, OfferLockService lock,
                               UserSegmentService userSegmentService, AdminCouponsV2Service couponsV2Service,
                               Clock clock, OfferCancellationStore cancellation) {
        this.mongo = mongo;
        this.lock = lock;
        this.userSegmentService = userSegmentService;
        this.couponsV2Service = couponsV2Service;
        this.clock = clock;
        this.cancellation = cancellation;
    }

    // ── POST /v1/offers/consume (@MigrationWrite) ────────────────────────
    @Transactional(transactionManager="mongoTransactionManager")
    public Map<String, Object> consumeOffer(Object userId, Object offerRuleId, Object variantId) {
        Map<String, Object> result = consumeOfferWithinTransaction(userId, offerRuleId, variantId);
        // Source 410 (fully consumed) deliberately clears active discounts; preserve that complete
        // business decision. Infrastructure/lock/conflict failures must not commit partial writes.
        boolean sourceBusinessRejection = Integer.valueOf(403).equals(result.get("code"))
                || Integer.valueOf(410).equals(result.get("code"));
        if (!Boolean.TRUE.equals(result.get("success")) && !sourceBusinessRejection) MongoDiscountWriteFence.rollbackCaughtFailure();
        return result;
    }

    private Map<String, Object> consumeOfferWithinTransaction(Object userId, Object offerRuleId, Object variantId) {
        String userLockKey = "user:" + userId;
        String offerLockKey = userId + ":" + offerRuleId;
        String userToken = null;
        String offerToken = null;
        try {
            userToken = lock.acquireLock(userLockKey, LOCK_TTL);
            if (userToken == null) {
                return res(false, "You are already consuming another offer. Please wait.", 409);
            }
            offerToken = lock.acquireLock(offerLockKey, LOCK_TTL);
            if (offerToken == null) {
                return res(false, "Another request is already processing this offer. Please wait.", 409);
            }

            MongoDiscountWriteFence.touch(mongo, userId);
            Document userObj = mongo.getCollection(Collections.USERS)
                    .find(new Document("_id", oid(userId))).first();

            Object phone = doc(userObj == null ? null : userObj.get("details")).get("phone");
            Document consultationFilter = new Document("used_for", "private_call").append("status", "completed");
            if (phone != null && !String.valueOf(phone).isBlank()) {
                consultationFilter.append("request_form.phoneNumber", String.valueOf(phone));
            }
            long consultationCount = mongo.getCollection(Collections.WAITLISTS)
                    .countDocuments(consultationFilter);

            Date now = new Date();
            Document rule = mongo.getCollection(Collections.OFFER_RULES).find(new Document("_id", oid(offerRuleId))
                    .append("isActive", true)
                    .append("trigger.min", new Document("$lte", consultationCount))
                    .append("trigger.max", new Document("$gte", consultationCount))
                    .append("$and", Arrays.asList(validityOr("validity.startAt", "$lte", now),
                            validityOr("validity.endAt", "$gte", now))))
                    .first();

            if (rule == null) {
                return res(false, "Offer is no longer active or has expired.", 410);
            }
            if (!OfferTimeWindow.isWithin(doc(rule.get("timeWindow")), now)) {
                return res(false, "This offer is not available at this time.", 403);
            }
            boolean skipUseLimit = OfferTimeWindow.ignoresUseLimit(rule);

            List<?> userSegments = rule.get("userSegments") instanceof List<?> l ? l : null;
            if (userSegments != null && !userSegments.isEmpty()) {
                List<String> userSegmentKeys = userSegmentService.getUserSegments(userId);
                boolean hasSegment = userSegments.stream().anyMatch(seg -> userSegmentKeys.contains(seg));
                if (!hasSegment) {
                    return res(false, "You are not eligible for this offer.", 403);
                }
            }

            List<?> targetUsers = rule.get("targetUsers") instanceof List<?> l ? l : null;
            if (targetUsers != null && !targetUsers.isEmpty()) {
                boolean isTargeted = targetUsers.stream()
                        .anyMatch(id -> String.valueOf(id).equals(String.valueOf(userId)));
                if (!isTargeted) {
                    return res(false, "This offer is not available for your account.", 403);
                }
            }

            // Deactivate any previously active offer / coupon for this user.
            mongo.getCollection(Collections.USER_OFFER_STATES).updateMany(
                    new Document("userId", oid(userId)).append("isActive", true), setActiveFalse());
            mongo.getCollection(Collections.USER_COUPON_STATES).updateMany(
                    new Document("userId", oid(userId)).append("isActive", true), setActiveFalse());

            double maxUseCount = nullish(doc(rule.get("frequency")).get("maxUseCount"), 1);

            // First try to (re)activate an existing, non-exhausted, not-yet-maxed doc. $inc is commented out
            // in Node, so this only sets lastUsedAt/isActive.
            Document consumeFilter = new Document("userId", oid(userId)).append("offerRuleId", oid(offerRuleId))
                    .append("variantId", oid(variantId));
            Document consumeUpdate = new Document("lastUsedAt", now).append("isActive", true)
                    .append("updatedAt", now);
            if (!skipUseLimit) {
                consumeFilter.append("isExhausted", false).append("timesUsed", new Document("$lt", maxUseCount));
            } else {
                consumeUpdate.append("isExhausted", false);
            }
            Document state = mongo.getCollection(Collections.USER_OFFER_STATES).findOneAndUpdate(
                    consumeFilter, new Document("$set", consumeUpdate)
                            .append("$setOnInsert", new Document("createdAt", now)),
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));

            if (state == null) {
                Document existing = mongo.getCollection(Collections.USER_OFFER_STATES)
                        .find(new Document("userId", oid(userId)).append("offerRuleId", oid(offerRuleId))
                                .append("variantId", oid(variantId))).first();
                if (existing != null && !skipUseLimit) {
                    boolean maxed = numberOr(existing.get("timesUsed"), 0) >= maxUseCount
                            || truthy(existing.get("isExhausted"));
                    if (maxed) {
                        return res(false, "Offer has already been fully consumed.", 410);
                    }
                }
                try {
                    // Mongoose omits insert defaults for paths explicitly assigned by $set.
                    // Keeping isExhausted in both operators makes Mongo reject the entire update.
                    Document insertDefaults = new Document("userId", oid(userId))
                            .append("offerRuleId", oid(offerRuleId)).append("timesShown", 0)
                            .append("__v", 0).append("createdAt", now)
                            .append("timesUsed", 0).append("lastShownAt", null);
                    Document activation = new Document("lastUsedAt", now).append("isActive", true)
                            .append("variantId", oid(variantId)).append("updatedAt", now);
                    if (skipUseLimit) activation.append("isExhausted", false);
                    else insertDefaults.append("isExhausted", false);
                    state = mongo.getCollection(Collections.USER_OFFER_STATES).findOneAndUpdate(
                            new Document("userId", oid(userId)).append("offerRuleId", oid(offerRuleId)),
                            new Document("$setOnInsert", insertDefaults).append("$set", activation),
                            new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER).upsert(true));
                } catch (MongoException err) {
                    if (err.getCode() == 11000) {
                        return res(false, "Concurrent conflict \u2013 please retry.", 409);
                    }
                    throw err;
                }
            }

            if (consultationCount == 1) {
                Document extendedFirstSession = mongo.getCollection(Collections.WAITLISTS).find(
                        new Document("user_id", String.valueOf(userId)).append("status", "completed")
                                .append("used_for", "private_call").append("logs.callStatus", "added_to_wallet"))
                        .first();
                if (extendedFirstSession != null) {
                    // Source writes separately, leaving its already-returned state document unchanged.
                    mongo.getCollection(Collections.USER_OFFER_STATES).updateOne(new Document("_id", state.get("_id")),
                            new Document("$set", new Document("isExhausted", true).append("isActive", false)
                                    .append("timesUsed", 1).append("updatedAt", now))
                                    .append("$setOnInsert", new Document("createdAt", now)));
                }
            }

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("offerRuleId", offerRuleId);
            // Hydrated Mongoose documents default absent fields, but retain explicit nulls.
            data.put("timesUsed", state == null ? null : state.getOrDefault("timesUsed", 0));
            data.put("isExhausted", state == null ? null : state.getOrDefault("isExhausted", false));
            return res(true, "Offer consumed successfully.", 200, data);
        } catch (RuntimeException error) {
            return res(false, "Internal server error while consuming offer.", 500);
        } finally {
            if (offerToken != null) {
                try {
                    lock.releaseLock(offerLockKey, offerToken);
                } catch (RuntimeException ignored) {
                    // Node logs + swallows release failures; the TTL reclaims the lock.
                }
            }
            if (userToken != null) {
                try {
                    lock.releaseLock(userLockKey, userToken);
                } catch (RuntimeException ignored) {
                    // same as above
                }
            }
        }
    }

    // ── POST /v1/offers/remove (@MigrationWrite) ─────────────────────────
    public Map<String, Object> cancelActiveOffer(Object userId, Object offerRuleId, Object variantId) {
        if (cancellation == null) throw new IllegalStateException("OFFER_CANCELLATION_STORE_REQUIRED");
        return cancellation.cancel(userId,offerRuleId,variantId)
                ? res(true,"Active offer/coupon cancelled.",200)
                : res(false,"No active offer or coupon to cancel.",404);
    }

    // ── POST /v1/offers/shown (@MigrationWrite) ──────────────────────────
    // Inline port of offer.controller.js markOfferShown: validate the rule is live, then atomically
    // upsert + $inc timesShown. Kept on the service so the controller stays thin; behavior is identical.
    @Transactional(transactionManager="mongoTransactionManager")
    public Map<String, Object> markOfferShown(Object userId, Object offerRuleId) {
        Date now = new Date();
        Document rule = mongo.getCollection(Collections.OFFER_RULES).find(new Document("_id", oid(offerRuleId))
                .append("isActive", true)
                .append("validity.startAt", new Document("$lte", now))
                .append("validity.endAt", new Document("$gte", now))).first();

        if (rule == null) {
            return res(false, "Offer is no longer active or has expired.", 410);
        }

        MongoDiscountWriteFence.touch(mongo, userId);
        // FAITHFUL(node-dead-code): Node computes maxShowCount = rule.frequency?.maxShowCount ?? Infinity but
        // only references it inside a commented-out exhaustion block, so it has no observable effect here.

        Document state = mongo.getCollection(Collections.USER_OFFER_STATES).findOneAndUpdate(
                new Document("userId", oid(userId)).append("offerRuleId", oid(offerRuleId)),
                new Document("$setOnInsert", new Document("userId", oid(userId))
                        .append("offerRuleId", oid(offerRuleId)).append("timesUsed", 0)
                        // FAITHFUL(mongoose-setDefaultsOnInsert + timestamps): defaults Mongoose would add on insert.
                        .append("lastUsedAt", null).append("isExhausted", false)
                        .append("isActive", false).append("createdAt", now))
                        .append("$inc", new Document("timesShown", 1))
                        .append("$set", new Document("lastShownAt", now).append("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER).upsert(true));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("offerRuleId", offerRuleId);
        data.put("timesShown", state == null ? null : state.get("timesShown"));
        return res(true, "Offer impression recorded.", 200, data);
    }

    // ── POST /v1/offers/active (@MigrationWrite — deactivates stale state and may consume best offer) ──
    @Transactional(transactionManager="mongoTransactionManager")
    public Object getActiveOffer(Object userId) {
        try {
            return activeOffer(userId);
        } catch (RuntimeException failure) {
            // Node throwError uses a sentinel Error.message. The active controller exposes that
            // sentinel, not the nested consume code/message or raw datastore exception text.
            if ("OFFER_CONSUME_ERROR".equals(failure.getMessage())) throw failure;
            throw new IllegalStateException("OFFER_CONSUME_ERROR", failure);
        }
    }

    private Object activeOffer(Object userId) {
        Date now = Date.from(clock.instant());
        Document userObj = mongo.getCollection(Collections.USERS)
                .find(new Document("_id", oid(userId))).first();
        if (userObj == null) return null;

        MongoDiscountWriteFence.touch(mongo, userId);
        Object phone = doc(userObj.get("details")).get("phone");
        Document consultationFilter = new Document("used_for", "private_call").append("status", "completed");
        if (phone != null && !String.valueOf(phone).isBlank()) {
            consultationFilter.append("request_form.phoneNumber", String.valueOf(phone));
        }
        long consultationCount = mongo.getCollection(Collections.WAITLISTS).countDocuments(consultationFilter);

        List<Document> staleActiveStates = mongo.getCollection(Collections.USER_OFFER_STATES)
                .find(new Document("userId", oid(userId)).append("isActive", true)).into(new ArrayList<>());

        for (Document state : staleActiveStates) {
            Document rule = mongo.getCollection(Collections.OFFER_RULES)
                    .find(new Document("_id", state.get("offerRuleId"))).first();
            double maxUse = nullish(doc(rule == null ? null : rule.get("frequency")).get("maxUseCount"), 1);
            double triggerMin = nullish(doc(rule == null ? null : rule.get("trigger")).get("min"), 0);
            double triggerMax = nullish(doc(rule == null ? null : rule.get("trigger")).get("max"),
                    Double.POSITIVE_INFINITY);
            boolean outOfWindow = rule == null || !truthy(rule.get("isActive"))
                    || consultationCount < triggerMin || consultationCount > triggerMax;
            Object tu = state.get("timesUsed");
            boolean usageDone = !OfferTimeWindow.ignoresUseLimit(rule)
                    && (truthy(state.get("isExhausted")) || (tu != null && number(tu) >= maxUse));
            boolean outsideDailyWindow = rule != null
                    && !OfferTimeWindow.isWithin(doc(rule.get("timeWindow")), now);
            if (outOfWindow || outsideDailyWindow || usageDone) {
                mongo.getCollection(Collections.USER_OFFER_STATES)
                        .updateOne(new Document("_id", state.get("_id")), setActiveFalse());
            }
        }

        // 0. Active manual coupon takes priority.
        List<Document> couponResult = mongo.getCollection(Collections.USER_COUPON_STATES)
                .aggregate(couponActivePipeline(oid(userId), now)).into(new ArrayList<>());
        if (!couponResult.isEmpty()) {
            return couponResult.get(0);
        }

        // 1. Active system offer.
        List<Document> result = mongo.getCollection(Collections.USER_OFFER_STATES)
                .aggregate(offerActivePipeline(oid(userId), now, consultationCount)).into(new ArrayList<>());
        Document fullOfferObject = result.isEmpty() ? null : result.get(0);
        if (fullOfferObject != null
                && !OfferTimeWindow.isWithin(doc(doc(fullOfferObject.get("offer")).get("timeWindow")), now)) {
            fullOfferObject = null;
        }
        if (fullOfferObject != null) {
            return fullOfferObject;
        }

        // 2. No active → find the best eligible offer.
        List<String> userSegmentKeys = userSegmentService.getUserSegments(userId);
        List<Document> eligibleOffers = mongo.getCollection(Collections.OFFER_RULES)
                .aggregate(eligiblePipeline(oid(userId), now, consultationCount, userSegmentKeys))
                .into(new ArrayList<>());
        List<Document> offersInWindow = OfferTimeWindow.filterRules(eligibleOffers, now);
        if (offersInWindow.isEmpty()) {
            return null;
        }
        Document offer = offersInWindow.get(0);

        Document alreadyActive = mongo.getCollection(Collections.USER_OFFER_STATES)
                .find(new Document("userId", oid(userId)).append("offerRuleId", offer.get("_id"))
                        .append("isActive", true).append("isExhausted", false)).first();

        if (alreadyActive == null) {
            // offer?.variants[0]?._id
            List<?> variants = offer.get("variants") instanceof List<?> l ? l : null;
            Object variantId = variants != null && !variants.isEmpty() && variants.get(0) instanceof Document v
                    ? v.get("_id") : null;
            Map<String, Object> consumed = consumeOffer(userId, offer.get("_id"), variantId);
            if (consumed == null || !truthy(consumed.get("success"))) {
                throw new IllegalStateException("OFFER_CONSUME_ERROR");
            }
        }

        Document fullRule = populatedRule(offer.get("_id"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", alreadyActive != null ? "ACTIVE" : "BEST");
        // Source fallback is the original eligible array's first element, not offersInWindow[0].
        out.put("offer", fullRule != null ? fullRule : eligibleOffers.get(0));
        return out;
    }

    private Document populatedRule(Object ruleId) {
        Document stored = mongo.getCollection(Collections.OFFER_RULES)
                .find(new Document("_id", oid(ruleId))).first();
        if (stored == null) return null;
        Document result = new Document(stored);
        Object raw = stored.get("variants");
        if (raw != null && !(raw instanceof List<?>)) {
            throw new IllegalStateException("Invalid offer variant references");
        }
        List<?> references = raw instanceof List<?> list ? list : List.of();
        List<Document> populated = new ArrayList<>();
        if (!references.isEmpty()) {
            // Mongoose populate queries distinct references once, then restores reference order,
            // including duplicates and omitting dangling refs. Database $in order is not the rule order.
            List<ObjectId> ids = references.stream().map(OfferConsumeService::oid).toList();
            List<Document> found = mongo.getCollection(Collections.OFFER_VARIANTS)
                    .find(new Document("_id", new Document("$in", new ArrayList<>(new LinkedHashSet<>(ids)))))
                    .into(new ArrayList<>());
            Map<Object, Document> byId = new LinkedHashMap<>();
            for (Document variant : found) byId.put(variant.get("_id"), variant);
            for (ObjectId id : ids) {
                Document variant = byId.get(id);
                if (variant != null && truthy(variant.get("isActive"))) populated.add(new Document(variant));
            }
        }
        result.put("variants", populated);
        return result;
    }

    // ── validate-coupon CONSULTATION branch (@MigrationWrite) ────────────
    @Transactional(transactionManager="mongoTransactionManager")
    public Map<String, Object> applyManualCoupon(Object userId, Object couponCode, Object consultantId) {
        return applyManualCoupon(userId, couponCode, consultantId, null);
    }

    @Transactional(transactionManager="mongoTransactionManager")
    public Map<String, Object> applyManualCoupon(Object userId, Object couponCode,
                                                  Object consultantId, Object mode) {
        // 1. Validate (may throw → controller catch returns HTTP 200 {success:false}).
        Map<String, Object> result = couponsV2Service.validateCouponForConsultation(
                couponCode, consultantId, userId, mode);
        Document coupon = (Document) result.get("coupon");

        MongoDiscountWriteFence.touch(mongo, userId);
        // 2. Deactivate existing active discounts.
        mongo.getCollection(Collections.USER_OFFER_STATES).updateMany(
                new Document("userId", oid(userId)).append("isActive", true), setActiveFalse());
        mongo.getCollection(Collections.USER_COUPON_STATES).updateMany(
                new Document("userId", oid(userId)).append("isActive", true), setActiveFalse());

        // 3. Persist the new active coupon.
        Date now = new Date();
        mongo.getCollection(Collections.USER_COUPON_STATES).findOneAndUpdate(
                new Document("userId", oid(userId)).append("couponCode", coupon.get("code")),
                new Document("$setOnInsert", new Document("userId", oid(userId))
                        .append("couponCode", coupon.get("code"))
                        // FAITHFUL(mongoose-setDefaultsOnInsert + timestamps): defaults Mongoose would add.
                        .append("type", "MANUAL_COUPON").append("timesUsed", 0)
                        .append("createdAt", now))
                        // Node 5b177ee: re-applying a coupon clears a stale isExhausted flag.
                        .append("$set", new Document("isActive", true).append("isExhausted", false)
                                .append("couponId", coupon.get("_id"))
                                .append("lastUsedAt", now).append("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER).upsert(true));

        return result;
    }

    // ── Aggregation pipelines (package-private for shape tests) ──────────
    List<Document> couponActivePipeline(ObjectId userId, Date now) {
        return List.of(
                new Document("$match", new Document("userId", userId).append("isActive", true)
                        .append("isExhausted", false)),
                new Document("$lookup", new Document("from", "v2_coupons").append("localField", "couponId")
                        .append("foreignField", "_id").append("as", "couponDetails")),
                new Document("$unwind", "$couponDetails"),
                new Document("$addFields", new Document("isExpired", new Document("$or", Arrays.asList(
                        new Document("$and", Arrays.asList(ne("$couponDetails.validTo", null),
                                new Document("$lt", Arrays.asList("$couponDetails.validTo", now)))),
                        new Document("$and", Arrays.asList(ne("$couponDetails.validFrom", null),
                                new Document("$gt", Arrays.asList("$couponDetails.validFrom", now)))))))
                        .append("isUsageExceeded", new Document("$and", Arrays.asList(
                                ne("$couponDetails.usageLimit", null),
                                new Document("$gte", Arrays.asList("$timesUsed", "$couponDetails.usageLimit")))))),
                new Document("$match", new Document("isExpired", false).append("isUsageExceeded", false)
                        .append("couponDetails.isActive", true)),
                new Document("$project", new Document("_id", 1)
                        .append("type", new Document("$literal", "COUPON"))
                        .append("offer", new Document("code", "$couponCode")
                                .append("discountPercent", "$couponDetails.discountPercent")
                                .append("couponId", "$couponId")
                                .append("type", "$couponDetails.type")
                                .append("appliesOn", "$couponDetails.appliesOn")
                                .append("consultantId", ifNull("$couponDetails.consultantId", null))
                                .append("pricingType", ifNull("$couponDetails.pricingType", "PER_MINUTE"))
                                .append("fixedPrice", "$couponDetails.fixedPrice")
                                .append("applicableModes", ifNull("$couponDetails.applicableModes", List.of()))
                                .append("duration", "$couponDetails.duration")
                                .append("connectButtonText", ifNull("$couponDetails.connectButtonText", "")))),
                new Document("$limit", 1));
    }

    List<Document> offerActivePipeline(ObjectId userId, Date now, long consultationCount) {
        return List.of(
                new Document("$match", new Document("userId", userId).append("isActive", true)
                        .append("isExhausted", false)),
                new Document("$lookup", new Document("from", "offer_rules").append("localField", "offerRuleId")
                        .append("foreignField", "_id").append("as", "offer")),
                new Document("$unwind", "$offer"),
                new Document("$lookup", new Document("from", "offer_variants").append("localField", "offer.variants")
                        .append("foreignField", "_id").append("as", "variants")),
                new Document("$addFields", new Document("offer.variants", new Document("$filter",
                        new Document("input", "$variants").append("as", "v")
                                .append("cond", new Document("$eq", Arrays.asList("$$v.isActive", true)))))
                        .append("isExpired", new Document("$and", Arrays.asList(
                                ifNull("$offer.validity.endAt", false),
                                new Document("$lt", Arrays.asList("$offer.validity.endAt", now)))))
                        .append("isUsageExceeded", new Document("$cond", Arrays.asList(
                                new Document("$eq", Arrays.asList("$offer.timeWindow.unlimitedUses", true)),
                                false,
                                new Document("$gte", Arrays.asList("$timesUsed",
                                        ifNull("$offer.frequency.maxUseCount", 1)))))
                        )
                        .append("isTriggerValid", new Document("$and", Arrays.asList(
                                new Document("$lte", Arrays.asList("$offer.trigger.min", consultationCount)),
                                new Document("$gte", Arrays.asList("$offer.trigger.max", consultationCount)))))),
                new Document("$match", new Document("isExpired", false).append("isTriggerValid", true)
                        .append("isUsageExceeded", false)),
                new Document("$project", new Document("_id", 1)
                        .append("type", new Document("$literal", "ACTIVE")).append("offer", "$offer")),
                new Document("$limit", 1));
    }

    List<Document> eligiblePipeline(ObjectId userId, Date now, long consultationCount, List<String> userSegmentKeys) {
        // FAITHFUL(node-bug): offer-consume.service.js getActiveOffer builds TWO `$and` keys in this $match;
        // the JS object literal keeps only the LAST, so the validity-window $and is silently dropped and only
        // the segment/targetUsers $and survives. Replicated here (no validity filter in this stage).
        return List.of(
                new Document("$match", new Document("isActive", true)
                        .append("trigger.min", new Document("$lte", consultationCount))
                        .append("trigger.max", new Document("$gte", consultationCount))
                        .append("$and", Arrays.asList(
                                new Document("$or", Arrays.asList(
                                        new Document("userSegments", new Document("$exists", false)),
                                        new Document("userSegments", new Document("$size", 0)),
                                        new Document("userSegments", new Document("$in", userSegmentKeys)))),
                                new Document("$or", Arrays.asList(
                                        new Document("targetUsers", new Document("$exists", false)),
                                        new Document("targetUsers", new Document("$size", 0)),
                                        new Document("targetUsers", userId)))))),
                new Document("$lookup", new Document("from", "offer_variants").append("localField", "variants")
                        .append("foreignField", "_id").append("as", "variants")),
                new Document("$unwind", new Document("path", "$variants").append("preserveNullAndEmptyArrays", false)),
                new Document("$match", new Document("variants.isActive", true)),
                new Document("$lookup", new Document("from", "user_offer_states")
                        .append("let", new Document("ruleId", "$_id"))
                        .append("pipeline", List.of(new Document("$match", new Document("$expr",
                                new Document("$and", Arrays.asList(
                                        new Document("$eq", Arrays.asList("$offerRuleId", "$$ruleId")),
                                        new Document("$eq", Arrays.asList("$userId", userId))))))))
                        .append("as", "state")),
                new Document("$addFields", new Document("state", new Document("$arrayElemAt", Arrays.asList("$state", 0)))),
                new Document("$addFields", new Document("maxShow", ifNull("$frequency.maxShowCount", 999999))
                        .append("maxUse", ifNull("$frequency.maxUseCount", 1))
                        .append("timesShown", ifNull("$state.timesShown", 0))
                        .append("timesUsed", ifNull("$state.timesUsed", 0))
                        .append("isExhausted", ifNull("$state.isExhausted", false))
                        .append("variants", List.of("$variants"))
                        .append("pricePerMinute", pricePerMinuteSwitch())),
                new Document("$match", new Document("$expr", new Document("$and", Arrays.asList(
                        new Document("$or", Arrays.asList(
                                new Document("$eq", Arrays.asList("$timeWindow.unlimitedUses", true)),
                                new Document("$eq", Arrays.asList("$isExhausted", false)))),
                        new Document("$or", Arrays.asList(
                                new Document("$eq", Arrays.asList("$timeWindow.unlimitedUses", true)),
                                new Document("$lt", Arrays.asList("$timesUsed", "$maxUse")))))))),
                new Document("$sort", new Document("display.priority", 1).append("pricePerMinute", 1)),
                new Document("$project", new Document("name", 1).append("variants", 1)
                        .append("display.priority", 1).append("display.type", 1)
                        .append("consultants", 1)                        .append("applicableModes", 1).append("consultantStatus", 1)
                        .append("timeWindow", 1)));
    }

    // FAITHFUL: offer-consume.service.js getActiveOffer $switch has PER_MINUTE + FIXED + PERCENT branches.
    private static Document pricePerMinuteSwitch() {
        return new Document("$switch", new Document("branches", Arrays.asList(
                new Document("case", new Document("$eq", Arrays.asList("$variants.type", "PER_MINUTE")))
                        .append("then", "$variants.price"),
                new Document("case", new Document("$eq", Arrays.asList("$variants.type", "FIXED")))
                        .append("then", new Document("$cond", Arrays.asList(
                                new Document("$gt", Arrays.asList("$variants.duration", 0)),
                                new Document("$divide", Arrays.asList("$variants.price",
                                        new Document("$divide", Arrays.asList("$variants.duration", 60)))),
                                999999))),
                new Document("case", new Document("$eq", Arrays.asList("$variants.type", "PERCENT")))
                        .append("then", 0)))
                .append("default", 999999));
    }

    // ── Helpers ──────────────────────────────────────────────────────────
    private static Document validityOr(String field, String op, Date now) {
        return new Document("$or", Arrays.asList(
                new Document(field, new Document("$exists", false)),
                new Document(field, null),
                new Document(field, new Document(op, now))));
    }

    private static Document setActiveFalse() {
        // FAITHFUL(mongoose-timestamps): Mongoose bumps updatedAt on every update.
        Date now = new Date();
        return new Document("$set", new Document("isActive", false).append("updatedAt", now))
                .append("$setOnInsert", new Document("createdAt", now));
    }

    private static Document ne(Object a, Object b) {
        return new Document("$ne", Arrays.asList(a, b));
    }

    private static Document ifNull(Object a, Object b) {
        return new Document("$ifNull", Arrays.asList(a, b));
    }

    private Map<String, Object> res(boolean success, String message, int code) {
        return res(success, message, code, null);
    }

    private Map<String, Object> res(boolean success, String message, int code, Object data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", success);
        m.put("message", message);
        m.put("code", code);
        if (data != null) m.put("data", data);
        return m;
    }

    // Mongoose auto-casts a string to ObjectId for ObjectId-typed schema paths; pass through existing ObjectIds.
    private static ObjectId oid(Object value) {
        if (value instanceof ObjectId o) return o;
        return new ObjectId(String.valueOf(value));
    }

    private static Document doc(Object value) {
        return value instanceof Document d ? d : new Document();
    }

    private static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0.0 && !Double.isNaN(n.doubleValue());
        return !String.valueOf(value).isEmpty();
    }

    private static double nullish(Object a, double fallback) {
        return a == null ? fallback : number(a);
    }

    private static double numberOr(Object value, double fallback) {
        return truthy(value) ? number(value) : fallback;
    }

    private static double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
