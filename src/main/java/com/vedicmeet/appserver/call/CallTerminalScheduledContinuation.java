package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import java.util.List;

/** Source ordering for a scheduled missed rejoin: timeout -> next caller -> missed penalty.
 * Selection is checkpointed once; a recovery never chooses a second caller. Cache removal uses
 * compare/delete, so a newer pending-session cache value is never removed by an old worker.
 */
@Service
public class CallTerminalScheduledContinuation {
    private static final DefaultRedisScript<Long> REMOVE_OBSERVED=new DefaultRedisScript<>(
            "if redis.call('GET',KEYS[1])==ARGV[1] then return redis.call('DEL',KEYS[1]) else return 0 end",Long.class);
    private final MongoCallTerminalStore terminals;
    private final CallIntegrationOutboxService outbox;
    private final MongoTemplate mongo;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final ObjectProvider<CallQueueService> queue;
    private final ObjectProvider<CallLifecycleService> lifecycle;
    public CallTerminalScheduledContinuation(MongoCallTerminalStore terminals,CallIntegrationOutboxService outbox,MongoTemplate mongo,
            StringRedisTemplate redis,ObjectMapper mapper,ObjectProvider<CallQueueService> queue,ObjectProvider<CallLifecycleService> lifecycle){
        this.terminals=terminals;this.outbox=outbox;this.mongo=mongo;this.redis=redis;this.mapper=mapper;this.queue=queue;this.lifecycle=lifecycle;
    }
    public void process(CallIntegrationOutboxService.ClaimedJob job){
        outbox.requireClaim(job);String intentId=job.payload().getString("intentId");Document intent=terminals.find(intentId);
        if(intent==null || !"COMMITTED".equals(intent.get("state")) || !Boolean.TRUE.equals(doc(intent.get("result")).get("sessionSettlement"))
                || !Boolean.TRUE.equals(intent.get("sessionRuntimeEffectsCompleted")))throw new IllegalStateException("SCHEDULED_CONTINUATION_NOT_READY");
        if(Boolean.TRUE.equals(intent.get("effectsCompleted")))return;
        var r=MongoCallTerminalStore.request(intent);Document row=terminals.waitlist(r.roomId()),info=doc(row==null?null:row.get("session_info"));
        if(row==null || !"completed".equals(row.get("status")) || !r.attemptId().equals(info.get("callAttemptId"))
                || !r.userId().equals(row.get("user_id")) || !r.consultantId().equals(row.get("consultant_id"))
                || !"java".equals(info.get("callOwner")) || !intentId.equals(info.get("terminalIntentId")))throw new IllegalStateException("SCHEDULED_CONTINUATION_BINDING_CHANGED");
        Document work=doc(job.raw().get("work")),selection=doc(work.get("selection"));
        if(!work.containsKey("selection")){
            selection=select(r);outbox.updateWork(job,"selection",selection);
        }
        if(!outbox.stepCompleted(job,"observed-cache")){
            outbox.requireClaim(job);
            if(selection.get("cacheValue") instanceof String observed)redis.execute(REMOVE_OBSERVED,List.of("ncache:sessions:"+r.consultantId()),observed);
            outbox.markStep(job,"observed-cache");
        }
        if(!outbox.stepCompleted(job,"next-call")){
            outbox.requireClaim(job);
            if(selection.containsKey("roomId")){
                if(!r.consultantId().equals(selection.get("consultantId")) || text(selection.get("userId")).isBlank()
                        || text(selection.get("roomId")).isBlank() || text(selection.get("callMode")).isBlank())throw new IllegalStateException("SCHEDULED_NEXT_CALLER_INVALID");
                var calls=lifecycle.getIfAvailable();if(calls==null)throw new IllegalStateException("SCHEDULED_CONTINUATION_LIFECYCLE_NOT_WIRED");
                calls.initiateCallAs("system",selection.getString("userId"),selection.getString("consultantId"),selection.getString("roomId"),selection.getString("callMode"));
            }
            outbox.markStep(job,"next-call");
        }
        outbox.requireClaim(job);terminals.finishScheduledEffects(intentId,job);
    }
    private Document select(MongoCallTerminalStore.Request r){
        String raw=redis.opsForValue().get("ncache:sessions:"+r.consultantId());
        if(raw!=null && !raw.isBlank()){
            String room=raw;
            try{if(raw.startsWith("\""))room=mapper.readValue(raw,String.class);}catch(Exception malformed){throw new IllegalStateException("SCHEDULED_PENDING_CACHE_INVALID");}
            if(room==null || !room.matches("[A-Za-z0-9:_-]{1,128}"))throw new IllegalStateException("SCHEDULED_PENDING_CACHE_INVALID");
            Document result=new Document("cacheValue",raw),pending=byId(Collections.WAITLISTS,room);
            if(pending==null)return result; // source had a pending cache; no fallback to ordinary queue
            requireTarget(pending,r.consultantId());
            return result.append("roomId",room).append("userId",text(pending.get("user_id"))).append("consultantId",r.consultantId()).append("callMode","session");
        }
        var selector=queue.getIfAvailable();if(selector==null)throw new IllegalStateException("SCHEDULED_CONTINUATION_QUEUE_NOT_WIRED");
        Document consultant=byId(Collections.CONSULTANTS,r.consultantId());if(consultant==null)throw new IllegalStateException("SCHEDULED_CONTINUATION_CONSULTANT_MISSING");
        var next=selector.sendCallNotificationToNextUser(consultant);if(next==null)return new Document();
        Document target=byId(Collections.WAITLISTS,next.roomId);requireTarget(target,r.consultantId());
        if(!text(target.get("user_id")).equals(next.userId) || !r.consultantId().equals(next.consultantId))throw new IllegalStateException("SCHEDULED_NEXT_CALLER_INVALID");
        return new Document("roomId",next.roomId).append("userId",next.userId).append("consultantId",next.consultantId).append("callMode",next.callMode);
    }
    private void requireTarget(Document target,String consultant){
        Object owner=doc(target==null?null:target.get("session_info")).get("callOwner");
        if(target==null || !consultant.equals(text(target.get("consultant_id"))) || owner!=null && !"java".equals(owner)
                || text(target.get("user_id")).isBlank())throw new IllegalStateException("SCHEDULED_CONTINUATION_TARGET_MISMATCH");
    }
    private Document byId(String collection,String value){return mongo.getCollection(collection).find(new Document("_id",ObjectId.isValid(value)?new ObjectId(value):value)).first();}
    private static Document doc(Object value){return value instanceof Document d?d:new Document();}
    private static String text(Object value){return value==null?"":String.valueOf(value);}
}
