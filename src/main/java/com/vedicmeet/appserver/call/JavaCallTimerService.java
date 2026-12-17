package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bson.types.ObjectId;

/**
 * Durable Java-owned replacement for the BullMQ delayed call timers.
 *
 * <p>The Redis key remains the user-visible billing clock, exactly as in Node. A companion Mongo
 * record supplies durable callback delivery after a JVM restart. Records are keyed by
 * {@code <type>:<roomId>}, so retrying schedule is idempotent and cannot create duplicate callbacks.</p>
 */
@Service
public class JavaCallTimerService {

    public enum Type { CALL_MISSED, CALL_TIMEOUT, CALL_NEXT_USER }

    public record ClaimedTimer(String id, Type type, String roomId, String userId,
                               String consultantId, String callType, int attempts,
                               String generation, String claimToken, String attemptId, Date dueAt) {
        public ClaimedTimer(String id, Type type, String roomId, String userId, String consultantId, String callType, int attempts) {
            this(id,type,roomId,userId,consultantId,callType,attempts,null,null,null,null);
        }
    }

    private final MongoTemplate mongo;
    private final TimerWriteService redisClock;

    public JavaCallTimerService(MongoTemplate mongo, TimerWriteService redisClock) {
        this.mongo = mongo;
        this.redisClock = redisClock;
    }

    public void scheduleMissed(String roomId, String userId, String consultantId,
                               String callType, long seconds) {
        schedule(Type.CALL_MISSED, roomId, userId, consultantId, callType,
                "timer:" + roomId, seconds);
    }

    /** A callback replay must not grant another 30 seconds from its retry time. */
    public void scheduleMissedUntil(String roomId, String userId, String consultantId, Date deadline) {
        long remaining = Math.max(1, (deadline.getTime() - System.currentTimeMillis() + 999) / 1000);
        schedule(Type.CALL_MISSED, roomId, userId, consultantId, "call", "timer:" + roomId, remaining, deadline);
    }

    public void scheduleTimeout(String roomId, String userId, String consultantId, long seconds) {
        schedule(Type.CALL_TIMEOUT, roomId, userId, consultantId, "call",
                roomId + ":duration", seconds);
    }

    /** Durable equivalent of Node's 30-second reconnect callback. No Redis billing clock is armed. */
    public void scheduleNextUser(String completedRoomId, String consultantId, long seconds) {
        if (completedRoomId == null || completedRoomId.isBlank()
                || consultantId == null || consultantId.isBlank() || seconds <= 0) {
            throw new IllegalArgumentException("INVALID_CALL_CONTINUATION_TIMER");
        }
        Date now = new Date();
        Document set = new Document("type", Type.CALL_NEXT_USER.name())
                .append("roomId", completedRoomId).append("consultantId", consultantId)
                .append("callType", "continuation").append("dueAt",
                        Date.from(Instant.now().plusSeconds(seconds)))
                .append("status", "PENDING").append("owner", "java")
                .append("attempts", 0).append("updatedAt", now);
        reserve(Type.CALL_NEXT_USER,completedRoomId,set);
    }

    private void schedule(Type type, String roomId, String userId, String consultantId,
                          String callType, String redisKey, long seconds) {
        schedule(type, roomId, userId, consultantId, callType, redisKey, seconds, Date.from(Instant.now().plusSeconds(seconds)));
    }

    private void schedule(Type type, String roomId, String userId, String consultantId,
                          String callType, String redisKey, long seconds, Date dueAt) {
        if (roomId == null || roomId.isBlank() || seconds <= 0) {
            throw new IllegalArgumentException("INVALID_CALL_TIMER");
        }
        Date now = new Date();
        String id = timerId(type, roomId);
        Document set = new Document("type", type.name())
                .append("roomId", roomId)
                .append("userId", userId)
                .append("consultantId", consultantId)
                .append("callType", callType == null ? "call" : callType)
                .append("redisKey", redisKey)
                .append("dueAt", dueAt)
                .append("status", "ARMING")
                .append("owner", "java")
                .append("attempts", 0)
                .append("updatedAt", now);
        Document reserved=reserve(type,roomId,set);
        try {
            if (!redisClock.registerTimerFenced(redisKey, seconds, revision(reserved))) {
                throw new IllegalStateException("CALL_TIMER_CLOCK_SUPERSEDED");
            }
            armed(reserved,dueAt);
        } catch (RuntimeException redisFailure) {
            mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(
                    versionFilter(reserved).append("status", "ARMING"),
                    new Document("$set", new Document("status", "FAILED_TO_ARM")
                            .append("lastError", safeMessage(redisFailure)).append("updatedAt", new Date())));
            throw redisFailure;
        }
    }

    public void cancelMissed(String roomId) {
        cancel(Type.CALL_MISSED, roomId, "timer:" + roomId);
    }

    public void cancelTimeout(String roomId) {
        cancel(Type.CALL_TIMEOUT, roomId, roomId + ":duration");
    }
    /** Original acceptance recovery cannot cancel a newer scheduled-rejoin missed timer. */
    public void cancelInitialMissed(String room,String attempt){
        if(attempt==null || attempt.isBlank())throw new IllegalArgumentException("ACCEPTANCE_TIMER_ATTEMPT_REQUIRED");
        Document canceled=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                new Document("_id",timerId(Type.CALL_MISSED,room)).append("owner","java").append("attemptId",attempt).append("callType","call").append("rejoinId",new Document("$exists",false)),
                new Document("$set",new Document("status","CANCELLED").append("generation",UUID.randomUUID().toString()).append("updatedAt",new Date()))
                        .append("$inc",new Document("revision",1L)).append("$unset",new Document("claimToken","")),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(canceled!=null)redisClock.stopTimerFenced("timer:"+room,revision(canceled));
    }

    /** Terminal recovery is scoped to its original attempt, never a replacement call's clock. */
    public void cancelTerminalTimers(String roomId,String attemptId){
        if(attemptId==null || attemptId.isBlank())throw new IllegalArgumentException("TERMINAL_TIMER_ATTEMPT_REQUIRED");
        for(Type type:List.of(Type.CALL_MISSED,Type.CALL_TIMEOUT)){
            Document canceled=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                    new Document("_id",timerId(type,roomId)).append("owner","java").append("attemptId",attemptId),
                    new Document("$set",new Document("status","CANCELLED").append("generation",UUID.randomUUID().toString()).append("updatedAt",new Date()))
                            .append("$inc",new Document("revision",1L)).append("$unset",new Document("claimToken","")),
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
            if(canceled!=null)redisClock.stopTimerFenced(type==Type.CALL_MISSED?"timer:"+roomId:roomId+":duration",revision(canceled));
        }
    }

    private void cancel(Type type, String roomId, String redisKey) {
        Document canceled=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                new Document("_id",timerId(type,roomId)).append("owner","java"),
                new Document("$set",new Document("status","CANCELLED").append("generation",UUID.randomUUID().toString())
                        .append("updatedAt",new Date())).append("$inc",new Document("revision",1L))
                        .append("$unset",new Document("claimToken","")),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        // A missing Java timer is not permission to delete a Node-owned billing key.
        if(canceled!=null)redisClock.stopTimerFenced(redisKey,revision(canceled));
    }

    /** Extends both the Redis billing clock and the durable due time. */
    public boolean extendTimeout(String roomId, long additionalSeconds) {
        if (additionalSeconds <= 0) return false;
        String key = roomId + ":duration";
        if(redisClock.getRemainingTime(key)<=0)return false;
        Document row=waitlist(roomId);
        if(row==null || !"progress".equals(row.get("status")))return false;
        Document changed=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                new Document("_id",timerId(Type.CALL_TIMEOUT,roomId)).append("owner","java")
                        .append("attemptId",attempt(row)).append("status",new Document("$in",List.of("PENDING","RUNNING","FAILED_TO_ARM"))),
                new Document("$set",new Document("status","ARMING").append("generation",UUID.randomUUID().toString())
                        .append("updatedAt",new Date())).append("$inc",new Document("revision",1L))
                        .append("$unset",new Document("claimToken","")),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(changed==null)throw new IllegalStateException("CALL_TIMER_EXTENSION_BUSY_OR_SUPERSEDED");
        long remaining=redisClock.extendTimerFenced(key,additionalSeconds,revision(changed));
        armed(changed,remaining>0?Date.from(Instant.now().plusSeconds(remaining)):changed.getDate("dueAt"));
        return remaining>0;
    }

    /** Atomically claims one due callback. Multiple Java workers cannot execute it twice. */
    public ClaimedTimer claimNextDue() {
        Date now = new Date();
        Date stale=Date.from(Instant.now().minusSeconds(60));
        Document ready=new Document("$or",List.of(
                new Document("status","PENDING").append("dueAt",new Document("$lte",now))
                        .append("$or",List.of(new Document("nextAttemptAt",null),new Document("nextAttemptAt",new Document("$lte",now)))),
                new Document("status","RUNNING").append("claimedAt",new Document("$lte",stale)),
                new Document("status",new Document("$in",List.of("ARMING","FAILED_TO_ARM"))).append("updatedAt",new Document("$lte",stale))));
        Document claimed = mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                new Document("owner", "java").append("$and",List.of(ready)),
                new Document("$set", new Document("status", "RUNNING")
                        .append("claimedAt", now).append("updatedAt", now).append("claimToken",UUID.randomUUID().toString()))
                        .append("$inc", new Document("attempts", 1)),
                new FindOneAndUpdateOptions().sort(new Document("dueAt", 1))
                        .returnDocument(ReturnDocument.AFTER));
        return claimed == null ? null : toTimer(claimed);
    }

    public void markCompleted(ClaimedTimer timer) {
        Document completed=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                claimFilter(timer),
                new Document("$set", new Document("status", "COMPLETED")
                        .append("completedAt", new Date()).append("updatedAt", new Date()))
                        .append("$inc",new Document("revision",1L)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(completed!=null && timer.type()!=Type.CALL_NEXT_USER && sameCallBinding(waitlist(timer.roomId()),timer))
            redisClock.stopTimerFenced(clockKey(timer),revision(completed));
    }

    public void retire(ClaimedTimer timer,String reason) {
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(claimFilter(timer),
                new Document("$set",new Document("status","COMPLETED").append("retiredReason",reason)
                        .append("completedAt",new Date()).append("updatedAt",new Date())));
    }

    public void retryOrFail(ClaimedTimer timer, RuntimeException failure, int maxAttempts) {
        boolean retry = timer.attempts() < maxAttempts;
        Document set = new Document("status", retry ? "PENDING" : "FAILED")
                .append("lastError", safeMessage(failure)).append("updatedAt", new Date());
        if (retry) set.append("nextAttemptAt", Date.from(Instant.now().plusSeconds(Math.min(30, 1L << Math.min(timer.attempts(),5)))));
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(
                claimFilter(timer), new Document("$set", set));
    }
    /** Expected booking-order wait is not another billing clock and must not spend retry budget. */
    public void deferBookingIntake(ClaimedTimer timer,Date due){
        long now=System.currentTimeMillis();if(timer.type()!=Type.CALL_NEXT_USER||due==null||due.getTime()>now+30_000)throw new IllegalArgumentException("BOOKING_INTAKE_TIMER_DEFER_INVALID");
        if(mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(claimFilter(timer),
                new Document("$set",new Document("status","PENDING").append("nextAttemptAt",new Date(Math.max(due.getTime(),now+250))).append("updatedAt",new Date()))
                        .append("$inc",new Document("attempts",-1)).append("$unset",new Document("claimToken",""))).getMatchedCount()!=1)throw new IllegalStateException("CALL_TIMER_CLAIM_LOST");
    }

    private ClaimedTimer toTimer(Document d) {
        return new ClaimedTimer(d.getString("_id"), Type.valueOf(d.getString("type")),
                d.getString("roomId"), d.getString("userId"), d.getString("consultantId"),
                d.getString("callType"), number(d.get("attempts")),d.getString("generation"),d.getString("claimToken"),
                d.getString("attemptId"),d.getDate("dueAt"));
    }

    private int number(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private String timerId(Type type, String roomId) {
        return type.name() + ":" + roomId;
    }

    private String safeMessage(Throwable error) {
        return error==null?"unknown":error.getClass().getSimpleName();
    }

    /** Recheck current claim and party/attempt binding; live Redis TTL postpones early delivery. */
    public boolean canExecute(ClaimedTimer timer) {
        if(timer.claimToken()==null)return false;
        Document current=mongo.getCollection(Collections.JAVA_CALL_TIMERS).find(claimFilter(timer)).first();
        if(current==null)return false;
        Document row=waitlist(timer.roomId());
        if(row==null || !Objects.equals(attempt(row),timer.attemptId())
                || timer.userId()!=null && !timer.userId().equals(String.valueOf(row.get("user_id")))
                || timer.consultantId()!=null && !timer.consultantId().equals(String.valueOf(row.get("consultant_id")))
                || !"java".equals(doc(row.get("session_info")).get("callOwner"))
                || timer.type()==Type.CALL_TIMEOUT && !"progress".equals(row.get("status"))
                || timer.type()==Type.CALL_MISSED && !("initiated".equals(row.get("status")) || "session".equals(timer.callType()) && "progress".equals(row.get("status")))) {
            // Retire the old work only. Its clock may already belong to a replacement attempt or
            // another migration owner; absence of matching evidence is not permission to delete it.
            retire(timer,"ATTEMPT_OR_PARTY_CHANGED");
            return false;
        }
        if(timer.type()!=Type.CALL_NEXT_USER){
            long remaining=redisClock.getRemainingTime(clockKey(timer));
            if(remaining==-1)throw new IllegalStateException("CALL_TIMER_CLOCK_HAS_NO_EXPIRY");
            Date due=current.getDate("dueAt");
            if(remaining>=0 || due!=null && due.after(new Date())){
                Date retryAt=remaining>=0?Date.from(Instant.now().plusSeconds(Math.max(1,remaining))):due;
                mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(claimFilter(timer),
                        new Document("$set",new Document("status","PENDING").append("dueAt",retryAt).append("updatedAt",new Date()))
                                .append("$unset",new Document("claimToken","").append("nextAttemptAt","")));
                return false;
            }
        }
        return true;
    }

    public void deferActiveClock(ClaimedTimer timer) {
        long ttl=redisClock.getRemainingTime(clockKey(timer));
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(claimFilter(timer),
                new Document("$set",new Document("status","PENDING").append("dueAt",Date.from(Instant.now().plusSeconds(Math.max(1,ttl))))
                        .append("updatedAt",new Date())).append("$unset",new Document("claimToken","")));
    }

    /** Recovery uses the original progress deadline and never resets an active/extended clock. */
    public boolean ensureTimeout(String room,String user,String consultant,String expectedAttempt,Date originalDeadline) {
        Document row=waitlist(room);
        if(row==null || doc(row.get("session_info")).containsKey("scheduledRejoin") || !"progress".equals(row.get("status")) || !Objects.equals(attempt(row),expectedAttempt)
                || !Objects.equals(user,row.get("user_id")) || !Objects.equals(consultant,row.get("consultant_id"))
                || !"java".equals(doc(row.get("session_info")).get("callOwner")))return false;
        String id=timerId(Type.CALL_TIMEOUT,room),key=room+":duration";
        Document existing=mongo.getCollection(Collections.JAVA_CALL_TIMERS).find(new Document("_id",id).append("owner","java")).first();
        if(existing!=null && existing.containsKey("rejoinId"))return false;
        boolean same=existing!=null && Objects.equals(existing.get("attemptId"),expectedAttempt);
        if(same && "RECHARGE_PENDING".equals(existing.get("status")))throw new IllegalStateException("CALL_TIMER_RECHARGE_PENDING");
        if(same && java.util.Set.of("COMPLETED","CANCELLED","FAILED").contains(String.valueOf(existing.get("status"))))return false;
        long remaining=redisClock.getRemainingTime(key);
        if(same && java.util.Set.of("PENDING","RUNNING").contains(String.valueOf(existing.get("status"))) && remaining>=0)return true;
        if(remaining==-1)throw new IllegalStateException("CALL_TIMER_CLOCK_HAS_NO_EXPIRY");
        Date deadline=same && existing.getDate("dueAt")!=null?existing.getDate("dueAt"):originalDeadline;
        if(deadline==null)throw new IllegalStateException("CALL_TIMER_PROGRESS_DEADLINE_MISSING");
        if(remaining>=0)deadline=Date.from(Instant.now().plusSeconds(Math.max(1,remaining)));
        Document fields=new Document("type",Type.CALL_TIMEOUT.name()).append("roomId",room).append("userId",user)
                .append("consultantId",consultant).append("callType","call").append("redisKey",key).append("dueAt",deadline)
                .append("status","ARMING").append("attempts",0);
        Document reserved=reserve(Type.CALL_TIMEOUT,room,fields);
        long seconds=Math.max(0,(deadline.getTime()-System.currentTimeMillis()+999)/1000);
        if(remaining==-2 && seconds>0 && !redisClock.registerTimerFenced(key,seconds,revision(reserved))) {
            throw new IllegalStateException("CALL_TIMER_CLOCK_SUPERSEDED");
        }
        armed(reserved,deadline);return true;
    }

    private Document reserve(Type type,String room,Document values){
        Document row=waitlist(room);
        if(row==null)throw new IllegalStateException("CALL_TIMER_WAITLIST_NOT_FOUND");
        Object owner=doc(row.get("session_info")).get("callOwner");
        if(!"java".equals(owner))throw new IllegalStateException("CALL_TIMER_NOT_JAVA_OWNED");
        if(values.get("userId")!=null && !Objects.equals(values.get("userId"),row.get("user_id"))
                || values.get("consultantId")!=null && !Objects.equals(values.get("consultantId"),row.get("consultant_id")))
            throw new IllegalStateException("CALL_TIMER_PARTY_MISMATCH");
        if(type==Type.CALL_TIMEOUT && !"progress".equals(row.get("status")))throw new IllegalStateException("CALL_TIMER_NOT_PROGRESSING");
        if(type==Type.CALL_MISSED && !("initiated".equals(row.get("status")) || "session".equals(values.get("callType")) && "progress".equals(row.get("status"))))
            throw new IllegalStateException("CALL_TIMER_NOT_RINGING");
        Document fields=new Document(values).append("owner","java").append("attemptId",attempt(row))
                .append("generation",UUID.randomUUID().toString()).append("updatedAt",new Date());
        Document reservation=new Document("_id",timerId(type,room)).append("owner",new Document("$in",java.util.Arrays.asList(null,"java")));
        if(type==Type.CALL_TIMEOUT)reservation.append("rejoinId",new Document("$exists",false));
        Document result=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                reservation,
                new Document("$set",fields).append("$inc",new Document("revision",1L))
                        .append("$unset",new Document("claimToken","").append("nextAttemptAt",""))
                        .append("$setOnInsert",new Document("createdAt",new Date())),
                new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
        if(result==null)throw new IllegalStateException("CALL_TIMER_RESERVATION_FAILED");return result;
    }
    private void armed(Document reserved,Date due){
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(versionFilter(reserved).append("status","ARMING"),
                new Document("$set",new Document("status","PENDING").append("dueAt",due).append("updatedAt",new Date())));
    }
    static Document claimFilter(ClaimedTimer timer){return new Document("_id",timer.id()).append("owner","java").append("status","RUNNING")
            .append("generation",timer.generation()).append("claimToken",timer.claimToken());}
    private Document versionFilter(Document d){return new Document("_id",d.get("_id")).append("owner","java")
            .append("generation",d.get("generation")).append("revision",d.get("revision"));}
    private long revision(Document d){Object v=d.get("revision");if(!(v instanceof Number n) || n.longValue()<1)throw new IllegalStateException("CALL_TIMER_REVISION_MISSING");return ((Number)v).longValue();}
    private Document waitlist(String room){return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",ObjectId.isValid(room)?new ObjectId(room):room)).first();}
    private String attempt(Document row){Object value=doc(row.get("session_info")).get("callAttemptId");return value==null?null:String.valueOf(value);}
    private Document doc(Object value){return value instanceof Document d?d:new Document();}
    private boolean sameCallBinding(Document row,ClaimedTimer timer){return row!=null && "java".equals(doc(row.get("session_info")).get("callOwner"))
            && Objects.equals(attempt(row),timer.attemptId()) && Objects.equals(row.get("user_id"),timer.userId())
            && Objects.equals(row.get("consultant_id"),timer.consultantId());}
    private String clockKey(ClaimedTimer timer){return timer.type()==Type.CALL_MISSED?"timer:"+timer.roomId():timer.roomId()+":duration";}
}
