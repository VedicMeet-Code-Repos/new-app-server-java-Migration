package com.vedicmeet.appserver.offer;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.time.Clock;

/**
 * Faithful port of rest-apis/modules/offer/services/offer-engine.service.js (getEligibleOffers).
 *
 * POST /v1/offers/eligible is a POST-for-READ: it counts completed private calls for the user's phone,
 * computes the user's segments, and runs the OfferRule aggregation. No durable state is changed.
 *
 * FAITHFUL(node-quirk): the controller passes the whole validated body but the service only uses userId;
 * mode / consultantId / consultantStatus appear solely in commented-out match clauses in Node.
 */
@Service
public class OfferEngineService {

    private final MongoTemplate mongo;
    private final UserSegmentService userSegmentService;
    private final Clock clock;

    @Autowired
    public OfferEngineService(MongoTemplate mongo, UserSegmentService userSegmentService) {
        this(mongo,userSegmentService,Clock.systemDefaultZone());
    }
    public OfferEngineService(MongoTemplate mongo, UserSegmentService userSegmentService,Clock clock) {
        this.mongo = mongo;
        this.userSegmentService = userSegmentService;
        this.clock = clock;
    }

    public List<Document> getEligibleOffers(String userId) {
        Date now = Date.from(clock.instant());

        if(userId==null||!ObjectId.isValid(userId))throw new IllegalArgumentException(
                "input must be a 24 character hex string, 12 byte Uint8Array, or an integer");

        Document userObj = mongo.getCollection(Collections.USERS)
                .find(new Document("_id", new ObjectId(userId))).first();
        if (userObj == null) return List.of();
        Document stats=userSegmentService.getWaitlistConsultationStats(userObj,now);
        Object consultationCount=stats.get("consultationCount");
        List<String> userSegmentKeys = userSegmentService.getUserSegments(userId,userObj,stats);

        List<Document> offers = mongo.getCollection(Collections.OFFER_RULES)
                .aggregate(pipeline(now, consultationCount, userSegmentKeys, new ObjectId(userId)))
                .into(new ArrayList<>());
        return OfferTimeWindow.filterRules(offers, now);
    }

    // ── Pipeline (package-private for shape tests) ───────────────────────
    List<Document> pipeline(Date now, long consultationCount, List<String> userSegmentKeys, ObjectId userId) {
        return pipeline(now,(Object)consultationCount,userSegmentKeys,userId);
    }
    List<Document> pipeline(Date now, Object consultationCount, List<String> userSegmentKeys, ObjectId userId) {
        return List.of(
                new Document("$match", new Document("isActive", true)
                        .append("validity.startAt", new Document("$lte", now))
                        .append("validity.endAt", new Document("$gte", now))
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

                new Document("$lookup", new Document("from", "offer_variants")
                        .append("localField", "variants").append("foreignField", "_id").append("as", "variants")),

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
                        .append("pricePerMinute", pricePerMinuteSwitch())
                        .append("variants", List.of("$variants"))),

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
                        .append("consultants", 1).append("description", 1)
                        .append("applicableModes", 1).append("consultantStatus", 1)
                        .append("timeWindow", 1)));
    }

    // FAITHFUL: offer-engine.service.js $switch has only PER_MINUTE + FIXED branches (no PERCENT), default 999999.
    private static Document pricePerMinuteSwitch() {
        return new Document("$switch", new Document("branches", Arrays.asList(
                new Document("case", new Document("$eq", Arrays.asList("$variants.type", "PER_MINUTE")))
                        .append("then", "$variants.price"),
                new Document("case", new Document("$eq", Arrays.asList("$variants.type", "FIXED")))
                        .append("then", new Document("$cond", Arrays.asList(
                                new Document("$gt", Arrays.asList("$variants.duration", 0)),
                                new Document("$divide", Arrays.asList("$variants.price",
                                        new Document("$divide", Arrays.asList("$variants.duration", 60)))),
                                999999)))))
                .append("default", 999999));
    }

    private static Document ifNull(Object a, Object b) {
        return new Document("$ifNull", Arrays.asList(a, b));
    }

    private static Document doc(Object value) {
        return value instanceof Document document ? document : new Document();
    }
}
