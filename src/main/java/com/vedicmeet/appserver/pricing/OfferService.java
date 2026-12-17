package com.vedicmeet.appserver.pricing;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Faithful port of Node UserService.getConsOfferDiscountForUser (utils/classes/user.js).
 * Computes the per-consultant offer discount shown to a user on the home banner.
 *
 * Node returns { status, discountPrice }. Behaviour preserved exactly:
 *   - no OFFERS coupon for the consultant  -> { false, charge }
 *   - LOYALUSERS coupon + >=2 completes in last 7 days -> discounted
 *   - NEWUSERS coupon + no prior complete  -> discounted
 *   - otherwise                            -> { true, charge } (unchanged price)
 *
 * NOTE: Node's ConsultantRequestFormModel and consultantRequestModel both point to the
 * same model (consultantformrequests), so both queries hit that one collection.
 */
@Service
public class OfferService {

    private final MongoTemplate mongo;

    public OfferService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public Map<String, Object> getConsOfferDiscountForUser(ObjectId userId, ObjectId consultantId,
                                                           Number consultantChargeCoinMin) {
        Map<String, Object> out = new LinkedHashMap<>();
        double discountPrice = consultantChargeCoinMin == null ? 0 : consultantChargeCoinMin.doubleValue();

        Document offersCoupon = mongo.getCollection(Collections.COUPONS).find(new Document("$and", Arrays.asList(
                new Document("couponType", "OFFERS"),
                new Document("status", true),
                new Document("consultantId", new Document("$in", Arrays.asList(consultantId)))))).first();

        if (offersCoupon == null) {
            out.put("status", false);
            out.put("discountPrice", numberLike(consultantChargeCoinMin));
            return out;
        }

        Document userOrderExist = mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS)
                .find(new Document("userId", userId).append("consultantId", consultantId)
                        .append("isConsultantCompleted", "complete")).first();

        // Read leniently, as JS does: a string or odd value must not fail the whole Home/profile call.
        Object rawUserType = offersCoupon.get("userType");
        String couponUserType = rawUserType == null ? null : String.valueOf(rawUserType);
        Number couponDiscount = numberOrNull(offersCoupon.get("couponDiscount"));

        if (userOrderExist != null && "LOYALUSERS".equals(couponUserType)) {
            Date sevenDaysAgo = new Date(System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000);
            long loyalCount = mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS).countDocuments(
                    new Document("userId", userId).append("consultantId", consultantId)
                            .append("isConsultantCompleted", "complete")
                            .append("createdAt", new Document("$gte", sevenDaysAgo)));
            if (loyalCount >= 2) {
                discountPrice = applyDiscount(consultantChargeCoinMin, couponDiscount);
            }
        } else if (userOrderExist == null && "NEWUSERS".equals(couponUserType)) {
            discountPrice = applyDiscount(consultantChargeCoinMin, couponDiscount);
        }
        // else: "logic for future" (no change), matching Node

        out.put("status", true);
        out.put("discountPrice", discountPrice);
        return out;
    }

    private double applyDiscount(Number charge, Number couponDiscount) {
        double c = charge == null ? 0 : charge.doubleValue();
        double d = couponDiscount == null ? 0 : couponDiscount.doubleValue();
        return c - (c * d) / 100;
    }

    /** JS numeric coercion: numbers as-is, numeric strings parsed, anything else null (treated as 0). */
    private static Number numberOrNull(Object value) {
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

    /** Preserve the original charge value/type when returning the no-offer case. */
    private Object numberLike(Number charge) {
        return charge;
    }
}
