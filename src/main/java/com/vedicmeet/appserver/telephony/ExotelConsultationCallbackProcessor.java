package com.vedicmeet.appserver.telephony;

import com.vedicmeet.appserver.call.*;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Worker-side ordinary consultation dispatch. Provider receipt and processing are separate. */
@Service
public class ExotelConsultationCallbackProcessor {
    private static final DefaultRedisScript<Long> HEAL_LEASE = new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'terminalState')=='RESERVED' then return 0 end
            if redis.call('HGET',KEYS[1],'owner') ~= 'java' or redis.call('HGET',KEYS[1],'attemptId') ~= ARGV[1]
              or redis.call('HGET',KEYS[1],'exotelCallSid') ~= ARGV[2] then return 0 end
            local owner = redis.call('GET',KEYS[2]); if owner and owner ~= KEYS[1] then return 0 end
            if not owner then redis.call('SET',KEYS[2],KEYS[1],'EX',14400); return 1 end; return 2
            """, Long.class);
    private static final DefaultRedisScript<Long> HEAL = new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'terminalState')=='RESERVED' then return 0 end
            if redis.call('HGET',KEYS[1],'owner') ~= 'java' or redis.call('HGET',KEYS[1],'attemptId') ~= ARGV[1]
              or redis.call('HGET',KEYS[1],'exotelCallSid') ~= ARGV[2] or redis.call('GET',KEYS[2]) ~= KEYS[1] then return 0 end
            if redis.call('HGET',KEYS[1],'status') ~= 'missed' then return 0 end
            redis.call('HSET',KEYS[1],'status','partially_accepted','firstAcceptedBy',ARGV[3]); return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
            "if redis.call('GET',KEYS[1])==ARGV[1] then return redis.call('DEL',KEYS[1]) end; return 0", Long.class);
    private static final DefaultRedisScript<Long> REPAIR_SID = new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'owner') ~= 'java' or redis.call('HGET',KEYS[1],'attemptId') ~= ARGV[1] then return 0 end
            local sid=redis.call('HGET',KEYS[1],'exotelCallSid'); if sid and sid ~= ARGV[2] then return 0 end
            redis.call('HSET',KEYS[1],'exotelCallSid',ARGV[2]); return 1
            """, Long.class);
    private final ExotelConsultationStore store;
    private final StringRedisTemplate redis;
    private final CallAcceptService accept;
    private final CallCompletionService completion;
    private final CallMissedService missed;
    private final CallCancelService cancel;
    private final JavaCallTimerService timers;
    private final CallContinuationService continuation;
    private final boolean enabled;
    // Node: leg 2 is rescheduled for EXOTEL ring timeout + 15 s (default 45 s).
    @Value("${vedicmeet.exotel.timeout-seconds:30}") private int ringTimeoutSeconds = ExotelLegTimeout.DEFAULT_RING_SECONDS;
    public ExotelConsultationCallbackProcessor(ExotelConsultationStore store, StringRedisTemplate redis,
            CallAcceptService accept, CallCompletionService completion, CallMissedService missed,
            CallCancelService cancel, JavaCallTimerService timers, CallContinuationService continuation,
            @Value("${vedicmeet.exotel.consultation-webhook-enabled:false}") boolean enabled) {
        this.store=store; this.redis=redis; this.accept=accept; this.completion=completion; this.missed=missed;
        this.cancel=cancel; this.timers=timers; this.continuation=continuation; this.enabled=enabled;
    }

    public void process(CallIntegrationOutboxService.ClaimedJob job) {
        if (!enabled) throw new IllegalStateException("EXOTEL_CONSULTATION_CALLBACK_DISABLED");
        Document event=job.payload();
        String room=event.getString("roomId"), attempt=event.getString("attemptId"), sid=event.getString("sid");
        var proof=new CallCompletionStore.ExotelCompletion(sid, ExotelConsultationStore.number(event.get("conversationSeconds")),
                event.getString("recordingUrl"), attempt);
        Document row=store.waitlist(room);
        if (row==null) return;
        Document session=ExotelConsultationStore.doc(row.get("session_info"));
        if (!"java".equals(session.get("callOwner")) || !"exotel".equals(session.get("callModeCourier"))
                || !attempt.equals(session.get("callAttemptId")) || !attempt.equals(session.get("exotelSubmissionAttempt"))) return;
        if (session.get("exotelCallSid")==null) throw new IllegalStateException("EXOTEL_SUBMISSION_BINDING_PENDING_REVIEW");
        if (!sid.equals(session.get("exotelCallSid"))) return;
        if ("completed".equals(row.get("status"))) { store.terminal(room,attempt,sid); return; }
        String user=String.valueOf(row.get("user_id")), consultant=String.valueOf(row.get("consultant_id"));
        String state=event.getString("callStatus");
        if (proof.forced() || "call_completed".equals(state)) {
            var outcome=completion.completeFromExotel(room,proof).outcome();
            if (outcome==CallCompletionService.Outcome.COMPLETED) store.terminal(room,attempt,sid);
            else if(outcome==CallCompletionService.Outcome.TERMINAL_RESERVED)throw new IllegalStateException("EXOTEL_TERMINAL_TRANSITION_PENDING");
            else if(outcome==CallCompletionService.Outcome.REFUND_REVIEW_REQUIRED)throw new IllegalStateException("EXOTEL_SCHEDULED_REFUND_REVIEW_REQUIRED");
            else if (outcome==CallCompletionService.Outcome.DUPLICATE) {
                Document current=store.waitlist(room);
                if (current!=null && "completed".equals(current.get("status"))) store.terminal(room,attempt,sid);
                else throw new IllegalStateException("EXOTEL_SETTLEMENT_CLAIM_RETRY_REQUIRED");
            }
            // Node deliberately ignores zero-conversation completion when no accepted clock
            // exists. Preserve that no-op; it is not proof that a positive call was settled.
            else if (!proof.forced() && outcome==CallCompletionService.Outcome.REDIS_NOT_ACCEPTED) return;
            else throw new IllegalStateException("EXOTEL_SETTLEMENT_NOT_COMMITTED");
            return;
        }
        Map<String,String> call=hash(room);
        if ("java".equals(call.get("owner")) && attempt.equals(call.get("attemptId")) && call.get("exotelCallSid")==null) {
            // Mongo SID was verified above. Repair only the SAME attempt after a post-commit Redis outage.
            if (Long.valueOf(1).equals(redis.execute(REPAIR_SID,List.of(room),attempt,sid))) call=hash(room);
        }
        if (!"java".equals(call.get("owner")) || !attempt.equals(call.get("attemptId")) || !sid.equals(call.get("exotelCallSid"))) {
            throw new IllegalStateException("EXOTEL_RUNTIME_REPAIR_REQUIRED");
        }
        boolean live="accepted".equals(call.get("status")) || "progress".equals(row.get("status"));
        if ("consultant_answered".equals(state)) {
            if (live || !"initiated".equals(row.get("status"))) return;
            var result=accept.acceptCall(room,null,consultant,null);
            if (result==CallAcceptService.AcceptOutcome.GHOST_NO_REDIS) throw new IllegalStateException("EXOTEL_RUNTIME_REPAIR_REQUIRED");
            if (List.of(CallAcceptService.AcceptOutcome.PARTIALLY_ACCEPTED,CallAcceptService.AcceptOutcome.NOOP_SAME_ACCEPTOR).contains(result)
                    && !"accepted".equals(hash(room).get("status"))) {
                Date receipt=event.getDate("receivedAt");
                if (receipt==null) throw new IllegalStateException("EXOTEL_CALLBACK_RECEIPT_TIME_REQUIRED");
                timers.scheduleMissedUntil(room,user,consultant,new Date(receipt.getTime()+ExotelLegTimeout.seconds(ringTimeoutSeconds)*1000L));
            }
        } else if ("user_answered".equals(state)) {
            if (live) return; // duplicate answered events never reset the billing clock
            boolean resumeHeal = "initiated".equals(row.get("status")) && "missed".equals(call.get("status"))
                    && attempt.equals(session.get("exotelHealAttemptId"));
            if ("missed".equals(row.get("status")) || resumeHeal) {
                String lock="lock:consultant-call:"+consultant;
                Long lease=redis.execute(HEAL_LEASE,List.of(room,lock),attempt,sid);
                if (lease==null || lease==0) return; // another consultation already owns this consultant
                if (!resumeHeal && !store.healMissed(room,attempt,sid,user,consultant)) {
                    if (lease==1) redis.execute(RELEASE,List.of(lock),room);
                    return;
                }
                if (!Long.valueOf(1).equals(redis.execute(HEAL,List.of(room,lock),attempt,sid,consultant))) {
                    String repairedState = hash(room).get("status");
                    if (!"partially_accepted".equals(repairedState) && !"accepted".equals(repairedState)) {
                        throw new IllegalStateException("EXOTEL_RUNTIME_HEAL_RETRY_REQUIRED");
                    }
                }
            } else if (!"initiated".equals(row.get("status"))) return;
            if ("initiated".equals(hash(room).get("status"))) accept.acceptCall(room,null,consultant,null);
            var result=accept.acceptCall(room,user,null,null);
            if (result==CallAcceptService.AcceptOutcome.STATE_CONFLICT || result==CallAcceptService.AcceptOutcome.GHOST_NO_REDIS) {
                throw new IllegalStateException("EXOTEL_ACCEPT_RETRY_REQUIRED");
            }
        } else if (List.of("user_missed","consultant_missed").contains(state)) {
            if (live) return;
            var outcome=missed.handleProvider(room,user,consultant,attempt,sid);
            if(outcome==null || outcome==CallMissedService.Outcome.NOT_EXECUTABLE)throw new IllegalStateException("EXOTEL_MISSED_TERMINAL_NOT_PROVEN");
            if(outcome!=CallMissedService.Outcome.INVALID_STATE)store.terminal(room,attempt,sid);
        } else if (List.of("user_declined","consultant_declined").contains(state) || state.startsWith("terminal_")) {
            if (live) return;
            var outcome=cancel.cancelProvider(room,user,consultant,attempt,sid,
                    "consultant_declined".equals(state)?null:user,"user_declined".equals(state)?null:consultant);
            if(outcome==null)throw new IllegalStateException("EXOTEL_CANCEL_TERMINAL_NOT_PROVEN");
            if(outcome==CallCancelService.CancelOutcome.CANCELLED)store.terminal(room,attempt,sid);
        }
    }

    public void dialRejected(CallIntegrationOutboxService.ClaimedJob job) {
        if (!enabled) throw new IllegalStateException("EXOTEL_CONSULTATION_CALLBACK_DISABLED");
        continuation.afterReconnectWindow(job.payload().getString("consultantId"));
    }
    private Map<String,String> hash(String room) {
        Map<String,String> result=new LinkedHashMap<>();
        redis.opsForHash().entries(room).forEach((k,v)->result.put(String.valueOf(k),String.valueOf(v)));
        return result;
    }
}
