package com.vedicmeet.appserver.content;

import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Faithful port of Node ExploreService.listExplore (utils/classes/explore.js),
 * served by GET /v1/explore (authed: user OR consultant).
 *
 * The heavy, static pipeline stages (consultant/comments lookups, media URL rewrite,
 * final projection) are the EXACT Mongo JSON from Node, parsed via Document.parse with
 * only the media base URL templated in. The caller-specific stages (the $match filter
 * and the isLiked/isBookmark checks, which embed user._id as an ObjectId) are built
 * programmatically. This maximizes fidelity while keeping the dynamic parts correct.
 *
 * Same cache rule as Node: cache only when there is no search, 5-minute TTL, keyed by
 * user id. Same { list, total } result via a $facet.
 */
@Service
public class ExploreService {

    private static final long CACHE_TTL_SECONDS = 5 * 60; // 5 minutes, as in Node

    private final MongoTemplate mongo;
    private final CacheService cache;
    private final AppConstants constants;

    public ExploreService(MongoTemplate mongo, CacheService cache, AppConstants constants) {
        this.mongo = mongo;
        this.cache = cache;
        this.constants = constants;
    }

    // ---- Write (utils/classes/explore.js action L1630). ----

    /**
     * action(input, user) — the explore engagement multiplexer. Each branch is an idempotent
     * toggle (find-then-$push-or-$pull) except comments/reply which always append. No idempotency
     * guard exists in Node beyond the find-first check; none added.
     *
     * Node quirks preserved:
     *   - actionType "notRecommand" writes the misspelled DB field "notRecommed".
     *
     * Documents are written the way Mongoose would save them, because Node reads the same
     * collections: "comments" goes through commentModel.create (schema fields only, ids cast,
     * defaults and timestamps filled), and pushed likes/replies get their subdocument _id (and a
     * date for likes). A comment saved without likes[] breaks the comment list for that post on
     * both servers ($in needs an array).
     */
    public void action(Map<String, Object> input, Document user) {
        ObjectId userId = user.getObjectId("_id");
        ObjectId exploreId = new ObjectId(str(input.get("exploreId")));

        Document exploreExist = mongo.getCollection(Collections.EXPLORES)
                .find(new Document("_id", exploreId)).first();
        if (exploreExist == null) throw new RuntimeException("EXPLORE_NOT_EXIST");

        String actionType = str(input.get("actionType"));
        switch (actionType == null ? "" : actionType) {
            case "like": {
                Document liked = col(Collections.EXPLORES)
                        .find(new Document("_id", exploreId).append("likes.userId", userId)).first();
                if (liked != null) {
                    col(Collections.EXPLORES).updateOne(
                            new Document("_id", exploreId).append("likes.userId", userId),
                            new Document("$pull", new Document("likes", new Document("userId", userId))));
                } else {
                    col(Collections.EXPLORES).updateOne(new Document("_id", exploreId),
                            new Document("$push", new Document("likes", new Document("_id", new ObjectId())
                                    .append("userId", userId).append("date", new Date()))));
                }
                break;
            }
            case "notIntrest":
                toggleMembership(Collections.EXPLORES, exploreId, "notIntrest", userId);
                break;
            case "notRecommand": // Node field is the misspelled "notRecommed"
                toggleMembership(Collections.EXPLORES, exploreId, "notRecommed", userId);
                break;
            case "report":
                // FAITHFUL(node-bug): replacing a report is two separate writes in Node.
                col(Collections.EXPLORES).updateOne(new Document("_id", exploreId),
                        new Document("$pull", new Document("reports", new Document("userId", userId))));
                col(Collections.EXPLORES).updateOne(new Document("_id", exploreId),
                        new Document("$push", new Document("reports", new Document("userId", userId)
                                .append("reason", reportReason(input.get("reason"))).append("reportedAt", new Date())))
                                .append("$addToSet", new Document("notRecommed", userId)));
                cache.invalidate("explore:list:" + userId.toHexString() + ":*");
                break;
            case "block":
            case "blockConsultant": {
                // Node 554e0d9: hide every post of the owning consultant from this user (or just this
                // post when it has no consultant). $addToSet, so a repeated block is a no-op.
                Object consultantId = exploreExist.get("consultantId");
                if (consultantId != null) {
                    col(Collections.EXPLORES).updateMany(new Document("consultantId", consultantId),
                            new Document("$addToSet", new Document("notRecommed", userId)));
                } else {
                    col(Collections.EXPLORES).findOneAndUpdate(new Document("_id", exploreId),
                            new Document("$addToSet", new Document("notRecommed", userId)));
                }
                cache.invalidate("explore:list:" + userId.toHexString() + ":*");
                break;
            }
            case "bookmark":
                toggleMembership(Collections.EXPLORES, exploreId, "bookmark", userId);
                break;
            case "comments": {
                col(Collections.COMMENTS).insertOne(newComment(input, userId, new Date()));
                break;
            }
            case "reply": {
                Document reply = new Document("_id", new ObjectId())
                        .append("userId", userId)
                        .append("innerComment", input.get("innerComment"))
                        .append("innerCommentTime", new Date());
                col(Collections.COMMENTS).updateOne(
                        new Document("_id", new ObjectId(str(input.get("commentId")))),
                        new Document("$push", new Document("reply", reply)));
                break;
            }
            case "commentLike": {
                ObjectId commentId = new ObjectId(str(input.get("commentId")));
                Document liked = col(Collections.COMMENTS)
                        .find(new Document("_id", commentId).append("likes", new Document("$in", Arrays.asList(userId)))).first();
                if (liked != null) {
                    col(Collections.COMMENTS).updateOne(new Document("_id", commentId),
                            new Document("$pull", new Document("likes", userId)));
                } else {
                    col(Collections.COMMENTS).updateOne(new Document("_id", commentId),
                            new Document("$push", new Document("likes", userId)));
                }
                break;
            }
            default:
                break;
        }
    }

    /**
     * commentModel.create(input) with input.userId = user._id: Mongoose keeps schema fields only
     * (drops actionType, device_info, ...), casts the ids, and fills comment "", type "0",
     * reply [], likes [], status true, createdAt/updatedAt and __v.
     */
    static Document newComment(Map<String, Object> input, ObjectId userId, Date now) {
        Document doc = new Document("_id", new ObjectId());
        for (String ref : Arrays.asList("exploreId", "broadcastId", "giftId")) {
            Object value = input.get(ref);
            if (value != null) doc.append(ref, value instanceof ObjectId ? value : new ObjectId(String.valueOf(value)));
        }
        doc.append("userId", userId);
        Object comment = input.get("comment");
        doc.append("comment", comment == null ? "" : String.valueOf(comment));
        Object type = input.get("type");
        doc.append("type", type == null ? "0" : String.valueOf(type));
        doc.append("reply", new ArrayList<>());
        doc.append("likes", new ArrayList<>());
        Object status = input.get("status");
        doc.append("status", status instanceof Boolean ? status : Boolean.TRUE);
        doc.append("createdAt", now).append("updatedAt", now).append("__v", 0);
        return doc;
    }

    /** reports.reason no longer has an enum in Node 554e0d9; the schema default is "Other". */
    static String reportReason(Object reason) {
        return reason == null ? "Other" : String.valueOf(reason);
    }

    /** Node pattern for scalar-array membership fields (notIntrest / notRecommed / bookmark). */
    private void toggleMembership(String collection, ObjectId exploreId, String field, ObjectId userId) {
        Document present = col(collection)
                .find(new Document("_id", exploreId).append(field, new Document("$in", Arrays.asList(userId)))).first();
        if (present != null) {
            col(collection).updateOne(
                    new Document("_id", exploreId).append(field, new Document("$in", Arrays.asList(userId))),
                    new Document("$pull", new Document(field, userId)));
        } else {
            col(collection).updateOne(
                    new Document("_id", exploreId).append(field, new Document("$nin", Arrays.asList(userId))),
                    new Document("$push", new Document(field, userId)));
        }
    }

    private com.mongodb.client.MongoCollection<Document> col(String name) {
        return mongo.getCollection(name);
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /** Backwards-compatible entry point: no refresh, no following filter. */
    public Map<String, Object> listExplore(ObjectId userId, Integer pageParam, Integer limitParam,
                                           String search, String exploreId) {
        return listExplore(userId, pageParam, limitParam, search, exploreId, null, null);
    }

    /** Node accepts the string "true" or boolean true for the refresh / following query flags. */
    static boolean flag(String value) {
        return "true".equals(value);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listExplore(ObjectId userId, Integer pageParam, Integer limitParam,
                                           String search, String exploreId, String refreshParam,
                                           String followingParam) {
        int page = pageParam == null ? 1 : pageParam;
        int limit = limitParam == null ? 10 : limitParam;
        int skipIndex = (page - 1) * limit;
        String searchStr = search == null ? "" : search;
        boolean isRefresh = flag(refreshParam);
        boolean isFollowing = flag(followingParam);
        String userHex = userId.toHexString();

        // refresh wipes this user's cached lists so old cached reels are not served again
        if (isRefresh) {
            cache.invalidate("explore:list:" + userHex + ":*");
        }

        // The user's followed consultants (<= 20), returned to the app and used by the following tab.
        List<Document> followedConsultants = new ArrayList<>();
        List<ObjectId> followedConsIds = new ArrayList<>();
        try {
            followedConsultants = mongo.getCollection(Collections.FOLLOWS)
                    .aggregate(followedConsultantsPipeline(userId)).into(new ArrayList<>());
            for (Document f : followedConsultants) {
                Object id = f.get("_id");
                if (id instanceof ObjectId oid) followedConsIds.add(oid);
            }
        } catch (RuntimeException e) {
            // Node logs and carries on with no followed consultants
            followedConsultants = new ArrayList<>();
            followedConsIds = new ArrayList<>();
        }

        if (isFollowing && followedConsIds.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("list", new ArrayList<>());
            empty.put("total", 0);
            empty.put("followedConsultants", new ArrayList<>());
            return empty;
        }

        Set<String> followedSet = new HashSet<>();
        for (ObjectId id : followedConsIds) followedSet.add(id.toHexString());

        String keyBase = "explore:list:" + userHex + ":" + (isFollowing ? "following:" : "") + page + ":" + limit;
        // never read the cache when searching or refreshing
        String cacheKey = (!searchStr.isEmpty() || isRefresh) ? null : keyBase;
        if (cacheKey != null) {
            Map<String, Object> cached = cache.get(cacheKey, Map.class);
            if (cached != null) {
                enrichItems(cached.get("list"), followedSet);
                Map<String, Object> hit = new LinkedHashMap<>(cached);
                hit.put("followedConsultants", followedConsultants);
                return hit;
            }
        }

        // --- $match params (dynamic: embeds user._id) ---
        Document params = new Document("status", true)
                .append("notIntrest", new Document("$nin", Arrays.asList(userId)))
                .append("notRecommed", new Document("$nin", Arrays.asList(userId)))
                .append("reports.userId", new Document("$ne", userId));
        if (isFollowing) {
            params.append("consultantId", new Document("$in", followedConsIds));
        }
        if (exploreId != null && !exploreId.isEmpty()) {
            params.append("_id", new ObjectId(exploreId));
        }
        if (!searchStr.isEmpty()) {
            String s = searchStr.trim();
            params.append("$or", Arrays.asList(
                    new Document("title", new Document("$regex", ".*" + s + ".*").append("$options", "i")),
                    new Document("hastag", new Document("$regex", ".*" + s + ".*").append("$options", "i"))));
        }

        // Node 554e0d9: the page is cut inside $facet in random order ($rand), then enriched.
        List<Document> listStages = new ArrayList<>();
        listStages.add(new Document("$addFields", new Document("rand", new Document("$rand", new Document()))));
        listStages.add(new Document("$sort", new Document("rand", 1)));
        listStages.add(new Document("$skip", skipIndex));
        listStages.add(new Document("$limit", limit));
        listStages.add(parse(LOOKUP_CONSULTANTS));
        listStages.add(parse(ADDFIELDS_CONSULTANT));
        listStages.add(parse(PROJECT_DROP_JOIN));
        listStages.add(parse(LOOKUP_COMMENTS));
        listStages.add(isInAddField("isLiked", userId, "$likes.userId"));
        listStages.add(isInAddField("isBookmark", userId, "$bookmark"));
        listStages.add(parse(ADDFIELDS_MEDIA));
        listStages.add(parse(FINAL_PROJECT));

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", params));
        pipeline.add(new Document("$facet", new Document()
                .append("count", Arrays.asList(new Document("$count", "total")))
                .append("list", listStages)));

        List<Document> facetResult = mongo.getCollection(Collections.EXPLORES)
                .aggregate(pipeline).into(new ArrayList<>());

        List<Document> list = new ArrayList<>();
        long total = 0;
        if (!facetResult.isEmpty()) {
            Document facet = facetResult.get(0);
            List<Document> l = (List<Document>) facet.get("list");
            if (l != null) list = l;
            List<Document> count = (List<Document>) facet.get("count");
            if (count != null && !count.isEmpty()) {
                Number t = count.get(0).get("total", Number.class);
                total = t == null ? 0 : t.longValue();
            }
        }
        enrichItems(list, followedSet);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total);
        result.put("followedConsultants", followedConsultants);

        // refresh still stores its fresh result (Node only skips the read); a search is never stored
        if (searchStr.isEmpty()) {
            cache.set(keyBase, result, CACHE_TTL_SECONDS);
        }
        return result;
    }

    /** Node enrichItems: item.isFollowed and item.consultant.isFollowed from the followed-consultant set. */
    @SuppressWarnings("unchecked")
    static void enrichItems(Object items, Set<String> followedSet) {
        if (!(items instanceof List<?> list)) return;
        for (Object o : list) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> item = (Map<String, Object>) o;
            Object consultant = item.get("consultant");
            String cId = idText(item.get("consultantId"));
            if (cId == null && consultant instanceof Map<?, ?> cm) cId = idText(cm.get("_id"));
            boolean isFollowed = cId != null && followedSet.contains(cId);
            if (consultant instanceof Map) {
                ((Map<String, Object>) consultant).put("isFollowed", isFollowed);
            }
            item.put("isFollowed", isFollowed);
        }
    }

    private static String idText(Object id) {
        if (id == null) return null;
        if (id instanceof ObjectId oid) return oid.toHexString();
        if (id instanceof Map<?, ?> m && m.get("$oid") != null) return String.valueOf(m.get("$oid"));
        return String.valueOf(id);
    }

    /** Node: followed consultants of the user, newest follow first, capped at 20. */
    List<Document> followedConsultantsPipeline(ObjectId userId) {
        return Arrays.asList(
                new Document("$match", new Document("userId", userId).append("status", true)),
                new Document("$sort", new Document("updatedAt", -1)),
                new Document("$limit", 20),
                new Document("$lookup", new Document("from", "consultants").append("localField", "consultantId")
                        .append("foreignField", "_id").append("as", "consultant")),
                new Document("$unwind", "$consultant"),
                parse(FOLLOWED_PROJECT));
    }

    /**
     * addView(input, user) — Node explore.js: add 1 view to a reel with an atomic $inc (never an
     * overwrite) so views from many users at the same moment are all counted. Then the caller's
     * cached lists are cleared; a cache failure does not fail the saved view.
     */
    public Map<String, Object> addView(String exploreId, ObjectId userId) {
        if (exploreId == null || !ObjectId.isValid(exploreId)) throw new RuntimeException("EXPLORE_NOT_EXIST");
        Document updated = col(Collections.EXPLORES).findOneAndUpdate(
                new Document("_id", new ObjectId(exploreId)),
                new Document("$inc", new Document("views", 1)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER)
                        .projection(new Document("views", 1)));
        if (updated == null) throw new RuntimeException("EXPLORE_NOT_EXIST");
        if (userId != null) {
            try {
                cache.invalidate("explore:list:" + userId.toHexString() + ":*");
            } catch (RuntimeException ignored) {
                // the view is already saved
            }
        }
        Number views = updated.get("views", Number.class);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("exploreId", updated.getObjectId("_id").toHexString());
        result.put("views", views == null ? 0 : views.longValue());
        return result;
    }

    // -------------------------------------------------------------------------
    // Reads: GET /comments, /bookmark_list, /counts
    // Faithful ports of ExploreService.getLikesAndComments / bookmarkList /
    // getCommentAndLikesCount (utils/classes/explore.js). All three return the Node
    // plain result object inside the standard {code,success,message,result} envelope.
    // -------------------------------------------------------------------------

    /**
     * getLikesAndComments(input, user) — explore.js L672.
     * type=LIKE aggregates on explores (paginated); type=COMMENT (default) aggregates on comments
     * (NOT paginated — Node's COMMENT list has no $skip/$limit). Any other type returns {} (Node default).
     *
     * FAITHFUL(node-quirks):
     *   - LIKE list projects a field named `data` ("$likes.date") but then {@code $sort:{date:-1}}
     *     sorts by the non-existent `date` — kept verbatim.
     *   - profileImage uses the simple concat ({@code $cond[$eq "",  "", $concat[MEDIA_URL,$image]]}),
     *     NOT the http-prefix-guarded variant used elsewhere.
     *   - COMMENT isLiked = {@code $in:[ObjectId(user._id), "$likes"]}.
     *   - validation findOne({_id: input.exploreId}) relies on Mongoose casting the string id to
     *     ObjectId; the native driver needs the explicit {@code new ObjectId(exploreId)}.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getLikesAndComments(String exploreId, String page, String limit,
                                                   String type, ObjectId userId) {
        int pageNum = (page == null || page.isEmpty()) ? 1 : Integer.parseInt(page);
        int limitNum = (limit == null || limit.isEmpty()) ? 10 : Integer.parseInt(limit);
        int skipIndex = (pageNum - 1) * limitNum;

        Document exploreExist = col(Collections.EXPLORES)
                .find(new Document("_id", new ObjectId(exploreId))).first();
        if (exploreExist == null) throw new RuntimeException("EXPLORE_NOT_EXIST");

        Document params = new Document("_id", new ObjectId(exploreId));
        Map<String, Object> responseData = new LinkedHashMap<>();
        String t = (type == null) ? "COMMENT" : type;

        if ("LIKE".equals(t)) {
            List<Document> pipeline = new ArrayList<>();
            pipeline.add(new Document("$match", params));
            pipeline.add(new Document("$project", new Document("likes", 1).append("_id", 0)));
            pipeline.add(parseStage(LIKE_FACET_JSON, skipIndex, limitNum, null));
            List<Document> res = col(Collections.EXPLORES).aggregate(pipeline).into(new ArrayList<>());

            List<Document> list = new ArrayList<>();
            List<Document> total = new ArrayList<>();
            if (!res.isEmpty()) {
                Document f = res.get(0);
                if (f.get("list") != null) list = (List<Document>) f.get("list");
                if (f.get("total") != null) total = (List<Document>) f.get("total");
            }
            responseData.put("total", 0);
            responseData.put("list", list);
            if (total != null && !total.isEmpty()) {
                responseData.put("total", total.get(0).get("totalLikes"));
            }
        } else if ("COMMENT".equals(t)) {
            List<Document> pipeline = new ArrayList<>();
            pipeline.add(new Document("$match", new Document("exploreId", new ObjectId(exploreId))));
            pipeline.add(parseStage(COMMENT_FACET_JSON, skipIndex, limitNum, userId.toHexString()));
            List<Document> res = col(Collections.COMMENTS).aggregate(pipeline).into(new ArrayList<>());

            List<Document> list = new ArrayList<>();
            List<Document> total = new ArrayList<>();
            if (!res.isEmpty()) {
                Document f = res.get(0);
                if (f.get("list") != null) list = (List<Document>) f.get("list");
                if (f.get("total") != null) total = (List<Document>) f.get("total");
            }
            responseData.put("total", 0);
            responseData.put("list", list);
            if (total != null && !total.isEmpty()) {
                responseData.put("total", total.get(0).get("total"));
            }
        }
        // default: Node returns the empty responseData object unchanged.
        return responseData;
    }

    /**
     * bookmarkList(input, user) — explore.js L1838. Lists the caller's bookmarked explores filtered
     * by media.type, optionally searched by title/hastag. Returns { list, total }.
     *
     * FAITHFUL(node-quirks):
     *   - params {@code bookmark:{$in:[user._id]}} and {@code "media.type": input.mediaType}.
     *   - the search $or targets `title` and the misspelled `hastag` field.
     *   - the $project both keeps {@code media:1} AND {@code "media.videoId":1} (a Mongo path
     *     collision) — preserved verbatim so Java errors iff Node errors.
     *   - media url rewrite is the simple {@code $cond[$eq "",  "", $concat[MEDIA_URL,url]]}.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> bookmarkList(ObjectId userId, String page, String limit,
                                            String search, String mediaType) {
        int pageNum = (page == null || page.isEmpty()) ? 1 : Integer.parseInt(page);
        int limitNum = (limit == null || limit.isEmpty()) ? 10 : Integer.parseInt(limit);
        int skipIndex = (pageNum - 1) * limitNum;
        String searchStr = (search == null) ? "" : search;

        Document params = new Document("status", true)
                .append("bookmark", new Document("$in", Arrays.asList(userId)))
                .append("media.type", mediaType);
        if (!searchStr.isEmpty()) {
            String s = searchStr.trim();
            params.append("$or", Arrays.asList(
                    new Document("title", new Document("$regex", ".*" + s + ".*").append("$options", "i")),
                    new Document("hastag", new Document("$regex", ".*" + s + ".*").append("$options", "i"))));
        }

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", params));
        pipeline.add(parseStage(BOOKMARK_ADDFIELDS_JSON, skipIndex, limitNum, null));
        pipeline.add(parseStage(BOOKMARK_PROJECT_JSON, skipIndex, limitNum, null));
        pipeline.add(parseStage(BOOKMARK_FACET_JSON, skipIndex, limitNum, null));

        List<Document> res = col(Collections.EXPLORES).aggregate(pipeline).into(new ArrayList<>());

        List<Document> list = new ArrayList<>();
        List<Document> count = new ArrayList<>();
        if (!res.isEmpty()) {
            Document f = res.get(0);
            if (f.get("list") != null) list = (List<Document>) f.get("list");
            if (f.get("count") != null) count = (List<Document>) f.get("count");
        }
        long total = 0;
        if (count != null && !count.isEmpty()) {
            Number tn = count.get(0).get("total", Number.class);
            total = tn == null ? 0 : tn.longValue();
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total);
        return result;
    }

    /**
     * getCommentAndLikesCount(input, user) — explore.js L1950. Returns { likesCounts, commentsCounts }.
     * Node reads likes from the explore doc ({@code likes?.length : 0}) and countDocuments on comments.
     * Both id lookups rely on Mongoose casting the string id → ObjectId (explicit here).
     */
    public Map<String, Object> getCommentAndLikesCount(String exploreId) {
        Document exploreExist = col(Collections.EXPLORES)
                .find(new Document("_id", new ObjectId(exploreId))).first();
        if (exploreExist == null) throw new RuntimeException("EXPLORE_NOT_EXIST");

        Object likesObj = exploreExist.get("likes");
        int likesCounts = (likesObj instanceof List) ? ((List<?>) likesObj).size() : 0;
        long commentsCounts = col(Collections.COMMENTS)
                .countDocuments(new Document("exploreId", new ObjectId(exploreId)));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("likesCounts", likesCounts);
        result.put("commentsCounts", commentsCounts);
        return result;
    }

    /** parse() variant that also templates in $skip / $limit (ints) and an optional user ObjectId hex. */
    private Document parseStage(String json, int skip, int limit, String userOidHex) {
        String s = json.replace("__MEDIA_URL__", constants.mediaUrl)
                .replace("__SKIP__", Integer.toString(skip))
                .replace("__LIMIT__", Integer.toString(limit));
        if (userOidHex != null) s = s.replace("__USER_OID__", userOidHex);
        return Document.parse(s);
    }

    /** { $addFields: { <field>: { $cond: { if: { $in: [userId, <arrayPath>] }, then:true, else:false } } } } */
    private Document isInAddField(String field, ObjectId userId, String arrayPath) {
        return new Document("$addFields", new Document(field, new Document("$cond",
                new Document("if", new Document("$in", Arrays.asList(userId, arrayPath)))
                        .append("then", true)
                        .append("else", false))));
    }

    private Document parse(String json) {
        return Document.parse(json.replace("__MEDIA_URL__", constants.mediaUrl));
    }

    // ----- static pipeline stages, verbatim Mongo JSON from Node (media URL templated) -----

    private static final String LOOKUP_CONSULTANTS = """
        { "$lookup": { "from": "consultants", "localField": "consultantId",
          "foreignField": "_id", "as": "_consultantJoin" } }
        """;

    private static final String ADDFIELDS_CONSULTANT = """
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
        ] } } }
        """;

    private static final String PROJECT_DROP_JOIN = """
        { "$project": { "_consultantJoin": 0 } }
        """;

    // Node 554e0d9 only counts the comments of the page (the comment list is no longer returned here).
    private static final String LOOKUP_COMMENTS = """
        { "$lookup": { "from": "comments", "let": { "exploreId": "$_id" },
          "pipeline": [
            { "$match": { "$expr": { "$eq": ["$exploreId", "$exploreId"] } } },
            { "$count": "count" }
          ], "as": "_commentsCount" } }
        """;

    private static final String FOLLOWED_PROJECT = """
        { "$project": {
          "_id": "$consultant._id",
          "name": { "$ifNull": ["$consultant.userName", "$consultant.name"] },
          "accountName": "$consultant.accountName",
          "profileImage": { "$cond": [
            { "$eq": [ { "$ifNull": ["$consultant.profileImage", ""] }, "" ] }, "",
            { "$cond": [
              { "$or": [
                { "$eq": [ { "$substrCP": [ { "$toString": "$consultant.profileImage" }, 0, 7 ] }, "http://" ] },
                { "$eq": [ { "$substrCP": [ { "$toString": "$consultant.profileImage" }, 0, 8 ] }, "https://" ] }
              ] },
              "$consultant.profileImage",
              { "$concat": ["__MEDIA_URL__", "$consultant.profileImage"] }
            ] }
          ] } } }
        """;

    private static final String ADDFIELDS_MEDIA = """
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
        } } } }
        """;

    private static final String FINAL_PROJECT = """
        { "$project": {
          "title": 1, "hastag": 1, "description": 1, "consultantId": 1, "consultant": 1,
          "exploreImage": { "$cond": [ { "$eq": ["$exploreImage", ""] }, "", { "$concat": ["__MEDIA_URL__", "$exploreImage"] } ] },
          "media": 1, "createdAt": 1, "isLiked": 1, "isBookmark": 1,
          "videoThumbnail": { "$cond": [ { "$eq": ["$videoThumbnail", ""] }, "", { "$concat": ["__MEDIA_URL__", "$videoThumbnail"] } ] },
          "totalLikes": { "$size": "$likes" },
          "totalComments": { "$ifNull": [ { "$arrayElemAt": ["$_commentsCount.count", 0] }, 0 ] },
          "views": { "$ifNull": ["$views", 0] }
        } }
        """;

    // ----- Read pipelines (getLikesAndComments / bookmarkList), verbatim Node Mongo JSON -----

    // LIKE branch $facet. __SKIP__/__LIMIT__ templated as ints. The list projects `data` but sorts by
    // `date` (Node bug) — preserved. profileImage uses the simple ""-guarded concat.
    private static final String LIKE_FACET_JSON = """
        { "$facet": {
          "total": [
            { "$addFields": { "totalLikes": { "$size": "$likes" } } },
            { "$project": { "totalLikes": 1 } }
          ],
          "list": [
            { "$unwind": "$likes" },
            { "$lookup": { "from": "users", "let": { "userId": "$likes.userId" },
              "pipeline": [
                { "$match": { "$expr": { "$eq": ["$$userId", "$_id"] } } },
                { "$project": { "name": 1, "email": 1,
                  "profileImage": { "$cond": [ { "$eq": ["$image", ""] }, "", { "$concat": ["__MEDIA_URL__", "$image"] } ] } } }
              ], "as": "userDetails" } },
            { "$unwind": "$userDetails" },
            { "$project": { "userDetails": 1, "data": "$likes.date" } },
            { "$sort": { "date": -1 } },
            { "$skip": __SKIP__ },
            { "$limit": __LIMIT__ }
          ]
        } }
        """;

    // COMMENT branch $facet (NOT paginated — Node has no $skip/$limit here). __USER_OID__ becomes the
    // caller's ObjectId for the isLiked $in check.
    private static final String COMMENT_FACET_JSON = """
        { "$facet": {
          "total": [ { "$count": "total" } ],
          "list": [
            { "$lookup": { "from": "users", "let": { "userId": "$userId" },
              "pipeline": [
                { "$match": { "$expr": { "$eq": ["$$userId", "$_id"] } } },
                { "$project": { "name": 1, "email": 1,
                  "profileImage": { "$cond": [ { "$eq": ["$image", ""] }, "", { "$concat": ["__MEDIA_URL__", "$image"] } ] } } }
              ], "as": "userDetails" } },
            { "$unwind": "$userDetails" },
            { "$addFields": { "isLiked": { "$cond": { "if": { "$in": [ { "$oid": "__USER_OID__" }, "$likes" ] }, "then": true, "else": false } } } },
            { "$project": { "userDetails": 1, "createdAt": 1, "comment": 1, "status": 1, "reply": 1, "isLiked": 1 } }
          ]
        } }
        """;

    private static final String BOOKMARK_ADDFIELDS_JSON = """
        { "$addFields": { "media": { "$cond": [ { "$isArray": "$media" },
          { "$map": { "input": "$media", "as": "mediaItem", "in": { "$mergeObjects": [ "$$mediaItem",
            { "url": { "$cond": [ { "$eq": ["$$mediaItem.url", ""] }, "", { "$concat": ["__MEDIA_URL__", "$$mediaItem.url"] } ] } } ] } } },
          "$media" ] } } }
        """;

    // FAITHFUL: keeps both media:1 and "media.videoId":1 (a Mongo path collision) exactly as Node.
    private static final String BOOKMARK_PROJECT_JSON = """
        { "$project": { "title": 1, "description": 1, "media": 1, "createdAt": 1, "isLiked": 1, "isBookmark": 1,
          "media.videoId": 1,
          "videoThumbnail": { "$cond": [ { "$eq": ["$videoThumbnail", ""] }, "", { "$concat": ["__MEDIA_URL__", "$videoThumbnail"] } ] } } }
        """;

    private static final String BOOKMARK_FACET_JSON = """
        { "$facet": {
          "list": [ { "$sort": { "createdAt": -1 } }, { "$skip": __SKIP__ }, { "$limit": __LIMIT__ } ],
          "count": [ { "$count": "total" } ]
        } }
        """;
}
