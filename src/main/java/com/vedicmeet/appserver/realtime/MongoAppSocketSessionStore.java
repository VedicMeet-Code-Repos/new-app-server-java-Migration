package com.vedicmeet.appserver.realtime;

import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.discovery.TimerReadService;
import com.vedicmeet.appserver.remedystudio.RemedyStudioStore;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.session.PostSessionChatRules;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Mongo/Redis implementation of the remaining {@code /app} namespace session operations. */
@Repository
public class MongoAppSocketSessionStore implements AppSocketSessionStore {

    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final List<String> ACTIVE_USER_WAITLIST =
            List.of("waiting", "blocked", "missed", "initiated");

    private final MongoTemplate mongo;
    private final TimerReadService timers;
    private final AppConstants constants;
    private final CallIntegrationOutboxService outbox;
    private WaitlistEntryTrackingService waitlistTracking;

    public MongoAppSocketSessionStore(MongoTemplate mongo, TimerReadService timers,
                                      AppConstants constants, CallIntegrationOutboxService outbox) {
        this.mongo = mongo;
        this.timers = timers;
        this.constants = constants;
        this.outbox = outbox;
    }

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    @Override
    public Document masterChatControl() {
        return col(Collections.MASTERS).find(new Document())
                .projection(new Document("consultantOnGoingSessionControlChatProps", 1)).first();
    }

    @Override
    public long completedPrivateCount(String userId) {
        return col(Collections.WAITLISTS).countDocuments(new Document("user_id", userId)
                .append("used_for", "private_call").append("status", "completed"));
    }

    @Override
    public Participants participants(String waitlistId, String role, String actorId) {
        Document filter = idFilter(waitlistId);
        if (Role.USER.equals(role)) filter.append("user_id", actorId);
        else if (Role.CONSULTANT.equals(role)) filter.append("consultant_id", actorId);
        else return null;
        Document waitlist = col(Collections.WAITLISTS).find(filter).first();
        return waitlist == null ? null : new Participants(waitlist,
                text(waitlist.get("user_id")), text(waitlist.get("consultant_id")));
    }

    @Override
    public Participants activeParticipants(String role, String actorId, String targetId) {
        Document filter = new Document("status", "progress");
        if (Role.USER.equals(role)) filter.append("user_id", actorId).append("consultant_id", targetId);
        else if (Role.CONSULTANT.equals(role)) filter.append("consultant_id", actorId).append("user_id", targetId);
        else return null;
        Document waitlist = col(Collections.WAITLISTS).find(filter).first();
        return waitlist == null ? null : new Participants(waitlist,
                text(waitlist.get("user_id")), text(waitlist.get("consultant_id")));
    }

    @Override
    public Document consultantDetails(String consultantId) {
        return col(Collections.CONSULTANTS).find(new Document("_id", id(consultantId)))
                .projection(new Document("_id", 1).append("name", 1).append("accountName", 1)
                        .append("profileImage", 1).append("sessionsStatus", 1)).first();
    }

    @Override public Document sessionUser(String userId) {
        return withMedia(col(Collections.USERS).find(new Document("_id", id(userId))).first());
    }

    @Override public Document sessionConsultant(String consultantId) {
        return withMedia(col(Collections.CONSULTANTS).find(new Document("_id", id(consultantId))).first());
    }

    @Override
    public List<Document> blockedChatRanges(String userId, String consultantId) {
        List<Document> rows = col(Collections.WAITLISTS).find(new Document("user_id", userId)
                        .append("consultant_id", consultantId).append("status", "completed")
                        .append("session_info.canConsultantAccessHistory", false)
                        .append("timeLap.startTime", new Document("$exists", true))
                        .append("timeLap.endTime", new Document("$exists", true)))
                .projection(new Document("timeLap.startTime", 1).append("timeLap.endTime", 1))
                .into(new ArrayList<>());
        List<Document> result = new ArrayList<>();
        for (Document row : rows) {
            Document lap = doc(row.get("timeLap"));
            result.add(new Document("startTime", lap.get("startTime"))
                    .append("endTime", lap.get("endTime")));
        }
        return result;
    }

    @Override
    public List<Document> userWaitlists(String userId) {
        List<Document> waitlists = col(Collections.WAITLISTS).find(new Document("user_id", userId)
                        .append("status", new Document("$in", ACTIVE_USER_WAITLIST))
                        .append("used_for", "private_call"))
                .into(new ArrayList<>());
        List<Document> result = new ArrayList<>();
        for (Document entry : waitlists) {
            String consultantId = text(entry.get("consultant_id"));
            Document consultant = consultantDetails(consultantId);
            Document busy = col(Collections.WAITLISTS).find(new Document("consultant_id", consultantId)
                    .append("status", "progress")).projection(new Document("_id", 1)
                    .append("used_for", 1)).first();
            long currentRemaining = 0;
            boolean consultantBusy = false;
            String currentType = null;
            if (busy != null) {
                String timerId = text(busy.get("_id")) + ":duration";
                long remaining = timers.getRemainingTime(timerId);
                if (timers.isTimerActive(timerId) && remaining > 0) {
                    consultantBusy = true;
                    currentRemaining = remaining;
                    // Node uses the queued row's type here, not the progressing row's type.
                    currentType = entry.getString("used_for");
                }
            }

            List<Document> queue = col(Collections.WAITLISTS).find(new Document("consultant_id", consultantId)
                            .append("status", "waiting")
                            .append("used_for", new Document("$in", List.of("private_call", "session")))
                            .append("user_id", new Document("$ne", userId)))
                    .sort(new Document("priority", -1).append("createdAt", -1))
                    .into(new ArrayList<>());
            long totalWait = queue.stream().mapToLong(row -> whole(row.get("requested_time"))).sum();

            // Production Node excludes the current user before searching this list, so position is
            // always zero. Preserve that response quirk until the mobile contract is versioned.
            int userPosition = 0;
            long estimated = currentRemaining;
            Document consultantInfo = consultant == null ? new Document() : consultant;
            Object image = media(consultantInfo.get("profileImage"));
            Document state = new Document("hasActiveSession", consultantBusy)
                    .append("sessionType", currentType).append("waitlistQueueLength", queue.size())
                    .append("estimatedWaitTime", estimated)
                    .append("currentSessionTimeRemaining", currentRemaining)
                    .append("userPositionInQueue", userPosition);
            result.add(new Document("waitlistId", entry.get("_id"))
                    .append("consultant_id", consultantId)
                    .append("consultant_name", consultantInfo.get("accountName"))
                    .append("consultant_image", image)
                    .append("consultant_sessionsStatus", consultantInfo.get("sessionsStatus"))
                    .append("status", entry.get("status")).append("used_for", entry.get("used_for"))
                    .append("requested_time", entry.get("requested_time"))
                    .append("session_info", entry.get("session_info"))
                    .append("threadId", entry.get("threadId")).append("position", userPosition)
                    // Node also double-adds currentRemainingTime; this is wire-compatible on purpose.
                    .append("estimatedWaitTime", estimated + currentRemaining)
                    .append("currentSessionRemainingTime", currentRemaining)
                    .append("totalWaitlistTime", totalWait).append("isConsultantBusy", consultantBusy)
                    .append("queueLength", queue.size()).append("detailedState", state));
        }
        return result;
    }

    @Override
    public Document progressingUserWaitlist(String userId) {
        Document waitlist = col(Collections.WAITLISTS).find(new Document("user_id", userId)
                .append("status", "progress")
                .append("used_for", new Document("$in", List.of("private_call", "session")))).first();
        return enrichProgress(waitlist, true);
    }

    @Override
    public Document progressingConsultantWaitlist(String consultantId) {
        Document waitlist = col(Collections.WAITLISTS).find(new Document("consultant_id", consultantId)
                .append("status", "progress")).first();
        return enrichProgress(waitlist, false);
    }

    @Override
    public List<Document> fixedSessionWaitlists(String userId) {
        return col(Collections.FIXED_SESSION_WAITLISTS).find(new Document("user_id", id(userId))
                        .append("for", "fixed_session").append("status", "waiting"))
                .sort(new Document("createdAt", -1)).into(new ArrayList<>());
    }

    @Override
    public boolean appendSessionSwitchLog(String waitlistId, String role, String actorId, String channel) {
        Document filter = idFilter(waitlistId).append("status", "progress");
        if (Role.USER.equals(role)) filter.append("user_id", actorId);
        else if (Role.CONSULTANT.equals(role)) filter.append("consultant_id", actorId);
        else return false;
        return updateWaitlist(filter,
                new Document("$push", new Document("logs", new Document("callStatus",
                        "Session switched to " + channel).append("timestamp", new Date())))) == 1;
    }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public Document cancelWaitlist(String waitlistId, String userId, String reason) {
        requireCancellationTransaction();
        Date now = new Date();
        Document filter = idFilter(waitlistId).append("user_id", userId)
                .append("status", new Document("$in", List.of("waiting", "missed")));
        Document update = new Document("$set", new Document("status", "canceled").append("updatedAt", now))
                .append("$push", new Document("logs", new Document("callStatus",
                        blank(reason) ? "cancelled : user cancelled" : reason)
                        .append("cancelledBy", "user").append("timestamp", now)));
        Document entry = findOneAndUpdateWaitlist(filter, update,
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (entry == null) return null;

        // Current Node cancelOfferFromWaitlist intentionally preserves all usage counters.
        // Booking did not consume this discount; cancellation must not undo a past completed call.
        refundScheduledWaitlist(entry, userId);

        String consultantId = text(entry.get("consultant_id"));
        if (!consultantId.isBlank()) {
            Document form = doc(entry.get("request_form"));
            String name = (text(form.get("firstName")) + " " + text(form.get("lastName"))).trim();
            if (name.isBlank()) name = "User";
            Document notification = new Document("targetId", consultantId).append("targetType", "cons")
                    .append("title", "Waitlist Update")
                    .append("body", name + " has left your waitlist.")
                    .append("data", new Document("screen", "waitlist"));
            outbox.enqueue("APP_PUSH:WAITLIST_CANCEL:" + waitlistId,
                    "APP_PUSH_NOTIFICATION", notification);
        }
        outbox.enqueue("APP_INTERAKT:WAITLIST_CANCEL:" + waitlistId, "APP_INTERAKT_EVENT",
                new Document("eventName", "cancel_consultation_by_user")
                        .append("userId", userId).append("phone", "")
                        .append("eventProperties", new Document("consultant_id", consultantId)));
        return entry;
    }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public Document cancelFixedSession(String waitlistId, String userId, String reason) {
        requireCancellationTransaction();
        Date now = new Date();
        Document entry = col(Collections.FIXED_SESSION_WAITLISTS).findOneAndUpdate(idFilter(waitlistId)
                        .append("user_id", id(userId)).append("status", "waiting"),
                new Document("$set", new Document("status", "canceled").append("logs", List.of(
                        new Document("callStatus", blank(reason) ? "cancelled : user cancelled" : reason)
                                .append("cancelledBy", "user").append("timestamp", now)))
                        .append("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (entry == null) return null;
        double refund = number(doc(doc(entry.get("waitlistCopy")).get("session_info")).get("holdAmount"));
        if (refund > 0) refund(userId, waitlistId, refund);
        return entry;
    }

    @Override
    public Document rejoinWaitlist(String waitlistId, String consultantId, String userId) {
        Document participant = idFilter(waitlistId).append("user_id", userId)
                .append("consultant_id", consultantId);
        Document active = col(Collections.WAITLISTS).find(new Document(participant)
                .append("status", new Document("$in", List.of("waiting", "progress")))).first();
        if (active != null) return active;
        Document filter = new Document(participant)
                .append("status", new Document("$in", List.of("missed", "canceled", "blocked")));
        Document update = new Document("$set", new Document("status", "waiting").append("updatedAt", new Date()))
                .append("$push", new Document("logs", new Document("callStatus", "user_joined_waitlist")
                        .append("timestamp", new Date())));
        return findOneAndUpdateWaitlist(filter, update,
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
    }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public MessageClaim claimWaitlistMessage(String waitlistId, String role, String actorId, String message) {
        return claimWaitlistMessage(waitlistId, role, actorId, message, Instant.now());
    }

    @Override
    public Map<String, Object> remedyMessagePermission(String waitlistId, String role, String actorId,
                                                        boolean remedy, String orderId, String threadId) {
        if (!blank(waitlistId)) {
            Participants participants = participants(waitlistId, role, actorId);
            if (participants == null) return Map.of("canSend", false, "message", "Session record not found");
            Document waitlist = participants.waitlist();
            if (!"remedy_session".equals(waitlist.get("used_for"))) return null;
            String savedOrder = text(waitlist.get("orderId"));
            String savedThread = text(waitlist.get("threadId"));
            if ((!blank(orderId) && !blank(savedOrder) && !orderId.equals(savedOrder))
                    || (!blank(threadId) && !blank(savedThread) && !threadId.equals(savedThread))) {
                return Map.of("canSend", false, "message", "Remedy session does not match");
            }
            if (blank(orderId)) orderId = savedOrder;
            if (blank(threadId)) threadId = savedThread;
            remedy = true;
        }
        if (!remedy && blank(orderId)) return null;
        if ((!Role.USER.equals(role) && !Role.CONSULTANT.equals(role))
                || blank(actorId) || !ObjectId.isValid(actorId)) {
            return Map.of("canSend", false, "message", "Remedy session not found");
        }
        Document filter = new Document("paymentStatus", "PAID")
                .append("orderStatus", new Document("$in", List.of("CONFIRMED", "COMPLETED")));
        if (!blank(orderId)) {
            if (!ObjectId.isValid(orderId)) return Map.of("canSend", false, "message", "Remedy session not found");
            filter.put("_id", new ObjectId(orderId));
        } else if (blank(threadId)) {
            return Map.of("canSend", false, "message", "Remedy session not found");
        }
        if (!blank(threadId)) {
            Object thread = ObjectId.isValid(threadId)
                    ? new Document("$in", List.of(threadId, new ObjectId(threadId))) : threadId;
            filter.put("threadId", thread);
        }
        ObjectId actor = new ObjectId(actorId);
        if (Role.USER.equals(role)) filter.put("userId", actor);
        else filter.put("$or", List.of(new Document("performerConsultantId", actor),
                new Document("performerMode", "SELF").append("referringConsultantId", actor)));
        Document order = col(RemedyStudioStore.ORDERS).find(filter)
                .sort(new Document("orderStatus", -1).append("createdAt", -1)).first();
        if (order == null) return Map.of("canSend", false, "message", "Remedy session not found");
        if ("COMPLETED".equals(order.get("orderStatus"))) {
            return Map.of("canSend", false, "isReadOnly", true, "isRemedySession", true,
                    "message", "This remedy service has been completed and chat is now read-only.");
        }
        if (!"CONFIRMED".equals(order.get("orderStatus"))) {
            return Map.of("canSend", false, "message", "Remedy session is not active");
        }
        return Map.of("canSend", true, "isRemedySession", true, "remainingMessages", -1);
    }

    /**
     * Node PostSessionChatService.validateAndRecordMessage (554e0d9): tier rules from
     * user_consultant_stats, per-role counters, query chats, then the recipient push. The status is read,
     * but the counter itself is claimed with a guarded atomic update, so two racing sends can never both
     * take the last message. Both participants may send; anyone else is rejected.
     */
    MessageClaim claimWaitlistMessage(String waitlistId, String role, String actorId, String message, Instant now) {
        boolean consultant = Role.CONSULTANT.equals(role);
        if (!consultant && !Role.USER.equals(role)) return null;
        Participants p = participants(waitlistId, role, actorId);
        if (p == null) return rejected("Session record not found");
        Document waitlist = p.waitlist();
        String usedFor = text(waitlist.get("used_for"));
        // Remedy chats are authorized separately using the order state.
        if ("remedy_session".equals(usedFor)) return null;

        boolean query = "query".equals(usedFor);
        Document stats = query ? null : statsRow(p);
        Map<String, Object> status = PostSessionChatRules.status(waitlist, stats, consultant ? "cons" : "user", now);
        if (!Boolean.TRUE.equals(status.get("canSend"))) {
            Object reason = status.get("reason");
            return rejected(reason == null ? "Message limit reached or chat window expired" : text(reason));
        }
        if (query && !consultant && PostSessionChatRules.lineCount(message) > 2) {
            return rejected(PostSessionChatRules.QUERY_TWO_LINE_REJECTION);
        }

        String side = consultant ? "consultantSent" : "userSent";
        boolean daily = Boolean.TRUE.equals(status.get("isDaily"));
        long sentBefore = status.get("myMessagesSent") instanceof Number n ? n.longValue() : 0;
        String scope;
        Document claimed;
        if (query) {
            scope = "q";
            int limit = PostSessionChatRules.QUERY_MESSAGE_LIMIT;
            Document inc = new Document("session_info.queryChat." + side, 1)
                    .append("session_info.postSessionChat." + side, 1);
            if (consultant) inc.append("session_info.messageLimit", -1);
            claimed = col(Collections.WAITLISTS).findOneAndUpdate(
                    new Document(participantFilter(waitlistId, role, actorId))
                            .append("$or", counterGuard("session_info.queryChat." + side, limit)),
                    new Document("$inc", inc).append("$set", new Document("updatedAt", new Date())),
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
            if (claimed != null && consultant) recordFirstQueryReply(claimed);
        } else if (daily) {
            String today = PostSessionChatRules.todayKeyIst(now);
            scope = today;
            Object userOid = id(p.userId());
            Object consultantOid = id(p.consultantId());
            int limit = PostSessionChatRules.rule(text(status.get("tier"))).limit(consultant);
            col(Collections.USER_CONSULTANT_STATS).updateOne(
                    new Document("userId", userOid).append("consultantId", consultantOid)
                            .append("dailyChat.date", new Document("$ne", today)),
                    new Document("$set", new Document("dailyChat.date", today)
                            .append("dailyChat.consultantSent", 0).append("dailyChat.userSent", 0)));
            Document statsClaim = col(Collections.USER_CONSULTANT_STATS).findOneAndUpdate(
                    new Document("userId", userOid).append("consultantId", consultantOid)
                            .append("dailyChat.date", today)
                            .append("$or", counterGuard("dailyChat." + side, limit)),
                    new Document("$inc", new Document("dailyChat." + side, 1)),
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
            claimed = statsClaim == null ? null : waitlist;
        } else {
            scope = "s";
            int limit = PostSessionChatRules.rule(text(status.get("tier"))).limit(consultant);
            Document inc = new Document("session_info.postSessionChat." + side, 1);
            // Keep the legacy messageLimit in step for older clients (Node does the same).
            if (consultant) inc.append("session_info.messageLimit", -1);
            claimed = col(Collections.WAITLISTS).findOneAndUpdate(
                    new Document(participantFilter(waitlistId, role, actorId))
                            .append("$or", counterGuard("session_info.postSessionChat." + side, limit)),
                    new Document("$inc", inc).append("$set", new Document("updatedAt", new Date())),
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        }
        if (claimed == null) return rejected("Message limit reached");

        long remainingBefore = status.get("myMessagesRemaining") instanceof Number n ? n.longValue() : 1;
        int remaining = (int) Math.max(0, (remainingBefore == 0 ? 1 : remainingBefore) - 1);
        enqueueRecipientPush(claimed, waitlistId, consultant, message, scope + ":" + side + ":" + (sentBefore + 1));
        return new MessageClaim(claimed, remaining);
    }

    /** Server-visible status for {@code room_remaining_time} on a completed session (participants only). */
    @Override
    public Map<String, Object> postSessionChatStatus(String waitlistId, String role, String actorId) {
        if (!Role.CONSULTANT.equals(role) && !Role.USER.equals(role)) return null;
        Participants p = participants(waitlistId, role, actorId);
        if (p == null || !"completed".equals(p.waitlist().get("status"))) return null;
        boolean query = "query".equals(p.waitlist().get("used_for"));
        return PostSessionChatRules.status(p.waitlist(), query ? null : statsRow(p),
                Role.CONSULTANT.equals(role) ? "cons" : "user", Instant.now());
    }

    private Document statsRow(Participants p) {
        if (!ObjectId.isValid(p.userId()) || !ObjectId.isValid(p.consultantId())) return null;
        return col(Collections.USER_CONSULTANT_STATS).find(new Document("userId", new ObjectId(p.userId()))
                .append("consultantId", new ObjectId(p.consultantId()))).first();
    }

    private Document participantFilter(String waitlistId, String role, String actorId) {
        return idFilter(waitlistId).append(Role.USER.equals(role) ? "user_id" : "consultant_id", actorId);
    }

    /** Counter below the limit, or not yet created (Node $inc creates it). */
    private List<Document> counterGuard(String field, int limit) {
        return List.of(new Document(field, new Document("$lt", limit)),
                new Document(field, new Document("$exists", false)));
    }

    private MessageClaim rejected(String reason) { return new MessageClaim(null, 0, reason); }

    /** Node: the first consultant reply of a query records the response time once. */
    private void recordFirstQueryReply(Document updated) {
        List<?> logs = updated.get("logs") instanceof List<?> l ? l : List.of();
        boolean alreadyLogged = false;
        Object acceptedAt = null;
        for (Object entry : logs) {
            if (!(entry instanceof Document log)) continue;
            if ("consultant first message sent".equals(log.get("callStatus"))) alreadyLogged = true;
            if (acceptedAt == null && "query accepted by consultant".equals(log.get("callStatus")))
                acceptedAt = log.get("timestamp");
        }
        if (alreadyLogged) return;
        long accepted = acceptedAt instanceof Number n ? n.longValue()
                : acceptedAt instanceof Date d ? d.getTime()
                : updated.get("updatedAt") instanceof Date u ? u.getTime() : System.currentTimeMillis();
        long nowMs = System.currentTimeMillis();
        long responseSeconds = Math.max(0, Math.round((nowMs - accepted) / 1000.0));
        // Idempotent: only the update that still finds no such log writes it.
        col(Collections.WAITLISTS).updateOne(
                new Document("_id", updated.get("_id")).append("logs.callStatus",
                        new Document("$ne", "consultant first message sent")),
                new Document("$push", new Document("logs", new Document("callStatus", "consultant first message sent")
                        .append("timestamp", nowMs).append("responseTimeSeconds", responseSeconds)
                        .append("consultantId", text(updated.get("consultant_id")))))
                        .append("$set", new Document("session_info.queryChat.firstMessageResponseTimeSeconds",
                                responseSeconds)));
    }

    private void enqueueRecipientPush(Document claimed, String waitlistId, boolean consultantSent,
                                      String message, String key) {
        if (consultantSent) {
            Document consultant = consultantDetails(text(claimed.get("consultant_id")));
            String consultantName = consultant == null ? "Consultant" : text(consultant.get("accountName"));
            if (consultantName.isBlank()) consultantName = "Consultant";
            String body = consultantName + " : " + (blank(message) ? "Sent a message" : message);
            Document data = new Document("screen", "OnCallEndScreen")
                    .append("params", new Document("waitlistId", waitlistId)
                            .append("roomId", claimed.get("threadId")).append("channel", "chat")
                            .append("callStatus", claimed.get("status")))
                    .append("waitlistId", waitlistId).append("roomId", claimed.get("threadId"))
                    .append("channel", "chat").append("callStatus", claimed.get("status"))
                    .append("permissions", postChatPermissions());
            outbox.enqueue("APP_PUSH:POST_CHAT:" + waitlistId + ":" + key,
                    "APP_PUSH_NOTIFICATION", new Document("targetId", claimed.get("user_id"))
                            .append("targetType", "user").append("title", "Vedic Meet")
                            .append("body", body).append("data", data));
            return;
        }
        // Node: a user's follow-up now reaches the consultant as a chat_message push.
        String userName = text(doc(claimed.get("request_form")).get("firstName"));
        if (userName.isBlank()) userName = "User";
        outbox.enqueue("APP_PUSH:POST_CHAT:" + waitlistId + ":" + key,
                "APP_PUSH_NOTIFICATION", new Document("targetId", claimed.get("consultant_id"))
                        .append("targetType", "cons").append("title", userName + " sent a message!")
                        .append("body", blank(message) ? "You have received a new follow-up message." : message)
                        .append("data", new Document("type", "chat_message")
                                .append("threadId", claimed.get("threadId")).append("waitlistId", waitlistId)));
    }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public MessageClaim claimLeaveMessage(String consultantId, String userId, String role, String actorId) {
        String limitField;
        String targetType;
        String targetId;
        if (Role.USER.equals(role) && userId.equals(actorId)) {
            limitField = "userMessageLimit";
            targetType = "cons";
            targetId = consultantId;
        } else if (Role.CONSULTANT.equals(role) && consultantId.equals(actorId)) {
            limitField = "consMessageLimit";
            targetType = "user";
            targetId = userId;
        } else return null;

        Document mapping = col(Collections.CONSULTANT_LEAVE_MESSAGE_MAPPINGS).findOneAndUpdate(
                new Document("user_id", userId).append("consultant_id", consultantId)
                        .append("isDeleted", false).append(limitField, new Document("$gt", 0)),
                new Document("$inc", new Document(limitField, -1)).append("$set",
                        new Document("updatedAt", new Date())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (mapping == null) return null;
        int remaining = (int) whole(mapping.get(limitField));
        Document data = new Document("screen", "LeaveAMessageChatScreen")
                .append("threadId", mapping.get("thread_id")).append("consultantId", consultantId)
                .append("waitlistId", mapping.get("waitlist_id")).append("userId", userId)
                .append("fromScreen", "useSupportList");
        String title = Role.USER.equals(role) ? "User sent a message!" : "Vedic Meet";
        String body;
        if (Role.USER.equals(role)) body = "User has sent a message to you";
        else {
            Document consultant = consultantDetails(consultantId);
            String name = consultant == null ? "Consultant" : text(consultant.get("accountName"));
            body = (name.isBlank() ? "Consultant" : name) + " has left a message for you.";
        }
        outbox.enqueue("APP_PUSH:LEAVE_MESSAGE:" + text(mapping.get("_id")) + ":" + role + ":" + remaining,
                "APP_PUSH_NOTIFICATION", new Document("targetId", targetId)
                        .append("targetType", targetType).append("title", title)
                        .append("body", body).append("data", data));
        return new MessageClaim(mapping, remaining);
    }

    @Override
    public void updatePresence(String role, String actorId, String status, double connectionSeconds) {
        if (!Role.USER.equals(role) && !Role.CONSULTANT.equals(role)) return;
        String collection = Role.USER.equals(role) ? Collections.USERS : Collections.CONSULTANTS;
        Date now = new Date();
        col(collection).updateOne(new Document("_id", id(actorId)),
                new Document("$set", new Document("isActive", status).append("updatedAt", now))
                        .append("$push", new Document("logs.app", new Document("$each", List.of(
                                new Document("timestamp", now).append("status", status)))
                                .append("$slice", -20))));
        if (!"offline".equals(status) || connectionSeconds <= 0) return;
        updateDailyPresence(role, actorId, connectionSeconds, now);
    }

    private void updateDailyPresence(String role, String actorId, double seconds, Date now) {
        LocalDate today = LocalDate.now(UTC);
        String day = today.getDayOfMonth() + "-" + today.getMonthValue() + "-" + today.getYear();
        Document key = new Document("userType", Role.CONSULTANT.equals(role) ? "cons" : "user")
                .append("userID", id(actorId)).append("for", "app_online").append("day", day);
        Date eligibleBefore = new Date(now.getTime() - 60_000L);
        Document updated = col(Collections.STATS).findOneAndUpdate(new Document(key).append("$or", List.of(
                        new Document("updatedAt", new Document("$lte", eligibleBefore)),
                        new Document("updatedAt", new Document("$exists", false)))),
                new Document("$inc", new Document("totalTime", seconds))
                        .append("$push", new Document("activity", new Document("totalTime", seconds)
                                .append("at", now))).append("$set", new Document("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (updated != null || col(Collections.STATS).countDocuments(key) > 0) return;
        try {
            col(Collections.STATS).insertOne(new Document(key).append("totalTime", seconds)
                    .append("activity", List.of(new Document("totalTime", seconds).append("at", now)))
                    .append("createdAt", now).append("updatedAt", now));
        } catch (MongoWriteException duplicate) {
            if (duplicate.getError().getCode() != 11000) throw duplicate;
        }
    }

    private Document enrichProgress(Document waitlist, boolean includeConsultant) {
        if (waitlist == null) return null;
        String timerId = text(waitlist.get("_id")) + ":duration";
        long remaining = timers.getRemainingTime(timerId);
        if (!timers.isTimerActive(timerId)) return null;
        Document copy = new Document(waitlist);
        copy.append("accessbilities", accessibilities(waitlist));
        if (includeConsultant) {
            Document consultant = consultantDetails(text(waitlist.get("consultant_id")));
            Document info = new Document("name", consultant == null ? null : consultant.get("accountName"))
                    .append("profileImage", consultant == null ? null : media(consultant.get("profileImage")));
            copy.append("consultantDetails", consultant == null ? List.of() : List.of(consultant))
                    .append("consultantInfo", info);
        }
        return new Document("remainingTime", remaining).append("waitlist", copy);
    }

    private List<String> accessibilities(Document waitlist) {
        List<String> result = new ArrayList<>(List.of("chat"));
        Document session = doc(waitlist.get("session_info"));
        Document coupon = doc(waitlist.get("coupon"));
        String couponId = text(coupon.get("_id"));
        String mode = text(session.get("mode"));
        if ("67d195c835f0c73d7a488f7d".equals(couponId)) return result;
        if ("session".equals(waitlist.getString("used_for")) || "video".equals(mode)) {
            result.add("audio"); result.add("video");
        } else if ("audio".equals(mode) || "chat".equals(mode)
                || "680218a0e65f3c49bcc45cc2".equals(couponId)) result.add("audio");
        return result;
    }

    private void requireCancellationTransaction() {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                || !org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(mongo.getMongoDatabaseFactory())) {
            throw new IllegalStateException("SESSION_CANCELLATION_TRANSACTION_REQUIRED");
        }
    }

    private void refundScheduledWaitlist(Document entry, String userId) {
        if (!"session".equals(entry.getString("used_for"))) return;
        Document session = doc(entry.get("session_info"));
        double refund = number(doc(session.get("sessionMeta")).get("sessionTimeInMinutes"))
                * number(session.get("price"));
        if (refund > 0) refund(userId, text(entry.get("_id")), refund);
    }

    private void refund(String userId, String waitlistId, double amount) {
        Date now = new Date();
        col(Collections.USERS).updateOne(new Document("_id", id(userId)),
                new Document("$inc", new Document("wallet", amount)));
        col(Collections.WALLET_TRANSACTIONS).insertOne(new Document("userId", id(userId))
                .append("userType", "user").append("transactionFor", "refund")
                .append("coins", amount).append("transactionType", 0)
                .append("isConsTransfer", false).append("meta", new Document("sessionId", waitlistId))
                .append("createdAt", now).append("updatedAt", now));
    }

    private Document postChatPermissions() {
        return new Document("canShareFiles", false).append("canUserPost", false)
                .append("canShareAudio", false).append("canShareVideo", false)
                .append("canAccessGallery", true).append("canAccessEndCall", false);
    }

    private Object media(Object value) {
        if (value == null || text(value).isBlank()) return value;
        String image = text(value);
        return image.matches("(?i)^https?://.*") ? image : constants.mediaUrl + image.replaceFirst("^/", "");
    }

    private Document withMedia(Document source) {
        if (source == null) return null;
        Document copy = new Document(source);
        Object image = copy.get("profileImage");
        // Node get-session-details only treats https as already absolute.
        if (image != null && !text(image).isBlank() && !text(image).startsWith("https")) {
            copy.put("profileImage", constants.mediaUrl + text(image).replaceFirst("^/", ""));
        }
        return copy;
    }

    private MongoCollection<Document> col(String name) { return mongo.getCollection(name); }
    private Document findOneAndUpdateWaitlist(Document filter, Document update,
                                              FindOneAndUpdateOptions options) {
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document changed = col(Collections.WAITLISTS).findOneAndUpdate(filter, update, options);
        if (changed != null && waitlistTracking != null) waitlistTracking.updated(previous, update);
        return changed;
    }

    private long updateWaitlist(Document filter, Document update) {
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        long modified = col(Collections.WAITLISTS).updateOne(filter, update).getModifiedCount();
        if (modified > 0 && waitlistTracking != null) waitlistTracking.updated(previous, update);
        return modified;
    }

    private Document idFilter(String value) { return new Document("_id", id(value)); }
    private Object id(Object value) {
        if (value instanceof ObjectId) return value;
        String candidate = text(value);
        return ObjectId.isValid(candidate) ? new ObjectId(candidate) : value;
    }
    private Document doc(Object value) { return value instanceof Document d ? d : new Document(); }
    private String text(Object value) { return value == null ? "" : String.valueOf(value); }
    private boolean blank(String value) { return value == null || value.isBlank(); }
    private long whole(Object value) {
        if (value instanceof Number n) return n.longValue();
        try { return value == null ? 0 : Long.parseLong(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return 0; }
    }
    private double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        try { return value == null ? 0 : Double.parseDouble(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return 0; }
    }
}
