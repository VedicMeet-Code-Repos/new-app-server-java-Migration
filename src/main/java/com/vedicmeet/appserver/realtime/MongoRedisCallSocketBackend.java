package com.vedicmeet.appserver.realtime;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import com.vedicmeet.appserver.call.CallAcceptService;
import com.vedicmeet.appserver.call.CallCancelService;
import com.vedicmeet.appserver.call.CallCompletionService;
import com.vedicmeet.appserver.call.CallExtendService;
import com.vedicmeet.appserver.call.ScheduledSessionRejoinService;
import com.vedicmeet.appserver.call.CallTerminalEntryService;

/**
 * Read-side implementation used by the Java /app Socket.IO namespace.
 *
 * <p>Mutating call operations deliberately fail closed. The Java service must not accept ownership
 * of a Node-created call until its durable timer, settlement, notification, and multi-instance socket
 * transports are all installed. Read handlers can be contract-tested without creating split brain.</p>
 */
@Component
public class MongoRedisCallSocketBackend implements CallSocketBackend {

    private final MongoTemplate mongo;
    private final StringRedisTemplate redis;
    private final SocketEventPublisher events;
    private final CallAcceptService accept;
    private final CallCancelService cancel;
    private final CallCompletionService completion;
    private final CallExtendService extend;
    private final ScheduledSessionRejoinService rejoins;
    private final CallTerminalEntryService terminals;

    public MongoRedisCallSocketBackend(MongoTemplate mongo, StringRedisTemplate redis,
                                       SocketEventPublisher events, CallAcceptService accept,
                                       CallCancelService cancel, CallCompletionService completion,
                                       CallExtendService extend, ScheduledSessionRejoinService rejoins,
                                       CallTerminalEntryService terminals) {
        this.mongo = mongo;
        this.redis = redis;
        this.events = events;
        this.accept = accept;
        this.cancel = cancel;
        this.completion = completion;
        this.extend = extend;
        this.rejoins = rejoins;
        this.terminals = terminals;
    }

    @Override public void acceptCall(String roomId, String userId, String consultantId, String type) {
        accept.acceptCall(roomId, userId, consultantId, type);
    }
    @Override public void cancelCall(String roomId, String userId, String consultantId) {
        cancel.cancelCall(roomId, userId, consultantId);
    }
    @Override public Object finishScheduledSession(Document waitlist, String authenticatedConsultant, boolean cancelOrigin) {
        return terminals.endScheduled(waitlist, authenticatedConsultant, cancelOrigin);
    }
    @Override public Object handleCallTimeout(Document waitlist,String callStatus,String callEndedBy) {
        return completion.completeFromSnapshot(waitlist,callStatus,callEndedBy);
    }
    @Override public Object handleCallTimeout(Document waitlist,String callStatus,String callEndedBy,String endReason,double noResponseSeconds) {
        return completion.completeFromSnapshot(waitlist,callStatus,callEndedBy,
                endReason==null?null:new CallCompletionService.NoResponseRequest(endReason,noResponseSeconds));
    }
    @Override public Document masterChatControl() {
        return mongo.getCollection(Collections.MASTERS).find(new Document())
                .projection(new Document("consultantOnGoingSessionControlChatProps",1)).first();
    }
    @Override public long completedPrivateCount(String userId) {
        return mongo.getCollection(Collections.WAITLISTS).countDocuments(new Document("user_id",userId)
                .append("used_for","private_call").append("status","completed"));
    }
    @Override public void initiateSessionCallToConsultant(Document waitlist,String authenticatedConsultant) {
        rejoins.initiate(waitlist,authenticatedConsultant);
    }
    @Override public boolean extendCallDuration(String roomId, long additionalSeconds) {
        return extend.extendCall(roomId, additionalSeconds);
    }

    @Override
    public Document findProgressSessionForConsultant(String roomId, String consultantId) {
        return mongo.getCollection(Collections.WAITLISTS).find(idFilter(roomId)
                .append("used_for", "session").append("status", "progress")
                .append("consultant_id", consultantId)).first();
    }

    @Override
    public Document findProgressWaitlistForActor(String roomId, String userType, String actorId) {
        Document filter = idFilter(roomId).append("status", "progress");
        if (CallSocketDispatcher.USER.equals(userType)) filter.append("user_id", actorId);
        if (CallSocketDispatcher.CONSULTANT.equals(userType)) filter.append("consultant_id", actorId);
        return mongo.getCollection(Collections.WAITLISTS).find(filter).first();
    }

    @Override
    public Map<String, String> getCallData(String roomId) {
        Map<Object, Object> raw = redis.opsForHash().entries(roomId);
        Map<String, String> result = new LinkedHashMap<>();
        raw.forEach((key, value) -> result.put(String.valueOf(key), String.valueOf(value)));
        return result;
    }

    @Override
    public boolean isWaitlistCompleted(String roomId) {
        return mongo.getCollection(Collections.WAITLISTS)
                .countDocuments(idFilter(roomId).append("status", "completed")) > 0;
    }

    @Override
    public void deleteCallData(String roomId) {
        // A status read is not authority to delete a possibly newer hash. Durable bound
        // completion/terminal consumers own cleanup; the public read result is unchanged.
    }

    @Override
    public Document findCompletedWaitlistTime(String roomId) {
        return mongo.getCollection(Collections.WAITLISTS)
                .find(idFilter(roomId).append("status", "completed"))
                .projection(new Document("timeLap", 1).append("used_for", 1)).first();
    }

    @Override
    public Document findWaitlistTime(String roomId) {
        return mongo.getCollection(Collections.WAITLISTS).find(idFilter(roomId))
                .projection(new Document("timeLap", 1)).first();
    }

    @Override
    public boolean isTimerActive(String timerKey) {
        return Boolean.TRUE.equals(redis.hasKey(timerKey));
    }

    @Override
    public long getRemainingTime(String timerKey) {
        Long ttl = redis.getExpire(timerKey, TimeUnit.SECONDS);
        return ttl == null ? -2L : ttl;
    }

    @Override public void joinRoom(String roomId) { /* handled on the authenticated client */ }
    @Override public void leaveRoom(String roomId) { /* handled on the authenticated client */ }
    @Override public void emit(String event, Object payload) { events.emitToCurrent(event, payload); }

    private Document idFilter(String id) {
        Object value = id != null && ObjectId.isValid(id) ? new ObjectId(id) : id;
        return new Document("_id", value);
    }

}
