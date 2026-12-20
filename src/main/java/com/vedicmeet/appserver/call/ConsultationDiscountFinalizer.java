package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.offer.MongoDiscountWriteFence;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Date;

/**
 * Current Node finalizeSessionDiscount/finalizeConsultationCoupon database effects.
 * Called ONLY after the single-winner progress->completed claim, in that same Mongo transaction.
 * It must never be called when merely inserting a booking or when retrying post-call pushes.
 */
final class ConsultationDiscountFinalizer {
    private final MongoTemplate mongo;

    ConsultationDiscountFinalizer(MongoTemplate mongo) { this.mongo = mongo; }

    void finish(Document waitlist, CallCompletionStore.Amounts amounts) {
        Document snapshot = doc(waitlist.get("coupon"));
        if (snapshot.isEmpty()) return;
        Date now = new Date();
        Object userId = id(waitlist.get("user_id"));
        if (snapshot.get("couponId") != null) {
            Document coupon = mongo.getCollection(Collections.V2_COUPONS)
                    .find(new Document("_id", id(snapshot.get("couponId")))).first();
            if (coupon == null) return;
            MongoDiscountWriteFence.touch(mongo,userId);
            // Node: exhaust the per-user state only once perUserLimit (default 1) is reached.
            double perUserLimit = coupon.get("perUserLimit") != null ? number(coupon.get("perUserLimit")) : 1;
            Document userState = mongo.getCollection(Collections.USER_COUPON_STATES).findOneAndUpdate(
                    new Document("userId", userId).append("couponCode", snapshot.get("code")),
                    new Document("$inc", new Document("timesUsed", 1))
                            .append("$set", new Document("lastUsedAt", now).append("isActive", false)
                                    .append("couponId", coupon.get("_id"))),
                    new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
            if (userState != null && number(userState.get("timesUsed")) >= perUserLimit) {
                mongo.getCollection(Collections.USER_COUPON_STATES).updateOne(
                        new Document("_id", userState.get("_id")),
                        new Document("$set", new Document("isExhausted", true)));
            }
            mongo.getCollection(Collections.V2_COUPONS).updateOne(
                    new Document("_id", coupon.get("_id")),
                    new Document("$inc", new Document("usageCount", 1)));
            mongo.getCollection(Collections.V2_COUPON_REDEMPTION_LOGS).insertOne(
                    new Document("couponId", coupon.get("_id"))
                            .append("couponCode", text(coupon.get("code")).toUpperCase(java.util.Locale.ROOT).trim())
                            .append("userId", userId).append("consultantId", null)
                            .append("action", "FINALIZE").append("appliesOn", "CONSULTATION")
                            .append("mode", null).append("deviceId", waitlist.get("deviceUsedToken"))
                            .append("phone", null).append("success", true).append("rejectionReason", null)
                            .append("createdAt", now).append("updatedAt", now));

            // Preserve the pinned Node caller + wrapper arithmetic. They both subtract overtime.
            // This surprising rule is documented for business review, not silently corrected here.
            double offerPeriod = Math.max(0, amounts.baseAmount() - amounts.extraDurationAmount());
            double discountedPortion = Math.max(0, offerPeriod - amounts.extraDurationAmount());
            if ("INFLUENCER".equals(coupon.get("type")) && "CONSULTATION".equals(coupon.get("appliesOn"))
                    && coupon.get("influencerId") != null && discountedPortion > 0) {
                Document influencer = mongo.getCollection(Collections.INFLUENCERS).find(
                        new Document("_id", coupon.get("influencerId")).append("isActive", true)).first();
                if (influencer != null) {
                    double earning = new BigDecimal(discountedPortion * (number(influencer.get("sharePercent")) / 100))
                            .setScale(2, RoundingMode.HALF_UP).doubleValue();
                    if (earning > 0) mongo.getCollection(Collections.INFLUENCER_LEDGERS).insertOne(
                            new Document("influencerId", influencer.get("_id")).append("userId", userId)
                                    .append("type", "EARNING").append("amount", earning)
                                    .append("rechargeBaseAmount", discountedPortion)
                                    .append("couponCode", coupon.get("code")).append("status", "pending")
                                    .append("refundReason", null).append("createdAt", now).append("updatedAt", now));
                }
            }
            return;
        }
        if (snapshot.get("offerId") == null) return;
        MongoDiscountWriteFence.touch(mongo,userId);
        Object ruleId = id(snapshot.get("offerId"));
        Document rule = mongo.getCollection(Collections.OFFER_RULES)
                .find(new Document("_id", ruleId)).first();
        boolean unlimited = rule != null && Boolean.TRUE.equals(doc(rule.get("timeWindow")).get("unlimitedUses"));
        Document frequency = doc(rule == null ? null : rule.get("frequency"));
        double maxUse = frequency.get("maxUseCount") == null ? 1 : number(frequency.get("maxUseCount"));
        Document filter = new Document("userId", userId).append("offerRuleId", ruleId);
        // Node keys UserOfferState by (userId, offerRuleId) only; a multi-variant rule may have stored
        // another variantId on consume, so the snapshot variantId is deliberately not part of the filter.
        Document state = mongo.getCollection(Collections.USER_OFFER_STATES).findOneAndUpdate(filter,
                new Document("$inc", new Document("timesUsed", 1))
                        .append("$set", new Document("lastUsedAt", now).append("isActive", false)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (!unlimited && state != null && number(state.get("timesUsed")) >= maxUse) {
            mongo.getCollection(Collections.USER_OFFER_STATES).updateOne(new Document("_id", state.get("_id")),
                    new Document("$set", new Document("isExhausted", true)));
        }
    }

    private static Document doc(Object value) { return value instanceof Document document ? document : new Document(); }
    private static String text(Object value) { return value == null ? "" : value.toString(); }
    private static Object id(Object value) {
        if (value instanceof ObjectId) return value;
        String text = text(value);
        return ObjectId.isValid(text) ? new ObjectId(text) : value;
    }
    private static double number(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        try { return Double.parseDouble(text(value)); }
        catch (NumberFormatException invalid) { return 0; }
    }
}
