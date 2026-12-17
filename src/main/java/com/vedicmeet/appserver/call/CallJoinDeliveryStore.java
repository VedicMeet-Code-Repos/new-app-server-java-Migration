package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** The ACK job, not an in-memory callback, is durable delivery ownership. */
@Repository
public class CallJoinDeliveryStore {
    public static final String TYPE="CALL_JOIN_DELIVERY",POLICY="join-ack-v1";
    public static final class ReviewRequired extends IllegalStateException {public ReviewRequired(String code){super(code);}}
    public record Delivery(String id,String token,CallJoinAuthority.Ticket ticket,Document data) {
        @Override public String toString(){return "JoinDelivery[redacted]";}
    }
    private final MongoTemplate mongo;private final CallIntegrationOutboxService outbox;private final CallJoinAuthority authority;private final ObjectMapper mapper;
    public CallJoinDeliveryStore(MongoTemplate mongo,CallIntegrationOutboxService outbox,CallJoinAuthority authority,ObjectMapper mapper){this.mongo=mongo;this.outbox=outbox;this.authority=authority;this.mapper=mapper;}
    @Transactional(transactionManager="mongoTransactionManager")
    public String enqueue(String target,Map<String,Object> data){return enqueue("JOIN_ACK:"+UUID.randomUUID(),authority.bind(target,data),data);}
    @Transactional(transactionManager="mongoTransactionManager")
    public void enqueueRecovery(CallIntegrationOutboxService.ClaimedJob job,String target,Map<String,Object> data){
        outbox.fenceClaim(job);Document current=outbox.currentClaim(job),proof=CallAcceptanceEvidence.payload(job,current);
        String recipient=proof.getString("userId").equals(proof.getString("secondAcceptedBy"))?proof.getString("consultantId"):proof.getString("userId");
        if(!recipient.equals(target)||!Objects.equals(proof.get("roomId"),data.get("waitlistId")))throw new CallAcceptanceEvidence.ReviewRequired("CALL_ACCEPT_JOIN_BINDING_INVALID");
        var original=authority.bind(target,data);
        if(!Objects.equals(proof.get("attemptId"),original.attemptId())||!Objects.equals(proof.get("startTime"),new Date(original.startTime())))return;
        List<?> steps=current.get("completedSteps") instanceof List<?> list?list:List.of();
        String id="JOIN_ACK:"+CallOpeningPayloads.fingerprint("join","recovery",job.id()+"\n"+target);
        if(steps.contains("JOIN_EMITTED")&&!steps.contains("JOIN_ENQUEUED"))throw new CallAcceptanceEvidence.ReviewRequired("CALL_ACCEPT_OLD_JOIN_PROTOCOL_REVIEW");
        if(steps.contains("JOIN_ENQUEUED")){
            Document work=current.get("work") instanceof Document d?d:new Document();
            if(!id.equals(work.get("joinDeliveryId")))throw new CallAcceptanceEvidence.ReviewRequired("CALL_ACCEPT_JOIN_CHECKPOINT_INVALID");
            verifyExisting(id,original,data);return;
        }
        enqueue(id,original,data);outbox.updateWork(job,"joinDeliveryId",id);outbox.markStep(job,"JOIN_ENQUEUED");
    }
    private String enqueue(String id,CallJoinAuthority.Ticket ticket,Map<String,Object> data){
        fence(ticket);
        Document payload=new Document("policy",POLICY).append("authority",ticket.wire()).append("data",normalized(data));
        Document existing=work(id);
        if(existing!=null&&(!"java".equals(existing.get("owner"))||!TYPE.equals(existing.get("type"))||!payload.equals(existing.get("payload"))
                ||!List.of("PENDING","RETRY","RUNNING","COMPLETED").contains(String.valueOf(existing.get("status")))))throw new ReviewRequired("JOIN_ORIGINAL_JOB_CHANGED");
        outbox.enqueue(id,TYPE,payload);return id;
    }
    public Delivery claim(CallIntegrationOutboxService.ClaimedJob job){
        Document current=outbox.currentClaim(job),payload=current.get("payload",Document.class);
        try{
            if(!TYPE.equals(job.type())||!TYPE.equals(current.get("type"))||payload==null||!POLICY.equals(payload.get("policy")))throw new IllegalStateException();
            String token=current.getString("claimToken");var ticket=CallJoinAuthority.Ticket.read(payload.get("authority",Document.class));
            if(token==null||token.isBlank()||!(payload.get("data") instanceof Document data))throw new IllegalStateException();
            return new Delivery(job.id(),token,ticket,new Document(data));
        }catch(RuntimeException malformed){throw new ReviewRequired("JOIN_JOB_INVALID");}
    }
    public boolean current(Delivery delivery){
        Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",delivery.id()).append("owner","java")
                .append("type",TYPE).append("status","RUNNING").append("claimToken",delivery.token())).first();
        if(work==null)return false;
        Document expected=new Document("policy",POLICY).append("authority",delivery.ticket().wire()).append("data",delivery.data());
        if(!expected.equals(work.get("payload")))throw new ReviewRequired("JOIN_JOB_BINDING_CHANGED");
        return authority.current(delivery.ticket(),delivery.data());
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void finish(CallIntegrationOutboxService.ClaimedJob job,Delivery delivery,Document result){
        if(result==null||!List.of("ACKED","SUPERSEDED","TIMEOUT","NON_OK","NO_CLIENT_ACK").contains(String.valueOf(result.get("status"))))throw new ReviewRequired("JOIN_RESULT_INVALID");
        if("ACKED".equals(result.get("status"))&&(!(result.get("ok") instanceof Number n)||n.intValue()<1
                ||!Objects.equals(result.get("clients"),result.get("replies"))))throw new ReviewRequired("JOIN_RESULT_UNPROVEN");
        outbox.fenceClaim(job);Document recorded=new Document(result);
        if(current(delivery))fence(delivery.ticket());else recorded.put("status","SUPERSEDED");
        outbox.updateWork(job,"joinAck",recorded);outbox.markCompleted(job);
    }
    private void verifyExisting(String id,CallJoinAuthority.Ticket ticket,Map<String,Object> data){
        Document child=work(id),payload=child==null?null:child.get("payload",Document.class);
        if(child==null||!TYPE.equals(child.get("type"))||!"java".equals(child.get("owner"))||payload==null||!POLICY.equals(payload.get("policy"))
                ||!List.of("PENDING","RETRY","RUNNING","COMPLETED").contains(String.valueOf(child.get("status")))
                ||!new Document("policy",POLICY).append("authority",ticket.wire()).append("data",normalized(data)).equals(payload))
            throw new CallAcceptanceEvidence.ReviewRequired("CALL_ACCEPT_JOIN_JOB_MISSING");
    }
    private void fence(CallJoinAuthority.Ticket t){
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",new ObjectId(t.waitlistId())).append("user_id",t.userId()).append("consultant_id",t.consultantId())
                .append("status","progress").append("session_info.callOwner","java").append("session_info.callAttemptId",t.attemptId()).append("timeLap.startTime",new Date(t.startTime()))
                .append("session_info.scheduledRejoin",new Document("$exists",false)).append("session_info.terminalEffectsPending",new Document("$ne",true))
                .append("session_info.completionEffectsPending",new Document("$ne",true)),new Document("$inc",new Document("session_info.joinDispatchRevision",1L))).getMatchedCount()!=1)
            throw new IllegalStateException("JOIN_PARENT_AUTHORITY_CHANGED");
    }
    private Document normalized(Map<String,Object> data){try{return Document.parse(mapper.writeValueAsString(data));}catch(Exception failure){throw new IllegalStateException("JOIN_PAYLOAD_INVALID");}}
    private Document work(String id){return mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",id)).first();}
}
