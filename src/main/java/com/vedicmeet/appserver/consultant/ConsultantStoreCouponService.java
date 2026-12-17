package com.vedicmeet.appserver.consultant;

import com.mongodb.MongoWriteException;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Consultant gift coupon from current Node session.js, including the Mongoose defaults. */
@Service
public class ConsultantStoreCouponService {
    private static final Logger log = LoggerFactory.getLogger(ConsultantStoreCouponService.class);
    private final MongoTemplate mongo;
    private final ChatServerClient chat;
    private final Clock clock;
    private final ZoneId nodeZone;
    @Autowired
    public ConsultantStoreCouponService(MongoTemplate mongo, ChatServerClient chat,
            @Value("${vedicmeet.consultant-session.coupon-zone:UTC}") String nodeZone) {
        this(mongo, chat, Clock.systemUTC(), ZoneId.of(nodeZone));
    }
    ConsultantStoreCouponService(MongoTemplate mongo, ChatServerClient chat, Clock clock, ZoneId nodeZone) {
        this.mongo = mongo; this.chat = chat; this.clock = clock; this.nodeZone = nodeZone;
    }

    public Map<String, Object> generate(Document actor, Map<String, Object> body) {
        Map<String, Object> input = body == null ? Map.of() : body;
        String actorId = text(actor.get("_id"));
        String waitlistId = text(input.get("waitlistId"));
        Document waitlist = null;
        if (!waitlistId.isBlank()) {
            if (!ObjectId.isValid(waitlistId)) throw new IllegalArgumentException("Invalid waitlistId");
            waitlist = mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", new ObjectId(waitlistId))
                    .append("consultant_id", actorId)).first();
            if (waitlist == null) throw new IllegalArgumentException("Consultation record not found");
        }
        String userId = first(input.get("userId"), waitlist == null ? null : waitlist.get("user_id"));
        if (userId.isBlank()) throw new IllegalArgumentException("User ID is required");
        String threadId = first(input.get("threadId"), waitlist == null ? null : waitlist.get("threadId"), waitlistId);
        if (threadId.isBlank()) throw new IllegalArgumentException("Chat thread ID is required to share coupon");
        // Preserve valid mobile payloads, not the Node route's arbitrary-user/thread write hole.
        if (waitlist == null) {
            waitlist = mongo.getCollection(Collections.WAITLISTS).find(new Document("consultant_id", actorId)
                    .append("user_id", userId).append("threadId", threadId)).first();
        }
        if (waitlist == null || !userId.equals(text(waitlist.get("user_id")))
                || !threadId.equals(first(waitlist.get("threadId"), waitlist.get("_id")))) {
            throw new IllegalArgumentException("Coupon can only be shared in your consultation thread");
        }
        Document user = mongo.getCollection(Collections.USERS).find(new Document("_id", MongoIds.id(userId))).first();
        if (user == null || Boolean.TRUE.equals(user.get("isDeleted"))) throw new IllegalArgumentException("User account not found or unavailable");
        // Existing Node schema declares a UNIQUE code index. Do not silently assume it exists or
        // create a production index as a side effect of application startup.
        boolean unique = mongo.getCollection(Collections.ECOMMERCE_COUPONS).listIndexes().into(new java.util.ArrayList<>())
                .stream().anyMatch(index -> Boolean.TRUE.equals(index.get("unique"))
                        && !index.containsKey("partialFilterExpression")
                        && new Document("code", 1).equals(index.get("key")));
        if (!unique) throw new IllegalStateException("Store coupon unique code index must be verified before Java issuance");
        String consultantName = first(actor.get("accountName"), actor.get("name"), "VM").trim();
        String firstName = consultantName.split(" ", -1)[0];
        if (firstName.isEmpty()) firstName = "VM";
        String letters = firstName.replaceAll("[^a-zA-Z]", "");
        String prefix = (letters.length() >= 2 ? letters.substring(0, 2) : letters + "X").toUpperCase(java.util.Locale.ROOT);
        String date = DateTimeFormatter.ofPattern("ddMMyy").format(clock.instant().atZone(nodeZone));
        long existingCount = mongo.getCollection(Collections.ECOMMERCE_COUPONS).countDocuments();
        Document counterId = new Document("_id", "consultant-store-coupon");
        mongo.getCollection(Collections.JAVA_COUPON_COUNTERS).updateOne(counterId,
                new Document("$setOnInsert", new Document("next", existingCount)), new UpdateOptions().upsert(true));
        Document coupon = null;
        for (int collision = 0; collision < 100; collision++) {
            Document allocated = mongo.getCollection(Collections.JAVA_COUPON_COUNTERS).findOneAndUpdate(counterId,
                    new Document("$inc", new Document("next", 1)), new FindOneAndUpdateOptions().returnDocument(ReturnDocument.BEFORE));
            if (allocated == null || !(allocated.get("next") instanceof Number number)) throw new IllegalStateException("Coupon sequence allocation failed");
            String code = prefix + date + number.longValue();
            if (mongo.getCollection(Collections.ECOMMERCE_COUPONS).find(new Document("code", code)).first() != null) continue;
            Date now = Date.from(clock.instant());
            Document candidate = coupon(code, firstName, actorId, userId, now);
            try { mongo.getCollection(Collections.ECOMMERCE_COUPONS).insertOne(candidate); coupon = candidate; break; }
            catch (DuplicateKeyException duplicate) { /* allocate another number, never overwrite an existing coupon */ }
            catch (MongoWriteException failure) { if (failure.getError().getCode() != 11000) throw failure; }
        }
        if (coupon == null) throw new IllegalStateException("Coupon code allocation exhausted; retry safely");
        String code = coupon.getString("code");
        String message = "🎁 Special Gift from " + consultantName + "!\nHere is an exclusive 10% discount coupon for you on the Vedic Meet Store: *"
                + code + "*\n(Applicable on orders above ₹500, valid for 14 days)";
        Map<String, Object> from = new LinkedHashMap<>();
        from.put("id", actorId);
        if (actor.get("profileImage") != null) from.put("profileImage", actor.get("profileImage"));
        if (actor.get("accountName") != null || actor.get("name") != null) from.put("name", first(actor.get("accountName"), actor.get("name")));
        try {
            chat.sendMessageUsingRestApi(Map.of("message", Map.of("threadId", threadId, "from", from,
                    "content", message, "type", "message", "metadata", Map.of("type", "ecommerce_coupon",
                            "couponCode", code, "discountValue", 10, "minOrderAmount", 500))));
        } catch (RuntimeException sendFailure) {
            // Exact Node behavior: the coupon persists and the legacy success envelope remains.
            log.warn("Store coupon created; chat share failed ({})", sendFailure.getClass().getSimpleName());
        }
        return Map.of("coupon", coupon, "code", code);
    }
    static Document coupon(String code, String firstName, String actorId, String userId, Date now) {
        return new Document("_id", new ObjectId()).append("code", code).append("title", firstName)
                .append("description", "").append("scope", "PRODUCT").append("productIds", List.of()).append("categoryIds", List.of())
                .append("discountType", "PERCENTAGE").append("discountValue", 10).append("maxDiscountAmount", 0)
                .append("minOrderAmount", 500).append("usageLimit", 1).append("usedCount", 0)
                .append("consultantScope", "SPECIFIC_CONSULTANTS").append("consultantIds", List.of(new ObjectId(actorId)))
                .append("consultantShareType", "PERCENTAGE").append("consultantShareValue", 10).append("consultantShareOn", "TOTAL_PRICE")
                .append("minConsultationMinutes", 25).append("userScope", "SPECIFIC_USERS").append("userIds", List.of(new ObjectId(userId)))
                .append("startsAt", now).append("endsAt", new Date(now.getTime() + 14L * 24 * 60 * 60 * 1000))
                .append("status", true).append("isDeleted", false).append("createdAt", now).append("updatedAt", now).append("__v", 0);
    }
    private static String first(Object... values) { for (Object value : values) if (value != null && !text(value).isEmpty()) return text(value); return ""; }
    private static String text(Object value) { return value == null ? "" : value.toString(); }
}
