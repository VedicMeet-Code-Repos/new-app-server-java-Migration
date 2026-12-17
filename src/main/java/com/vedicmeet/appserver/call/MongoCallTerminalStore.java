package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Mongo authority for terminal intents, state, refund/ledger, flags and required delivery. */
@Repository
public class MongoCallTerminalStore {
    public record Request(CallTerminalPolicy.Kind kind,String roomId,String userId,String consultantId,String attemptId,
                          String requestedUser,String requestedConsultant,String callType,boolean beforeAcceptOnly,
                          String providerSid,Document timerProof) {
        public Request{
            if(kind==null || blank(roomId)||blank(userId)||blank(consultantId)||blank(attemptId)
                    || roomId.length()>128||userId.length()>128||consultantId.length()>128||attemptId.length()>128)
                throw new IllegalArgumentException("INVALID_TERMINAL_BINDING");
            for(String value:List.of(roomId,userId,consultantId,attemptId))if(!value.matches("[A-Za-z0-9:_-]{1,128}"))
                throw new IllegalArgumentException("INVALID_TERMINAL_BINDING");
            if(requestedUser!=null && !requestedUser.equals(userId) || requestedConsultant!=null && !requestedConsultant.equals(consultantId)
                    || kind==CallTerminalPolicy.Kind.CANCEL && requestedUser==null && requestedConsultant==null)
                throw new IllegalArgumentException("TERMINAL_ACTOR_MISMATCH");
            if(!"call".equals(callType) && !"session".equals(callType))throw new IllegalArgumentException("INVALID_TERMINAL_CALL_TYPE");
            if(kind.scheduledEnd() && (!"session".equals(callType) || requestedUser!=null || !consultantId.equals(requestedConsultant)
                    || beforeAcceptOnly || providerSid!=null || timerProof!=null))throw new IllegalArgumentException("INVALID_SCHEDULED_END_AUTHORITY");
            if(providerSid!=null && !providerSid.matches("[A-Za-z0-9_-]{1,128}"))throw new IllegalArgumentException("INVALID_TERMINAL_PROVIDER_BINDING");
            if(timerProof!=null){
                String timerId=timerProof.getString("id"),generation=timerProof.getString("generation");
                if(kind!=CallTerminalPolicy.Kind.MISS || !("CALL_MISSED:"+roomId).equals(timerId) || blank(generation) || !generation.matches("[A-Za-z0-9_-]{1,128}"))
                    throw new IllegalArgumentException("INVALID_MISSED_TIMER_PROOF");
                // Only execution evidence is persisted; never copy an arbitrary caller document.
                timerProof=new Document("id",timerId).append("generation",generation);
            }
        }
        @Override public Document timerProof(){return timerProof==null?null:new Document(timerProof);}
        @Override public String toString(){return "TerminalRequest[redacted]";}
    }
    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    private final CallTerminalAvailabilityStore availability;
    private final CallTerminalNotificationStore notifications;
    private final CallCompletionService completion;
    private WaitlistEntryTrackingService waitlistTracking;

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    @Autowired
    public MongoCallTerminalStore(MongoTemplate mongo,CallIntegrationOutboxService outbox,CallTerminalAvailabilityStore availability,
            CallTerminalNotificationStore notifications,CallCompletionService completion){
        this.mongo=mongo;this.outbox=outbox;this.availability=availability;this.notifications=notifications;this.completion=completion;}

    public Document find(String intentId){return mongo.getCollection(Collections.JAVA_CALL_TERMINALS).find(new Document("_id",intentId).append("owner","java")).first();}
    public Document waitlist(String room){return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",id(room))).first();}
    public static String intentId(Request request){
        try{return "CALL_TERMINAL:"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                (request.kind()+"\n"+request.roomId()+"\n"+request.attemptId()+"\n"+request.callType()+"\n"
                        +(request.timerProof()==null?"callback":request.timerProof().getString("generation"))+"\n"
                        +(request.beforeAcceptOnly()?"before-accept:"+String.valueOf(request.providerSid()):"client")).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }

    @Transactional(transactionManager="mongoTransactionManager")
    public Document prepare(Request request){
        Document row=waitlist(request.roomId());if(!bound(row,request))return null;
        if("completed".equals(row.get("status")))return null;
        String intent=intentId(request);Date now=new Date();
        Document existing=mongo.getCollection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(new Document("_id",intent).append("owner","java"),
                new Document("$setOnInsert",new Document("owner","java").append("state","PENDING").append("kind",request.kind().name())
                        .append("roomId",request.roomId()).append("userId",request.userId()).append("consultantId",request.consultantId())
                        .append("attemptId",request.attemptId()).append("requestedUser",request.requestedUser()).append("requestedConsultant",request.requestedConsultant())
                        .append("callType",request.callType()).append("beforeAcceptOnly",request.beforeAcceptOnly()).append("providerSid",request.providerSid())
                        .append("timerProof",request.timerProof()).append("effectSteps",List.of()).append("createdAt",now).append("updatedAt",now)),
                new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
        if(existing==null)throw new IllegalStateException("TERMINAL_PREPARE_FAILED");
        outbox.enqueue(intent+":PROCESS","CALL_TERMINAL_PROCESS",new Document("intentId",intent));
        return existing;
    }

    /** Commit only from the phase atomically reserved in Redis; no network call in this transaction. */
    @Transactional(transactionManager="mongoTransactionManager")
    public Document commit(String intentId,Map<String,String> reservedCall){
        Document intent=mongo.getCollection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(
                new Document("_id",intentId).append("owner","java").append("state","PENDING"),
                new Document("$set",new Document("state","COMMITTING").append("updatedAt",new Date())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(intent==null)return find(intentId);
        Request request=request(intent);
        if(!"java".equals(reservedCall.get("owner")) || !request.attemptId().equals(reservedCall.get("attemptId"))
                || !request.userId().equals(reservedCall.get("userId")) || !request.consultantId().equals(reservedCall.get("consultantId"))
                || !intentId.equals(reservedCall.get("terminalIntentId")) || !"RESERVED".equals(reservedCall.get("terminalState"))
                || !Objects.equals(reservedCall.get("status"),reservedCall.get("terminalPreviousStatus"))
                || request.providerSid()!=null && !request.providerSid().equals(reservedCall.get("exotelCallSid")))
            throw new IllegalStateException("TERMINAL_RESERVATION_EVIDENCE_MISMATCH");
        Document row=waitlist(request.roomId());
        if(!bound(row,request))throw new Superseded();
        CallTerminalPolicy.Plan plan=CallTerminalPolicy.evaluate(request.kind(),request.callType(),reservedCall,row,
                request.requestedUser(),request.requestedConsultant());
        if(plan==null)throw new Superseded();
        if(request.beforeAcceptOnly() && ("accepted".equals(reservedCall.get("status")) || !"initiated".equals(row.get("status"))))throw new Superseded();
        fenceTimer(request);
        Date now=new Date();
        int missedCount=countUserMisses(row,request.userId())+(request.kind()==CallTerminalPolicy.Kind.MISS && request.userId().equals(plan.actionBy())?1:0);
        boolean earlyUserMiss=plan.userMissedHelper() && missedCount>=2;
        double refund=0;CallCompletionService.Result settlement=null;
        if(plan.sessionSettlement()){
            settlement=completion.settleScheduledTerminal(intentId,request,row,now);
            if(settlement==null)throw new IllegalStateException("SCHEDULED_TERMINAL_SETTLEMENT_UNPROVEN");
            if(settlement.outcome()!=CallCompletionService.Outcome.COMPLETED)throw new Superseded();
            refund=Math.max(0,settlement.amounts().userAmount());
        }else{
        Document info=doc(row.get("session_info")),set=new Document("status",plan.status()).append("updatedAt",now)
                .append("session_info.terminalIntentId",intentId).append("session_info.terminalEffectsPending",true);
        List<Document> logs=new ArrayList<>();
        if(request.kind()==CallTerminalPolicy.Kind.MISS){
            Date first="MISSED_BOTH".equals(plan.outcome()) && info.get("firstMissedAt") instanceof Date prior?prior:now;
            set.append("session_info.firstMissedAt",first).append("session_info.nextRetryAt",new Date(first.getTime()+30*60_000L))
                    .append("session_info.missedRetryCount",0);
            logs.add(new Document("actionBy",plan.actionBy()).append("callStatus","missed").append("timestamp",now.getTime()));
        }else logs.add(new Document("callStatus","cancelled").append("cancelledBy",plan.cancelledBy()).append("timestamp",now.getTime()));
        if(plan.userMissedHelper() && !earlyUserMiss)logs.add(new Document("actionBy","user").append("callStatus","canceled - due to missed call").append("timestamp",now.getTime()));
        Document filter=bindingFilter(request).append("status",row.get("status"))
                .append("session_info.terminalEffectsPending",new Document("$ne",true));
        Document update = new Document("$set",set).append("$push",new Document("logs",new Document("$each",logs)));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document changed=mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter, update,
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(changed==null)throw new Superseded();
        if (waitlistTracking != null) waitlistTracking.updated(previous, update);
        refund=plan.refundScheduled()?CallTerminalPolicy.scheduledRefund(row):0;
        if(refund>0){
            if(mongo.getCollection(Collections.USERS).updateOne(new Document("_id",id(request.userId())),new Document("$inc",new Document("wallet",refund))).getMatchedCount()!=1)
                throw new IllegalStateException("REFUND_USER_NOT_FOUND");
            mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(new Document("_id",new ObjectId())
                    .append("userId",id(request.userId())).append("userType","user").append("transactionFor","refund").append("coins",refund)
                    .append("transactionId",null).append("invoiceURI","").append("totalAmountPayToPlateform",0).append("planDuration","")
                    .append("isPayout",false).append("payoutDate",new Document("startDate",null).append("endDate",null))
                    .append("transactionType",0).append("isConsTransfer",false).append("meta",new Document("sessionId",request.roomId()).append("terminalIntentId",intentId))
                    .append("createdAt",now).append("updatedAt",now));
        }
        }
        // Scheduled miss: Node runs timeout/next-caller BEFORE consultantMissedCall.
        // Preserve that ordering with durable stages, not a network call inside this transaction.
        if(plan.sessionSettlement())notifications.recordSessionEnded(intentId,request,row,now);
        else{
            if(plan.flagConsultant())flag(request,plan,now);
            notifications.record(intentId,request,plan,earlyUserMiss,now);
        }
        Document result=new Document("outcome",plan.outcome()).append("status",plan.status()).append("cancelledBy",plan.cancelledBy())
                .append("redisStatus",plan.sessionSettlement()?"completed":request.kind()==CallTerminalPolicy.Kind.MISS?"missed":"cancelled")
                .append("sessionSettlement",plan.sessionSettlement())
                .append("flagConsultant",plan.flagConsultant()).append("userMissedHelper",plan.userMissedHelper()).append("earlyUserMiss",earlyUserMiss)
                .append("nextUser",plan.nextUser()).append("firstPurchaseContinuation",plan.firstPurchaseContinuation())
                .append("consultantHelperHasUser",plan.consultantHelperHasUser()).append("refund",refund);
        if(settlement!=null){var a=settlement.amounts();result.append("settlement",new Document("baseAmount",a.baseAmount()).append("platformAmount",a.platformAmount())
                .append("consultantAmount",a.consultantAmount()).append("userAmount",a.userAmount()).append("durationSeconds",a.callDurationSeconds())
                .append("extraDuration",a.extraDuration()).append("extraDurationAmount",a.extraDurationAmount()).append("sessionType",a.sessionType())
                .append("actualUserDeduction",settlement.actualUserDeduction()));}
        if(mongo.getCollection(Collections.JAVA_CALL_TERMINALS).updateOne(new Document("_id",intentId).append("state","COMMITTING"),
                new Document("$set",new Document("state","COMMITTED").append("result",result).append("committedAt",now).append("updatedAt",now))).getMatchedCount()!=1)
            throw new IllegalStateException("TERMINAL_COMMIT_RECEIPT_NOT_SAVED");
        outbox.enqueue(intentId+":EFFECTS","CALL_TERMINAL_EFFECTS",new Document("intentId",intentId));
        return find(intentId);
    }

    /** Only finished bound runtime effects unblock a retry/heal; provider delivery stays durable. */
    @Transactional(transactionManager="mongoTransactionManager")
    public void finishEffects(String intentId,CallIntegrationOutboxService.ClaimedJob job){
        outbox.fenceClaim(job);finishEffects(intentId);
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void finishEffects(String intentId){
        Document current=find(intentId);
        if(current!=null && Boolean.TRUE.equals(doc(current.get("result")).get("sessionSettlement"))){
            Document staged=mongo.getCollection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(new Document("_id",intentId).append("owner","java")
                            .append("state","COMMITTED").append("sessionRuntimeEffectsCompleted",new Document("$ne",true)),
                    new Document("$set",new Document("sessionRuntimeEffectsCompleted",true).append("updatedAt",new Date())),
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
            if(staged!=null)outbox.enqueue(intentId+":SESSION_NEXT","CALL_TERMINAL_SESSION_NEXT",new Document("intentId",intentId));
            return;
        }
        Document intent=mongo.getCollection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(new Document("_id",intentId).append("owner","java")
                        .append("state","COMMITTED").append("effectsCompleted",new Document("$ne",true)),
                new Document("$set",new Document("effectsCompleted",true).append("effectsCompletedAt",new Date())),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(intent==null)return;
        Request r=request(intent);Document result=doc(intent.get("result"));
        long matched=mongo.getCollection(Collections.WAITLISTS).updateOne(bindingFilter(r).append("session_info.terminalIntentId",intentId)
                        .append("status",result.get("status")),
                new Document("$set",new Document("session_info.terminalEffectsPending",false).append("updatedAt",new Date()))).getMatchedCount();
        if(matched!=1)throw new IllegalStateException("TERMINAL_EFFECTS_BINDING_CHANGED");
        if(Boolean.TRUE.equals(result.get("firstPurchaseContinuation")))outbox.enqueue(intentId+":NEXT_FREE","NEXT_FREE_CONSULTANT",new Document("_id",r.roomId()));
        else if(Boolean.TRUE.equals(result.get("nextUser")))outbox.enqueue(intentId+":NEXT_USER","CALL_TERMINAL_NEXT_USER",new Document("intentId",intentId));
    }

    /** End of the source scheduled-miss sequence: next-caller attempt -> penalty/notify -> unblock. */
    @Transactional(transactionManager="mongoTransactionManager")
    public void finishScheduledEffects(String intentId,CallIntegrationOutboxService.ClaimedJob job){
        outbox.fenceClaim(job);Date now=new Date();
        Document intent=mongo.getCollection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(new Document("_id",intentId).append("owner","java")
                        .append("state","COMMITTED").append("result.sessionSettlement",true).append("sessionRuntimeEffectsCompleted",true)
                        .append("effectsCompleted",new Document("$ne",true)),
                new Document("$set",new Document("effectsCompleted",true).append("effectsCompletedAt",now)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(intent==null)return;
        Request request=request(intent);Document row=waitlist(request.roomId());
        if(!bound(row,request) || !"completed".equals(row.get("status")) || !intentId.equals(doc(row.get("session_info")).get("terminalIntentId")))throw new Superseded();
        // Only the MISSED rejoin runs consultantMissedCall after next-caller selection.
        // An explicit consultant cancel/end still settles but must not invent a missed penalty.
        if(request.kind()==CallTerminalPolicy.Kind.MISS){
            var plan=CallTerminalPolicy.sessionMissPlan();flag(request,plan,now);notifications.record(intentId,request,plan,false,now);
        }else if(!request.kind().scheduledEnd())throw new IllegalStateException("INVALID_SCHEDULED_CONTINUATION_KIND");
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(bindingFilter(request).append("status","completed").append("session_info.terminalIntentId",intentId),
                new Document("$set",new Document("session_info.terminalEffectsPending",false).append("updatedAt",now))).getMatchedCount()!=1)
            throw new IllegalStateException("SCHEDULED_TERMINAL_UNBLOCK_LOST");
    }

    @Transactional(transactionManager="mongoTransactionManager")
    public void deleteScheduledInitiation(String intentId,CallIntegrationOutboxService.ClaimedJob job){
        outbox.fenceClaim(job);Document intent=find(intentId);
        if(intent==null || !"COMMITTED".equals(intent.get("state")) || !Boolean.TRUE.equals(doc(intent.get("result")).get("sessionSettlement")))throw new Superseded();
        Request request=request(intent);Document row=waitlist(request.roomId());
        if(!bound(row,request) || !"completed".equals(row.get("status")) || !intentId.equals(doc(row.get("session_info")).get("terminalIntentId")))throw new Superseded();
        // Scheduled rejoin has a null userPayload. Internal room/owner/attempt evidence must
        // identify it without deleting another call's pending push record.
        mongo.getCollection(Collections.CALL_INITIATED).deleteMany(new Document("userId",request.userId()).append("consultantId",request.consultantId())
                .append("owner","java").append("attemptId",request.attemptId()).append("roomId",request.roomId()));
    }

    @Transactional(transactionManager="mongoTransactionManager")
    public void reject(String intent,String reason){
        mongo.getCollection(Collections.JAVA_CALL_TERMINALS).updateOne(new Document("_id",intent).append("owner","java").append("state","PENDING"),
                new Document("$set",new Document("state","REJECTED").append("rejection",reason).append("updatedAt",new Date())));
    }
    private void fenceTimer(Request request){
        Document proof=request.timerProof();if(proof==null)return;
        if(!("CALL_MISSED:"+request.roomId()).equals(proof.get("id")) || blank(proof.getString("generation")))throw new IllegalArgumentException("INVALID_MISSED_TIMER_PROOF");
        Document current=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(
                new Document("_id",proof.get("id")).append("owner","java").append("attemptId",request.attemptId()).append("generation",proof.get("generation"))
                        .append("status",new Document("$in",List.of("RUNNING","PENDING"))).append("dueAt",new Document("$lte",new Date())),
                new Document("$inc",new Document("executionVersion",1L)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(current==null)throw new Superseded();
    }
    private void flag(Request request,CallTerminalPolicy.Plan plan,Date now){
        boolean cancel=request.kind()==CallTerminalPolicy.Kind.CANCEL;
        Document sessions=new Document("canGoOffline",false).append("isChatLive",false).append("isVoiceLive",false).append("isVideoLive",false).append("isGoLive",false);
        if(mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",id(request.consultantId())),
                new Document("$set",new Document("sessionsStatus",sessions).append("updatedAt",now)).append("$inc",new Document("limit.flags.current",1))).getMatchedCount()!=1)
            throw new IllegalStateException("TERMINAL_CONSULTANT_NOT_FOUND");
        Document temporary=new Document();
        if(plan.consultantHelperHasUser())temporary.put("userId",id(request.userId()));
        // The source consultant-only cancellation supplies null to this helper.
        mongo.getCollection(Collections.FLAG_LOGS).insertOne(new Document("_id",new ObjectId()).append("consultant_id",id(request.consultantId()))
                .append("flag_type",cancel?"cancelled_call":"missed_call").append("waitlist_id",request.roomId()).append("temporary_data",temporary)
                .append("flag_status","resolved").append("flag_reason",cancel?"Consultant cancelled the call":"Consultant missed the call")
                .append("createdAt",now).append("updatedAt",now));
        availability.stopAll(request.consultantId(),now);
    }
    private boolean bound(Document row,Request request){return row!=null && "java".equals(doc(row.get("session_info")).get("callOwner"))
            && request.attemptId().equals(doc(row.get("session_info")).get("callAttemptId")) && request.userId().equals(row.get("user_id"))
            && request.consultantId().equals(row.get("consultant_id")) && (request.providerSid()==null || "exotel".equals(doc(row.get("session_info")).get("callModeCourier"))
            && request.providerSid().equals(doc(row.get("session_info")).get("exotelCallSid"))
            && request.attemptId().equals(doc(row.get("session_info")).get("exotelSubmissionAttempt")));}
    private Document bindingFilter(Request request){Document result=new Document("_id",id(request.roomId())).append("user_id",request.userId()).append("consultant_id",request.consultantId())
            .append("session_info.callOwner","java").append("session_info.callAttemptId",request.attemptId());
        if(request.providerSid()!=null)result.append("session_info.callModeCourier","exotel").append("session_info.exotelCallSid",request.providerSid())
                .append("session_info.exotelSubmissionAttempt",request.attemptId());return result;}
    private int countUserMisses(Document row,String user){int count=0;if(row.get("logs") instanceof List<?> logs)for(Object value:logs){Document d=doc(value);
        if("missed".equals(d.get("callStatus")) && user.equals(String.valueOf(d.get("actionBy"))))count++;}return count;}
    public static Request request(Document d){return new Request(CallTerminalPolicy.Kind.valueOf(d.getString("kind")),d.getString("roomId"),d.getString("userId"),d.getString("consultantId"),
            d.getString("attemptId"),d.getString("requestedUser"),d.getString("requestedConsultant"),d.getString("callType"),Boolean.TRUE.equals(d.get("beforeAcceptOnly")),
            d.getString("providerSid"),d.get("timerProof") instanceof Document p?p:null);}
    private static boolean blank(String value){return value==null || value.isBlank();}
    private static Object id(String value){return ObjectId.isValid(value)?new ObjectId(value):value;}
    private static Document doc(Object value){return CallTerminalPolicy.doc(value);}
    public static class Superseded extends RuntimeException{public Superseded(){super("TERMINAL_TRANSITION_SUPERSEDED");}}
}
