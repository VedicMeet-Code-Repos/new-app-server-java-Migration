package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.discovery.WaitlistStatusService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Faithful port of the read routes on Node modules/user/cons.js:
 *   GET /cons/get-single      -> consultant aggregate (offers + consrating) + userConsRel + slots + waitlistStatus
 *   GET /cons/available-coupon -> device-token based coupon_master lookup
 *
 * Both return the RAW {success, data} envelope (NOT the standard {code,success,message,result});
 * that shaping + the {success:false, message:'Internal server error'} catch live in UserConsController.
 *
 * The POST /cons/consultant_list route is a second mount of the discovery consultantList method and is
 * wired directly in the controller to {@link com.vedicmeet.appserver.discovery.ConsultantListService}.
 * The GET /cons/consultant_leave_a_message route is a write+external-chat+FCM hybrid and is intentionally
 * NOT ported here — it belongs with the gated write routes.
 */
@Service
public class UserConsService {

    private final MongoTemplate mongo;
    private final AppConstants constants;
    private final WaitlistStatusService waitlistStatusService;

    public UserConsService(MongoTemplate mongo, AppConstants constants,
                           WaitlistStatusService waitlistStatusService) {
        this.mongo = mongo;
        this.constants = constants;
        this.waitlistStatusService = waitlistStatusService;
    }

    // ---------------------------------------------------------------- get-single

    /**
     * Port of cons.js GET /get-single. Builds the consultant aggregation ($match by _id + the two
     * $lookup stages + the offer/rating $addFields), then reads userConsRel, the active slot books,
     * derives profileImage, and attaches the waitlist status. Returns the raw `data` payload.
     *
     * FAITHFUL(node-quirk): Node does `result = result[0]` with no guard — a missing consultant yields
     * `undefined`, and the subsequent `result.profileImage` dereference throws, so the route returns
     * {success:false, message:'Internal server error'}. In Java the same null `result` throws NPE on the
     * profileImage read below and is caught identically by the controller.
     */
    public Map<String, Object> getSingle(String id, Document user) {
        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", new Document("_id", new ObjectId(id))));
        pipeline.addAll(parsePlain(GET_SINGLE_TAIL));
        Document result = mongo.getCollection(Collections.CONSULTANTS).aggregate(pipeline).first();

        // userConsRel.findOne({ userId: req.user._id, consId: id }, { isUserFollowed: 1 }).
        // user_cons_rel schema types both userId and consId as ObjectId (strict:true), so Mongoose casts
        // the string `id` query param to ObjectId — mirror that here.
        Document userConsRel = mongo.getCollection(Collections.USER_CONS_RELS)
                .find(new Document("userId", user.getObjectId("_id")).append("consId", new ObjectId(id)))
                .projection(new Document("isUserFollowed", 1))
                .first();

        List<Document> consultantSlotsBook = mongo.getCollection(Collections.CONSULTANT_SLOTS_BOOKS)
                .find(new Document("consultant_id", new ObjectId(id)).append("isActive", true))
                .into(new ArrayList<>());

        // profileImage: result.profileImage?.startsWith('https') ? result.profileImage : MEDIA_URL + result.profileImage.
        // (NPE here when result == null — faithful to the Node throw-into-catch above.)
        Object rawImageObj = result.get("profileImage");
        String rawImage = rawImageObj == null ? null : rawImageObj.toString();
        String profileImage;
        if (rawImage != null && rawImage.startsWith("https")) {
            profileImage = rawImage;
        } else {
            // FAITHFUL(node-quirk): when profileImage is absent Node concatenates the literal "undefined".
            profileImage = constants.mediaUrl + (rawImage == null ? "undefined" : rawImage);
        }

        // waitlistManger.getConsultantStatus(id) — the single-id form is the batch result for [id].
        Object waitlistStatus = waitlistStatusService.getConsultantStatusBatch(List.of(id)).get(id);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("consultant", result);
        data.put("profileImage", profileImage);
        data.put("userConsRel", userConsRel);
        data.put("consultantSlotsBook", consultantSlotsBook);
        data.put("waitlistStatus", waitlistStatus);
        return data;
    }

    // ------------------------------------------------------------ available-coupon

    /**
     * Port of cons.js GET /available-coupon. Counts the caller's completed consultations by the last
     * device uuid token; 0 -> CHAT_AUDIO_LIMITLESS, 1 -> 5COINSPERMIN_99AUDIOENDLESS, else null. The
     * coupon is read from models.coupon (the 'coupon_master' model -> coupon_masters collection).
     * Returns the raw `data` payload { coupon }.
     */
    public Map<String, Object> availableCoupon(Document user) {
        // deviceUsedToken = user?.device?.uuid?.[user.device.uuid.length - 1].
        boolean hasUuid = false;
        String deviceUsedToken = null;
        Object deviceObj = user.get("device");
        if (deviceObj instanceof Document) {
            Object uuidObj = ((Document) deviceObj).get("uuid");
            if (uuidObj instanceof List && !((List<?>) uuidObj).isEmpty()) {
                hasUuid = true;
                List<?> uuid = (List<?>) uuidObj;
                Object last = uuid.get(uuid.size() - 1);
                deviceUsedToken = last == null ? null : last.toString();
            }
        }

        // FAITHFUL(node-quirk): when device.uuid is absent the token is `undefined`; Mongoose drops
        // undefined filter keys, so the count degenerates to { status:'completed' }. When the last uuid
        // element is explicitly null the key is kept as null. Both are reproduced here.
        Document filter = new Document("status", "completed");
        if (hasUuid) {
            filter.append("deviceUsedToken", deviceUsedToken);
        }
        long completedConsultancy = mongo.getCollection(Collections.WAITLISTS).countDocuments(filter);

        Document coupon = null;
        if (completedConsultancy == 0) {
            coupon = mongo.getCollection(Collections.COUPON_MASTERS)
                    .find(new Document("isActive", true).append("code", "CHAT_AUDIO_LIMITLESS")).first();
        } else if (completedConsultancy == 1) {
            coupon = mongo.getCollection(Collections.COUPON_MASTERS)
                    .find(new Document("isActive", true).append("code", "5COINSPERMIN_99AUDIOENDLESS")).first();
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("coupon", coupon);
        return data;
    }

    // ----------------------------------------------------------------- helpers

    private List<Document> parsePlain(String json) {
        return Document.parse("{\"p\":" + json + "}").getList("p", Document.class);
    }

    /**
     * The $lookup (offers + consrating) and $addFields (offer/rating) stages of the get-single
     * aggregation, verbatim from cons.js. The `from` collection names ("coupons", "consrating") are
     * kept as Node literals, matching the existing parsed-pipeline convention in ConsultantListService.
     */
    private static final String GET_SINGLE_TAIL = """
            [
              { "$lookup": {
                  "from": "coupons",
                  "let": { "consultantId": "$_id" },
                  "pipeline": [
                    { "$match": { "$expr": { "$and": [
                      { "$in": ["$$consultantId", "$consultantId"] },
                      { "$eq": ["$status", true] },
                      { "$eq": ["$couponType", "OFFERS"] }
                    ] } } },
                    { "$project": { "userType": 1, "couponDiscount": 1 } }
                  ],
                  "as": "offers"
              } },
              { "$lookup": {
                  "from": "consrating",
                  "localField": "_id",
                  "foreignField": "consultantId",
                  "as": "consRating"
              } },
              { "$addFields": {
                  "offer": { "$cond": {
                    "if": { "$gt": [ { "$size": "$offers" }, 0 ] },
                    "then": { "$map": {
                      "input": "$offers",
                      "as": "offer",
                      "in": { "userType": "$$offer.userType", "couponDiscount": "$$offer.couponDiscount" }
                    } },
                    "else": null
                  } },
                  "rating": { "$cond": {
                    "if": { "$eq": [ { "$size": "$consRating" }, 0 ] },
                    "then": 0,
                    "else": { "$avg": "$consRating.average" }
                  } }
              } }
            ]
            """;
}
