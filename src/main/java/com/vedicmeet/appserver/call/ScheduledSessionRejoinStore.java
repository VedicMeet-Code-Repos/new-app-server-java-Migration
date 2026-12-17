package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Durable first consultant rejoin. Never starts/reprices/rebooks a progressing session. */
@Repository
public class ScheduledSessionRejoinStore {
    static final String PATH="session_info.scheduledRejoin";
    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    private WaitlistEntryTrackingService waitlistTracking;

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    public ScheduledSessionRejoinStore(MongoTemplate mongo,CallIntegrationOutboxService outbox){this.mongo=mongo;this.outbox=outbox;}

    @Transactional(transactionManager="mongoTransactionManager")
    public Document prepare(Document snapshot,String authenticatedConsultant){
        Document binding=binding(snapshot);String room=binding.getString("roomId"),cons=binding.getString("consultantId");
        if(!Objects.equals(cons,authenticatedConsultant))throw new IllegalArgumentException("REJOIN_ACTOR_MISMATCH");
        String operation=operationId(binding);Date now=new Date();
        Document state=new Document("id",operation).append("attemptId",binding.get("attemptId")).append("state","PENDING").append("requestedAt",now);
        Document filter=filter(binding).append("session_info.sessionMeta.isConsultantCancelled",new Document("$ne",true)).append(PATH,new Document("$exists",false));
        Document update = new Document("$set",new Document(PATH,state).append("session_info.sessionMeta.isConsultantCancelled",true).append("updatedAt",now))
                .append("$push",new Document("logs",new Document("callBy","system").append("callStatus","initiated").append("timestamp",now.getTime())));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document row=mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter, update, after());
        if(row==null){Document current=byRoom(room);return matches(current,binding)&&operation.equals(op(current).get("id"))?current:null;}
        if (waitlistTracking != null) waitlistTracking.updated(previous, update);
        Document user=actor("user",binding.getString("userId")),consultant=actor("cons",cons);
        if(user==null || consultant==null)throw new IllegalStateException("REJOIN_PARTY_MISSING");
        if(!(row.get("threadId") instanceof String thread)||thread.isBlank())throw new IllegalStateException("REJOIN_THREAD_MISSING");
        Document duration=reserveTimer(binding,"CALL_TIMEOUT",operation,false),missed=reserveTimer(binding,"CALL_MISSED",operation,true);
        state.append("duration",timerEvidence(duration)).append("missed",timerEvidence(missed)).append("payload",payload(row,user,now));
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter(binding).append(PATH+".id",operation).append(PATH+".state","PENDING"),
                new Document("$set",new Document(PATH,state))).getMatchedCount()!=1)throw new IllegalStateException("REJOIN_PREPARE_LOST");
        mongo.getCollection(Collections.CALL_INITIATED).insertOne(pending(binding,operation,state.get("payload",Document.class),now).append("_id",new ObjectId()));
        outbox.enqueue(operation,"CALL_SESSION_REJOIN",new Document(binding).append("operationId",operation));
        row.get("session_info",Document.class).put("scheduledRejoin",state);return row;
    }
    private Document reserveTimer(Document b,String type,String operation,boolean mayInsert){
        Document f=new Document("_id",type+":"+b.getString("roomId")).append("owner","java").append("attemptId",b.get("attemptId"));
        if(!mayInsert)f.append("status",new Document("$in",List.of("PENDING","RUNNING","FAILED_TO_ARM")));
        Document set=new Document("type",type).append("owner","java").append("roomId",b.get("roomId")).append("userId",b.get("userId"))
                .append("consultantId",b.get("consultantId")).append("attemptId",b.get("attemptId")).append("callType","session")
                .append("redisKey",mayInsert?"timer:"+b.get("roomId"):b.get("roomId")+":duration").append("status","REJOIN_ARMING")
                .append("generation",UUID.randomUUID().toString()).append("rejoinId",operation).append("attempts",0).append("updatedAt",new Date());
        Document timer=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(f,
                new Document("$set",set).append("$inc",new Document("revision",1L)).append("$unset",new Document("claimToken","").append("nextAttemptAt",""))
                        .append("$setOnInsert",new Document("createdAt",new Date())),new FindOneAndUpdateOptions().upsert(mayInsert).returnDocument(ReturnDocument.AFTER));
        if(timer==null || !mayInsert && !(timer.get("dueAt") instanceof Date))throw new IllegalStateException("REJOIN_ORIGINAL_TIMER_MISSING");
        return timer;
    }
    public Document observe(CallIntegrationOutboxService.ClaimedJob job){
        Document b=job.payload();if(!Objects.equals(job.id(),b.get("operationId")) || !Objects.equals(operationId(b),job.id()))throw new IllegalArgumentException("REJOIN_JOB_BINDING_INVALID");
        Document row=byRoom(b.getString("roomId"));return matches(row,b)&&job.id().equals(op(row).get("id"))?row:null;
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void ready(CallIntegrationOutboxService.ClaimedJob job,ScheduledSessionRejoinRedis.Runtime result){
        outbox.fenceClaim(job);Document row=observe(job);if(row==null)throw new IllegalStateException("REJOIN_BINDING_CHANGED");
        if(!"PENDING".equals(op(row).get("state")))return;
        if(!"ARMING".equals(result.state()) || result.durationDueAt()==null || result.missedDueAt()==null)throw new IllegalStateException("REJOIN_CLOCK_PROOF_MISSING");
        for(String type:List.of("CALL_TIMEOUT","CALL_MISSED")){
            Document evidence=op(row).get(type.equals("CALL_TIMEOUT")?"duration":"missed",Document.class);
            if(mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(timerFilter(job,evidence,type).append("status","REJOIN_ARMING"),
                    new Document("$set",new Document("status","PENDING").append("dueAt",type.equals("CALL_TIMEOUT")?result.durationDueAt():result.missedDueAt()).append("updatedAt",new Date()))).getMatchedCount()!=1)
                throw new IllegalStateException("REJOIN_TIMER_RESERVATION_CHANGED");
        }
        // Preparation can wait in the queue longer than the pending-record TTL. Anchor the
        // notification to the ONCE-ONLY Redis ring start and restore that exact lookup if needed.
        Date ringingAt=new Date(Math.subtractExact(result.missedDueAt().getTime(),60_000L));
        Document payload=new Document(op(row).get("payload",Document.class)).append("sentAt",ringingAt.getTime());
        var record=mongo.getCollection(Collections.CALL_INITIATED).updateOne(new Document("owner","java").append("rejoinId",job.id())
                        .append("roomId",job.payload().get("roomId")).append("attemptId",job.payload().get("attemptId"))
                        .append("userId",job.payload().get("userId")).append("consultantId",job.payload().get("consultantId")),
                new Document("$set",pending(job.payload(),job.id(),payload,ringingAt)).append("$setOnInsert",new Document("_id",new ObjectId())),new UpdateOptions().upsert(true));
        if(record==null || record.getMatchedCount()!=1 && record.getUpsertedId()==null)throw new IllegalStateException("REJOIN_PENDING_RECORD_NOT_PROVEN");
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter(job.payload()).append(PATH+".id",job.id()).append(PATH+".state","PENDING"),
                new Document("$set",new Document(PATH+".state","READY").append(PATH+".payload",payload).append(PATH+".missedDueAt",result.missedDueAt()).append(PATH+".durationDueAt",result.durationDueAt()))).getMatchedCount()!=1)
            throw new IllegalStateException("REJOIN_READY_BINDING_CHANGED");
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void accepted(CallIntegrationOutboxService.ClaimedJob job,ScheduledSessionRejoinRedis.Runtime proof){
        outbox.fenceClaim(job);Document row=observe(job);if(row==null)return;
        if(proof==null || !"ACCEPTED".equals(proof.state()) || !Objects.equals(proof.acceptedBy(),row.get("user_id"))&&!Objects.equals(proof.acceptedBy(),row.get("consultant_id")))throw new IllegalArgumentException("REJOIN_ACCEPT_PROOF_INVALID");
        if("ACCEPTED".equals(op(row).get("state")))return;
        if(!"READY".equals(op(row).get("state")))throw new IllegalStateException("REJOIN_NOT_READY_FOR_ACCEPTANCE");
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter(job.payload()).append(PATH+".id",job.id()).append(PATH+".state","READY"),
                new Document("$set",new Document(PATH+".state","ACCEPTED").append(PATH+".acceptedAt",new Date()))).getMatchedCount()!=1)throw new IllegalStateException("REJOIN_ACCEPT_BINDING_CHANGED");
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(timerFilter(job,op(row).get("missed",Document.class),"CALL_MISSED"),
                new Document("$set",new Document("status","CANCELLED").append("generation",UUID.randomUUID().toString()).append("updatedAt",new Date()))
                        .append("$inc",new Document("revision",1L)).append("$unset",new Document("claimToken","")));
        mongo.getCollection(Collections.CALL_INITIATED).updateOne(new Document("owner","java").append("attemptId",job.payload().get("attemptId")).append("roomId",job.payload().get("roomId"))
                        .append("rejoinId",job.id()).append("userId",job.payload().get("userId")).append("consultantId",job.payload().get("consultantId")),
                new Document("$set",new Document(Objects.equals(proof.acceptedBy(),row.get("user_id"))?"isAcceptedByUser":"isAcceptedByConsultant",true)));
    }
    /** No expired Redis billing clock is recreated. Release original due work to normal expiry. */
    @Transactional(transactionManager="mongoTransactionManager")
    public void expired(CallIntegrationOutboxService.ClaimedJob job){
        outbox.fenceClaim(job);Document row=observe(job);if(row==null)return;
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter(job.payload()).append(PATH+".id",job.id()).append(PATH+".state","PENDING"),
                new Document("$set",new Document(PATH+".state","EXPIRED"))).getMatchedCount()!=1)throw new IllegalStateException("REJOIN_EXPIRED_BINDING_CHANGED");
        for(String type:List.of("CALL_TIMEOUT","CALL_MISSED")){
            Document timer=op(row).get(type.equals("CALL_TIMEOUT")?"duration":"missed",Document.class);
            mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(timerFilter(job,timer,type).append("status","REJOIN_ARMING"),
                    new Document("$set",new Document("status",type.equals("CALL_TIMEOUT")?"PENDING":"CANCELLED").append("dueAt",new Date()).append("updatedAt",new Date())));
        }
    }
    private Document timerFilter(CallIntegrationOutboxService.ClaimedJob job,Document evidence,String type){return new Document("_id",type+":"+job.payload().get("roomId"))
            .append("owner","java").append("attemptId",job.payload().get("attemptId")).append("rejoinId",job.id()).append("generation",evidence.get("generation")).append("revision",evidence.get("revision"));}
    private static Document pending(Document b,String operation,Document payload,Date at){return new Document("owner","java").append("attemptId",b.get("attemptId"))
            .append("rejoinId",operation).append("roomId",b.get("roomId")).append("userId",b.get("userId")).append("consultantId",b.get("consultantId"))
            .append("userPayload",null).append("consultantPayload",payload).append("isAcceptedByUser",true).append("isAcceptedByConsultant",false)
            .append("isAcceptedByUserForVOIP",false).append("isAcceptedByConsultantForVOIP",false).append("createdAt",at);}
    public Document actor(String role,String key){return mongo.getCollection("user".equals(role)?Collections.USERS:Collections.CONSULTANTS).find(new Document("_id",id(key))).first();}
    private Document byRoom(String room){return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",id(room))).first();}
    private static Document timerEvidence(Document timer){return new Document("generation",timer.get("generation")).append("revision",timer.get("revision")).append("originalDueAt",timer.get("dueAt"));}
    static Document binding(Document row){
        if(row==null || row.get("_id")==null || !"session".equals(row.get("used_for")) || !"progress".equals(row.get("status")) || !"java".equals(doc(row.get("session_info")).get("callOwner")))throw new IllegalArgumentException("REJOIN_SESSION_BINDING_INVALID");
        Document b=new Document("roomId",String.valueOf(row.get("_id"))).append("userId",row.get("user_id")).append("consultantId",row.get("consultant_id"))
                .append("attemptId",doc(row.get("session_info")).get("callAttemptId"));validate(b);return b;
    }
    static String operationId(Document b){validate(b);try{return "SESSION_REJOIN:"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
            (b.get("roomId")+"\n"+b.get("attemptId")+"\n"+b.get("userId")+"\n"+b.get("consultantId")).getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static void validate(Document b){for(String key:List.of("roomId","attemptId","userId","consultantId"))if(!(b.get(key) instanceof String value)||!value.matches("[A-Za-z0-9:_-]{1,128}"))throw new IllegalArgumentException("REJOIN_BINDING_INVALID");}
    static Document op(Document row){return doc(doc(row==null?null:row.get("session_info")).get("scheduledRejoin"));}
    static boolean matches(Document row,Document b){return row!=null&&"progress".equals(row.get("status"))&&"session".equals(row.get("used_for"))&&"java".equals(doc(row.get("session_info")).get("callOwner"))
            &&Objects.equals(b.get("roomId"),String.valueOf(row.get("_id")))&&Objects.equals(b.get("attemptId"),doc(row.get("session_info")).get("callAttemptId"))&&Objects.equals(b.get("userId"),row.get("user_id"))&&Objects.equals(b.get("consultantId"),row.get("consultant_id"));}
    private static Document filter(Document b){return new Document("_id",id(b.getString("roomId"))).append("status","progress").append("used_for","session").append("user_id",b.get("userId"))
            .append("consultant_id",b.get("consultantId")).append("session_info.callOwner","java").append("session_info.callAttemptId",b.get("attemptId")).append("session_info.terminalEffectsPending",new Document("$ne",true));}
    static Document payload(Document row,Document user,Date at){Document meta=doc(doc(row.get("session_info")).get("sessionMeta"));Document p=new Document("sentAt",at.getTime()).append("type","incoming_call")
            .append("callId",String.valueOf(row.get("_id"))).append("callerName",fallback(user.get("name"),"User"))
            .append("callerImage",fallback(user.get("profileImage"),"https://cdn.pixabay.com/photo/2015/10/05/22/37/blank-profile-picture-973460_1280.png"))
            .append("sessionId",String.valueOf(row.get("_id"))).append("roomId",row.get("threadId")).append("callMode",fallback(meta.get("mode"),"chat"));
        if(user.containsKey("userId"))p.put("userId",user.get("userId"));return p.append("onJoinNavigate","true");}
    private static Object fallback(Object value,String fallback){return value==null||Boolean.FALSE.equals(value)||"".equals(value)||value instanceof Number n&&n.doubleValue()==0?fallback:value;}
    static Document doc(Object v){return v instanceof Document d?d:new Document();}
    private static Object id(String value){return ObjectId.isValid(value)?new ObjectId(value):value;}
    private static FindOneAndUpdateOptions after(){return new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER);}
}
