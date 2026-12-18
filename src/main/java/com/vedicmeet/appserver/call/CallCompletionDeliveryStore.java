package com.vedicmeet.appserver.call;

import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Committed completion receipt and transactional delivery/continuation fences. */
@Repository
public class CallCompletionDeliveryStore {
    public static class Superseded extends RuntimeException { public Superseded(){super("COMPLETION_DELIVERY_SUPERSEDED");} }
    private final MongoTemplate mongo;private final CallIntegrationOutboxService outbox;
    public CallCompletionDeliveryStore(MongoTemplate mongo,CallIntegrationOutboxService outbox){this.mongo=mongo;this.outbox=outbox;}
    public static CallCompletionEvidence evidence(CallIntegrationOutboxService.ClaimedJob job){Document p=job.payload();
        var proof=new CallCompletionEvidence(p.getString("roomId"),p.getString("userId"),p.getString("consultantId"),p.getString("attemptId"),null,new Date(1),null);
        if(!proof.id().equals(job.id())||!proof.id().equals(p.get("completionId"))||!"CALL_COMPLETION_EFFECTS".equals(job.type()))throw new IllegalArgumentException("COMPLETION_JOB_IDENTITY_INVALID");return proof;}
    public Document committed(CallIntegrationOutboxService.ClaimedJob job){outbox.requireClaim(job);var p=evidence(job);Document row=find(Collections.WAITLISTS,p.roomId());
        if(row==null)throw new IllegalStateException("COMPLETION_RECEIPT_MISSING");Document info=doc(row.get("session_info"));
        if(!"java".equals(info.get("callOwner"))||!p.attemptId().equals(info.get("callAttemptId"))||!p.userId().equals(row.get("user_id"))||!p.consultantId().equals(row.get("consultant_id")))throw new Superseded();
        if(!"completed".equals(row.get("status"))||!p.id().equals(info.get("completionId")))throw new IllegalStateException("COMPLETION_RECEIPT_NOT_PROVEN");return row;}
    @Transactional(transactionManager="mongoTransactionManager")
    public void deletePending(CallIntegrationOutboxService.ClaimedJob job){fence(job);var p=evidence(job);
        mongo.getCollection(Collections.CALL_INITIATED).deleteMany(new Document("owner","java").append("attemptId",p.attemptId()).append("roomId",p.roomId()).append("userId",p.userId()).append("consultantId",p.consultantId()));}
    /** Node tracks busy time after winning settlement. Retryable metrics must not rerun money.
     * The receipt marker and daily/history writes share this transaction, so an outbox
     * checkpoint lost after commit cannot double-count the original completed attempt.
     */
    @Transactional(transactionManager="mongoTransactionManager")
    public void recordBusy(CallIntegrationOutboxService.ClaimedJob job){
        fence(job);Document row=committed(job);var p=evidence(job);Document info=doc(row.get("session_info"));
        if(p.id().equals(info.get("completionBusyId")))return;
        Document time=doc(row.get("timeLap"));Date end=time.getDate("endTime");
        if(end==null)throw new IllegalStateException("COMPLETION_BUSY_END_TIME_MISSING");
        Object duration=doc(row.get("onCompletion")).get("callDurationInSeconds");
        double seconds=duration instanceof Number n?n.doubleValue():0;
        if(!Double.isFinite(seconds)||seconds<0)throw new IllegalStateException("COMPLETION_BUSY_DURATION_INVALID");
        new CallTerminalAvailabilityStore(mongo).recordBusy(p.consultantId(),info.getString("mode"),time.getDate("startTime"),end,seconds,p.roomId());
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter(p),new Document("$set",new Document("session_info.completionBusyId",p.id()))).getMatchedCount()!=1)
            throw new Superseded();
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void finish(CallIntegrationOutboxService.ClaimedJob job){fence(job);if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter(evidence(job)).append("session_info.completionBusyId",job.id()),
            new Document("$set",new Document("session_info.completionEffectsPending",false).append("updatedAt",new Date()))).getMatchedCount()!=1)throw new Superseded();}
    /** Absolute original grace deadline; retry cannot grant another thirty seconds. */
    @Transactional(transactionManager="mongoTransactionManager")
    public void scheduleGrace(CallIntegrationOutboxService.ClaimedJob job,Date due){fence(job);var p=evidence(job);if(due==null)throw new IllegalArgumentException("COMPLETION_GRACE_DEADLINE_REQUIRED");
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(new Document("_id","CALL_NEXT_USER:"+p.roomId()).append("owner","java").append("completionId",p.id()),
                new Document("$setOnInsert",new Document("type","CALL_NEXT_USER").append("owner","java").append("completionId",p.id()).append("attemptId",p.attemptId())
                        .append("roomId",p.roomId()).append("userId",p.userId()).append("consultantId",p.consultantId()).append("callType","continuation")
                        .append("status","PENDING").append("dueAt",new Date(due.getTime())).append("generation",UUID.randomUUID().toString()).append("revision",1L).append("attempts",0).append("createdAt",new Date())),new UpdateOptions().upsert(true));}
    private void fence(CallIntegrationOutboxService.ClaimedJob job){outbox.fenceClaim(job);committed(job);if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter(evidence(job)),
            new Document("$inc",new Document("session_info.completionEffectsRevision",1L))).getMatchedCount()!=1)throw new Superseded();}
    private static Document filter(CallCompletionEvidence p){return new Document("_id",id(p.roomId())).append("status","completed").append("user_id",p.userId()).append("consultant_id",p.consultantId())
            .append("session_info.callOwner","java").append("session_info.callAttemptId",p.attemptId()).append("session_info.completionId",p.id());}
    /**
     * Node handleCallTimeout (consultant_no_response_35s): persist the "Consultant Unavailable" inbox row.
     * Deterministic _id, so a retried delivery step never creates a second notification.
     */
    public void saveNoResponseNotice(CallCompletionEvidence p,String title,String body,Map<String,Object> data){
        ObjectId notificationId;
        try{notificationId=new ObjectId(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(
                ("CONSULTANT_NO_RESPONSE_NOTICE_V1\n"+p.roomId()+"\n"+p.userId()).getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0,24));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        Date now=new Date();
        Document set=new Document("userType","user").append("senderType","system").append("type","call")
                .append("title",title).append("message",body).append("data",new Document(data))
                .append("isRead",false).append("status",true).append("readByReceiver",java.util.List.of())
                .append("createdAt",now).append("updatedAt",now).append("expireAt",new Date(now.getTime()+86_400_000L));
        if(ObjectId.isValid(p.consultantId()))set.append("senderId",new ObjectId(p.consultantId()));
        if(ObjectId.isValid(p.userId()))set.append("receiverId",new ObjectId(p.userId()));
        mongo.getCollection(Collections.NOTIFICATIONS).updateOne(new Document("_id",notificationId),
                new Document("$setOnInsert",set),new UpdateOptions().upsert(true));
    }
    public Document find(String collection,String key){return mongo.getCollection(collection).find(new Document("_id",id(key))).first();}
    static Document doc(Object value){return value instanceof Document d?d:new Document();}
    private static Object id(String value){return ObjectId.isValid(value)?new ObjectId(value):value;}
}
