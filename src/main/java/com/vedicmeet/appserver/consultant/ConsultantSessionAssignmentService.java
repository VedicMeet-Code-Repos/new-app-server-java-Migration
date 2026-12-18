package com.vedicmeet.appserver.consultant;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.session.SessionBookingStore;
import com.vedicmeet.appserver.session.QuickQueryDistributionService;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fixed-session and quick-query assignment workflows. Provider calls happen outside Mongo
 * transactions; short-lived durable claims stop two consultants/Node instances assigning the same job.
 */
@Service
public class ConsultantSessionAssignmentService {

    public record AssignmentResult(boolean success, String code, String message, Object data) {}

    /** A claim younger than this is a live accept request, not a crashed one. */
    private static final long RECOVERY_GRACE_MILLIS = 60_000L;

    private final MongoTemplate mongo;
    private final ChatServerClient chat;
    private final SessionBookingStore bookings;
    private final CallIntegrationOutboxService outbox;
    private final TransactionTemplate transactions;
    private final QuickQueryDistributionService quickQueries;
    private WaitlistEntryTrackingService waitlistTracking;

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    public ConsultantSessionAssignmentService(MongoTemplate mongo, ChatServerClient chat,
                                              SessionBookingStore bookings,
                                              CallIntegrationOutboxService outbox,
                                              MongoTransactionManager transactionManager,
                                              QuickQueryDistributionService quickQueries) {
        this.mongo = mongo;
        this.chat = chat;
        this.bookings = bookings;
        this.outbox = outbox;
        this.transactions = new TransactionTemplate(transactionManager);
        this.quickQueries = quickQueries;
    }

    public AssignmentResult acceptFixedSession(Document actor, String waitlistId) {
        String consultantId = requiredActor(actor);
        Object fixedId = validatedId(waitlistId);
        String token = UUID.randomUUID().toString();
        Date now = new Date();
        Document fixed = mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS).findOneAndUpdate(
                new Document("_id", fixedId).append("consultant_id", null)
                        .append("status", "waiting").append("for", "fixed_session"),
                new Document("$set", new Document("consultant_id", actor.get("_id"))
                        .append("javaMigrationClaim", new Document("token", token)
                                .append("kind", "fixed_session").append("claimedAt", now))
                        .append("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (fixed == null) {
            return new AssignmentResult(false, "SESSION_ALREADY_ACCEPTED_BY_ANOTHER_CONSULTANT",
                    "Session already accepted by another consultant", null);
        }

        try {
            Document user = require(Collections.USERS, fixed.get("user_id"), "User not found!");
            Map<String, Object> threadPayload = new LinkedHashMap<>();
            threadPayload.put("user", user);
            threadPayload.put("cons", consultantSummary(actor));
            Map<String, Object> thread = chat.createThread(threadPayload);
            String threadId = successfulData(thread, "Failed to create thread!");

            Document copy = copyDocument(fixed.get("waitlistCopy"));
            Document forms = new Document("one", copy.get("request_form"))
                    .append("two", copy.get("request_form1"))
                    .append("three", copy.get("request_form2"));
            Map<String, Object> feed = chat.feedFirstMessageFormForSessions(
                    Map.of("threadId", threadId, "forms", forms));
            if (!Boolean.TRUE.equals(feed.get("success"))) {
                throw new IllegalStateException("Failed to feed session forms!");
            }

            String orderId = bookings.nextOrderId();
            Document created = transactions.execute(status -> finalizeFixed(
                    fixedId, token, fixed, copy, actor, threadId, orderId));
            if (created == null) throw new IllegalStateException("Fixed session claim was lost");
            Document data = new Document("userId", fixed.get("user_id"))
                    .append("consultantId", actor.get("_id"))
                    .append("roomId", created.get("_id"));
            return new AssignmentResult(true, "SESSION_ACCEPTED_SUCCESSFULLY",
                    "Session accepted successfully", data);
        } catch (RuntimeException failure) {
            rollbackFixed(fixedId, token);
            throw failure;
        }
    }

    public AssignmentResult acceptQuery(Document actor, String waitlistId) {
        String consultantId = requiredActor(actor);
        Object queryId = validatedId(waitlistId);
        Document existing = mongo.getCollection(Collections.WAITLISTS).find(
                new Document("_id", queryId).append("used_for", "query").append("status", "completed"))
                .first();
        if (existing == null) return new AssignmentResult(false, "QUERY_NOT_FOUND", "Query not found.", null);

        String currentOwner = text(existing.get("consultant_id"));
        if (!currentOwner.isBlank()) return alreadyAccepted(existing, actor, currentOwner);

        // Node 554e0d9: the daily cap is waived once the query went through an over-quota (cycle 2+) dispatch.
        if (!overQuotaAllowed(existing)) {
            String dayKey = text(copyDocument(existing.get("session_info")).get("dayKey"));
            if (dayKey.isBlank()) dayKey = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
            int maximumPerDay = quickQueries.maximumPerDayQuery(dayKey);
            long acceptedToday = mongo.getCollection(Collections.WAITLISTS).countDocuments(
                    new Document("consultant_id", consultantId).append("session_info.dayKey", dayKey)
                            .append("used_for", "query"));
            if (acceptedToday >= maximumPerDay) {
                return new AssignmentResult(false, "DAILY_QUERY_LIMIT_REACHED",
                        "You have reached your daily limit for queries.", null);
            }
        }

        // Node validateAndLoadQueryParties: both accounts must exist before ownership is claimed.
        Object userId = existing.get("user_id");
        if (userId == null || !ObjectId.isValid(text(userId))) {
            return new AssignmentResult(false, null, "Query user is invalid or missing.", null);
        }
        Document user = mongo.getCollection(Collections.USERS)
                .find(new Document("_id", new ObjectId(text(userId)))).first();
        if (user == null) return new AssignmentResult(false, null, "Query user account not found.", null);

        String token = UUID.randomUUID().toString();
        Date now = new Date();
        Document claimed = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(
                new Document("_id", queryId).append("used_for", "query").append("status", "completed")
                        .append("$or", List.of(new Document("consultant_id", null),
                                new Document("consultant_id", ""))),
                new Document("$set", new Document("consultant_id", consultantId)
                        .append("javaMigrationClaim", new Document("token", token)
                                .append("kind", "query").append("claimedAt", now))
                        .append("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (claimed == null) {
            Document latest = mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", queryId)).first();
            return latest == null ? new AssignmentResult(false, "QUERY_NOT_FOUND", "Query not found.", null)
                    : alreadyAccepted(latest, actor, text(latest.get("consultant_id")));
        }

        String threadId;
        try {
            threadId = createQueryThread(user, actor, claimed.get("request_form"));
        } catch (RuntimeException failure) {
            rollbackQuery(queryId, token, consultantId, failure.getMessage());
            return new AssignmentResult(false, "THREAD_CREATE_FAILED", threadFailureMessage(failure), null);
        }

        try {
            String orderId = text(claimed.get("orderId"));
            if (orderId.isBlank()) orderId = bookings.nextOrderId();
            String consultantName = displayName(actor);
            sendQueryGreeting(threadId, user, actor, consultantName);

            final String finalOrderId = orderId;
            Document completed = transactions.execute(status -> finalizeQuery(
                    queryId, token, claimed, actor, threadId, finalOrderId, consultantName));
            if (completed == null) throw new IllegalStateException("Query claim was lost");
            try {
                quickQueries.cancelDistribution(text(completed.get("_id")), consultantId);
            } catch (RuntimeException ignored) {
                // Node logs and continues: the shift also exits by itself once the query is claimed.
            }
            Document data = new Document("id", text(completed.get("_id")))
                    .append("consultant_id", consultantId).append("waitlist", completed);
            return new AssignmentResult(true, null, "Query accepted.", data);
        } catch (RuntimeException failure) {
            rollbackQuery(queryId, token, consultantId, failure.getMessage());
            throw failure;
        }
    }

    /** Node: query.session_info.isOverQuotaAllowed or any log from cycle 2 onward. */
    static boolean overQuotaAllowed(Document waitlist) {
        if (Boolean.TRUE.equals(copyOf(waitlist.get("session_info")).get("isOverQuotaAllowed"))) return true;
        if (!(waitlist.get("logs") instanceof List<?> logs)) return false;
        for (Object entry : logs) {
            if (!(entry instanceof Map<?, ?> log)) continue;
            Object cycle = log.get("cycle");
            if (cycle instanceof Number n && n.doubleValue() > 1) return true;
            if ("all groups exhausted, retrying distribution cycle".equals(log.get("callStatus"))) return true;
        }
        return false;
    }

    private static Document copyOf(Object value) {
        return value instanceof Document document ? document : new Document();
    }

    /** Node requestCreateQueryThread: two attempts, 300 ms apart; the chat server enforces its own timeout. */
    private String createQueryThread(Document user, Document actor, Object requestForm) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("user", user);
                payload.put("cons", consultantSummary(actor));
                payload.put("requestForm", requestForm == null ? new Document() : requestForm);
                Map<String, Object> response = chat.createThreadForQuery(payload);
                if (response != null && Boolean.TRUE.equals(response.get("success")) && response.get("data") != null) {
                    return text(response.get("data"));
                }
                String message = response == null ? "" : text(response.get("message"));
                last = new IllegalStateException(message.isBlank() ? "Failed to create chat thread." : message);
            } catch (RuntimeException failure) {
                last = failure;
            }
            if (attempt < 2) {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw last == null ? new IllegalStateException("Failed to create chat thread.") : last;
    }

    private static String threadFailureMessage(RuntimeException failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() || message.startsWith("CHAT_SERVER_")
                ? "Failed to create chat thread." : message;
    }

    /** Node: the greeting is non-fatal once the thread exists. */
    private void sendQueryGreeting(String threadId, Document user, Document actor, String consultantName) {
        try {
            String userName = text(user.get("name"));
            if (userName.isBlank()) userName = "User";
            Document from = new Document("id", text(actor.get("_id")))
                    .append("profileImage", actor.get("profileImage")).append("name", consultantName);
            Document message = new Document("threadId", threadId).append("from", from)
                    .append("content", "Hello " + userName + ", I am " + consultantName
                            + " and I am here to help you with your query.")
                    .append("type", "message");
            chat.sendMessageUsingRestApi(Map.of("message", message));
        } catch (RuntimeException ignored) {
            // greeting is best effort
        }
    }

    private Document finalizeFixed(Object fixedId, String token, Document fixed, Document copy,
                                   Document actor, String threadId, String orderId) {
        Document claimFilter = new Document("_id", fixedId)
                .append("javaMigrationClaim.token", token)
                .append("consultant_id", actor.get("_id"));
        if (mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS).find(claimFilter).first() == null) return null;

        copy.remove("_id");
        copy.remove("id");
        ObjectId newId = new ObjectId();
        copy.put("_id", newId);
        copy.put("orderId", orderId);
        copy.put("threadId", threadId);
        copy.put("consultant_id", text(actor.get("_id")));
        Date now = new Date();
        copy.putIfAbsent("createdAt", now);
        copy.put("updatedAt", now);

        Document sessionInfo = copyDocument(copy.get("session_info"));
        Document price = copyDocument(actor.get("price"));
        sessionInfo.put("platformShare", price.get("platformShare"));
        Document meta = copyDocument(sessionInfo.get("sessionMeta"));
        List<Object> forms = new ArrayList<>();
        addIfPresent(forms, copy.get("request_form"));
        addIfPresent(forms, copy.get("request_form1"));
        addIfPresent(forms, copy.get("request_form2"));
        meta.put("forms", forms);
        sessionInfo.put("sessionMeta", meta);
        copy.put("session_info", sessionInfo);

        mongo.getCollection(Collections.WAITLISTS).insertOne(copy);
        if (waitlistTracking != null) waitlistTracking.saved(copy);
        long matched = mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS).updateOne(claimFilter,
                new Document("$set", new Document("waitlist_id", newId)
                        .append("consultant_id", actor.get("_id")).append("updatedAt", now))
                        .append("$unset", new Document("javaMigrationClaim", ""))).getMatchedCount();
        if (matched != 1) throw new IllegalStateException("Fixed session claim was lost");
        return copy;
    }

    private Document finalizeQuery(Object queryId, String token, Document claimed, Document actor,
                                   String threadId, String orderId, String consultantName) {
        Date now = new Date();
        Document filter = new Document("_id", queryId).append("javaMigrationClaim.token", token)
                .append("consultant_id", text(actor.get("_id")));
        Document update = new Document("$set", new Document("threadId", threadId).append("orderId", orderId)
                        .append("updatedAt", now))
                        .append("$unset", new Document("javaMigrationClaim", ""))
                        .append("$push", new Document("logs", new Document("callStatus",
                                "query accepted by consultant").append("consultantId", text(actor.get("_id")))
                                .append("consultantName", consultantName)
                                .append("timestamp", System.currentTimeMillis())));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document updated = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter, update,
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (updated == null) return null;
        if (waitlistTracking != null) waitlistTracking.updated(previous, update);
        String waitlistId = text(updated.get("_id"));
        outbox.enqueue("CONSULTANT_QUERY_ACCEPTED:" + waitlistId, "CONSULTANT_QUERY_ACCEPTED",
                new Document("waitlistId", waitlistId)
                        .append("userId", text(claimed.get("user_id")))
                        .append("consultantId", text(actor.get("_id")))
                        .append("consultantName", consultantName).append("threadId", threadId));
        return updated;
    }

    private AssignmentResult alreadyAccepted(Document waitlist, Document actor, String ownerId) {
        String actorId = text(actor.get("_id"));
        if (actorId.equals(ownerId)) return resolveAlreadyAcceptedByYou(waitlist, actor);
        Document owner = ownerId == null || ownerId.isBlank() ? null
                : mongo.getCollection(Collections.CONSULTANTS)
                .find(new Document("_id", MongoIds.id(ownerId))).first();
        String name = owner == null ? "Another consultant" : displayName(owner);
        Document data = new Document("waitlist", waitlist)
                .append("acceptedByConsultantId", ownerId == null || ownerId.isBlank() ? null : ownerId)
                .append("acceptedByConsultantName", name);
        return new AssignmentResult(false, "ALREADY_ACCEPTED_BY_OTHER",
                "This query has already been accepted by " + name + ".", data);
    }

    /**
     * Node resolveAlreadyAcceptedByYou: a repeat accept by the owner succeeds; when the claim exists but the
     * chat thread was never attached (a crashed or interrupted first accept) the thread is created now.
     */
    private AssignmentResult resolveAlreadyAcceptedByYou(Document waitlist, Document actor) {
        if (!text(waitlist.get("threadId")).isBlank()) {
            return new AssignmentResult(true, "ALREADY_ACCEPTED_BY_YOU",
                    "You already accepted this query.", new Document("waitlist", waitlist));
        }
        Document claim = copyDocument(waitlist.get("javaMigrationClaim"));
        if (claim.get("claimedAt") instanceof Date claimedAt
                && System.currentTimeMillis() - claimedAt.getTime() < RECOVERY_GRACE_MILLIS) {
            // The first accept request is still creating the thread; recovering now would create a second one.
            return new AssignmentResult(false, null,
                    "Query accept is still being completed. Please retry in a moment.", null);
        }

        String consultantId = text(actor.get("_id"));
        Object waitlistId = waitlist.get("_id");
        try {
            Object userId = waitlist.get("user_id");
            Document user = userId == null || !ObjectId.isValid(text(userId)) ? null
                    : mongo.getCollection(Collections.USERS).find(new Document("_id", new ObjectId(text(userId)))).first();
            if (user == null) throw new IllegalStateException("Query user account not found.");
            String threadId = createQueryThread(user, actor, waitlist.get("request_form"));
            String orderId = text(waitlist.get("orderId"));
            if (orderId.isBlank()) orderId = bookings.nextOrderId();
            String consultantName = displayName(actor);

            Document filter = new Document("_id", waitlistId).append("consultant_id", consultantId)
                    .append("$or", List.of(new Document("threadId", null), new Document("threadId", "")));
            Document update = new Document("$set", new Document("threadId", threadId).append("orderId", orderId)
                    .append("updatedAt", new Date())).append("$unset", new Document("javaMigrationClaim", ""));
            Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
            Document attached = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter, update,
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
            if (attached == null) {
                Document latest = mongo.getCollection(Collections.WAITLISTS)
                        .find(new Document("_id", waitlistId)).first();
                return new AssignmentResult(true, "ALREADY_ACCEPTED_BY_YOU",
                        "You already accepted this query.", new Document("waitlist", latest == null ? waitlist : latest));
            }
            if (waitlistTracking != null) waitlistTracking.updated(previous, update);
            sendQueryGreeting(threadId, user, actor, consultantName);
            String id = text(attached.get("_id"));
            outbox.enqueue("CONSULTANT_QUERY_ACCEPTED:" + id, "CONSULTANT_QUERY_ACCEPTED",
                    new Document("waitlistId", id).append("userId", text(attached.get("user_id")))
                            .append("consultantId", consultantId).append("consultantName", consultantName)
                            .append("threadId", threadId));
            return new AssignmentResult(true, "ALREADY_ACCEPTED_BY_YOU",
                    "You already accepted this query.", new Document("waitlist", attached));
        } catch (RuntimeException failure) {
            return new AssignmentResult(false, "THREAD_CREATE_FAILED", threadFailureMessage(failure), null);
        }
    }

    private void rollbackFixed(Object id, String token) {
        mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS).updateOne(
                new Document("_id", id).append("javaMigrationClaim.token", token),
                new Document("$set", new Document("consultant_id", null).append("updatedAt", new Date()))
                        .append("$unset", new Document("javaMigrationClaim", "")));
    }

    /** Node rollbackQueryClaimIfUnlinked: release the claim and leave an audit log entry. */
    private void rollbackQuery(Object id, String token, String consultantId, String reason) {
        mongo.getCollection(Collections.WAITLISTS).updateOne(
                new Document("_id", id).append("javaMigrationClaim.token", token)
                        .append("consultant_id", consultantId),
                new Document("$set", new Document("consultant_id", null).append("updatedAt", new Date()))
                        .append("$unset", new Document("javaMigrationClaim", ""))
                        .append("$push", new Document("logs", new Document("callStatus",
                                "query thread creation failed - claim rolled back")
                                .append("consultantId", consultantId)
                                .append("reason", reason == null || reason.isBlank() ? "unknown" : reason)
                                .append("timestamp", System.currentTimeMillis()))));
    }

    private Map<String, Object> consultantSummary(Document actor) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("_id", text(actor.get("_id")));
        result.put("profileImage", actor.get("profileImage"));
        result.put("name", displayName(actor));
        return result;
    }

    private String successfulData(Map<String, Object> response, String error) {
        if (response == null || !Boolean.TRUE.equals(response.get("success")) || response.get("data") == null) {
            throw new IllegalStateException(error);
        }
        return text(response.get("data"));
    }

    private Document require(String collection, Object id, String message) {
        Document result = mongo.getCollection(collection).find(new Document("_id", MongoIds.id(id))).first();
        if (result == null) throw new IllegalStateException(message);
        return result;
    }
    private Object validatedId(String value) {
        if (value == null || !ObjectId.isValid(value)) {
            throw new IllegalArgumentException("Valid waitlistId is required");
        }
        return new ObjectId(value);
    }
    private String requiredActor(Document actor) {
        String id = actor == null ? "" : text(actor.get("_id"));
        if (id.isBlank()) throw new IllegalStateException("Consultant not found");
        return id;
    }
    private String displayName(Document actor) {
        String name = text(actor.get("accountName"));
        return name.isBlank() ? "Another consultant" : name;
    }
    @SuppressWarnings("unchecked")
    private Document copyDocument(Object value) {
        if (value instanceof Document document) return new Document(document);
        if (value instanceof Map<?, ?> map) return new Document((Map<String, Object>) map);
        return new Document();
    }
    private void addIfPresent(List<Object> target, Object value) { if (value != null) target.add(value); }
    private static String text(Object value) { return value == null ? "" : String.valueOf(value); }
}
