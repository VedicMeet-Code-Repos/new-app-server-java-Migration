package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.util.Date;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Mongo/Redis implementation of the production call-completion effects. */
@Repository
public class MongoRedisCallCompletionStore implements CallCompletionStore {

    private static final Logger log = LoggerFactory.getLogger(MongoRedisCallCompletionStore.class);
    private static final DefaultRedisScript<Long> RELEASE_CONSULTANT = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end",
            Long.class);

    private final MongoTemplate mongo;
    private final StringRedisTemplate redis;
    private final JavaCallTimerService timers;
    private final SocketEventPublisher events;
    private final PushNotificationService push;
    private final CallContinuationService continuation;
    private WaitlistEntryTrackingService waitlistTracking;

    @org.springframework.beans.factory.annotation.Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    public MongoRedisCallCompletionStore(MongoTemplate mongo, StringRedisTemplate redis,
                                         JavaCallTimerService timers, SocketEventPublisher events,
                                         PushNotificationService push,
                                         CallContinuationService continuation) {
        this.mongo = mongo;
        this.redis = redis;
        this.timers = timers;
        this.events = events;
        this.push = push;
        this.continuation = continuation;
    }

    @Override
    public Map<String, String> getCallHash(String roomId) {
        Map<Object, Object> raw = redis.opsForHash().entries(roomId);
        Map<String, String> result = new LinkedHashMap<>();
        raw.forEach((key, value) -> result.put(String.valueOf(key), String.valueOf(value)));
        return result;
    }

    @Override public Document findWaitlist(String roomId) { return findById(Collections.WAITLISTS, roomId); }
    @Override public Document findUser(String userId) { return findById(Collections.USERS, userId); }
    @Override public Document findConsultant(String consultantId) { return findById(Collections.CONSULTANTS, consultantId); }
    @Override public Document findOfferVariant(Object variantId) { return findById(Collections.OFFER_VARIANTS, variantId); }
    @Override public Document findV2Coupon(Object couponId) { return findById(Collections.V2_COUPONS, couponId); }
    @Override public Document findMaster() {
        return mongo.getCollection(Collections.MASTERS).find(new Document())
                .projection(new Document("consultantOnGoingSessionControlChatProps", 1)).first();
    }

    @Override
    public CompletionPolicy evaluateCompletionPolicy(String consultantId, String callEndedBy,
                                                       Document waitlist) {
        // Both conditional blocks are COMMENTED OUT in production 735a12d call.js
        // handleCallTimeout (conversion payout withholding and device-token replay).
        // Do not activate historical KT behavior while porting the current executable code.
        return new CompletionPolicy(false,false,null);
    }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public ApplyResult claimAndApply(String roomId, String userId, String consultantId,
                                     String callStatus, String callEndedBy, Amounts amounts,
                                     Document waitlist, Document user, Document consultant,
                                     CompletionPolicy policy) {
        return applyClaim(roomId, userId, consultantId, callStatus, callEndedBy, amounts,
                waitlist, user, consultant, policy, null,null,null,CallCompletionEvidence.from(waitlist,new Date()));
    }

    @Override @Transactional(transactionManager="mongoTransactionManager")
    public ApplyResult claimBoundAndApply(String room,String userId,String consultantId,String status,String endedBy,Amounts amounts,
            Document row,Document user,Document consultant,CompletionPolicy policy,CallCompletionEvidence proof){
        if(proof==null || !proof.matches(row) || !room.equals(proof.roomId()) || !userId.equals(proof.userId()) || !consultantId.equals(proof.consultantId()))
            throw new IllegalArgumentException("COMPLETION_QUOTE_BINDING_MISMATCH");
        return applyClaim(room,userId,consultantId,status,endedBy,amounts,row,user,consultant,policy,null,null,null,proof);
    }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public ApplyResult claimExotelAndApply(String roomId, String userId, String consultantId,
                                           String callStatus, String callEndedBy, Amounts amounts,
                                           Document waitlist, Document user, Document consultant,
                                           CompletionPolicy policy, ExotelCompletion evidence) {
        java.util.Objects.requireNonNull(evidence, "Exotel completion evidence is required");
        if (evidence.forced() && Double.compare(amounts.callDurationSeconds(), evidence.conversationSeconds()) != 0) {
            throw new IllegalArgumentException("Exotel settlement duration does not match carrier evidence");
        }
        if (evidence.forced()) {
            String rejection = carrierTerminalRejection(roomId, userId, consultantId, waitlist);
            if (rejection != null) return new ApplyResult(false, 0, null, rejection);
        }
        return applyClaim(roomId, userId, consultantId, callStatus, callEndedBy, amounts,
                waitlist, user, consultant, policy, evidence,null,null,null);
    }

    /** Cancellation can now refund scheduled prepayment atomically. Positive carrier time does
     * not authorize taking that refund back. Keep that new business conflict for review rather
     * than paying the consultant against already-refunded prepayment. The matching waitlist
     * marker is fenced AGAIN in the money CAS, so a cancellation after this read cannot slip in.
     */
    private String carrierTerminalRejection(String roomId, String userId, String consultantId, Document waitlist) {
        Document info = doc(waitlist.get("session_info"));
        if (Boolean.TRUE.equals(info.get("terminalEffectsPending"))) return "TERMINAL_RESERVED";
        Object marker = info.get("terminalIntentId");
        if (marker == null) return null;
        if (!(marker instanceof String intentId) || !intentId.matches("CALL_TERMINAL:[a-f0-9]{64}"))
            return "REFUND_REVIEW_REQUIRED";
        Document filter = new Document("_id", marker).append("owner", "java").append("state", "COMMITTED")
                .append("roomId", roomId).append("userId", userId).append("consultantId", consultantId)
                .append("attemptId", info.get("callAttemptId"));
        Document receipt = mongo.getCollection(Collections.JAVA_CALL_TERMINALS).find(filter).first();
        if (receipt == null || filter.entrySet().stream().anyMatch(e -> !java.util.Objects.equals(e.getValue(), receipt.get(e.getKey()))))
            return "REFUND_REVIEW_REQUIRED";
        Document result = doc(receipt.get("result"));
        Object refund = result.get("refund");
        boolean sameStatus = java.util.Objects.equals(waitlist.get("status"), result.get("status"));
        // healMissed keeps the durable old intent as audit history. Its zero-refund MISS
        // receipt may legitimately predate initiated/progress, but never a CANCEL or a
        // different attempt. Do not turn that established recovery into a review dead-end.
        boolean healedMiss = "MISS".equals(receipt.get("kind")) && "missed".equals(result.get("status"))
                && java.util.Set.of("initiated", "progress").contains(String.valueOf(waitlist.get("status")))
                && info.get("callAttemptId") instanceof String attempt && attempt.equals(info.get("exotelHealAttemptId"));
        if (!(refund instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() < 0
                || !(sameStatus || healedMiss) || n.doubleValue() > 0)
            return "REFUND_REVIEW_REQUIRED";
        return Boolean.TRUE.equals(receipt.get("effectsCompleted")) ? null : "TERMINAL_RESERVED";
    }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public ApplyResult claimTimerAndApply(String roomId,String userId,String consultantId,String callStatus,String callEndedBy,
            Amounts amounts,Document waitlist,Document user,Document consultant,CompletionPolicy policy,
            JavaCallTimerService.ClaimedTimer timer) {
        if(timer==null || timer.claimToken()==null || timer.type()!=JavaCallTimerService.Type.CALL_TIMEOUT
                || !roomId.equals(timer.roomId()))throw new IllegalArgumentException("Invalid timer settlement evidence");
        Long ttl=redis.getExpire(roomId+":duration",java.util.concurrent.TimeUnit.SECONDS);
        if(ttl==null || ttl==-1)throw new IllegalStateException("CALL_TIMER_CLOCK_STATE_UNKNOWN");
        if(ttl>=0)return new ApplyResult(false,0,null,"CLOCK_ACTIVE");
        // This WRITE participates in the wallet transaction. A concurrent generation/lease change
        // conflicts or loses the claim BEFORE any waitlist/wallet/ledger mutation can commit.
        Document claimed=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                JavaCallTimerService.claimFilter(timer).append("attemptId",timer.attemptId()).append("dueAt",new Document("$lte",new Date())),
                new Document("$inc",new Document("executionVersion",1L)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(claimed==null)return new ApplyResult(false,0,null,"STALE_TIMER");
        return applyClaim(roomId,userId,consultantId,callStatus,callEndedBy,amounts,waitlist,user,consultant,policy,null,timer,null,null);
    }

    @Override
    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public ApplyResult claimTerminalAndApply(String roomId,String userId,String consultantId,Amounts amounts,Document waitlist,
            Document user,Document consultant,CompletionPolicy policy,TerminalCompletion proof){
        if(proof==null || !"session".equals(waitlist.get("used_for")))throw new IllegalArgumentException("SCHEDULED_TERMINAL_PROOF_REQUIRED");
        // A transaction WRITE, not a pre-read authorization check. Lease-independent intent
        // identity serializes retries; a different intent/state/attempt cannot enter money work.
        Document receipt=mongo.getCollection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(
                new Document("_id",proof.intentId()).append("owner","java").append("state","COMMITTING").append("kind",proof.kind().name())
                        .append("callType","session").append("roomId",roomId).append("userId",userId).append("consultantId",consultantId).append("attemptId",proof.attemptId()),
                new Document("$inc",new Document("settlementExecutionVersion",1L)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(receipt==null)return new ApplyResult(false,0,null,"STALE_TERMINAL_INTENT");
        return applyClaim(roomId,userId,consultantId,proof.kind().completionStatus(),proof.kind().endedBy(),amounts,waitlist,user,consultant,policy,null,null,proof,null);
    }

    private ApplyResult applyClaim(String roomId, String userId, String consultantId,
                                   String callStatus, String callEndedBy, Amounts amounts,
                                   Document waitlist, Document user, Document consultant,
                                   CompletionPolicy policy, ExotelCompletion evidence,JavaCallTimerService.ClaimedTimer timer,TerminalCompletion terminal,CallCompletionEvidence original) {
        // Node: a consultant no-response end never finalizes the coupon/offer, never counts first_purchase and
        // never cancels the user's other waiting coupon bookings, so the same offer still applies next time.
        final boolean noResponse = amounts.noResponse() != null;
        CallCompletionEvidence proof=terminal!=null?null:original==null?CallCompletionEvidence.from(waitlist,new Date()):original;
        if(proof!=null && (!roomId.equals(proof.roomId())||!userId.equals(proof.userId())||!consultantId.equals(proof.consultantId())))
            throw new IllegalArgumentException("COMPLETION_ARGUMENT_BINDING_MISMATCH");
        Date endedAt = terminal!=null?terminal.endedAt():proof.endedAt();
        Document completion = new Document("baseAmount", amounts.baseAmount())
                .append("amountToDeduct", amounts.baseAmount())
                .append("platformAmount", amounts.platformAmount())
                .append("consultantAmount", amounts.consultantAmount())
                .append("callDurationInSeconds", amounts.callDurationSeconds())
                .append("isAmountRefunded", noResponse)
                .append("extraDuration", amounts.extraDuration())
                .append("extraDurationAmount", amounts.extraDurationAmount());
        if (noResponse) {
            completion.append("endReason", amounts.noResponse().endReason())
                    .append("noResponseSeconds", amounts.noResponse().noResponseSeconds())
                    .append("noResponseCreditAmount", amounts.noResponse().creditCoins())
                    .append("effectiveDurationSeconds", amounts.noResponse().effectiveDurationSeconds());
        }
        Document logEntry = new Document("callStatus", callStatus)
                .append("callEndedBy", callEndedBy).append("timestamp", System.currentTimeMillis());

        List<Document> completionLogs = new ArrayList<>();
        if (policy.blockConsultantPayout()) {
            completionLogs.add(new Document("callStatus", "previous calls not converted")
                    .append("callEndedBy", callEndedBy)
                    .append("note", "Consultant has previous unconverted calls; wallet payout blocked")
                    .append("timestamp", System.currentTimeMillis()));
        }
        completionLogs.add(logEntry);
        if (noResponse) {
            completionLogs.add(new Document("callStatus", "ended")
                    .append("callEndedBy", callEndedBy == null ? "consultant" : callEndedBy)
                    .append("reason", "consultant didnt respond in 35 seconds")
                    .append("timestamp", System.currentTimeMillis()));
        }
        Document completionSet = new Document("status", "completed")
                .append("timeLap.endTime", endedAt).append("onCompletion", completion);
        if (policy.replacementDeviceToken() != null) {
            completionSet.append("deviceUsedToken", policy.replacementDeviceToken());
        }

        Document claim = new Document("_id", id(roomId)).append("status", "progress")
                .append("user_id", userId).append("consultant_id", consultantId)
                .append("session_info.callOwner", "java");
        // A recharge committed after this quote must not settle using stale requested/held amounts.
        claim.append("requested_time",quoted(waitlist,"requested_time"))
                .append("session_info.holdAmount",quoted(doc(waitlist.get("session_info")),"holdAmount"));
        if(proof!=null){
            claim.append("session_info.callAttemptId",proof.attemptId()).append("timeLap.startTime",proof.startedAt())
                    .append("session_info.scheduledRejoin.id",proof.rejoinId()).append("session_info.terminalEffectsPending",new Document("$ne",true))
                    .append("session_info.completionEffectsPending",new Document("$ne",true));
            completionSet.append("session_info.completionId",proof.id()).append("session_info.completionEffectsPending",true);
        }
        if(timer!=null)claim.append("session_info.callAttemptId",timer.attemptId()).append("session_info.callOwner","java");
        if(terminal!=null){
            claim.append("used_for","session").append("session_info.callOwner","java").append("session_info.callAttemptId",terminal.attemptId())
                    .append("session_info.terminalEffectsPending",new Document("$ne",true));
            completionSet.append("session_info.terminalIntentId",terminal.intentId()).append("session_info.terminalEffectsPending",true)
                    .append("session_info.terminalSettlementIntentId",terminal.intentId());
        }
        if (evidence != null) {
            // The pre-read is not an authorization boundary. A new owner/SID or simultaneous
            // completion must lose THIS atomic Mongo claim before any wallet/ledger effects.
            claim.append("session_info.callOwner", "java").append("session_info.callModeCourier", "exotel")
                    .append("session_info.exotelCallSid", evidence.sid());
            if (evidence.attemptId() != null) claim.append("session_info.callAttemptId", evidence.attemptId())
                    .append("session_info.exotelSubmissionAttempt", evidence.attemptId());
            if (evidence.forced()) {
                // Source telecom completion can recover missed/canceled app states when a real
                // conversation occurred. Only an already completed row is terminal for billing.
                claim.put("status", new Document("$ne", "completed"));
                // A null equality matches null OR absent, never a newly committed terminal ID.
                // If cancellation/refund won after our pre-read, reload instead of moving money
                // from that stale snapshot. Pending effects must also finish before recovery.
                claim.append("session_info.terminalIntentId", doc(waitlist.get("session_info")).get("terminalIntentId"))
                        .append("session_info.terminalEffectsPending", new Document("$ne", true));
                if (doc(waitlist.get("timeLap")).get("startTime") == null) {
                    claim.append("timeLap.startTime", null);
                    completionSet.append("timeLap.startTime", new Date(endedAt.getTime()
                            - (long) (evidence.conversationSeconds() * 1000)));
                }
            }
            if (evidence.recordingUrl() != null) {
                completionSet.append("session_info.recordingUrl", evidence.recordingUrl());
            }
        }

        Document update = new Document("$set", completionSet)
                .append("$push", new Document("logs", new Document("$each", completionLogs)));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(claim);
        Document completed = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(claim, update,
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (completed == null) {
            Document binding = new Document(claim);
            binding.remove("requested_time");
            binding.remove("session_info.holdAmount");
            // A failed financial quote is NOT evidence that another completion won. Throwing
            // rolls back even the timeout execution claim; its worker retries with fresh data.
            if (mongo.findOne(new org.springframework.data.mongodb.core.query.BasicQuery(binding),
                    Document.class, Collections.WAITLISTS) != null) throw new CallCompletionStore.StaleQuote();
            return new ApplyResult(false, 0, null);
        }
        if (waitlistTracking != null) waitlistTracking.updated(previous, update);

        if(terminal!=null)new CallTerminalAvailabilityStore(mongo).recordBusy(consultantId,doc(waitlist.get("session_info")).getString("mode"),
                doc(waitlist.get("timeLap")).getDate("startTime"),endedAt,amounts.callDurationSeconds(),roomId);
        if (!noResponse) new ConsultationDiscountFinalizer(mongo).finish(completed, amounts);

        Document coupon = doc(waitlist.get("coupon"));
        Document consultantInc = new Document("wallet", Math.max(0, amounts.consultantAmount()));
        Document sessionsStatus = doc(consultant.get("sessionsStatus"));
        Document sessionInfo = doc(waitlist.get("session_info"));
        if (Boolean.TRUE.equals(sessionsStatus.get("canGoOffline"))
                || Boolean.TRUE.equals(sessionInfo.get("isOfflineSession"))) {
            consultantInc.append("limit.flags.current", 1);
        }
        Document consultantUpdate = new Document("$inc", consultantInc);
        if (!noResponse && "first_purchase".equals(coupon.getString("type"))) {
            consultantUpdate.append("$inc", consultantInc.append("quickStats.first_purchase", 1));
        }
        var consultantChanged=mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id", id(consultantId)), consultantUpdate);
        if(terminal!=null && (consultantChanged==null || consultantChanged.getMatchedCount()!=1))throw new IllegalStateException("SCHEDULED_SETTLEMENT_CONSULTANT_LOST");

        if (Boolean.TRUE.equals(sessionsStatus.get("canGoOffline"))
                || Boolean.TRUE.equals(sessionInfo.get("isOfflineSession"))) {
            mongo.getCollection(Collections.FLAG_LOGS).insertOne(
                    new Document("consultant_id", id(consultantId))
                            .append("flag_type", "offline_session")
                            .append("waitlist_id", id(roomId))
                            .append("temporary_data", new Document("userId", id(userId)))
                            .append("flag_status", "resolved")
                            .append("flag_reason", "Consultant took an offline session")
                            .append("createdAt", endedAt).append("updatedAt", endedAt));
        }

        Object couponId = coupon.get("couponId");
        if (couponId != null && !noResponse) {
            mongo.getCollection(Collections.WAITLISTS).updateMany(
                    new Document("coupon.couponId", couponId).append("status", "waiting")
                            .append("user_id", userId),
                    new Document("$set", new Document("status", "canceled")));
        }

        double actualDeducted = 0;
        boolean session = "session".equals(waitlist.getString("used_for"));
        if (session) {
            mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS).updateOne(
                    new Document("waitlist_id", id(roomId)),
                    new Document("$set", new Document("status", "completed")));
            if (amounts.userAmount() != 0) {
                var userChanged=mongo.getCollection(Collections.USERS).updateOne(
                        new Document("_id", id(userId)),
                        new Document("$inc", new Document("wallet", amounts.userAmount())));
                if(terminal!=null && (userChanged==null || userChanged.getMatchedCount()!=1))throw new IllegalStateException("SCHEDULED_SETTLEMENT_USER_LOST");
            }
            insertLedger(userId, "user", amounts.userAmount(), amounts.userAmount() > 0 ? 0 : 1,
                    waitlist, consultant, amounts.callDurationSeconds());
        } else {
            double available = number(user.get("wallet"));
            double expected = Math.min(Math.max(0, amounts.baseAmount()), Math.max(0, available));
            if (expected > 0) {
                Document changed = mongo.getCollection(Collections.USERS).findOneAndUpdate(
                        new Document("_id", id(userId)).append("wallet", new Document("$gte", expected)),
                        new Document("$inc", new Document("wallet", -expected)),
                        new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
                if (changed != null) actualDeducted = expected;
            }
            insertLedger(userId, "user", actualDeducted, 1, waitlist, consultant,
                    amounts.callDurationSeconds());
            if (expected > 0 && actualDeducted == 0) {
                mongo.getCollection(Collections.TEMPORARY_LOGS).insertOne(
                        new Document("FOR", "call_handle_timeout_insufficient_wallet")
                                .append("userId", userId).append("roomId", roomId)
                                .append("consultantId", consultantId)
                                .append("expectedDeduction", amounts.baseAmount())
                                .append("currentWallet", available).append("createdAt", endedAt));
            }
        }

        insertConsultantLedger(consultantId, user, waitlist, amounts, consultant);
        // Persist required post-call work before the transaction commits. A process crash or push
        // outage after commit must not lose coupon finalization, analytics or other durable work.
        enqueueBoundPostCallWork(userId,consultantId,completed,amounts,actualDeducted,callEndedBy,proof,terminal,endedAt);
        if(proof!=null){
            new CallIntegrationOutboxService(mongo).enqueue(proof.id(),"CALL_COMPLETION_EFFECTS",proof.binding()
                    .append("callEndedBy",callEndedBy).append("showFirstConsultationAgain",policy.showFirstConsultationAgain()));
        }
        return new ApplyResult(true, actualDeducted, completed);
    }

    private void insertLedger(String actorId, String userType, double coins, int transactionType,
                              Document waitlist, Document consultant, double durationSeconds) {
        Document meta = new Document("sessionId", String.valueOf(waitlist.get("_id")))
                .append("orderId", waitlist.get("orderId"))
                .append("name", consultant.get("accountName"))
                .append("mode", doc(waitlist.get("session_info")).get("mode"))
                .append("callDuration", durationSeconds / 60.0);
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(
                new Document("userId", id(actorId)).append("userType", userType)
                        .append("transactionFor", "consult").append("coins", coins)
                        .append("transactionType", transactionType).append("isConsTransfer", false)
                        .append("meta", meta).append("createdAt", new Date()).append("updatedAt", new Date()));
    }

    private void insertConsultantLedger(String consultantId, Document user, Document waitlist,
                                        Amounts amounts, Document consultant) {
        Document requestForm = doc(waitlist.get("request_form"));
        String displayName = string(requestForm.get("firstName")) + " " + string(requestForm.get("lastName"));
        Document meta = new Document("sessionId", String.valueOf(waitlist.get("_id")))
                .append("orderId", waitlist.get("orderId"))
                .append("userId", user.get("userId") == null ? String.valueOf(user.get("_id")) : user.get("userId"))
                .append("name", displayName.trim())
                .append("mode", doc(waitlist.get("session_info")).get("mode"))
                .append("callDuration", amounts.callDurationSeconds() / 60.0);
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(
                new Document("consultantId", id(consultantId)).append("userId", null).append("userType", "cons")
                        .append("transactionFor", "consult").append("coins", amounts.consultantAmount())
                        .append("transactionType", 0).append("isConsTransfer", false)
                        .append("meta", meta).append("createdAt", new Date()).append("updatedAt", new Date()));
    }

    @Override
    public void clearRuntime(String roomId, String consultantId) {
        throw new IllegalStateException("COMPLETION_RUNTIME_REQUIRES_ORIGINAL_COMMITTED_RECEIPT");
    }

    @Override
    public void emitLeaveRooms(String userId, String consultantId, Document waitlist,
                               String callEndedBy, boolean showFirstConsultationAgain) {
        if ("live_event".equals(waitlist.getString("used_for"))) {
            Map<String, Object> userPayload = new LinkedHashMap<>();
            userPayload.put("waitlist", waitlist);
            userPayload.put("roomId", waitlist.get("threadId"));
            userPayload.put("callEndedBy", callEndedBy);
            events.emitToRoom("live_event", userId, "session_ended_leave_chat", userPayload);

            Document request = doc(waitlist.get("request_form"));
            Map<String, Object> consultantPayload = new LinkedHashMap<>(userPayload);
            consultantPayload.put("user", Map.of("_id", userId,
                    "name", string(request.get("firstName"), "User"), "profileImage", ""));
            events.emitToRoom("live_event", consultantId, "session_ended_leave_chat",
                    consultantPayload);
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("roomId", waitlist.get("threadId"));
        payload.put("waitlistId", String.valueOf(waitlist.get("_id")));
        payload.put("callEndedBy", callEndedBy);
        payload.put("isNeedToShowAgainFirstConsultation", showFirstConsultationAgain);
        events.emitToRoom(userId, "leave_call_room", payload);
        events.emitToRoom(consultantId, "leave_call_room", payload);
    }

    @Override
    public void notifyCallEnded(String userId, String consultantId, Document user, Document consultant,
                                Document waitlist, Amounts amounts, double actualUserDeduction) {
        Document session = doc(waitlist.get("session_info"));
        if (!List.of("audio", "video").contains(session.getString("mode"))) return;
        Map<String, Object> data = Map.of("sentAt", System.currentTimeMillis(),
                "type", "session_ended", "sessionId", String.valueOf(waitlist.get("_id")));
        for (String token : tokens(consultant)) {
            push.send("cons", token, "Call Ended",
                    string(user.get("name"), "User") + " ended the call", data,
                    null, false, Map.of());
        }
        for (String token : tokens(user)) {
            push.send("user", token, "Call Ended",
                    string(consultant.get("accountName"), "Consultant") + " ended the call",
                    data, null, false, Map.of());
        }
    }

    @Override
    public void deleteCallInitiated(String roomId, String userId, String consultantId) {
        throw new IllegalStateException("COMPLETION_PENDING_CLEANUP_REQUIRES_ORIGINAL_RECEIPT");
    }

    @Override
    public void enqueuePostCallWork(String userId, String consultantId, Document waitlist,
                                    Amounts amounts, double actualUserDeduction, String callEndedBy) {
        throw new IllegalStateException("POST_CALL_ENQUEUE_REQUIRES_FINANCIAL_RECEIPT");
    }
    private void enqueueBoundPostCallWork(String userId,String consultantId,Document waitlist,Amounts amounts,
                                         double actualUserDeduction,String callEndedBy,CallCompletionEvidence proof,TerminalCompletion terminal,Date endedAt){
        Document payload = new Document("userId", userId).append("consultantId", consultantId)
                .append("waitlistId", String.valueOf(waitlist.get("_id")))
                .append("attemptId",terminal!=null?terminal.attemptId():proof.attemptId())
                .append("receiptKind",terminal!=null?"TERMINAL":"COMPLETION")
                .append("receiptId",terminal!=null?terminal.intentId():proof.id())
                .append("threadId", waitlist.get("threadId"))
                .append("callEndedBy", callEndedBy)
                .append("sessionTiming",new Document(doc(waitlist.get("timeLap"))).append("endTime",endedAt))
                .append("usedFor", waitlist.get("used_for"))
                .append("bookType", doc(waitlist.get("session_info")).get("bookType"))
                .append("couponType",doc(waitlist.get("coupon")).get("type"))
                .append("sessionType", amounts.sessionType())
                .append("callDurationSeconds", amounts.callDurationSeconds())
                .append("actualUserDeduction", actualUserDeduction)
                .append("amounts", new Document("base", amounts.baseAmount())
                        .append("consultant", amounts.consultantAmount())
                        .append("platform", amounts.platformAmount())
                        .append("user", amounts.userAmount()));
        payload=PostCallEvidence.canonical(payload);String postId=PostCallEvidence.id(payload);payload.put("postCallId",postId);
        Document parent=PostCallEvidence.parentFilter(payload);parent.put("session_info.postCallId",null);
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(parent,new Document("$set",new Document("session_info.postCallId",postId)
                .append("session_info.postCallPending",true))).getMatchedCount()!=1)
            throw new IllegalStateException("POST_CALL_REQUIRED_RECEIPT_WRITE_LOST");
        new CallIntegrationOutboxService(mongo).enqueue(postId,"CALL_POST_PROCESSING",payload);
    }

    @Override
    public void callNextWaitingUser(Document consultant, String completedRoomId, String callEndedBy) {
        throw new IllegalStateException("COMPLETION_CONTINUATION_REQUIRES_ORIGINAL_RECEIPT");
    }

    private Document findById(String collection, Object rawId) {
        if (rawId == null) return null;
        return mongo.getCollection(collection).find(new Document("_id", id(rawId))).first();
    }

    private Object id(Object value) {
        if (value instanceof ObjectId) return value;
        String text = String.valueOf(value);
        return ObjectId.isValid(text) ? new ObjectId(text) : value;
    }

    private Document quoted(Document source,String key){return source.containsKey(key)?new Document("$eq",source.get(key)).append("$exists",true):new Document("$exists",false);}
    private Document doc(Object value) { return value instanceof Document d ? d : new Document(); }
    private double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        try { return value == null ? 0 : Double.parseDouble(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return 0; }
    }
    private String string(Object value) { return value == null ? "" : String.valueOf(value); }
    private String string(Object value, String fallback) {
        String text = string(value);
        return text.isBlank() ? fallback : text;
    }
    @SuppressWarnings("unchecked")
    private List<String> tokens(Document actor) {
        Document device = doc(actor.get("device"));
        Object tokens = device.get("fcmToken");
        return tokens instanceof List<?> list
                ? list.stream().filter(v -> v != null && !String.valueOf(v).isBlank())
                .map(String::valueOf).toList() : List.of();
    }
}
