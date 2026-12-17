package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

/** Durable rejoin watchdog: stays queued through acceptance or terminal resolution. */
@Service
public class ScheduledSessionRejoinService {
    private final ScheduledSessionRejoinStore store;
    private final ScheduledSessionRejoinRedis redis;
    private final CallIntegrationOutboxService outbox;
    private final PushNotificationService push;
    public ScheduledSessionRejoinService(ScheduledSessionRejoinStore store,ScheduledSessionRejoinRedis redis,CallIntegrationOutboxService outbox,PushNotificationService push){
        this.store=store;this.redis=redis;this.outbox=outbox;this.push=push;}
    public void initiate(Document snapshot,String authenticatedConsultant){store.prepare(snapshot,authenticatedConsultant);}
    /** false means a verified wait, not a failed delivery and not completed rejoin recovery. */
    public boolean process(CallIntegrationOutboxService.ClaimedJob job){
        outbox.requireClaim(job);Document row=store.observe(job);if(row==null)return true;
        String state=ScheduledSessionRejoinStore.op(row).getString("state");if("ACCEPTED".equals(state)||"EXPIRED".equals(state))return true;
        if("PENDING".equals(state)){
            var runtime=redis.begin(row);if("EXPIRED".equals(runtime.state())){store.expired(job);return true;}
            store.ready(job,runtime);row=store.observe(job);if(row==null)return true;
        }
        if(!"READY".equals(ScheduledSessionRejoinStore.op(row).get("state")))throw new IllegalStateException("REJOIN_DURABLE_STATE_INVALID");
        var runtime=redis.publish(row);
        if("ACCEPTED".equals(runtime.state())){store.accepted(job,runtime);return true;}
        if(!"READY".equals(runtime.state()))throw new IllegalStateException("REJOIN_RUNTIME_NOT_READY");
        if(runtime.missedDueAt().getTime()<=System.currentTimeMillis())return false; // original missed timer owns settlement
        Document consultant=store.actor("cons",String.valueOf(row.get("consultant_id"))),payload=ScheduledSessionRejoinStore.op(row).get("payload",Document.class);
        if(consultant==null||payload==null)throw new IllegalStateException("REJOIN_DELIVERY_DATA_MISSING");
        for(String token:CallTerminalNotificationStore.tokens(consultant)){
            String step="push-"+fingerprint(token);if(outbox.stepCompleted(job,step))continue;
            outbox.requireClaim(job);var current=redis.publish(row);if("ACCEPTED".equals(current.state())){store.accepted(job,current);return true;}
            long ttl=Math.min(45,(current.missedDueAt().getTime()-System.currentTimeMillis())/1000);if(ttl<=0)return false;
            if(!push.send("cons",token,"Incoming Call",payload.get("callerName")+" is calling you",payload,null,true,Map.of("ttl",ttl+"s")))
                throw new IllegalStateException("REJOIN_PUSH_NOT_DELIVERED");
            outbox.markStep(job,step);
        }
        // Keep observing the SAME operation; a crash after Redis accepts but before Mongo updates
        // is repaired even if the mobile device never retries its accept request.
        return false;
    }
    private static String fingerprint(String token){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
