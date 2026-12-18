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

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Concrete Mongo/Redis/socket adapter for all already-ported call state services. */
@Repository
public class MongoRedisCallRuntimeStore implements CallOpenStore, CallAcceptStore, CallEndStore,
        CallCancelStore, CallExtendStore, CallQueueStore {

    private static final Logger log = LoggerFactory.getLogger(MongoRedisCallRuntimeStore.class);
    private static final DefaultRedisScript<Long> RELEASE_CONSULTANT = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end",
            Long.class);
    private static final DefaultRedisScript<Long> SET_STATUS = new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'owner')~='java' or redis.call('HGET',KEYS[1],'terminalState')=='RESERVED' then return 0 end
            redis.call('HSET',KEYS[1],'status',ARGV[1]);return 1
            """,Long.class);

    private final MongoTemplate mongo;
    private final StringRedisTemplate redis;
    private final AtomicCallAcceptanceRepository acceptance;
    private final JavaCallTimerService timers;
    private final SocketEventPublisher events;
    private final PushNotificationService push;
    private final ObjectProvider<CallLifecycleService> lifecycleProvider;
    private WaitlistEntryTrackingService waitlistTracking;

    @org.springframework.beans.factory.annotation.Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    public MongoRedisCallRuntimeStore(MongoTemplate mongo, StringRedisTemplate redis,
                                      AtomicCallAcceptanceRepository acceptance,
                                      JavaCallTimerService timers, SocketEventPublisher events,
                                      PushNotificationService push,
                                      ObjectProvider<CallLifecycleService> lifecycleProvider) {
        this.mongo = mongo;
        this.redis = redis;
        this.acceptance = acceptance;
        this.timers = timers;
        this.events = events;
        this.push = push;
        this.lifecycleProvider = lifecycleProvider;
    }

    @Override public void sleep(long ms) {
        if (ms <= 0) return;
        try { Thread.sleep(ms); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
    }

    @Override
    public boolean claimConsultantCall(String consultantId, String roomId, long ttlSeconds) {
        String key = consultantLock(consultantId);
        Boolean won = redis.opsForValue().setIfAbsent(key, roomId, Duration.ofSeconds(ttlSeconds));
        return Boolean.TRUE.equals(won) || roomId.equals(redis.opsForValue().get(key));
    }

    @Override
    public boolean claimConsultantCallForOpen(String consultantId, String roomId, long ttlSeconds) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(consultantLock(consultantId),
                roomId, Duration.ofSeconds(ttlSeconds)));
    }

    @Override
    public void releaseConsultantCall(String consultantId, String roomId) {
        redis.execute(RELEASE_CONSULTANT, List.of(consultantLock(consultantId)), roomId);
    }

    @Override
    public Document findBusyWaitlist(String userId, String consultantId) {
        return findBusyWaitlist(userId, consultantId, null);
    }

    @Override
    public Document findBusyWaitlist(String userId, String consultantId, String currentRoomId) {
        Document filter = new Document("$or", List.of(
                new Document("user_id", userId).append("status", "progress"),
                new Document("consultant_id", consultantId)
                        .append("status", new Document("$in", List.of("progress", "initiated")))));
        if (currentRoomId != null) filter.append("_id", new Document("$ne", id(currentRoomId)));
        return mongo.getCollection(Collections.WAITLISTS).find(filter).first();
    }

    @Override public void deleteCallHash(String roomId) { redis.delete(roomId); }

    @Override
    public void writeCallHash(String roomId, Map<String, Object> hash, long ttlSeconds) {
        Map<String, String> values = new LinkedHashMap<>();
        hash.forEach((key, value) -> values.put(key, value == null ? "" : String.valueOf(value)));
        redis.opsForHash().putAll(roomId, values);
        redis.expire(roomId, Duration.ofSeconds(ttlSeconds));
    }

    @Override public Document findUserForCall(String userId) { return findById(Collections.USERS, userId); }
    @Override public Document findConsultantForCall(String consultantId) { return findById(Collections.CONSULTANTS, consultantId); }

    @Override
    @org.springframework.transaction.annotation.Transactional(transactionManager="mongoTransactionManager")
    public void createCallInitated(String userId, String consultantId,
                                   Map<String, Object> userPayload, Map<String, Object> consultantPayload,String attemptId) {
        if(attemptId==null || !attemptId.matches("[A-Za-z0-9:_-]{1,128}"))throw new IllegalArgumentException("INITIATION_ATTEMPT_REQUIRED");
        Object room=userPayload.get("sessionId");
        if(room==null || !room.equals(consultantPayload.get("sessionId")))throw new IllegalArgumentException("INITIATION_ROOM_MISMATCH");
        // A transactional write fence, not a read-then-insert ownership check. A stale opener
        // cannot create a pending push record for a different attempt and later cancel it.
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",id(String.valueOf(room)))
                        .append("user_id",userId).append("consultant_id",consultantId).append("status","initiated")
                        .append("session_info.callOwner","java").append("session_info.callAttemptId",attemptId),
                new Document("$inc",new Document("session_info.initiationWriteRevision",1L))).getMatchedCount()!=1)
            throw new IllegalStateException("INITIATION_BINDING_CHANGED");
        mongo.getCollection(Collections.CALL_INITIATED).insertOne(new Document("userId", userId)
                .append("consultantId", consultantId).append("roomId", userPayload.get("sessionId"))
                .append("owner","java").append("attemptId",attemptId)
                .append("userPayload", userPayload).append("consultantPayload", consultantPayload)
                .append("isAcceptedByUser", false).append("isAcceptedByConsultant", false)
                .append("isAcceptedByUserForVOIP", false).append("isAcceptedByConsultantForVOIP", false)
                .append("createdAt", new Date()));
    }

    @Override
    public void sendFcm(String token, String title, String body, String userType, Map<String, Object> data) {
        push.send(userType, token, title, body, data, null, true, Map.of());
    }

    @Override public void sendPstnAlert(String token, String title, String body, Map<String,Object> data) {
        push.send("user", token, title, body, data, null, true, Map.of("ttl", "45s"));
    }

    @Override
    public void sendVoip(String voipToken, String userType, String title, String body,
                         String name, Map<String, Object> payload) {
        push.sendVoip(voipToken, userType, payload);
    }

    @Override
    public void pushInitiatedLog(String roomId, String callBy) {
        Map<String, String> call = readCallHash(roomId);
        if (!"java".equals(call.get("owner"))
                || !claimOpenWaitlist(roomId, call.get("userId"), call.get("consultantId"), callBy)) {
            throw new IllegalStateException("Waitlist is no longer available for initiation");
        }
    }

    @Override
    public boolean claimOpenWaitlist(String roomId, String userId, String consultantId, String callBy) {
        return claimOpenWaitlist(roomId, userId, consultantId, callBy, null);
    }

    @Override
    public boolean claimOpenWaitlist(String roomId, String userId, String consultantId, String callBy, String attemptId) {
        if (userId == null || consultantId == null) return false;
        Document fields = new Document("status", "initiated").append("session_info.callOwner", "java");
        if (attemptId != null) fields.append("session_info.callAttemptId", attemptId);
        return mongo.getCollection(Collections.WAITLISTS).updateOne(
                new Document("_id", id(roomId)).append("user_id", userId).append("consultant_id", consultantId)
                        .append("status", new Document("$in", List.of("waiting", "missed")))
                        .append("session_info.terminalEffectsPending", new Document("$ne", true))
                        .append("session_info.callOwner", new Document("$in", java.util.Arrays.asList(null, "java"))),
                new Document("$set", fields)
                        .append("$push", new Document("logs", new Document("callBy", callBy)
                                .append("callStatus", "initiated").append("timestamp", System.currentTimeMillis()))))
                .getModifiedCount() == 1;
    }

    @Override
    public void registerMissedTimer(String roomId, long seconds) {
        Map<String, String> call = readCallHash(roomId);
        timers.scheduleMissed(roomId, call.get("userId"), call.get("consultantId"), "call", seconds);
    }

    @Override public Map<String, String> readCallHash(String roomId) { return getCallHash(roomId); }


    @Override
    public void clearConsultantRinging(String consultantId) {
        if (consultantId == null || consultantId.isBlank()) return;
        try { redis.delete(ConsultantRingingMarker.ringingKey(consultantId)); }
        catch (RuntimeException unavailable) { /* fire-and-forget, as in Node */ }
    }

    // ---- acceptance ----

    @Override
    public AcceptanceClaim claimAcceptance(String roomId, String acceptorId, boolean reconnect,
                                            long acceptedAtMillis) {
        return acceptance.claim(roomId, acceptorId, reconnect, acceptedAtMillis);
    }

    @Override
    @Transactional(transactionManager="mongoTransactionManager")
    public void markAccepted(String roomId,String userId,String consultantId,Map<String,String> claim) {
        if(claim==null)throw new IllegalArgumentException("ACCEPT_RECORD_BINDING_INVALID");
        for(String value:java.util.Arrays.asList(roomId,claim.get("attemptId"),claim.get("userId"),claim.get("consultantId")))
            if(value==null || !value.matches("[A-Za-z0-9:_-]{1,128}"))throw new IllegalArgumentException("ACCEPT_RECORD_BINDING_INVALID");
        String attempt=claim.get("attemptId");
        if(!"java".equals(claim.get("owner")) || attempt==null || userId!=null&&!userId.equals(claim.get("userId"))
                || consultantId!=null&&!consultantId.equals(claim.get("consultantId")) || userId==null&&consultantId==null)throw new IllegalArgumentException("ACCEPT_RECORD_BINDING_INVALID");
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",id(roomId)).append("user_id",claim.get("userId")).append("consultant_id",claim.get("consultantId"))
                        .append("status",new Document("$in",List.of("initiated","progress"))).append("session_info.callOwner","java").append("session_info.callAttemptId",attempt)
                        .append("session_info.terminalEffectsPending",new Document("$ne",true)),new Document("$inc",new Document("session_info.acceptRecordWriteRevision",1L))).getMatchedCount()!=1)
            throw new IllegalStateException("ACCEPT_RECORD_AUTHORITY_CHANGED");
        Document binding=new Document("owner","java").append("roomId",roomId).append("attemptId",attempt).append("userId",claim.get("userId")).append("consultantId",claim.get("consultantId"));
        if (userId != null) {
            mongo.getCollection(Collections.CALL_INITIATED).findOneAndUpdate(
                    new Document(binding).append("isAcceptedByUser", false),
                    new Document("$set", new Document("isAcceptedByUser", true)));
        } else if (consultantId != null) {
            mongo.getCollection(Collections.CALL_INITIATED).findOneAndUpdate(
                    new Document(binding).append("isAcceptedByConsultant", false),
                    new Document("$set", new Document("isAcceptedByConsultant", true)));
        }
    }

    @Override public void emit(String room, String event, Object payload) { events.emitToRoom(room, event, payload); }

    @Override
    public void pushWaitlistLog(String roomId, String actionBy, String callStatus) {
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", id(roomId)),
                new Document("$push", new Document("logs", new Document("actionBy", actionBy)
                        .append("callStatus", callStatus).append("timestamp", System.currentTimeMillis()))));
    }

    @Override public void cancelMissedTimer(String roomId,String attemptId) { timers.cancelInitialMissed(roomId,attemptId); }
    /** Legacy cancellation port is no longer wired; room-only cleanup cannot target new timers. */
    @Override public void cancelMissedTimer(String roomId) { throw new IllegalStateException("MISSED_TIMER_ORIGINAL_ATTEMPT_REQUIRED"); }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public Document progressWaitlist(String roomId) {
        Map<String,String> call=getCallHash(roomId);
        return progressWaitlist(roomId,call,call.get("secondAcceptedBy"));
    }

    @Override
    @Transactional(transactionManager = "mongoTransactionManager")
    public Document progressWaitlist(String roomId,Map<String,String> call,String secondAcceptor) {
        String user=call.get("userId"),consultant=call.get("consultantId"),attempt=normalized(call.get("attemptId"));
        if(!"java".equals(call.get("owner")) || !"accepted".equals(call.get("status"))
                || user==null || consultant==null || (!user.equals(secondAcceptor) && !consultant.equals(secondAcceptor)))return null;
        String recoveryId=CallAcceptanceEvidence.jobId(roomId,attempt);
        Date acceptedAt;
        try{acceptedAt=new Date(Long.parseLong(call.get("startTime")));}
        catch(RuntimeException invalid){throw new IllegalStateException("CALL_ACCEPT_START_MISSING");}
        if(acceptedAt.getTime()<=0 || acceptedAt.getTime()>System.currentTimeMillis()+1000)throw new IllegalStateException("CALL_ACCEPT_START_INVALID");
        // Source starts Mongo's billing period when progress first succeeds, not when an earlier
        // Redis acceptance happened. A pre-commit retry must not bill downtime before progress.
        // Once this transaction commits, recovery reuses THIS stored start and never resets it.
        Date start=new Date();
        Document filter = new Document("_id", id(roomId)).append("status", "initiated").append("user_id",user).append("consultant_id",consultant)
                        .append("session_info.callOwner","java").append("session_info.callAttemptId",attempt)
                        .append("session_info.terminalEffectsPending",new Document("$ne",true));
        Document update = new Document("$set", new Document("status", "progress")
                        .append("timeLap", new Document("startTime", start))
                        .append("session_info.acceptanceAttemptId",attempt).append("session_info.acceptanceSecondBy",secondAcceptor)
                        .append("session_info.acceptanceClaimedAt",acceptedAt)
                        .append("session_info.acceptanceRecoveryId",recoveryId)
                        .append("session_info.acceptanceRecoveryPolicy",CallAcceptanceEvidence.POLICY))
                        .append("$push", new Document("logs", new Document("callStatus", "started")
                                .append("timestamp", System.currentTimeMillis())));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document progressed=mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter, update,
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (progressed != null && waitlistTracking != null) waitlistTracking.updated(previous, update);
        if(progressed!=null)new CallIntegrationOutboxService(mongo).enqueue(recoveryId,
                "CALL_ACCEPT_RECOVERY",new Document("roomId",roomId).append("userId",user).append("consultantId",consultant)
                        .append("attemptId",attempt).append("secondAcceptedBy",secondAcceptor).append("startTime",start)
                        .append("policy",CallAcceptanceEvidence.POLICY));
        return progressed;
    }

    @Override
    public Document recoverCommittedProgress(String roomId,Map<String,String> expected) {
        Document row=findWaitlist(roomId);
        if(row==null || !"progress".equals(row.get("status")))return null;
        Document session=row.get("session_info") instanceof Document d?d:new Document();
        if(session.containsKey("scheduledRejoin") || Boolean.TRUE.equals(session.get("terminalEffectsPending")))return null;
        String attempt=normalized(expected.get("attemptId"));
        if(!"java".equals(session.get("callOwner")) || !java.util.Objects.equals(session.get("callAttemptId"),attempt)
                || !session.containsKey("acceptanceAttemptId") || !java.util.Objects.equals(session.get("acceptanceAttemptId"),attempt)
                || !java.util.Objects.equals(row.get("user_id"),expected.get("userId"))
                || !java.util.Objects.equals(row.get("consultant_id"),expected.get("consultantId")))return null;
        Date start=row.get("timeLap") instanceof Document lap?lap.getDate("startTime"):null;
        if(start==null)throw new IllegalStateException("CALL_ACCEPT_PROGRESS_START_MISSING");
        String user=expected.get("userId"),consultant=expected.get("consultantId");
        String recoveryId=CallAcceptanceEvidence.jobId(roomId,attempt);
        Document receipt=new Document("roomId",roomId).append("userId",user).append("consultantId",consultant)
                .append("attemptId",attempt).append("secondAcceptedBy",session.get("acceptanceSecondBy")).append("startTime",start);
        if(!CallAcceptanceEvidence.originalProgress(row,receipt,recoveryId))return null;
        if(!acceptance.restoreProgress(roomId,user,consultant,session.getString("acceptanceSecondBy"),attempt,start))
            throw new IllegalStateException("CALL_ACCEPT_REPAIR_SUPERSEDED");
        timers.cancelInitialMissed(roomId,attempt);
        long seconds=duration(row);
        if(!timers.ensureTimeout(roomId,user,consultant,attempt,new Date(Math.addExact(start.getTime(),Math.multiplyExact(seconds,1000L)))))
            throw new IllegalStateException("CALL_ACCEPT_CLOCK_NOT_RECOVERABLE");
        // Repair may overlap a committed terminal/rejoin/change. Do not return its old snapshot
        // as join authority after Redis/timer I/O. Terminal Redis cleanup also fences restoration.
        Document current=findWaitlist(roomId);
        return CallAcceptanceEvidence.originalProgress(current,receipt,recoveryId)?current:null;
    }

    @Override
    public void startDurationTimer(String roomId, long durationSeconds) {
        Map<String, String> call = getCallHash(roomId);
        Document row=findWaitlist(roomId);
        Date start=row!=null && row.get("timeLap") instanceof Document lap?lap.getDate("startTime"):null;
        if(start==null || durationSeconds<=0)throw new IllegalStateException("CALL_ACCEPT_DURATION_INVALID");
        if(!timers.ensureTimeout(roomId,call.get("userId"),call.get("consultantId"),normalized(call.get("attemptId")),
                new Date(Math.addExact(start.getTime(),Math.multiplyExact(durationSeconds,1000L)))))
            throw new IllegalStateException("CALL_ACCEPT_CLOCK_NOT_RECOVERABLE");
    }

    @Override public Document findWaitlist(String roomId) { return findById(Collections.WAITLISTS, roomId); }

    @Override
    public void emitJoinCallRoom(String toRoom, Map<String, Object> payload) {
        events.enqueueJoin(toRoom,payload);
    }
    public void enqueueRecoveryJoin(CallIntegrationOutboxService.ClaimedJob job,String target,Map<String,Object> payload){events.enqueueRecoveryJoin(job,target,payload);}

    @Override public void rollbackSecondAcceptance(String roomId, String secondAcceptorId) {
        acceptance.rollbackSecondAcceptance(roomId, secondAcceptorId);
    }
    @Override public void rollbackSecondAcceptance(String roomId,String actor,Map<String,String> expected) {
        acceptance.rollbackSecondAcceptance(roomId,actor,expected);
    }

    private String normalized(String value){return value==null || value.isBlank()?null:value;}
    private long duration(Document row){Object value=row.get("requested_time");try{return value instanceof Number n?n.longValue():Long.parseLong(String.valueOf(value));}
        catch(RuntimeException invalid){throw new IllegalStateException("CALL_ACCEPT_DURATION_INVALID");}}

    // ---- end ----

    @Override public Map<String, String> getCallHash(String roomId) {
        Map<Object, Object> raw = redis.opsForHash().entries(roomId);
        Map<String, String> result = new LinkedHashMap<>();
        raw.forEach((key, value) -> result.put(String.valueOf(key), String.valueOf(value)));
        return result;
    }

    @Override public void cancelDurationTimer(String roomId) { timers.cancelTimeout(roomId); }
    @Override public void setStatus(String roomId, String status) {
        if(!Long.valueOf(1).equals(redis.execute(SET_STATUS,List.of(roomId),status)))
            throw new IllegalStateException("CALL_STATUS_OWNER_OR_TERMINAL_CONFLICT");
    }

    @Override
    public Document pushEndedLog(String roomId) {
        Document filter = new Document("_id", id(roomId));
        Document update = new Document("$push", new Document("logs", new Document("callStatus", "ended")
                .append("timestamp", System.currentTimeMillis())));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document result = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(
                filter, update, new FindOneAndUpdateOptions().returnDocument(ReturnDocument.BEFORE));
        if (result != null && waitlistTracking != null) waitlistTracking.updated(previous, update);
        return result;
    }

    @Override
    public void notifyConsultantCallEnded(String consultantId) {
        Document consultant = findById(Collections.CONSULTANTS, consultantId);
        for (String token : fcmTokens(consultant)) {
            push.send("cons", token, "Call Ended", "Call ended", Map.of(),
                    null, true, Map.of());
        }
    }

    // ---- cancel ----

    @Override public void setStatusCancelled(String roomId) { setStatus(roomId, "cancelled"); }

    @Override
    public void consultantCancelledCall(String consultantId, String userId, String roomId) {
        Document sessions = new Document("canGoOffline", false).append("isChatLive", false)
                .append("isVoiceLive", false).append("isVideoLive", false).append("isGoLive", false);
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id", id(consultantId)),
                new Document("$set", new Document("sessionsStatus", sessions).append("updatedAt", new Date()))
                        .append("$inc", new Document("limit.flags.current", 1)));
        Document temp = new Document();
        if (userId != null && ObjectId.isValid(userId)) temp.append("userId", new ObjectId(userId));
        mongo.getCollection(Collections.FLAG_LOGS).insertOne(new Document("consultant_id", id(consultantId))
                .append("flag_type", "cancelled_call").append("waitlist_id", roomId)
                .append("temporary_data", temp).append("flag_status", "resolved")
                .append("flag_reason", "Consultant cancelled the call")
                .append("createdAt", new Date()).append("updatedAt", new Date()));
        releaseConsultantCall(consultantId, roomId);
    }

    @Override
    public Document pushCancelledLog(String roomId, String cancelledBy) {
        Document filter = new Document("_id", id(roomId));
        Document update = new Document("$set", new Document("status", "canceled"))
                .append("$push", new Document("logs", new Document("callStatus", "cancelled")
                        .append("cancelledBy", cancelledBy).append("timestamp", System.currentTimeMillis())));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document result = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(
                filter, update, new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (result != null && waitlistTracking != null) waitlistTracking.updated(previous, update);
        return result;
    }

    @Override public Document findConsultant(String id) { return findById(Collections.CONSULTANTS, id); }
    @Override public Document findUser(String id) { return findById(Collections.USERS, id); }

    @Override
    public void notifyUserMissedCall(Document consultant, String userName) {
        for (String token : fcmTokens(consultant)) {
            push.sendNotificationAndCons("cons", token,
                    (userName == null || userName.isBlank() ? "User" : userName) + " missed the call",
                    Map.of(), "Call Missed", "cons");
        }
    }

    @Override
    public CallCancelService.NextCaller callToNextConsultantAsItFree(String roomId) {
        // This special free-consultation continuation also creates a chat thread. It is intentionally
        // queued into the integration outbox so a failed chat-server call cannot corrupt call state.
        Document waitlist = findWaitlist(roomId);
        if (waitlist == null) return null;
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(
                new Document("_id", "NEXT_FREE_CONSULTANT:" + roomId),
                new Document("$setOnInsert", new Document("type", "NEXT_FREE_CONSULTANT")
                        .append("payload", waitlist).append("status", "PENDING")
                        .append("owner", "java").append("attempts", 0)
                        .append("nextAttemptAt", new Date()).append("createdAt", new Date())),
                new com.mongodb.client.model.UpdateOptions().upsert(true));
        return null;
    }

    @Override
    public void scheduleInitiateCall(CallCancelService.NextCaller next) {
        CompletableFuture.delayedExecutor(3, TimeUnit.SECONDS).execute(() -> {
            CallLifecycleService lifecycle = lifecycleProvider.getIfAvailable();
            if (lifecycle != null) lifecycle.initiateCall(next.userId, next.consultantId,
                    next.roomId, next.callMode);
        });
    }

    // ---- extend + queue ----

    @Override public boolean extendTimer(String timerKey, long additionalSeconds) {
        String roomId = timerKey.endsWith(":duration")
                ? timerKey.substring(0, timerKey.length() - ":duration".length()) : timerKey;
        return timers.extendTimeout(roomId, additionalSeconds);
    }

    @Override public long ttlSeconds(String timerKey) {
        Long value = redis.getExpire(timerKey, TimeUnit.SECONDS);
        return value == null ? -2 : value;
    }

    @Override
    public List<Document> findWaitingPrivateCalls(String consultantId, List<String> activeModes) {
        return mongo.getCollection(Collections.WAITLISTS).find(new Document("consultant_id", consultantId)
                        .append("status", "waiting").append("used_for", "private_call")
                        .append("session_info.mode", new Document("$in", activeModes)))
                .sort(new Document("priority", -1).append("createdAt", 1)).into(new ArrayList<>());
    }

    private Document findById(String collection, String value) {
        if (value == null) return null;
        return mongo.getCollection(collection).find(new Document("_id", id(value))).first();
    }

    private Object id(String value) { return ObjectId.isValid(value) ? new ObjectId(value) : value; }
    private String consultantLock(String id) { return "lock:consultant-call:" + id; }

    private List<String> fcmTokens(Document actor) {
        if (actor == null || !(actor.get("device") instanceof Document device)
                || !(device.get("fcmToken") instanceof List<?> tokens)) return List.of();
        return tokens.stream().filter(t -> t != null && !String.valueOf(t).isBlank())
                .map(String::valueOf).toList();
    }
}
