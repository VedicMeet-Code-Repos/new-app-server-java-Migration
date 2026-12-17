package com.vedicmeet.appserver.user;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Write-hybrid port of Node modules/user/cons.js GET /consultant_leave_a_message (mounted at
 * /user/cons, so exposed under both /v2/user/cons and /v2/v1/user/cons). The caller is the USER;
 * the consultant is identified by the {@code consultantId} query param.
 *
 * Node flow (preserved verbatim):
 *   1. waitlist.findOne({user_id, consultant_id, status:'completed'}) — "first consultation" gate;
 *      if none, return {success:false, message:'You have not completed ...'} (HTTP 200, no throw).
 *   2. consultant.findById(consultantId, {_id,accountName,profileImage,device}).
 *   3. POST {CHAT_SERVER_URL}/chats/create-thread-leave-message with { user, cons } (served by
 *      {@link ChatServerClient#createThreadLeaveMessage}); threadId = response.data.
 *   4. upsert the consultantLeaveAMessageMapping (userMessageLimit/consMessageLimit = 4 — the
 *      user-side quirk; the consultant-side route uses 5), refreshing thread_id + waitlist_id.
 *   5. if isLeaveAMessage == true, push a notification to the CONSULTANT (template
 *      USER_LEAVE_A_MESSAGE_CONSULTANT) + saveNotification — routed through the gated
 *      APP_PUSH_NOTIFICATION integration-outbox seam (targetType "cons").
 *   6. return {success:true, data:{threadId}}.
 * Any unexpected error is caught by the controller and rendered as
 * {success:false, message:'Internal server error'} (Node's generic catch).
 *
 * Every write is gated: the route carries {@code @MigrationWrite} (default OFF) and the push is only
 * enqueued (the outbox worker is itself disabled unless the call/FCM switches are on).
 */
@Service
public class UserConsWriteService {

    private final MongoTemplate mongo;
    private final AppConstants constants;
    private final ChatServerClient chat;
    private final CallIntegrationOutboxService outbox;

    public UserConsWriteService(MongoTemplate mongo, AppConstants constants,
                                ChatServerClient chat, CallIntegrationOutboxService outbox) {
        this.mongo = mongo;
        this.constants = constants;
        this.chat = chat;
        this.outbox = outbox;
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public Map<String, Object> consultantLeaveAMessage(Document user, String consultantId, String isLeaveAMessage) {
        String userId = user.getObjectId("_id").toHexString();

        // 1. First-consultation gate. FAITHFUL(node): findOne with no sort (natural order); user_id and
        // consultant_id are stored as strings in waitlists.
        Document completed = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("user_id", userId)
                        .append("consultant_id", consultantId)
                        .append("status", "completed"))
                .first();
        if (completed == null) {
            Map<String, Object> fail = new LinkedHashMap<>();
            fail.put("success", false);
            fail.put("message", "You have not completed your first consultation with this consultant. Please complete your first consultation to leave a message.");
            return fail;
        }

        // 2. Consultant details (findById casts consultantId to ObjectId; an invalid id throws into the
        // controller's generic catch, exactly like Node's Mongoose CastError).
        Document consultant = mongo.getCollection(Collections.CONSULTANTS)
                .find(new Document("_id", new ObjectId(consultantId)))
                .projection(new Document("_id", 1).append("accountName", 1)
                        .append("profileImage", 1).append("device", 1))
                .first();

        // 3. Create/refresh the leave-message chat thread. FAITHFUL(node): Node reads _consultantDetails._id
        // unguarded, so a missing consultant throws (NPE here) -> controller catch -> 'Internal server error'.
        Map<String, Object> payload = new LinkedHashMap<>();
        Map<String, Object> userBlock = new LinkedHashMap<>();
        userBlock.put("_id", userId);
        userBlock.put("name", user.get("name"));
        userBlock.put("profileImage", user.get("profileImage")); // FAITHFUL(node): self image passed raw
        payload.put("user", userBlock);
        Map<String, Object> consBlock = new LinkedHashMap<>();
        consBlock.put("_id", text(consultant.get("_id")));
        consBlock.put("name", consultant.get("accountName"));
        consBlock.put("profileImage", mediaHttps(consultant.get("profileImage")));
        payload.put("cons", consBlock);

        Map<String, Object> threadResponse = chat.createThreadLeaveMessage(payload);
        String threadId = text(threadResponse.get("data"));

        // 4. Upsert the mapping. FAITHFUL(node): limits are 4 on the user side (5 on the consultant side).
        Date now = new Date();
        Document naturalKey = new Document("user_id", userId)
                .append("consultant_id", consultantId)
                .append("isDeleted", false);
        Document mapping = mongo.getCollection(Collections.CONSULTANT_LEAVE_MESSAGE_MAPPINGS)
                .findOneAndUpdate(naturalKey,
                        new Document("$setOnInsert", new Document("userMessageLimit", 4)
                                        .append("consMessageLimit", 4).append("isActive", true)
                                        .append("createdAt", now))
                                .append("$set", new Document("thread_id", threadId)
                                        .append("waitlist_id", text(completed.get("_id")))
                                        .append("updatedAt", now)),
                        new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));

        if (mapping != null) {
            // 5. Optional notification to the consultant. FAITHFUL(node-quirk): the guard is
            // `isLeaveAMessage && isLeaveAMessage == true` — JS loose-equality, so only a value that
            // numerically equals 1 (e.g. "1") fires; the string "true" does NOT.
            if (jsLooseEqTrue(isLeaveAMessage)) {
                String waitlistId = text(completed.get("_id"));
                Document data = new Document("screen", "LeaveAMessageChatScreen")
                        .append("threadId", threadId)
                        .append("consultantId", consultantId)
                        .append("waitlistId", waitlistId)
                        .append("userId", userId)
                        .append("fromScreen", "useSupportList");
                // Template USER_LEAVE_A_MESSAGE_CONSULTANT: title 'Vedic Meet', body has a leading space,
                // and consultantName is populated from the USER's name (Node passes req.user.name).
                outbox.enqueue("USER_LEAVE_A_MESSAGE:" + text(mapping.get("_id")) + ":" + now.getTime(),
                        "APP_PUSH_NOTIFICATION",
                        new Document("targetType", "cons").append("targetId", consultantId)
                                .append("title", "Vedic Meet")
                                .append("body", " " + text(user.get("name")) + " has left a message for you.")
                                .append("data", data));
            }
            Map<String, Object> ok = new LinkedHashMap<>();
            ok.put("success", true);
            Map<String, Object> dataOut = new LinkedHashMap<>();
            dataOut.put("threadId", threadId);
            ok.put("data", dataOut);
            return ok;
        }

        // Node dead-end (mapping is always truthy after upsert): {success:true, data:{}}.
        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("success", true);
        ok.put("data", new LinkedHashMap<>());
        return ok;
    }

    /**
     * relation-action (modules/user/cons.js:267) — WRITE on user_cons_rels. Only action 'follow' does
     * anything; any other action leaves result null (-> {success:true,data:null}). Idempotent follow:
     * the first call inserts, a second call finds the existing relation and $sets isUserFollowed, so no
     * duplicate is created. Collection: user_cons_rels (find-then-update; not money state).
     */
    public Document relationAction(Map<String, Object> body, Document user) {
        Object userId = user.get("_id");
        Document result = null;
        if ("follow".equals(body.get("action"))) {
            // FAITHFUL(node): Node passes consId raw; Mongoose casts it to ObjectId (consId schema type),
            // so an invalid id throws into the controller's generic catch. Cast everywhere.
            ObjectId consObjId = new ObjectId(String.valueOf(body.get("consId")));
            Object actionValue = body.get("actionValue");
            Document existing = mongo.getCollection(Collections.USER_CONS_RELS)
                    .find(new Document("userId", userId).append("consId", consObjId)).first();
            Date now = new Date();
            if (existing != null) {
                // FAITHFUL(node): Mongoose findOneAndUpdate with a plain update object implies $set, and
                // only isUserFollowed + updatedAt are touched (createdAt is left intact).
                result = mongo.getCollection(Collections.USER_CONS_RELS).findOneAndUpdate(
                        new Document("userId", userId).append("consId", consObjId),
                        new Document("$set", new Document("isUserFollowed", actionValue).append("updatedAt", now)),
                        new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
            } else {
                result = new Document("_id", new ObjectId())
                        .append("userId", userId)
                        .append("consId", consObjId)
                        .append("isUserFollowed", actionValue)
                        .append("createdAt", now)
                        .append("updatedAt", now)
                        .append("__v", 0);
                mongo.getCollection(Collections.USER_CONS_RELS).insertOne(result);
            }
        }
        return result;
    }

    /**
     * feedback (modules/user/cons.js:316) — WRITE on feedbacks. Only feedback_type 'consultancy' writes;
     * any other type leaves result null (-> {success:true,data:null}). NOT idempotent (each call inserts a
     * new feedback). Collections: waitlists (read), feedbacks (insert).
     * FAITHFUL(node-bug): _userConsIDs.consultant_id is dereferenced with no null-check, so a missing
     * waitlist NPEs into the controller catch and renders {success:false,message:'Internal server error'}.
     */
    public Document feedback(Map<String, Object> body, Document user) {
        Document result = null;
        if ("consultancy".equals(body.get("feedback_type"))) {
            Map<String, Object> feedbackData = asMap(body.get("feedback_data"));
            Object waitlistId = feedbackData.get("waitlistId"); // NPE if feedback_data is null (faithful)
            Document userConsIDs = mongo.getCollection(Collections.WAITLISTS)
                    .find(new Document("_id", new ObjectId(String.valueOf(waitlistId))))
                    .projection(new Document("consultant_id", 1)).first();
            Object consultantId = userConsIDs.get("consultant_id"); // NPE if waitlist missing (faithful)
            Date now = new Date();
            // feedbacks schema is {strict:false}: every passed field is stored verbatim (+ _id, __v).
            result = new Document("_id", new ObjectId())
                    .append("user_id", user.get("_id"))
                    .append("consultant_id", toObjectId(consultantId))
                    .append("review", body.get("comment"))
                    .append("rating", body.get("rating"))
                    .append("isActive", true)
                    .append("isDeleted", false)
                    .append("isFlagged", false)
                    .append("replies", new ArrayList<>())
                    .append("feedback_type", body.get("feedback_type"))
                    .append("feedback_data", body.get("feedback_data"))
                    .append("createdAt", now)
                    .append("updatedAt", now)
                    .append("__v", 0);
            mongo.getCollection(Collections.FEEDBACKS).insertOne(result);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    private ObjectId toObjectId(Object value) {
        if (value instanceof ObjectId) return (ObjectId) value;
        return new ObjectId(String.valueOf(value));
    }

    /**
     * JS {@code str == true} loose-equality: ToNumber(str) === 1. "1" -> true; "true" -> NaN -> false;
     * "0"/""/non-numeric -> false. The outer {@code isLeaveAMessage &&} also requires a non-empty string.
     */
    private static boolean jsLooseEqTrue(String value) {
        if (value == null || value.isEmpty()) return false;
        try {
            return Double.parseDouble(value.trim()) == 1.0d;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** Node: value?.startsWith('https') ? value : MEDIA_URL + value (undefined -> MEDIA_URL + "undefined"). */
    private String mediaHttps(Object value) {
        if (value == null) return constants.mediaUrl + "undefined";
        String path = String.valueOf(value);
        return path.startsWith("https") ? path : constants.mediaUrl + path;
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
