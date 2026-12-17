package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.Set;

/** Trusted ingress to the durable terminal protocol, not another financial implementation.
 * Mongo/Redis claims in the coordinator repeat this snapshot's binding atomically. Legacy
 * client events have no attempt field: they bind at receipt time, not at original send time.
 * Provider/timer/push-record paths MUST carry their original attempt; never infer a new one.
 * No transaction is opened here around Redis: each durable Mongo stage owns its transaction.
 */
@Service
public class CallTerminalEntryService {
    public enum State { COMMITTED, IGNORED, NOT_EXECUTABLE }
    public record Result(State state,String intentId,String outcome) {
        @Override public String toString(){return "TerminalEntryResult[redacted]";}
    }
    private final MongoCallTerminalStore store;
    private final CallTerminalCoordinator coordinator;
    private final JavaCallTimerService timers;
    public CallTerminalEntryService(MongoCallTerminalStore store,CallTerminalCoordinator coordinator,JavaCallTimerService timers){
        this.store=store;this.coordinator=coordinator;this.timers=timers;
    }

    /** Existing socket cancel contract; the actor comes from authentication, not body fields. */
    public Result cancelCurrent(String room,String requestedUser,String requestedConsultant){
        requireActor(requestedUser,requestedConsultant);Document row=owned(room);
        if(row==null)return ignored();
        return submit(row,CallTerminalPolicy.Kind.CANCEL,room,requestedUser,requestedConsultant,null,null,null,
                "session".equals(row.get("used_for"))?"session":"call",false,null,null);
    }

    /** Snapshot is from the authenticated socket guard, never a deserialized mobile body.
     * Capture its attempt/participants BEFORE re-reading authority so stale work cannot retarget.
     */
    public Result endScheduled(Document snapshot,String authenticatedConsultant,boolean cancelOrigin){
        requireBinding(authenticatedConsultant);
        if(snapshot==null)throw new IllegalArgumentException("SCHEDULED_SNAPSHOT_REQUIRED");
        String room=text(snapshot.get("_id")),attempt=text(doc(snapshot.get("session_info")).get("callAttemptId"));
        String user=text(snapshot.get("user_id")),cons=text(snapshot.get("consultant_id"));
        for(String value:new String[]{room,user,cons,attempt})requireBinding(value);
        if(!authenticatedConsultant.equals(cons))throw new IllegalArgumentException("TERMINAL_ACTOR_MISMATCH");
        if(!"java".equals(doc(snapshot.get("session_info")).get("callOwner")) || !"session".equals(snapshot.get("used_for"))
                || !"progress".equals(snapshot.get("status")))return ignored();
        Document current=owned(room);if(current==null || !"session".equals(current.get("used_for")) || !"progress".equals(current.get("status")))return ignored();
        return submit(current,cancelOrigin?CallTerminalPolicy.Kind.SESSION_CANCEL:CallTerminalPolicy.Kind.SESSION_END,room,null,authenticatedConsultant,
                attempt,user,cons,"session",false,null,null);
    }

    /** Pending push/availability work is versioned and may not cancel a newly accepted call. */
    public Result cancelPendingAttempt(String room,String requestedUser,String requestedConsultant,String attempt){
        requireActor(requestedUser,requestedConsultant);requireBinding(attempt);
        Document row=owned(room);if(row==null)return ignored();
        return submit(row,CallTerminalPolicy.Kind.CANCEL,room,requestedUser,requestedConsultant,attempt,null,null,
                "session".equals(row.get("used_for"))?"session":"call",true,null,null);
    }

    public Result missedTimer(JavaCallTimerService.ClaimedTimer timer){
        if(timer==null || timer.type()!=JavaCallTimerService.Type.CALL_MISSED
                || !Objects.equals("CALL_MISSED:"+timer.roomId(),timer.id()) || timer.dueAt()==null)
            throw new IllegalArgumentException("INVALID_MISSED_TIMER_EVIDENCE");
        for(String value:new String[]{timer.roomId(),timer.userId(),timer.consultantId(),timer.attemptId(),timer.generation(),timer.claimToken()})requireBinding(value);
        if(!"call".equals(timer.callType()) && !"session".equals(timer.callType()))throw new IllegalArgumentException("INVALID_MISSED_TIMER_EVIDENCE");
        // Includes current claim token/generation, party/attempt, original due time and Redis TTL.
        // False already retires/defer-fences the old work; the caller MUST NOT acknowledge it.
        if(!timers.canExecute(timer))return new Result(State.NOT_EXECUTABLE,null,null);
        Document row=owned(timer.roomId());
        if(row==null || !timer.attemptId().equals(doc(row.get("session_info")).get("callAttemptId"))
                || !timer.userId().equals(row.get("user_id")) || !timer.consultantId().equals(row.get("consultant_id"))){
            // Binding changed after canExecute. Retire only this old claim, never acknowledge
            // it through clock cleanup against a replacement owner/attempt.
            timers.retire(timer,"TERMINAL_BINDING_CHANGED");return new Result(State.NOT_EXECUTABLE,null,null);
        }
        return submit(row,CallTerminalPolicy.Kind.MISS,timer.roomId(),timer.userId(),timer.consultantId(),timer.attemptId(),
                timer.userId(),timer.consultantId(),timer.callType(),false,null,
                new Document("id",timer.id()).append("generation",timer.generation()));
    }

    /** An authenticated carrier callback supplies both parties, original attempt and exact SID. */
    public Result missedProvider(String room,String user,String consultant,String attempt,String sid){
        return provider(CallTerminalPolicy.Kind.MISS,room,user,consultant,attempt,sid,user,consultant);
    }
    public Result cancelProvider(String room,String user,String consultant,String attempt,String sid,String requestedUser,String requestedConsultant){
        requireActor(requestedUser,requestedConsultant);
        return provider(CallTerminalPolicy.Kind.CANCEL,room,user,consultant,attempt,sid,requestedUser,requestedConsultant);
    }
    private Result provider(CallTerminalPolicy.Kind kind,String room,String user,String consultant,String attempt,String sid,String requestedUser,String requestedConsultant){
        for(String value:new String[]{room,user,consultant,attempt,sid})requireBinding(value);
        Document row=owned(room);if(row==null)return ignored();Document info=doc(row.get("session_info"));
        if(!"exotel".equals(info.get("callModeCourier")) || !sid.equals(info.get("exotelCallSid"))
                || !attempt.equals(info.get("exotelSubmissionAttempt")))return ignored();
        return submit(row,kind,room,requestedUser,requestedConsultant,attempt,user,consultant,"call",true,sid,null);
    }

    private Result submit(Document row,CallTerminalPolicy.Kind kind,String room,String requestedUser,String requestedConsultant,
            String expectedAttempt,String expectedUser,String expectedConsultant,String callType,boolean beforeAccept,String sid,Document timerProof){
        Document info=doc(row.get("session_info"));String attempt=text(info.get("callAttemptId"));requireBinding(attempt);
        String user=text(row.get("user_id")),cons=text(row.get("consultant_id"));requireBinding(user);requireBinding(cons);
        if(expectedAttempt!=null && !expectedAttempt.equals(attempt)
                || expectedUser!=null && !expectedUser.equals(user) || expectedConsultant!=null && !expectedConsultant.equals(cons))return ignored();
        if(requestedUser!=null && !user.equals(requestedUser) || requestedConsultant!=null && !cons.equals(requestedConsultant))
            throw new IllegalArgumentException("TERMINAL_ACTOR_MISMATCH");
        var request=new MongoCallTerminalStore.Request(kind,room,user,cons,attempt,requestedUser,requestedConsultant,callType,beforeAccept,sid,timerProof);
        Document receipt=coordinator.submit(request);if(receipt==null)return ignored();
        // Never acknowledge a COMMITTING/PENDING or mismatched receipt as a successful terminal.
        Document identity=new Document("_id",MongoCallTerminalStore.intentId(request)).append("owner","java").append("kind",kind.name())
                .append("roomId",room).append("userId",user).append("consultantId",cons).append("attemptId",attempt).append("callType",callType)
                .append("beforeAcceptOnly",beforeAccept).append("providerSid",sid).append("timerProof",request.timerProof());
        if(identity.entrySet().stream().anyMatch(e->!Objects.equals(e.getValue(),receipt.get(e.getKey()))))
            throw new IllegalStateException("TERMINAL_RECEIPT_BINDING_CHANGED");
        if("REJECTED".equals(receipt.get("state")))return ignored();
        if(!"COMMITTED".equals(receipt.get("state")))throw new IllegalStateException("TERMINAL_COMMIT_NOT_PROVEN");
        String outcome=text(doc(receipt.get("result")).get("outcome"));
        Set<String> allowed=kind.scheduledEnd()?Set.of("SESSION_ENDED"):kind==CallTerminalPolicy.Kind.CANCEL?Set.of("CANCELLED"):
                Set.of("MISSED_BOTH","USER_MISSED","CONSULTANT_MISSED","SESSION_SETTLED");
        if(outcome==null || !allowed.contains(outcome))
            throw new IllegalStateException("TERMINAL_OUTCOME_NOT_PROVEN");
        return new Result(State.COMMITTED,receipt.getString("_id"),outcome);
    }
    private Document owned(String room){requireBinding(room);Document row=store.waitlist(room);
        return row!=null && Objects.equals(room,text(row.get("_id"))) && "java".equals(doc(row.get("session_info")).get("callOwner"))?row:null;}
    private static void requireActor(String user,String cons){if(user==null && cons==null)throw new IllegalArgumentException("TERMINAL_ACTOR_REQUIRED");
        if(user!=null)requireBinding(user);if(cons!=null)requireBinding(cons);}
    private static void requireBinding(String value){if(value==null || !value.matches("[A-Za-z0-9:_-]{1,128}"))throw new IllegalArgumentException("INVALID_TERMINAL_BINDING");}
    private static Result ignored(){return new Result(State.IGNORED,null,null);}
    private static Document doc(Object value){return value instanceof Document d?d:new Document();}
    private static String text(Object value){return value==null?null:String.valueOf(value);}
}
