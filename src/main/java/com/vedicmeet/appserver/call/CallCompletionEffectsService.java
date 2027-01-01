package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Recoverable delivery only; never recalculates or moves money. Every step is claim-fenced. */
@Service
public class CallCompletionEffectsService {
    private static final Logger log=LoggerFactory.getLogger(CallCompletionEffectsService.class);
    private static final DefaultRedisScript<Long> REMOVE_OBSERVED=new DefaultRedisScript<>("if redis.call('GET',KEYS[1])==ARGV[1] then return redis.call('DEL',KEYS[1]) else return 0 end",Long.class);
    private final CallCompletionDeliveryStore store;private final CallCompletionRuntimeRepository runtime;private final JavaCallTimerService timers;
    private final CallIntegrationOutboxService outbox;private final SocketEventPublisher events;private final PushNotificationService push;private final StringRedisTemplate redis;
    private final ObjectMapper mapper;private final ObjectProvider<CallQueueService> queues;private final ObjectProvider<CallLifecycleService> calls;
    public CallCompletionEffectsService(CallCompletionDeliveryStore store,CallCompletionRuntimeRepository runtime,JavaCallTimerService timers,CallIntegrationOutboxService outbox,
            SocketEventPublisher events,PushNotificationService push,StringRedisTemplate redis,ObjectMapper mapper,ObjectProvider<CallQueueService> queues,ObjectProvider<CallLifecycleService> calls){
        this.store=store;this.runtime=runtime;this.timers=timers;this.outbox=outbox;this.events=events;this.push=push;this.redis=redis;this.mapper=mapper;this.queues=queues;this.calls=calls;}
    public void process(CallIntegrationOutboxService.ClaimedJob job){
        try{
            Document row=store.committed(job);if(Boolean.FALSE.equals(CallCompletionDeliveryStore.doc(row.get("session_info")).get("completionEffectsPending")))return;
            var proof=CallCompletionEvidence.from(row,CallCompletionDeliveryStore.doc(row.get("timeLap")).getDate("endTime"));
            step(job,"runtime",()->runtime.clean(proof));
            step(job,"clocks",()->timers.cancelTerminalTimers(proof.roomId(),proof.attemptId()));
            step(job,"pending-record",()->store.deletePending(job));
            boolean live="live_event".equals(row.get("used_for"));String endedBy=job.payload().getString("callEndedBy");
            Map<String,Object> leave=new LinkedHashMap<>();leave.put("roomId",row.get("threadId"));leave.put("waitlistId",proof.roomId());leave.put("callEndedBy",endedBy);
            leave.put("isNeedToShowAgainFirstConsultation",Boolean.TRUE.equals(job.payload().get("showFirstConsultationAgain")));
            // Node 5c7e44d: consultant no-response (35 s) end. onCompletion carries the committed evidence.
            Document completion=CallCompletionDeliveryStore.doc(row.get("onCompletion"));
            boolean noResponse=!live&&ConsultantChatControl.END_REASON.equals(completion.get("endReason"));
            double refundCoins=completion.get("noResponseCreditAmount") instanceof Number n?n.doubleValue():0;
            boolean sameOffer=row.get("coupon")!=null;
            String consultantName="Consultant";
            if(noResponse){
                Document namedConsultant=store.find(Collections.CONSULTANTS,proof.consultantId());
                consultantName=text(namedConsultant==null?null:namedConsultant.get("accountName"),"Consultant");
                leave.put("consultantId",proof.consultantId());
                leave.put("endReason",ConsultantChatControl.END_REASON);leave.put("refundCoins",refundCoins);
                leave.put("sameOfferApplies",sameOffer);leave.put("consultantName",consultantName);
            }
            if(live){
                Document publicRow=new Document(row);Document info=new Document(CallCompletionDeliveryStore.doc(row.get("session_info")));info.remove("completionId");info.remove("completionEffectsPending");info.remove("completionEffectsRevision");info.remove("completionBusyId");info.remove("postCallId");info.remove("postCallPending");info.remove("postCallRevision");publicRow.put("session_info",info);
                Map<String,Object> user=new LinkedHashMap<>();user.put("waitlist",publicRow);user.put("roomId",row.get("threadId"));user.put("callEndedBy",endedBy);
                step(job,"user-leave",()->events.emitTerminalToRoom("live_event",proof.userId(),"session_ended_leave_chat",user));
                Map<String,Object> cons=new LinkedHashMap<>(user);cons.put("user",Map.of("_id",proof.userId(),"name",text(CallCompletionDeliveryStore.doc(row.get("request_form")).get("firstName"),"User"),"profileImage",""));
                step(job,"cons-leave",()->events.emitTerminalToRoom("live_event",proof.consultantId(),"session_ended_leave_chat",cons));
            }else{
                step(job,"user-leave",()->events.emitTerminalToRoom(proof.userId(),"leave_call_room",leave));
                step(job,"cons-leave",()->events.emitTerminalToRoom(proof.consultantId(),"leave_call_room",leave));
            }
            Document user=store.find(Collections.USERS,proof.userId()),cons=store.find(Collections.CONSULTANTS,proof.consultantId());
            if(user==null||cons==null)throw new IllegalStateException("COMPLETION_NOTIFICATION_PARTY_MISSING");
            if(noResponse)noResponseNotice(job,proof,user,refundCoins,sameOffer);
            if(List.of("audio","video").contains(String.valueOf(CallCompletionDeliveryStore.doc(row.get("session_info")).get("mode")))){
                endedPush(job,"cons",proof.consultantId(),cons,text(user.get("name"),"User"),proof.roomId());
                // Node: the ordinary "Call Ended" push to the user is suppressed on a no-response end.
                if(!noResponse)endedPush(job,"user",proof.userId(),user,text(cons.get("accountName"),"Consultant"),proof.roomId());
            }
            if(!live)continueCalls(job,row,cons,endedBy);
            step(job,"busy-accounting",()->store.recordBusy(job));
            store.committed(job);store.finish(job);
        }catch(CallCompletionDeliveryStore.Superseded old){outbox.requireClaim(job);outbox.updateWork(job,"retiredReason","ORIGINAL_COMPLETION_SUPERSEDED");}
    }
    /** Inbox row + data-only push "Consultant Unavailable" (Node handleCallTimeout, data.type consultant_no_response). */
    private void noResponseNotice(CallIntegrationOutboxService.ClaimedJob job,CallCompletionEvidence proof,Document user,double refundCoins,boolean sameOffer){
        String formatted=refundCoins==Math.rint(refundCoins)?String.valueOf((long)refundCoins):String.format(java.util.Locale.US,"%.2f",refundCoins);
        String title="Consultant Unavailable";
        String body="Apologies, but it seems the consultant is currently unavailable. We don\u2019t want you to have a poor experience, so you may connect with another consultant - the same offer will still apply. Also, the "
                +formatted+" coins that were deducted have been credited back to your wallet.";
        Map<String,Object> data=new LinkedHashMap<>();
        data.put("sentAt",System.currentTimeMillis());data.put("type","consultant_no_response");data.put("endReason",ConsultantChatControl.END_REASON);
        data.put("notificationId","consultant_no_response_"+proof.roomId());data.put("title",title);data.put("body",body);data.put("notificationActions","consultant_now");
        data.put("screen","ConsultantDetailPage");data.put("id",proof.consultantId());data.put("consultantId",proof.consultantId());
        data.put("params",Map.of("id",proof.consultantId()));data.put("waitlistId",proof.roomId());data.put("refundCoins",formatted);
        data.put("sameOfferApplies",String.valueOf(sameOffer));
        step(job,"no-response-notice",()->store.saveNoResponseNotice(proof,title,body,data));
        for(String token:CallTerminalNotificationStore.tokens(user))step(job,"push-no-response-"+fingerprint(token),()->{
            // Node: .catch(() => {}) - a failed unavailable-push never blocks completion delivery.
            push.send("user",token,title,body,data,null,false,Map.of());
        });
    }
    private void endedPush(CallIntegrationOutboxService.ClaimedJob job,String role,String actor,Document row,String caller,String room){
        for(String token:CallTerminalNotificationStore.tokens(row))step(job,"push-"+role+"-"+fingerprint(token),()->{
            if(!push.send(role,token,"Call Ended",caller+" ended the call",Map.of("sentAt",System.currentTimeMillis(),"type","session_ended","sessionId",room),null,false,Map.of())) {
                log.warn("Call completion push delivery failed role={} event=call-ended",role);
            }
        });
    }
    private void continueCalls(CallIntegrationOutboxService.ClaimedJob job,Document row,Document consultant,String endedBy){
        Document work=CallCompletionDeliveryStore.doc(job.raw().get("work")),selection=CallCompletionDeliveryStore.doc(work.get("selection"));
        if(!work.containsKey("selection")){store.committed(job);selection=select(job,row,consultant,endedBy);outbox.updateWork(job,"selection",selection);}
        Document saved=selection;var proof=CallCompletionDeliveryStore.evidence(job);
        step(job,"observed-cache",()->{if(saved.get("cacheValue") instanceof String observed)redis.execute(REMOVE_OBSERVED,List.of("ncache:sessions:"+proof.consultantId()),observed);});
        step(job,"continuation",()->{
            if("GRACE".equals(saved.get("kind"))){store.scheduleGrace(job,saved.getDate("dueAt"));return;}
            if(!"CALL".equals(saved.get("kind")))return;
            Document target=store.find(Collections.WAITLISTS,saved.getString("roomId"));checkTarget(target,proof.consultantId());
            if(!saved.get("userId").equals(target.get("user_id")))throw new IllegalStateException("COMPLETION_SELECTED_CALLER_CHANGED");
            var lifecycle=calls.getIfAvailable();if(lifecycle==null)throw new IllegalStateException("COMPLETION_LIFECYCLE_NOT_WIRED");
            lifecycle.initiateCallAs("system",saved.getString("userId"),proof.consultantId(),saved.getString("roomId"),saved.getString("callMode"));
        });
    }
    private Document select(CallIntegrationOutboxService.ClaimedJob job,Document row,Document cons,String endedBy){
        var proof=CallCompletionDeliveryStore.evidence(job);String raw=redis.opsForValue().get("ncache:sessions:"+proof.consultantId());
        if(raw!=null&&!raw.isBlank()){
            String room=raw;try{if(raw.startsWith("\""))room=mapper.readValue(raw,String.class);}catch(Exception bad){throw new IllegalStateException("COMPLETION_PENDING_CACHE_INVALID");}
            if(room==null||!room.matches("[A-Za-z0-9:_-]{1,128}"))throw new IllegalStateException("COMPLETION_PENDING_CACHE_INVALID");
            Document pending=store.find(Collections.WAITLISTS,room);if(pending==null)return new Document("kind","NONE").append("cacheValue",raw);
            checkTarget(pending,proof.consultantId());return new Document("kind","CALL").append("cacheValue",raw).append("roomId",room).append("userId",pending.get("user_id")).append("callMode","session");
        }
        if("system".equals(endedBy)){Date end=CallCompletionDeliveryStore.doc(row.get("timeLap")).getDate("endTime");if(end==null)throw new IllegalStateException("COMPLETION_END_TIME_MISSING");return new Document("kind","GRACE").append("dueAt",new Date(Math.addExact(end.getTime(),30_000L)));}
        var queue=queues.getIfAvailable();if(queue==null)throw new IllegalStateException("COMPLETION_QUEUE_NOT_WIRED");var next=queue.sendCallNotificationToNextUser(cons);if(next==null)return new Document("kind","NONE");
        if(!proof.consultantId().equals(next.consultantId))throw new IllegalStateException("COMPLETION_SELECTED_CONSULTANT_CHANGED");
        checkTarget(store.find(Collections.WAITLISTS,next.roomId),proof.consultantId());return new Document("kind","CALL").append("roomId",next.roomId).append("userId",next.userId).append("callMode",next.callMode);
    }
    private void checkTarget(Document target,String consultant){if(target==null||!consultant.equals(target.get("consultant_id"))||target.get("user_id")==null)throw new IllegalStateException("COMPLETION_NEXT_CALLER_INVALID");
        Object owner=CallCompletionDeliveryStore.doc(target.get("session_info")).get("callOwner");if(owner!=null&&!"java".equals(owner))throw new IllegalStateException("COMPLETION_NEXT_CALLER_NOT_JAVA_OWNED");}
    private void step(CallIntegrationOutboxService.ClaimedJob job,String name,Runnable effect){if(outbox.stepCompleted(job,name))return;store.committed(job);effect.run();outbox.markStep(job,name);}
    private static String text(Object value,String fallback){return value==null||String.valueOf(value).isBlank()?fallback:String.valueOf(value);}
    private static String fingerprint(String token){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
