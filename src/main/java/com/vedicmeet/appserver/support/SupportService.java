package com.vedicmeet.appserver.support;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Faithful port of:
 *  - Node SupportService.listSupportMaster (utils/classes/support.js) -> GET /v1/support
 *  - the /v1/support/i18n handler (modules/support.js), backed by the Mongo language catalogue.
 */
@Service
public class SupportService {

    private static final String I18N_LANGUAGES = "i18n_languages";
    private static final long I18N_CACHE_TTL_SECONDS = 24 * 60 * 60;

    private final MongoTemplate mongo;
    private final AppConstants constants;
    private final ChatServerClient chatServerClient;
    private final PushNotificationService push;
    private final MediaUploadService mediaUploadService;
    private final LegacySupportRefundService legacyRefund;
    private final CacheService cache;

    @Autowired
    public SupportService(MongoTemplate mongo, AppConstants constants, ChatServerClient chatServerClient,
                          PushNotificationService push, MediaUploadService mediaUploadService,
                          LegacySupportRefundService legacyRefund, CacheService cache) {
        this.mongo = mongo;
        this.constants = constants;
        this.chatServerClient = chatServerClient;
        this.push = push;
        this.mediaUploadService = mediaUploadService;
        this.legacyRefund = legacyRefund;
        this.cache = cache;
    }

    public SupportService(MongoTemplate mongo, AppConstants constants, ChatServerClient chatServerClient,
                          PushNotificationService push, MediaUploadService mediaUploadService,
                          LegacySupportRefundService legacyRefund) {
        this(mongo, constants, chatServerClient, push, mediaUploadService, legacyRefund, null);
    }

    // ---- Prompt C writes (modules/support.js initiate_query L32 + chat_send L228). Diff-pending. ----

    private static final String QUERY_EXIST = "Query is already exist in pending state";
    private static final String QUERY_NOT_EXIST = "Query does not exist";
    private static final String QUERY_ALREADY_RESOLVED = "Query is already resolved";
    private static final String SUPPORT_TEAM_REPLY_ON_QUERY =
            "Your query has received a response from our support team. Please check the reply and let us know if you need further assistance.";

    // ---- Prompt C/D writes (consultQuerysupportChatInit + refundAmountToUser). Node throws these
    //      RAW: modules/support.js /costomer_query_init and /refund/amount emit `error.message` with
    //      NO locale translation, so the thrown message IS the code the mobile apps switch on. ----
    private static final String QUERY_MESSEGE_LIMIT = "QUERY_MESSEGE_LIMIT"; // sic — Node spelling preserved

    /**
     * customerQueryInitiate (utils/classes/support.js L507). Creates a support query, two
     * `notificationns` records, fires FCM (seam), then creates the chat-server thread and stores
     * threadId back on the query. Ticket numbers increment off the latest query's `#QUERY_<n>`.
     * Dedup guard: throws QUERY_EXIST if an unresolved query of the same supportType exists.
     */
    public Map<String, Object> customerQueryInitiate(Map<String, Object> input, Document user, String userType) {
        ObjectId callerId = user.getObjectId("_id");
        Document params = new Document("supportType", input.get("supportType")).append("isResolved", false);
        input.put("userType", "user".equals(userType) ? "user" : "cons");
        if ("user".equals(userType)) {
            params.append("userId", callerId);
            input.put("userId", callerId);
        } else {
            params.append("consultantId", callerId);
            input.put("consultantId", callerId);
        }

        Document queryExist = col(Collections.CUSTOMER_SUPPORT_QUERIES).find(params).first();
        if (queryExist != null) throw new RuntimeException(QUERY_EXIST);

        Document last = col(Collections.CUSTOMER_SUPPORT_QUERIES).find()
                .sort(new Document("createdAt", -1)).limit(1).first();
        if (last != null && last.get("ticketNumber") != null) {
            String tn = String.valueOf(last.get("ticketNumber"));
            String[] parts = tn.split("_");
            int n = 0;
            try { n = Integer.parseInt(parts[parts.length - 1]); } catch (Exception ignore) { }
            input.put("ticketNumber", "#QUERY_" + (n + 1));
        } else {
            input.put("ticketNumber", "#QUERY_1");
        }

        String ticketMsg = "Your raised query has been updated. Your Ticket no. is " + input.get("ticketNumber")
                + " . Thank you for reaching Vedic Meet customer support. We'd love to hear your feedback to help"
                + " us improve our customer experience.";
        for (String token : deviceFcmTokens(user)) {
            push.sendNotificationAndCons("consultant".equals(userType) ? "cons" : "user", token, ticketMsg, "SUPPORT");
        }

        col(Collections.NOTIFICATION_RECORDS).insertOne(
                new Document("receiverId", callerId).append("message", ticketMsg));
        col(Collections.NOTIFICATION_RECORDS).insertOne(new Document("userType", "admin")
                .append("senderType", "system")
                .append("message", "You received a new query with the ticket no. " + input.get("ticketNumber")
                        + " in the support Management . "));

        Document queryDoc = new Document(input);
        col(Collections.CUSTOMER_SUPPORT_QUERIES).insertOne(queryDoc);
        String queryId = queryDoc.getObjectId("_id").toHexString();

        Map<String, Object> userPayload = new LinkedHashMap<>();
        userPayload.put("_id", callerId);
        userPayload.put("name", user.get("name"));
        userPayload.put("profileImage", withMediaUrl(user.getString("profileImage")));
        Map<String, Object> adminPayload = new LinkedHashMap<>();
        adminPayload.put("_id", "000000000000000000000000");
        adminPayload.put("name", "Vedicmeet Support");
        adminPayload.put("profileImage", "https://vedicmeet.com/statics/vedic-meet_title-logo.webp");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("user", userPayload);
        payload.put("admin", adminPayload);
        payload.put("ticketNumber", queryId);

        Map<String, Object> threadResponse = chatServerClient.createThreadSupport(payload);
        if (!Boolean.TRUE.equals(threadResponse.get("success"))) throw new RuntimeException("Failed to create thread!");
        Object threadData = threadResponse.get("data");

        col(Collections.CUSTOMER_SUPPORT_QUERIES).updateOne(new Document("_id", queryDoc.getObjectId("_id")),
                new Document("$set", new Document("threadId", threadData)));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("threadId", threadData);
        result.put("isAdminReply", input.get("isAdminReply"));
        result.put("_queryID", queryId);
        return result;
    }

    /**
     * supportChat (utils/classes/support.js L730) = POST /chat_send. Appends a chat message to a
     * query; the admin's FIRST reply also spins up the chat-server thread. Optional media file goes
     * through the S3 seam.
     *
     * Node bug preserved: for the user/consultant path it sets input.userId/consultantId = `user._id`
     * where `user` is the imported MODEL (not `userObj`) → undefined, so those fields are NOT stored.
     * Reproduced by intentionally not setting them.
     */
    public Document supportChat(Map<String, Object> input, Document userObj, String userType,
                                org.springframework.web.multipart.MultipartFile file) {
        Object queryIdRaw = input.get("customerSupportQueryId");
        Document queryExist = col(Collections.CUSTOMER_SUPPORT_QUERIES)
                .find(new Document("_id", toObjectId(queryIdRaw))).first();
        if (queryExist == null) throw new RuntimeException(QUERY_NOT_EXIST);
        if (Boolean.TRUE.equals(queryExist.getBoolean("isResolved"))) throw new RuntimeException(QUERY_ALREADY_RESOLVED);

        boolean isByAdmin = false;
        if (userType != null && !userType.isEmpty()) {
            String qUserType = queryExist.getString("userType");
            input.put("senderType", qUserType != null ? qUserType : "user");
            // Node references `user._id` (the model, undefined) here → userId/consultantId stay unset.
        } else {
            input.put("senderType", "admin");
            isByAdmin = true;
        }

        if (file != null && !file.isEmpty()) {
            String ct = file.getContentType() == null ? "" : file.getContentType();
            String mediaType = ct.contains("/") ? ct.split("/")[0] : ct;
            Document media = new Document("mediaType", mediaType)
                    .append("mediaUrl", mediaUploadService.upload(file, "support/chat"));
            input.put("media", media);
        }

        long isCustomerQuery = col(Collections.CUSTOMER_SUPPORT_CHATS)
                .countDocuments(new Document("customerSupportQueryId", queryExist.get("_id")));

        if (isCustomerQuery == 0 && isByAdmin) {
            Document userDetails = col(Collections.USERS).find(new Document("_id", queryExist.get("consultantId"))).first();
            Document consultantDetails = col(Collections.CONSULTANTS).find(new Document("_id", queryExist.get("consultantId"))).first();
            Map<String, Object> chatUser = new LinkedHashMap<>();
            if (userDetails != null) {
                chatUser.put("id", userDetails.get("_id"));
                chatUser.put("name", userDetails.get("name"));
                chatUser.put("profileImage", userDetails.get("profileImage"));
            }
            if (consultantDetails != null) {
                chatUser.put("id", consultantDetails.get("_id"));
                chatUser.put("name", consultantDetails.get("name"));
                chatUser.put("profileImage", consultantDetails.get("profileImage"));
            }
            Document adminDetails = col(Collections.ADMINS).find(new Document("_id", userObj.get("_id"))).first();
            Map<String, Object> adminObj = new LinkedHashMap<>();
            adminObj.put("id", adminDetails == null ? null : adminDetails.get("_id"));
            adminObj.put("name", adminDetails == null ? null : adminDetails.get("name"));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("user", chatUser);
            payload.put("admin", adminObj);
            payload.put("title", queryExist.get("title"));
            payload.put("description", queryExist.get("description"));

            Map<String, Object> threadResponse = chatServerClient.createQuery(payload);
            if (!Boolean.TRUE.equals(threadResponse.get("success"))) throw new RuntimeException("Failed to create thread!");
            Object data = threadResponse.get("data");
            if (data instanceof List && !((List<?>) data).isEmpty()) {
                Object first = ((List<?>) data).get(0);
                Object threadId = (first instanceof Map) ? ((Map<?, ?>) first).get("_id") : null;
                col(Collections.CUSTOMER_SUPPORT_QUERIES).updateOne(new Document("_id", queryExist.get("_id")),
                        new Document("$set", new Document("threadId", threadId).append("isAdminReply", true)));
            }
        }

        Document chatDoc = new Document(input);
        Object repliedMessage = input.get("repliedMessage");
        if (repliedMessage instanceof String) {
            chatDoc.put("repliedMessage", Document.parse((String) repliedMessage));
        }
        col(Collections.CUSTOMER_SUPPORT_CHATS).insertOne(chatDoc);

        if (isByAdmin) {
            Document userConsDetails = "user".equals(queryExist.getString("userType"))
                    ? col(Collections.USERS).find(new Document("_id", queryExist.get("userId"))).first()
                    : col(Collections.CONSULTANTS).find(new Document("_id", queryExist.get("consultantId"))).first();
            String message = SUPPORT_TEAM_REPLY_ON_QUERY + " " + queryExist.get("ticketNumber");
            if (userConsDetails != null) {
                for (String token : topFcmTokens(userConsDetails)) {
                    push.sendNotificationAndCons(queryExist.getString("userType"), token, message);
                }
                col(Collections.NOTIFICATION_RECORDS).insertOne(
                        new Document("receiverId", userConsDetails.get("_id")).append("message", message));
            }
        }
        return chatDoc;
    }

    /**
     * consultQuerysupportChatInit (utils/classes/support.js L1217) = POST /costomer_query_init.
     * Rate-limits a query thread to 5 messages/UTC-day unless `isCallIsActive` matches the counterparty
     * id (an active call → unlimited), creates the consultancy-query doc, then fires FCM + a notification
     * record to the counterparty.
     *
     * The route hardcodes userType="user" (modules/support.js), so `file` is always null (NO multer on
     * that route → req.files undefined → the media branch is DEAD; kept for fidelity) and `userObj` is
     * unused (Node reads req.user but never touches it here).
     *
     * FAITHFUL(loose-eq): isChatInfinite uses JS `==` between two req.body id strings (or null) →
     * reduced here to a string/null compare (body ids are always strings or absent).
     * FAITHFUL(cast): Mongoose casts userId/consultantId strings → ObjectId for BOTH the countDocuments
     * match and the created doc (ConsultancyQuery schema), so we oidCast both.
     * FAITHFUL(model-name bug): the notification `message` interpolates `user`/`user.userName` where
     * `user` is the Mongoose MODEL, not the caller — `user.name` resolves to "model" and `user.userName`
     * is undefined. The two literal outcomes are hardcoded below; annotated so no one "fixes" them.
     */
    public Document consultQuerysupportChatInit(Map<String, Object> input, String userType,
                                                MultipartFile file, Document userObj) {
        Object userId = input.get("userId");
        Object consultantId = input.get("consultantId");
        Object isCallIsActive = input.get("isCallIsActive");

        boolean isChatInfinite = "cons".equals(userType)
                ? sameIdLoose(userId, isCallIsActive)
                : sameIdLoose(consultantId, isCallIsActive);

        Date todayDate = Date.from(Instant.now().truncatedTo(ChronoUnit.DAYS)); // setUTCHours(0,0,0,0)
        Date tomorrow = Date.from(todayDate.toInstant().plus(1, ChronoUnit.DAYS));
        Document params = new Document("userId", oidCast(userId))
                .append("consultantId", oidCast(consultantId))
                .append("senderType", userType)
                .append("createdAt", new Document("$gte", todayDate).append("$lt", tomorrow));
        long querychatList = col(Collections.CONSULTANCY_QUERIES).countDocuments(params);

        if (!isChatInfinite && querychatList >= 5) throw new RuntimeException(QUERY_MESSEGE_LIMIT);

        input.put("senderType", userType);

        // media — DEAD on this route (no multer; file is always null). Mirrors supportChat's S3 seam.
        if (file != null && !file.isEmpty()) {
            String ct = file.getContentType() == null ? "" : file.getContentType();
            String mediaType = ct.contains("/") ? ct.split("/")[0] : ct;
            input.put("media", new Document("mediaType", mediaType)
                    .append("mediaUrl", mediaUploadService.upload(file, "support/chat")));
        }

        // ConsultancyQueryModel.create(input): Mongoose casts userId/consultantId → ObjectId; strict:false
        // stores the rest of the map (incl. isCallIsActive) verbatim.
        Document consQueryData = new Document(input);
        if (consQueryData.containsKey("userId")) consQueryData.put("userId", oidCast(consQueryData.get("userId")));
        if (consQueryData.containsKey("consultantId")) consQueryData.put("consultantId", oidCast(consQueryData.get("consultantId")));
        col(Collections.CONSULTANCY_QUERIES).insertOne(consQueryData);

        Document userConsDetails = "cons".equals(userType)
                ? col(Collections.USERS).find(new Document("_id", oidCast(userId))).first()
                : col(Collections.CONSULTANTS).find(new Document("_id", oidCast(consultantId))).first();

        // FAITHFUL(model-name bug): `user` is the model → user.name==="model", user.userName===undefined.
        String message = "user".equals(userType)
                ? "You got a new query from user model."
                : "model replied to your query.";

        if (userConsDetails != null) {
            for (String token : topFcmTokens(userConsDetails)) {
                push.sendNotificationAndCons("cons".equals(userType) ? "user" : "cons", token, message);
            }
            Object receiverId = "user".equals(userType) ? oidCast(consultantId) : oidCast(userId);
            col(Collections.NOTIFICATION_RECORDS).insertOne(
                    new Document("receiverId", receiverId).append("message", message));
        }
        return consQueryData;
    }

    /** Source legacy support refund fails before any financial write. */
    public Document refundAmountToUser(Map<String, Object> input) {
        return legacyRefund.refund(input);
    }

    /** JS `==` between two body id values (strings or null): null==null → true; x==null → false; else string-eq. */
    private static boolean sameIdLoose(Object a, Object b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return String.valueOf(a).equals(String.valueOf(b));
    }

    // ============================================================================================
    // PROMPT 5 — Cluster B: support reads. Faithful ports of utils/classes/support.js.
    // Services return the INNER payload; SupportController wraps the ApiResponse envelope.
    // ============================================================================================

    /**
     * supportQueryList (utils/classes/support.js L604).
     * FAITHFUL: `search` and page/limit/skipIndex are destructured/computed in Node but the
     * aggregation applies NO $skip/$limit and never uses `search` — reproduced verbatim.
     * FAITHFUL(dead-lookup): the `customerSuportChat` $lookup is computed but never $projected.
     * FAITHFUL(doc-field): isAdminReply $cond tests the DOCUMENT field `$userType` (not the arg).
     */
    public Map<String, Object> supportQueryList(Document user, String role) {
        boolean isUser = "user".equals(role);
        ObjectId callerId = user.getObjectId("_id");
        Document params = new Document("userType", isUser ? "user" : "cons");
        if (isUser) {
            params.append("userId", callerId);
        } else {
            params.append("consultantId", callerId);
        }

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", params));
        // FAITHFUL(dead-lookup): produced into `customerSuportChat` but not projected downstream.
        pipeline.add(new Document("$lookup", new Document("from", Collections.CUSTOMER_SUPPORT_CHATS)
                .append("let", new Document("customerSupportQueryId", "$_id"))
                .append("pipeline", Arrays.asList(new Document("$match", new Document("$expr",
                        new Document("$and", Arrays.asList(
                                new Document("$eq", Arrays.asList("$customerSupportQueryId", "$$customerSupportQueryId")),
                                new Document("$eq", Arrays.asList("$senderType", "admin"))))))))
                .append("as", "customerSuportChat")));
        pipeline.add(new Document("$project", new Document("ticketNumber", 1)
                .append("isResolved", 1)
                .append("createdAt", 1)
                .append("threadId", 1)
                .append("isAdminReply", new Document("$cond", new Document("if",
                        new Document("$eq", Arrays.asList("$userType", "cons")))
                        .append("then", true)
                        .append("else", "$isAdminReply")))));
        pipeline.add(new Document("$sort", new Document("createdAt", -1)));

        List<Document> list = col(Collections.CUSTOMER_SUPPORT_QUERIES).aggregate(pipeline).into(new ArrayList<>());
        long total = col(Collections.CUSTOMER_SUPPORT_QUERIES).countDocuments(params);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total);
        return result;
    }

    /** getSupportNumber (utils/classes/support.js L1823): masterModel.findOne({},{supportNumber:1}). */
    public Map<String, Object> getSupportNumber() {
        Document masterData = col(Collections.MASTERS).find(new Document())
                .projection(new Document("supportNumber", 1)).first();
        Object sn = masterData == null ? null : masterData.get("supportNumber");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("supportNumber", jsTruthy(sn) ? sn : ""); // Node: `|| ""`
        return result;
    }

    /**
     * supportChatList (utils/classes/support.js L870). Called with ONE arg from the route so
     * `from` is undefined -> sort = DESC (faithful). Throws QUERY_NOT_EXIST when the query id
     * does not resolve to a document (Mongoose findOne({_id: null|castable})).
     */
    public Map<String, Object> supportChatList(Map<String, Object> input) {
        Object qid = input.get("customerSupportQueryId"); // default null
        int page = qNumberInt(input.get("page"), 1);
        int limit = qNumberInt(input.get("limit"), 10);
        int skipIndex = (page - 1) * limit;
        Document sort = new Document("createdAt", -1); // from === undefined -> DESC (faithful)

        Document queryExist = col(Collections.CUSTOMER_SUPPORT_QUERIES)
                .find(new Document("_id", idForLookup(qid))).first();
        if (queryExist == null) {
            throw new RuntimeException(QUERY_NOT_EXIST);
        }
        ObjectId qoid = new ObjectId(String.valueOf(qid));
        Document params = new Document("customerSupportQueryId", qoid);

        Document senderLookup;
        if ("user".equals(queryExist.getString("userType"))) {
            senderLookup = new Document("$lookup", new Document("from", Collections.USERS)
                    .append("let", new Document("userId", "$userId"))
                    .append("pipeline", Arrays.asList(
                            new Document("$match", new Document("$expr", new Document("$eq", Arrays.asList("$$userId", "$_id")))),
                            new Document("$project", new Document("name", 1).append("mobile", 1).append("countryCode", 1)
                                    .append("email", 1).append("profileImage", condEmpty("$image")))))
                    .append("as", "senderDetails"));
        } else {
            senderLookup = new Document("$lookup", new Document("from", Collections.CONSULTANTS)
                    .append("let", new Document("consultantId", "$consultantId"))
                    .append("pipeline", Arrays.asList(
                            new Document("$match", new Document("$expr", new Document("$eq", Arrays.asList("$$consultantId", "$_id")))),
                            new Document("$project", new Document("name", new Document("$cond", Arrays.asList(
                                    new Document("$eq", Arrays.asList("$userName", "")), "$name", "$userName")))
                                    .append("userId", 1).append("mobile", 1).append("countryCode", 1)
                                    .append("email", 1).append("profileImage", condEmpty("$image")))))
                    .append("as", "senderDetails"));
        }

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", params));
        pipeline.add(senderLookup);
        pipeline.add(new Document("$unwind", new Document("path", "$senderDetails").append("preserveNullAndEmptyArrays", true)));
        // FAITHFUL(omitted): the queryDetails $lookup+$unwind are commented out in Node.
        pipeline.add(new Document("$project", new Document("senderDetails", 1).append("senderType", 1)
                .append("message", 1).append("createdAt", 1).append("messageType", 1).append("repliedMessage", 1)
                .append("media", new Document("mediaType", 1).append("mediaUrl", condEmpty("$media.mediaUrl")))));
        pipeline.add(new Document("$facet", new Document("list", Arrays.asList(
                new Document("$sort", sort), new Document("$skip", skipIndex), new Document("$limit", limit)))
                .append("count", Arrays.asList(new Document("$count", "total")))));

        FacetResult fr = runFacet(col(Collections.CUSTOMER_SUPPORT_CHATS), pipeline);
        Document queryDetails = col(Collections.CUSTOMER_SUPPORT_QUERIES).find(new Document("_id", qoid))
                .projection(new Document("_id", 0).append("title", 1).append("description", 1).append("language", 1)).first();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", fr.list);
        result.put("total", fr.total);
        result.put("queryDetails", queryDetails);
        return result;
    }

    /**
     * readMessagesByConsultant (utils/classes/support.js L1287) on collection `consultancy-queries`.
     * GET-that-writes: the controller gates the WHOLE route with @MigrationWrite (precedent:
     * consultant_leave_a_message). The read aggregation runs, then updateMany $push readBy.
     * FAITHFUL($match ids): Node does `new ObjectId(userId)` -> null/undefined yields a FRESH id
     * (matches nothing); valid string parses. FAITHFUL(write ids): the write query passes RAW
     * strings that Mongoose casts -> null stays null here.
     */
    public Map<String, Object> readMessagesByConsultant(Map<String, Object> input, Document user) {
        Object userIdRaw = input.get("userId");             // default null
        Object consultantIdRaw = input.get("consultantId"); // default null
        int page = qNumberInt(input.get("page"), 1);
        int limit = qNumberInt(input.get("limit"), 10);
        int skipIndex = (page - 1) * limit;

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", new Document("userId", oidLikeNode(userIdRaw))
                .append("consultantId", oidLikeNode(consultantIdRaw))));
        pipeline.add(new Document("$lookup", new Document("from", Collections.USERS)
                .append("let", new Document("userId", "$userId"))
                .append("pipeline", Arrays.asList(
                        new Document("$match", new Document("$expr", new Document("$eq", Arrays.asList("$$userId", "$_id")))),
                        new Document("$project", new Document("name", 1).append("email", 1)
                                .append("profileImage", condEmpty("$image")))))
                .append("as", "userDetails")));
        pipeline.add(new Document("$lookup", new Document("from", Collections.CONSULTANTS)
                .append("let", new Document("consultantId", "$consultantId"))
                .append("pipeline", Arrays.asList(
                        new Document("$match", new Document("$expr", new Document("$eq", Arrays.asList("$$consultantId", "$_id")))),
                        new Document("$project", new Document("name", new Document("$cond", Arrays.asList(
                                new Document("$eq", Arrays.asList("$userName", "")), "$name", "$userName")))
                                .append("userId", 1).append("email", 1).append("profileImage", condEmpty("$image")))))
                .append("as", "consultantDetails")));
        // FAITHFUL(no preserveNull): $unwind drops rows with no matched user/consultant.
        pipeline.add(new Document("$unwind", "$userDetails"));
        pipeline.add(new Document("$unwind", "$consultantDetails"));
        pipeline.add(new Document("$project", new Document("userDetails", 1).append("consultantDetails", 1)
                .append("senderType", 1).append("message", 1).append("createdAt", 1).append("messageType", 1)
                .append("media", new Document("mediaType", 1).append("mediaUrl", condEmpty("$media.mediaUrl")))));
        pipeline.add(new Document("$facet", new Document("list", Arrays.asList(
                new Document("$sort", new Document("createdAt", -1)),
                new Document("$skip", skipIndex), new Document("$limit", limit)))
                .append("count", Arrays.asList(new Document("$count", "total")))));

        FacetResult fr = runFacet(col(Collections.CONSULTANCY_QUERIES), pipeline);

        // ---- THE WRITE (gated by @MigrationWrite on the route). ----
        ObjectId me = user.getObjectId("_id");
        Document writeQuery = new Document("userId", oidCast(userIdRaw))
                .append("consultantId", oidCast(consultantIdRaw))
                .append("readBy", new Document("$nin", Arrays.asList(me)));
        col(Collections.CONSULTANCY_QUERIES).updateMany(writeQuery,
                new Document("$push", new Document("readBy", me)));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", fr.list);
        result.put("total", fr.total);
        return result;
    }

    /**
     * userConsultantTodayMessageLeft (utils/classes/support.js L1397) on `consultancy-queries`.
     * Called with ONE arg -> userType undefined -> Mongoose DROPS the senderType key (OMITTED).
     * Returns the count (a number). FAITHFUL(cast): userId/consultantId are RAW strings cast by
     * Mongoose -> null stays null here.
     */
    public long userConsultantTodayMessageLeft(Map<String, Object> input) {
        Object consultantIdRaw = input.get("consultantId"); // default null
        Object userIdRaw = input.get("userId");             // default null
        java.time.Instant todayMidnight =
                java.time.LocalDate.now(java.time.ZoneOffset.UTC).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
        Date today = Date.from(todayMidnight);
        Date tomorrow = Date.from(todayMidnight.plus(1, java.time.temporal.ChronoUnit.DAYS));

        Document params = new Document("userId", oidCast(userIdRaw))
                .append("consultantId", oidCast(consultantIdRaw))
                // FAITHFUL(mongoose-drops-undefined): senderType omitted (1-arg call).
                .append("createdAt", new Document("$gte", today).append("$lt", tomorrow));
        return col(Collections.CONSULTANCY_QUERIES).countDocuments(params);
    }

    /**
     * getConsultantSupportQueries (utils/classes/support.js L1519) on `waitlists`.
     * FAITHFUL(raw match): consultant_id matched as a RAW string (no ObjectId cast).
     * FAITHFUL(unused skip): skip=(page-1)*limit computed in Node but the pipeline has no $skip/$limit.
     * FAITHFUL(passthrough): result.page/limit echo the input values (strings when from query).
     */
    public Map<String, Object> getConsultantSupportQueries(Map<String, Object> input) {
        Object consultantId = input.get("consultantId"); // RAW string, no cast (faithful)
        Object pageRaw = input.containsKey("page") ? input.get("page") : 1;
        Object limitRaw = input.containsKey("limit") ? input.get("limit") : 10;
        double limitNum = qNumber(limitRaw, 10);

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", new Document("consultant_id", consultantId).append("status", "completed")));
        pipeline.add(new Document("$sort", new Document("createdAt", -1)));
        pipeline.add(new Document("$addFields", new Document("userObjectId", new Document("$cond", Arrays.asList(
                new Document("$eq", Arrays.asList(new Document("$type", "$user_id"), "objectId")),
                "$user_id",
                new Document("$convert", new Document("input", "$user_id").append("to", "objectId")
                        .append("onError", null).append("onNull", null)))))));
        pipeline.add(new Document("$lookup", new Document("from", Collections.USERS)
                .append("localField", "userObjectId").append("foreignField", "_id").append("as", "userDetails")));
        pipeline.add(new Document("$unwind", new Document("path", "$userDetails").append("preserveNullAndEmptyArrays", true)));
        pipeline.add(new Document("$group", new Document("_id", "$userObjectId")
                .append("user_id", first("$user_id"))
                .append("consultant_id", first("$consultant_id"))
                .append("requested_time", first("$requested_time"))
                .append("createdAt", first("$createdAt"))
                .append("status", first("$status"))
                .append("user", new Document("$first", new Document("_id", "$userDetails._id")
                        .append("name", "$userDetails.name")
                        .append("userId", "$userDetails.userId")
                        .append("profileImage", new Document("$cond", Arrays.asList(
                                new Document("$or", Arrays.asList(
                                        new Document("$eq", Arrays.asList("$userDetails.profileImage", null)),
                                        new Document("$eq", Arrays.asList("$userDetails.profileImage", "")))),
                                "",
                                new Document("$cond", Arrays.asList(
                                        new Document("$regexMatch", new Document("input", "$userDetails.profileImage").append("regex", "^https?://")),
                                        "$userDetails.profileImage",
                                        new Document("$concat", Arrays.asList(constants.mediaUrl, "$userDetails.profileImage")))))))))
                .append("total_sessions", new Document("$sum", 1))));
        pipeline.add(new Document("$match", new Document("_id", new Document("$ne", null))
                .append("user._id", new Document("$ne", null))));
        pipeline.add(new Document("$sort", new Document("createdAt", -1)));
        pipeline.add(new Document("$project", new Document("_id", 1).append("user_id", 1).append("consultant_id", 1)
                .append("requested_time", 1).append("createdAt", 1).append("status", 1).append("user", 1)
                .append("total_sessions", 1).append("userId", 1)));

        List<Document> userList = col(Collections.WAITLISTS).aggregate(pipeline).into(new ArrayList<>());
        int len = userList.size();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("queries", userList);
        result.put("total", len);
        result.put("page", pageRaw);
        result.put("limit", limitRaw);
        result.put("totalPages", (int) Math.ceil(len / limitNum));
        return result;
    }

    // ---- Cluster B helpers ----

    /** Holds the destructured $facet [{list,count}] shape. */
    private static final class FacetResult {
        final List<Document> list;
        final long total;
        FacetResult(List<Document> list, long total) {
            this.list = list;
            this.total = total;
        }
    }

    private FacetResult runFacet(MongoCollection<Document> collection, List<Document> pipeline) {
        List<Document> facet = collection.aggregate(pipeline).into(new ArrayList<>());
        List<Document> list = new ArrayList<>();
        long total = 0;
        if (!facet.isEmpty()) {
            Document f = facet.get(0);
            List<Document> l = f.getList("list", Document.class);
            if (l != null) {
                list = l;
            }
            List<Document> c = f.getList("count", Document.class);
            if (c != null && !c.isEmpty()) {
                total = ((Number) c.get(0).get("total")).longValue();
            }
        }
        return new FacetResult(list, total);
    }

    /** {$cond:[{$eq:[ref,""]}, "", {$concat:[MEDIA_URL, ref]}]} — the repeated image/media guard. */
    private Document condEmpty(String ref) {
        return new Document("$cond", Arrays.asList(
                new Document("$eq", Arrays.asList(ref, "")), "",
                new Document("$concat", Arrays.asList(constants.mediaUrl, ref))));
    }

    private static Document first(Object expr) {
        return new Document("$first", expr);
    }

    /** JS truthiness (used by getSupportNumber `|| ""`). */
    private static boolean jsTruthy(Object v) {
        if (v == null) {
            return false;
        }
        if (v instanceof String) {
            return !((String) v).isEmpty();
        }
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            return d != 0 && !Double.isNaN(d);
        }
        return true;
    }

    private static int qNumberInt(Object v, int def) {
        if (v == null) {
            return def;
        }
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static double qNumber(Object v, double def) {
        if (v == null) {
            return def;
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v).trim());
        } catch (RuntimeException e) {
            return def;
        }
    }

    /**
     * Node `new ObjectId(value)` semantics: null/undefined -> a fresh random id (matches nothing);
     * ObjectId -> itself; string -> parsed (throws on bad hex, analogous to a Mongoose CastError).
     */
    private static ObjectId oidLikeNode(Object v) {
        if (v == null) {
            return new ObjectId();
        }
        if (v instanceof ObjectId) {
            return (ObjectId) v;
        }
        return new ObjectId(String.valueOf(v));
    }

    /** Mongoose cast semantics (raw query value): null stays null; string -> ObjectId. */
    private static ObjectId oidCast(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof ObjectId) {
            return (ObjectId) v;
        }
        return new ObjectId(String.valueOf(v));
    }

    /** Lookup id for supportChatList: null stays null (findOne({_id:null}) -> no match). */
    private static Object idForLookup(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof ObjectId) {
            return v;
        }
        return new ObjectId(String.valueOf(v));
    }

    private MongoCollection<Document> col(String name) {
        return mongo.getCollection(name);
    }

    private String withMediaUrl(String profileImage) {
        if (profileImage != null && profileImage.startsWith("https")) return profileImage;
        return constants.mediaUrl + profileImage;
    }

    private ObjectId toObjectId(Object v) {
        if (v instanceof ObjectId) return (ObjectId) v;
        return v == null ? null : new ObjectId(String.valueOf(v));
    }

    /** Node: user.device.fcmToken (nested). */
    @SuppressWarnings("unchecked")
    private List<String> deviceFcmTokens(Document user) {
        Object device = user.get("device");
        if (device instanceof Document) {
            Object tokens = ((Document) device).get("fcmToken");
            if (tokens instanceof List) return (List<String>) tokens;
        }
        return new ArrayList<>();
    }

    /** Node: userConsDetails.fcmToken (top-level). */
    @SuppressWarnings("unchecked")
    private List<String> topFcmTokens(Document doc) {
        Object tokens = doc.get("fcmToken");
        if (tokens instanceof List) return (List<String>) tokens;
        return new ArrayList<>();
    }

    /** GET /v1/support list. Note: route passes no userType, so the TECHNICAL userType
     *  clause is undefined in Node (stripped) and is likewise omitted here. */
    public Map<String, Object> listSupportMaster(String supportType, Integer pageParam, Integer limitParam, String search) {
        int page = pageParam == null ? 1 : pageParam;
        int limit = limitParam == null ? 10 : limitParam;
        int skipIndex = (page - 1) * limit;

        Document params = new Document("supportType", supportType);
        if (search != null && !search.isEmpty()) {
            params.append("question", new Document("$regex", ".*" + search + ".*").append("$options", "i"));
            params.append("description", new Document("$regex", ".*" + search + ".*").append("$options", "i"));
        }

        List<Document> list = mongo.getCollection(Collections.SUPPORT_MASTERS)
                .find(params)
                .projection(new Document("question", 1).append("description", 1)
                        .append("supportType", 1).append("userType", 1))
                .sort(new Document("createdAt", -1)).skip(skipIndex).limit(limit)
                .into(new ArrayList<>());
        long total = mongo.getCollection(Collections.SUPPORT_MASTERS).countDocuments(params);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total);
        return result;
    }

    /** null return => controller emits the Node 400 "Invalid type" response. */
    public Map<String, Object> i18n(String type, String languageParam) {
        String language = (languageParam == null || languageParam.isEmpty()) ? "en" : languageParam;
        Map<String, Object> result = new LinkedHashMap<>();

        if ("languages".equals(type) || "version".equals(type)) {
            List<Map<String, Object>> languages = cache == null ? null
                    : cache.get("i18n:available_languages", List.class);
            if (languages == null) {
                languages = availableLanguages();
                if (cache != null) cache.set("i18n:available_languages", languages, I18N_CACHE_TTL_SECONDS);
            }
            result.put("languages", languages);
        } else if ("language".equals(type) || "langauage".equals(type)) {
            Document tree = cache == null ? null : cache.get("i18n:language:" + language, Document.class);
            if (tree == null) {
                tree = languageTree(language);
                if (cache != null) cache.set("i18n:language:" + language, tree, I18N_CACHE_TTL_SECONDS);
            }
            result.put("language", tree);
        } else {
            return null; // invalid type -> HTTP 400 in controller
        }
        return result;
    }

    private List<Map<String, Object>> availableLanguages() {
        Document master = mongo.getCollection(Collections.MASTERS).find(new Document())
                .projection(new Document("activeLanguages", 1)).first();
        Object activeLanguages = master == null ? null : master.get("activeLanguages");
        List<?> activeCodes = activeLanguages instanceof List<?> codes ? codes : List.of();
        List<Document> documents = mongo.getCollection(I18N_LANGUAGES)
                .find(new Document("code", new Document("$in", activeCodes)).append("status", true))
                .projection(new Document("code", 1).append("name", 1).append("version", 1))
                .into(new ArrayList<>());

        List<Map<String, Object>> out = new ArrayList<>();
        for (Document document : documents) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", document.get("code"));
            m.put("name", document.get("name"));
            m.put("version", document.get("version"));
            out.add(m);
        }
        return out;
    }

    private Document languageTree(String language) {
        Document languageDocument = mongo.getCollection(I18N_LANGUAGES)
                .find(new Document("code", language).append("status", true)).first();
        if (languageDocument == null) {
            languageDocument = mongo.getCollection(I18N_LANGUAGES).find(new Document("code", "en")).first();
        }
        if (languageDocument == null) {
            throw new IllegalStateException("English (en) language not found in database");
        }
        Object strings = languageDocument.get("strings");
        return new Document("version", languageDocument.get("version"))
                .append("language", languageDocument.get("code"))
                .append("name", languageDocument.get("name"))
                .append("strings", strings == null ? new Document() : strings);
    }
}
