package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.springframework.stereotype.Service;
import java.util.Map;

/** Recoverable terminal protocol kernel. Entry-point/effect wiring is deliberately a separate gate. */
@Service
public class CallTerminalCoordinator {
    private final MongoCallTerminalStore store;
    private final AtomicCallTerminalRepository redis;
    public CallTerminalCoordinator(MongoCallTerminalStore store,AtomicCallTerminalRepository redis){this.store=store;this.redis=redis;}

    public Document submit(MongoCallTerminalStore.Request request){
        Document intent=store.prepare(request);if(intent==null)return null;
        Document result=process(intent.getString("_id"));
        if(result==null)throw new IllegalStateException("TERMINAL_INTENT_DISAPPEARED");
        return result;
    }
    public Document process(String intentId){
        Document intent=store.find(intentId);
        if(intent==null || !"PENDING".equals(intent.get("state")))return intent;
        var request=MongoCallTerminalStore.request(intent);
        var reservation=redis.reserve(intentId,request.roomId(),request.attemptId(),request.userId(),request.consultantId(),request.kind(),
                request.beforeAcceptOnly(),request.timerProof()!=null,request.providerSid());
        switch(reservation.result()){
            case "BUSY", "CLOCK_ACTIVE" -> throw new IllegalStateException("TERMINAL_RESERVATION_RETRY_REQUIRED");
            case "INVALID" -> {store.reject(intentId,"REDIS_BINDING_OR_PHASE_CHANGED");return store.find(intentId);}
            case "COMMITTED" -> {
                Document committed=store.find(intentId);
                if(committed!=null && "COMMITTED".equals(committed.get("state")))return committed;
                throw new IllegalStateException("TERMINAL_COMMIT_EVIDENCE_MISSING");
            }
            case "RESERVED" -> { }
            default -> throw new IllegalStateException("TERMINAL_RESERVATION_UNKNOWN");
        }
        try{return store.commit(intentId,reservation.call());}
        catch(MongoCallTerminalStore.Superseded lost){
            // The transaction aborted on a known lost guard, not an ambiguous network/commit
            // failure. Re-read both durable records; never blindly undo a committed transition.
            Document current=store.find(intentId);if(current==null || !"PENDING".equals(current.get("state")))return current;
            Document row=store.waitlist(request.roomId());String reconciled=reconciledStatus(row,request,reservation.call());
            store.reject(intentId,"MONGO_BINDING_OR_GENERATION_CHANGED");
            if(reconciled!=null)redis.release(intentId,request.roomId(),request.attemptId(),reconciled);
            return store.find(intentId);
        }
        // Other failures intentionally propagate without releasing the reservation. In particular,
        // an unknown Mongo commit may have moved money. Durable processing must retry this intent.
    }
    private String reconciledStatus(Document row,MongoCallTerminalStore.Request request,Map<String,String> original){
        Document info=CallTerminalPolicy.doc(row==null?null:row.get("session_info"));
        if(row==null || !"java".equals(info.get("callOwner")) || !request.attemptId().equals(info.get("callAttemptId"))
                || !request.userId().equals(row.get("user_id")) || !request.consultantId().equals(row.get("consultant_id")))return null;
        return switch(String.valueOf(row.get("status"))){
            case "completed" -> "completed";
            case "canceled" -> "cancelled";
            case "missed" -> "missed";
            case "progress" -> "accepted";
            case "waiting","initiated" -> original.get("status");
            default -> null;
        };
    }
}
