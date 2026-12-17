package com.vedicmeet.appserver.call;

import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.bson.types.ObjectId;

/** Read authority before external work; write-fence authority inside every persisted effect. */
@Repository
public class CallPostCallStore {
    public record Snapshot(Document payload,Document waitlist,Document job){}
    public record RewardClaim(Document payload,double reward,boolean apply){}
    private final MongoTemplate mongo;private final CallIntegrationOutboxService outbox;
    public CallPostCallStore(MongoTemplate mongo,CallIntegrationOutboxService outbox){this.mongo=mongo;this.outbox=outbox;}
    public Snapshot validate(CallIntegrationOutboxService.ClaimedJob job){
        PostCallEvidence.claimFilter(job);
        Document p=PostCallEvidence.payload(job),current=outbox.currentClaim(job);
        if(!job.id().equals(current.get("_id"))||!"RUNNING".equals(current.get("status"))||!java.util.Objects.equals(job.raw().get("claimToken"),current.get("claimToken"))
                ||!"CALL_POST_PROCESSING".equals(current.get("type"))||!"java".equals(current.get("owner"))
                ||!(current.get("completedSteps") instanceof List<?>)||!job.id().equals(PostCallEvidence.id(PostCallEvidence.doc(current.get("payload")))))
            throw new PostCallEvidence.ReviewRequired("POST_CALL_STORED_JOB_CHANGED");
        Document row=mongo.getCollection(Collections.WAITLISTS).find(PostCallEvidence.parentFilter(p)).first();
        Document info=PostCallEvidence.doc(row==null?null:row.get("session_info"));
        if(row==null||!"completed".equals(row.get("status"))||!String.valueOf(row.get("_id")).equals(p.get("waitlistId"))
                ||!p.get("userId").equals(row.get("user_id"))||!p.get("consultantId").equals(row.get("consultant_id"))||!"java".equals(info.get("callOwner"))
                ||!p.get("attemptId").equals(info.get("callAttemptId"))||!p.get("postCallId").equals(info.get("postCallId"))
                ||!p.get("receiptId").equals(info.get("COMPLETION".equals(p.get("receiptKind"))?"completionId":"terminalSettlementIntentId"))
                ||!PostCallEvidence.doc(p.get("sessionTiming")).get("endTime").equals(PostCallEvidence.doc(row.get("timeLap")).get("endTime"))
                ||PostCallEvidence.number(PostCallEvidence.doc(row.get("onCompletion")).get("callDurationInSeconds"))!=PostCallEvidence.number(p.get("callDurationSeconds")))
            throw new PostCallEvidence.ReviewRequired("POST_CALL_SETTLEMENT_RECEIPT_CHANGED_OR_MISSING");
        return new Snapshot(p,row,current);
    }
    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public Snapshot fence(CallIntegrationOutboxService.ClaimedJob job){
        outbox.fenceClaim(job);Snapshot state=validate(job);
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(PostCallEvidence.parentFilter(state.payload()),
                new Document("$inc",new Document("session_info.postCallRevision",1L))).getMatchedCount()!=1)
            throw new PostCallEvidence.ReviewRequired("POST_CALL_SETTLEMENT_WRITE_FENCE_LOST");
        return state;
    }
    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public RewardClaim claimReward(CallIntegrationOutboxService.ClaimedJob job){
        Snapshot s=fence(job);double reward=CallPostCallMoneyService.reward(s.payload());
        if(s.job().get("completedSteps") instanceof List<?> steps&&steps.contains(CallPostCallMoneyService.STEP)){
            Object recorded=PostCallEvidence.doc(s.job().get("work")).get("verifiedReward");
            if(PostCallEvidence.number(recorded)!=reward)throw new PostCallEvidence.ReviewRequired("POST_CALL_REWARD_RECEIPT_INVALID");
            return new RewardClaim(s.payload(),reward,false);
        }
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(PostCallEvidence.claimFilter(job)
                        .append("completedSteps",new Document("$ne",CallPostCallMoneyService.STEP)),
                new Document("$addToSet",new Document("completedSteps",CallPostCallMoneyService.STEP))
                        .append("$set",new Document("work.verifiedReward",reward).append("updatedAt",new Date()))).getMatchedCount()!=1)
            throw new IllegalStateException("POST_CALL_REWARD_CLAIM_LOST");
        return new RewardClaim(s.payload(),reward,true);
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void saveNotification(CallIntegrationOutboxService.ClaimedJob job,String id,Object receiver,String role,
                                 String title,String message,Map<String,Object> data){
        Snapshot state=fence(job);
        String expected="user".equals(role)?state.payload().getString("userId"):"cons".equals(role)?state.payload().getString("consultantId"):null;
        if(expected==null||!expected.equals(String.valueOf(receiver))||id==null||!id.startsWith(job.id()+":")
                ||!id.substring(job.id().length()+1).matches("[a-z][a-z0-9-]{0,80}"))
            throw new PostCallEvidence.ReviewRequired("POST_CALL_NOTICE_SCOPE_INVALID");
        requireCommittedReward(state);Date now=new Date();
        // Inbox mark_read in BOTH implementations casts IDs to ObjectId. A raw job-key
        // string is unreadable there; use a deterministic, opaque ObjectId for retry safety.
        ObjectId notificationId;
        try{notificationId=new ObjectId(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                ("POST_CALL_NOTICE_V1\n"+id+"\n"+role+"\n"+expected).getBytes(StandardCharsets.UTF_8))).substring(0,24));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        mongo.getCollection(Collections.NOTIFICATIONS).updateOne(new Document("_id",notificationId),
                new Document("$setOnInsert",new Document("receiverId",PostCallEvidence.objectId(receiver)).append("userType",role)
                        .append("senderType","system").append("type","other").append("title",title).append("message",message).append("data",data)
                        .append("isRead",false).append("status",true).append("readByReceiver",List.of()).append("createdAt",now).append("updatedAt",now)
                        .append("expireAt",new Date(now.getTime()+86_400_000L))),new UpdateOptions().upsert(true));
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void finish(CallIntegrationOutboxService.ClaimedJob job){Snapshot state=fence(job);
        requireCommittedReward(state);
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(PostCallEvidence.parentFilter(state.payload()),
                new Document("$set",new Document("session_info.postCallPending",false))).getMatchedCount()!=1)
            throw new PostCallEvidence.ReviewRequired("POST_CALL_FINISH_RECEIPT_LOST");
    }
    private void requireCommittedReward(Snapshot state){
        if(!(state.job().get("completedSteps") instanceof List<?> steps)||!steps.contains(CallPostCallMoneyService.STEP))
            throw new IllegalStateException("POST_CALL_REWARD_NOT_COMMITTED");
        if(PostCallEvidence.number(PostCallEvidence.doc(state.job().get("work")).get("verifiedReward"))!=CallPostCallMoneyService.reward(state.payload()))
            throw new PostCallEvidence.ReviewRequired("POST_CALL_FINAL_REWARD_RECEIPT_INVALID");
    }
    public Document actor(String collection,Object id){Document row=mongo.getCollection(collection).find(new Document("_id",PostCallEvidence.objectId(id))).first();
        if(row==null)throw new PostCallEvidence.ReviewRequired("POST_CALL_ACTOR_MISSING");return row;}
    public long completedCount(Object user){return mongo.getCollection(Collections.WAITLISTS).countDocuments(new Document("user_id",String.valueOf(user)).append("status","completed"));}
}
