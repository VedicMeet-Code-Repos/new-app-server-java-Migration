package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import com.vedicmeet.appserver.telephony.ExotelGateway;
import org.bson.Document;
import org.springframework.stereotype.Service;
import java.util.Date;
import java.util.List;
import java.util.Map;
import static com.vedicmeet.appserver.call.CallOpeningEvidence.*;

/** Resumable opening effects. External sends are at-least-once, never a Mongo transaction. */
@Service
public class CallOpeningDeliveryService {
    private final CallOpeningAdmissionStore admissions;
    private final CallOpeningRingStore rings;
    private final AtomicCallOpeningRepository runtime;
    private final CallOpeningClockRepository clocks;
    private final CallIntegrationOutboxService outbox;
    private final PushNotificationService push;
    private final ExotelConsultationDialService pstn;
    private final CallAcceptService acceptance;
    private ConsultantRingingMarker ringing;

    public CallOpeningDeliveryService(CallOpeningAdmissionStore admissions,CallOpeningRingStore rings,
            AtomicCallOpeningRepository runtime,CallOpeningClockRepository clocks,CallIntegrationOutboxService outbox,
            PushNotificationService push,ExotelConsultationDialService pstn,CallAcceptService acceptance) {
        this.admissions=admissions;this.rings=rings;this.runtime=runtime;this.clocks=clocks;
        this.outbox=outbox;this.push=push;this.pstn=pstn;this.acceptance=acceptance;
    }

    @org.springframework.beans.factory.annotation.Autowired(required=false)
    void setRingingMarker(ConsultantRingingMarker ringing){this.ringing=ringing;}

    /** Null = finished/superseded; a date = expected delayed work (not a failed attempt). */
    public Date process(CallIntegrationOutboxService.ClaimedJob job) {
        var proof=admissions.begin(job);if(proof==null)return null;
        var state=admissions.current(job,proof);if(state==null)return null;
        if(state.plan().get("predecessor") instanceof Document prior) {
            outbox.requireClaim(job);
            if(!runtime.clearPredecessor(proof,prior))throw review("CALL_OPEN_PREDECESSOR_UNRECONCILED");
        }
        outbox.requireClaim(job);
        var admitted=runtime.admit(proof);
        if(admitted.kind()==AtomicCallOpeningRepository.Kind.ACCEPTED)return resumeAcceptance(job,proof,admitted.call());
        if(admitted.kind()!=AtomicCallOpeningRepository.Kind.CREATED && admitted.kind()!=AtomicCallOpeningRepository.Kind.REUSED) {
            if(admissions.current(job,proof)==null)return null;
            if(admitted.kind()==AtomicCallOpeningRepository.Kind.BUSY)throw new IllegalStateException("CALL_OPEN_RUNTIME_BUSY");
            throw review("CALL_OPEN_RUNTIME_"+admitted.kind().name());
        }
        if(!rings.pending(job,proof))return null;
        var clock=rings.read(job,proof);
        if(clock!=null && expired(clock))return null; // never restart an already committed deadline
        if(admissions.current(job,proof)==null)return null;
        boolean ok;
        if("exotel".equals(state.plan().get("courier"))) {
            pstn.requireEnabled();
            Document user=rings.actor("user",proof.userId()),cons=rings.actor("cons",proof.consultantId());
            if(admissions.current(job,proof)==null)return null;
            String sid;
            try {sid=pstn.dial(proof.roomId(),proof.userId(),proof.consultantId(),proof.attemptId(),user,cons);}
            catch(ExotelGateway.SubmissionFailure failure) {
                if(failure.outcomeUnknown())throw review("CALL_OPEN_CARRIER_OUTCOME_REQUIRES_RECONCILIATION");
                throw new IllegalStateException("CALL_OPEN_CARRIER_REJECTED");
            }
            if(admissions.current(job,proof)==null)return null;
            // A submitted SID is durable before Redis. Repair only that same attempt, never redial.
            if(!pstn.ensureBinding(proof.roomId(),proof.userId(),proof.consultantId(),proof.attemptId(),sid))
                throw new IllegalStateException("CALL_OPEN_CARRIER_BINDING_RETRY");
            Document payload=CallOpeningPayloads.atAdmission(state.plan().get("userPayload",Document.class),proof);
            payload.remove("sentAt");payload.remove("autoAccept");payload.put("type","exotel_call_alert");
            payload.put("callState","initiated");payload.put("userPhoneNumber",doc(user==null?null:user.get("details")).get("phone"));
            ok=deliver(job,proof,"user",payload,false,true,clock);
            clock=arm(job,proof,clock);
        } else {
            ok=deliver(job,proof,"user",CallOpeningPayloads.atAdmission(state.plan().get("userPayload",Document.class),proof),true,false,clock);
            if(Boolean.TRUE.equals(state.plan().get("needLatency"))) {
                clock=arm(job,proof,clock);if(clock==null)return null;
                if(System.currentTimeMillis()<clock.consultantAt().getTime())return clock.consultantAt();
            }
            if(admissions.current(job,proof)==null)return null;
            ok=deliver(job,proof,"cons",CallOpeningPayloads.atAdmission(state.plan().get("consultantPayload",Document.class),proof),true,false,clock) && ok;
            clock=arm(job,proof,clock);
        }
        if(admissions.current(job,proof)==null)return null;
        if(!ok && clock!=null && !expired(clock))throw new IllegalStateException("CALL_OPEN_NOTIFICATION_RETRY");
        return null;
    }

    private Date resumeAcceptance(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof,Map<String,String> call) {
        String second=call.get("secondAcceptedBy");
        if(!proof.userId().equals(second)&&!proof.consultantId().equals(second))throw review("CALL_OPEN_ACCEPTANCE_RECEIPT_MISSING");
        if(admissions.current(job,proof)==null)return null;
        outbox.requireClaim(job);
        acceptance.acceptCall(proof.roomId(),proof.userId().equals(second)?second:null,proof.consultantId().equals(second)?second:null,null);
        return admissions.current(job,proof)==null?null:new Date(System.currentTimeMillis()+1000);
    }

    private CallOpeningRingStore.Clock arm(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof,CallOpeningRingStore.Clock clock) {
        if(admissions.current(job,proof)==null)return null;
        if(clock==null)clock=rings.schedule(job,proof);
        if(clock==null || clock.inherited())return clock;
        outbox.requireClaim(job);var result=clocks.arm(proof,clock);
        if(result==CallOpeningClockRepository.Result.NEEDS_REVISION) {
            clock=rings.revise(job,proof,clock);if(clock==null||clock.inherited())return clock;
            outbox.requireClaim(job);result=clocks.arm(proof,clock);
        }
        switch(result) {
            case ARMED,REUSED,EXPIRED -> rings.armed(clock);
            case SUPERSEDED -> {
                if(admissions.current(job,proof)!=null)throw new IllegalStateException("CALL_OPEN_CLOCK_NEWER_PHASE");
            }
            case NEEDS_REVISION -> throw new IllegalStateException("CALL_OPEN_CLOCK_REPAIR_RETRY");
            case CONFLICT -> throw review("CALL_OPEN_CLOCK_CONFLICT");
        }
        return clock;
    }

    private boolean deliver(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof,String role,
                            Document payload,boolean voip,boolean carrier,CallOpeningRingStore.Clock clock) {
        var state=admissions.current(job,proof);if(state==null||clock!=null&&expired(clock))return true;
        Document audience=doc(state.plan().get("user".equals(role)?"userAudience":"consultantAudience"));
        Document actor=rings.actor(role,"user".equals(role)?proof.userId():proof.consultantId());
        Document device=doc(actor==null?null:actor.get("device"));
        List<?> tokens=device.get("fcmToken") instanceof List<?> list?list:List.of();
        boolean ok=true;
        // Node call.js:1111: mark the consultant as ringing (EX 45) before the pushes go out.
        if("cons".equals(role)&&ringing!=null)ringing.mark(proof.consultantId(),proof.roomId());
        for(Object fingerprint:audience.get("fcm") instanceof List<?> list?list:List.of()) {
            String token=tokens.stream().filter(v->v instanceof String s && !s.isBlank()
                    && CallOpeningPayloads.fingerprint(role,"fcm",s).equals(fingerprint)).map(String.class::cast).findFirst().orElse(null);
            ok=sendOne(job,proof,role,"fcm",String.valueOf(fingerprint),token,payload,carrier,clock) && ok;
        }
        // Node 599ff96: VoIP is always sent when a voipToken exists (it used to need FCM tokens too).
        if(voip && audience.get("voip") instanceof String hash) {
            String token=device.get("voipToken") instanceof String s && CallOpeningPayloads.fingerprint(role,"voip",s).equals(hash)?s:null;
            ok=sendOne(job,proof,role,"voip",hash,token,payload,false,clock) && ok;
        }
        return ok;
    }
    private boolean sendOne(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof,String role,String transport,
                            String hash,String token,Document payload,boolean carrier,CallOpeningRingStore.Clock clock) {
        var state=admissions.current(job,proof);if(state==null||clock!=null&&expired(clock))return true;
        String step="OPEN_"+transport+":"+role+":"+hash;
        var steps=CallOpeningRingStore.steps(state.work());if(steps.contains(step)||steps.contains(step+":REVOKED"))return true;
        outbox.requireClaim(job);
        if(token==null){outbox.markStep(job,step+":REVOKED");return true;}
        boolean sent;
        try {
            if("voip".equals(transport))sent=push.sendVoip(token,role,payload);
            else {
                long expires=System.currentTimeMillis()+45000;
                if(clock!=null)expires=Math.min(expires,clock.dueAt().getTime());
                String name=String.valueOf(payload.get("callerName"));
                sent=push.sendCallOpening(role,token,carrier?"Good News!":"Incoming Call",
                        name+(carrier?" is available for call":" is calling you"),payload,expires,carrier);
            }
        } catch(RuntimeException providerFailure){sent=false;}
        // Do not swallow a failed lease/checkpoint as a successful provider send.
        if(sent && admissions.current(job,proof)!=null)outbox.markStep(job,step);
        return sent;
    }
    private static boolean expired(CallOpeningRingStore.Clock clock){
        Object due=clock.inherited()?clock.timer().get("dueAt"):clock.intent().get("dueAt");
        if(!(due instanceof Date at))throw review("CALL_OPEN_CLOCK_DUE_INVALID");
        return at.getTime()<=System.currentTimeMillis();
    }
}
