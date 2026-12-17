package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.InteraktClient;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Recoverable delivery for committed terminals. Mongo money is NEVER performed here.
 * Transport delivery is at-least-once: a crash after provider acceptance can repeat a notification,
 * but cannot repeat the transaction/refund/flag/history. Every checkpoint is claim-token fenced.
 */
@Service
public class CallTerminalEffectsService {
    private final MongoCallTerminalStore store;
    private final AtomicCallTerminalRepository redis;
    private final JavaCallTimerService timers;
    private final CallIntegrationOutboxService outbox;
    private final SocketEventPublisher events;
    private final PushNotificationService push;
    private final InteraktClient interakt;
    private final MongoTemplate mongo;
    private final ObjectProvider<CallQueueService> queue;
    private final ObjectProvider<CallLifecycleService> lifecycle;
    private final CallTerminalScheduledContinuation scheduled;
    public CallTerminalEffectsService(MongoCallTerminalStore store,AtomicCallTerminalRepository redis,JavaCallTimerService timers,
            CallIntegrationOutboxService outbox,SocketEventPublisher events,PushNotificationService push,InteraktClient interakt,
            MongoTemplate mongo,ObjectProvider<CallQueueService> queue,ObjectProvider<CallLifecycleService> lifecycle,CallTerminalScheduledContinuation scheduled){
        this.store=store;this.redis=redis;this.timers=timers;this.outbox=outbox;this.events=events;this.push=push;
        this.interakt=interakt;this.mongo=mongo;this.queue=queue;this.lifecycle=lifecycle;this.scheduled=scheduled;
    }
    public void effects(CallIntegrationOutboxService.ClaimedJob job){
        Document intent=committed(job);if(Boolean.TRUE.equals(intent.get("effectsCompleted")))return;
        var r=MongoCallTerminalStore.request(intent);Document result=doc(intent.get("result"));
        Document row=store.waitlist(r.roomId()),info=doc(row==null?null:row.get("session_info"));
        if(row==null || !"java".equals(info.get("callOwner")) || !r.attemptId().equals(info.get("callAttemptId"))
                || !r.userId().equals(row.get("user_id")) || !r.consultantId().equals(row.get("consultant_id"))
                || !intent.get("_id").equals(info.get("terminalIntentId")) || !result.get("status").equals(row.get("status")))
            throw new IllegalStateException("TERMINAL_EFFECTS_BINDING_CHANGED");
        step(job,"redis-terminal",()->{
            if(!redis.finish(intent.getString("_id"),r.roomId(),r.attemptId(),r.consultantId(),result.getString("redisStatus")))
                throw new IllegalStateException("TERMINAL_RUNTIME_FINALIZATION_UNPROVEN");
        });
        step(job,"timer-cleanup",()->timers.cancelTerminalTimers(r.roomId(),r.attemptId()));
        Map<String,Object> action=Map.of("action","call_missed","data",Map.of());
        if(Boolean.TRUE.equals(result.get("sessionSettlement"))){
            step(job,"session-hash-cleanup",()->{
                if(!redis.deleteSettledSession(intent.getString("_id"),r.roomId(),r.attemptId()))throw new IllegalStateException("SCHEDULED_SESSION_HASH_CHANGED");
            });
            Map<String,Object> leave=new LinkedHashMap<>();leave.put("roomId",row.get("threadId"));leave.put("waitlistId",r.roomId());
            leave.put("callEndedBy",r.kind().endedBy());leave.put("isNeedToShowAgainFirstConsultation",false);
            step(job,"user-session-ended",()->events.emitTerminalToRoom(r.userId(),"leave_call_room",leave));
            step(job,"cons-session-ended",()->events.emitTerminalToRoom(r.consultantId(),"leave_call_room",leave));
            step(job,"session-initiation-cleanup",()->store.deleteScheduledInitiation(intent.getString("_id"),job));
        }else if(r.kind()==CallTerminalPolicy.Kind.CANCEL){
            if(Boolean.TRUE.equals(result.get("flagConsultant")))step(job,"cons-action",()->events.emitTerminalToRoom(r.consultantId(),"app_action",action));
            Map<String,Object> user=new LinkedHashMap<>(Map.of("roomId",r.roomId(),"status","cancelled","cancelledBy",result.getString("cancelledBy")));
            if("consultant".equals(result.get("cancelledBy")))user.put("consultantId",r.consultantId());
            step(job,"user-canceled",()->events.emitTerminalToRoom(r.userId(),"call_canceled",user));
            step(job,"cons-canceled",()->events.emitTerminalToRoom(r.consultantId(),"call_canceled",Map.of("roomId",r.roomId(),"status","cancelled","cancelledBy",result.getString("cancelledBy"))));
        }else if("MISSED_BOTH".equals(result.get("outcome"))){
            step(job,"user-missed",()->events.emitTerminalToRoom(r.userId(),"call_missed",Map.of("roomId",r.roomId(),"message","Call was not answered","consultantId",r.consultantId())));
            step(job,"cons-missed",()->events.emitTerminalToRoom(r.consultantId(),"call_missed",Map.of("roomId",r.roomId(),"message","Call was not answered")));
            step(job,"cons-action",()->events.emitTerminalToRoom(r.consultantId(),"app_action",action));
        }else if("CONSULTANT_MISSED".equals(result.get("outcome"))){
            step(job,"user-missed",()->events.emitTerminalToRoom(r.userId(),"call_missed",Map.of("roomId",r.roomId(),"message","Consultant missed the call","consultantId",r.consultantId())));
            step(job,"cons-action",()->events.emitTerminalToRoom(r.consultantId(),"app_action",action));
        }
        outbox.requireClaim(job);store.finishEffects(intent.getString("_id"),job);
    }
    public void notification(CallIntegrationOutboxService.ClaimedJob job){
        committed(job);Document payload=job.payload();String role=payload.getString("role");
        if(!"user".equals(role) && !"cons".equals(role))throw new IllegalArgumentException("INVALID_TERMINAL_NOTICE_ROLE");
        Document actor=actor(role,payload.getString("actorId"));
        for(String token:CallTerminalNotificationStore.tokens(actor)){
            // Fingerprints are checkpoints only; never store/log device tokens in the outbox.
            String checkpoint="device-"+fingerprint(token);
            step(job,checkpoint,()->{
                Document data=doc(payload.get("data"));boolean ended="data-only".equals(payload.get("style"));
                if(ended)data=new Document(data).append("sentAt",System.currentTimeMillis());
                boolean delivered=ended?push.send(role,token,payload.getString("title"),payload.getString("body"),data,null,false,Map.of()):"direct".equals(payload.get("style"))
                        ?push.send(role,token,payload.getString("title"),payload.getString("body"),Map.of(),null,true,Map.of())
                        :push.sendNotificationAndCons(role,token,payload.getString("body"),doc(payload.get("data")),payload.getString("title"),payload.getString("pushType"));
                if(!delivered)throw new IllegalStateException("TERMINAL_PUSH_NOT_DELIVERED");
            });
        }
    }
    public void interakt(CallIntegrationOutboxService.ClaimedJob job){
        committed(job);Document user=actor("user",job.payload().getString("userId")),details=doc(user==null?null:user.get("details"));
        step(job,"interakt",()->interakt.queueInteraktEvent("missed_consultation_by_user",job.payload().getString("userId"),text(details.get("phone")),
                Map.of("consultant_id",text(details.get("consultant_id"))),null));
    }
    public void nextUser(CallIntegrationOutboxService.ClaimedJob job){
        Document intent=committed(job),result=doc(intent.get("result"));
        if(!Boolean.TRUE.equals(intent.get("effectsCompleted")) || !Boolean.TRUE.equals(result.get("nextUser")))throw new IllegalStateException("TERMINAL_CONTINUATION_NOT_READY");
        if(outbox.stepCompleted(job,"next-user"))return;
        var r=MongoCallTerminalStore.request(intent);
        Document work=doc(job.raw().get("work")),selection=doc(work.get("selection"));
        if(!work.containsKey("selection")){
            outbox.requireClaim(job);
            CallQueueService selector=queue.getIfAvailable();if(selector==null)throw new IllegalStateException("TERMINAL_QUEUE_NOT_WIRED");
            Document consultant=actor("cons",r.consultantId());
            CallQueueService.NextCaller next=selector.sendCallNotificationToNextUser(consultant);
            if(next!=null)selection=new Document("roomId",next.roomId).append("userId",next.userId).append("consultantId",next.consultantId).append("callMode",next.callMode);
            outbox.updateWork(job,"selection",selection);
        }
        Document selected=selection;
        step(job,"next-user",()->{
            if(selected.isEmpty())return;
            if(!r.consultantId().equals(selected.get("consultantId")) || text(selected.get("roomId")).isBlank()
                    || text(selected.get("userId")).isBlank() || text(selected.get("callMode")).isBlank())
                throw new IllegalStateException("TERMINAL_NEXT_CALLER_BINDING_INVALID");
            CallLifecycleService calls=lifecycle.getIfAvailable();if(calls==null)throw new IllegalStateException("TERMINAL_LIFECYCLE_NOT_WIRED");
            // handleMissedCall overrides the selector's callBy:'cons' with 'system'.
            calls.initiateCallAs("system",selected.getString("userId"),selected.getString("consultantId"),selected.getString("roomId"),selected.getString("callMode"));
        });
    }
    public void nextSession(CallIntegrationOutboxService.ClaimedJob job){scheduled.process(job);}
    private Document committed(CallIntegrationOutboxService.ClaimedJob job){
        outbox.requireClaim(job);String id=job.payload().getString("intentId");
        if(id==null)throw new IllegalArgumentException("TERMINAL_INTENT_REQUIRED");Document intent=store.find(id);
        if(intent==null || !"COMMITTED".equals(intent.get("state")))throw new IllegalStateException("TERMINAL_COMMIT_REQUIRED");return intent;
    }
    private void step(CallIntegrationOutboxService.ClaimedJob job,String name,Runnable effect){
        if(outbox.stepCompleted(job,name))return;
        outbox.requireClaim(job);effect.run();outbox.markStep(job,name);
    }
    private Document actor(String role,String key){return mongo.getCollection("user".equals(role)?Collections.USERS:Collections.CONSULTANTS).find(new Document("_id",ObjectId.isValid(key)?new ObjectId(key):key)).first();}
    private static String fingerprint(String token){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    private static String text(Object value){return value==null?"":String.valueOf(value);}
    private static Document doc(Object value){return value instanceof Document d?d:new Document();}
}
