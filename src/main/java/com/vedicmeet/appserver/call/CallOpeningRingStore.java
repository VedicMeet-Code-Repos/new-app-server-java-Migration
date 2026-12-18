package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import static com.vedicmeet.appserver.call.CallOpeningEvidence.*;

/** Original pending-cache creation and SOURCE scheduling-point clock intent. No network in TX. */
@Repository
public class CallOpeningRingStore {
    public record Clock(Document intent,Document timer,boolean inherited) {
        public Date dueAt(){return new Date(((Date)(inherited?timer:intent).get("dueAt")).getTime());}
        public Date consultantAt(){return new Date(((Date)intent.get("consultantNotBefore")).getTime());}
        @Override public String toString(){return "OpeningClock[redacted]";}
    }
    private final MongoTemplate mongo;private final CallOpeningAdmissionStore admissions;private final CallIntegrationOutboxService outbox;
    // Node getExotelLegTimeoutSeconds: ring timeout (EXOTEL TIMEOUT_SECONDS, default 30) + 15 s grace.
    @org.springframework.beans.factory.annotation.Value("${vedicmeet.exotel.timeout-seconds:30}") private int exotelRingSeconds = 30;
    public CallOpeningRingStore(MongoTemplate mongo,CallOpeningAdmissionStore admissions,CallIntegrationOutboxService outbox){this.mongo=mongo;this.admissions=admissions;this.outbox=outbox;}

    @Transactional(transactionManager="mongoTransactionManager")
    public boolean pending(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof){
        var state=admissions.fenceCurrent(job,proof);if(state==null)return false;
        if(steps(state.work()).contains("OPEN_PENDING_CREATED"))return true;
        ObjectId id=state.admission().getObjectId("pendingId");
        Document expected=new Document("_id",id).append("owner","java").append("roomId",proof.roomId()).append("attemptId",proof.attemptId())
                .append("userId",proof.userId()).append("consultantId",proof.consultantId()).append("createdAt",proof.startedAt())
                .append("userPayload",CallOpeningPayloads.atAdmission(state.plan().get("userPayload",Document.class),proof))
                .append("consultantPayload",CallOpeningPayloads.atAdmission(state.plan().get("consultantPayload",Document.class),proof));
        Document existing=mongo.getCollection(Collections.CALL_INITIATED).find(new Document("_id",id)).first();
        if(existing==null)mongo.getCollection(Collections.CALL_INITIATED).insertOne(new Document(expected)
                .append("isAcceptedByUser",false).append("isAcceptedByConsultant",false).append("isAcceptedByUserForVOIP",false).append("isAcceptedByConsultantForVOIP",false));
        else if(!expected.entrySet().stream().allMatch(e->Objects.equals(existing.get(e.getKey()),e.getValue())))throw review("CALL_OPEN_PENDING_BINDING_CHANGED");
        outbox.markStep(job,"OPEN_PENDING_CREATED");return true;
    }

    public Clock read(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof){
        var state=admissions.current(job,proof);if(state==null)return null;
        if(doc(state.work().get("work")).get("openingClock") instanceof Document intent)return checked(state,proof,intent);
        Document anchor=doc(doc(state.row().get("session_info")).get("opening"));
        if(anchor.containsKey("clockId")||anchor.containsKey("clockDigest"))throw review("CALL_OPEN_CLOCK_CHECKPOINT_MISSING");
        return null;
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public Clock schedule(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof){
        var state=admissions.fenceCurrent(job,proof);if(state==null)return null;
        Document prior=doc(state.work().get("work"));
        if(prior.get("openingClock") instanceof Document intent)return checked(state,proof,intent);
        Document anchor=doc(doc(state.row().get("session_info")).get("opening"));
        if(anchor.containsKey("clockId")||anchor.containsKey("clockDigest"))throw review("CALL_OPEN_CLOCK_CHECKPOINT_MISSING");
        Document existing=timer(proof.roomId());
        if(existing!=null&&proof.attemptId().equals(existing.get("attemptId"))){
            if(!"exotel".equals(state.plan().get("courier"))||!timerBound(existing,proof)||existing.containsKey("rejoinId"))
                throw review("CALL_OPEN_CLOCK_ALREADY_OWNED");
            if(!List.of("PENDING","RUNNING","ARMING","FAILED_TO_ARM").contains(String.valueOf(existing.get("status"))))
                throw new IllegalStateException("CALL_OPEN_CARRIER_CLOCK_TRANSITION");
            if(!(existing.get("dueAt") instanceof Date))throw review("CALL_OPEN_CARRIER_CLOCK_INVALID");
            return new Clock(new Document("dueAt",existing.get("dueAt")).append("consultantNotBefore",new Date()),existing,true);
        }
        if(existing!=null&&(!"java".equals(existing.get("owner"))||!List.of("COMPLETED","CANCELLED","FAILED","RETIRED").contains(String.valueOf(existing.get("status")))))
            throw review("CALL_OPEN_PREVIOUS_CLOCK_UNRECONCILED");
        Date at=new Date();long seconds="exotel".equals(state.plan().get("courier"))?com.vedicmeet.appserver.telephony.ExotelLegTimeout.seconds(exotelRingSeconds):60;
        Document intent=new Document("policy","opening-clock-v1").append("id","OPEN_CLOCK:"+UUID.randomUUID())
                .append("operationId",proof.operationId()).append("admissionId",proof.admissionId()).append("attemptId",proof.attemptId())
                .append("scheduledAt",at).append("sourceSeconds",seconds).append("dueAt",new Date(Math.addExact(at.getTime(),seconds*1000)))
                .append("consultantNotBefore",new Date(at.getTime()+(Boolean.TRUE.equals(state.plan().get("needLatency"))&&seconds==60?7000:0)));
        long revision=existing==null?1:Math.addExact(revision(existing),1);
        Document reserved=new Document("_id","CALL_MISSED:"+proof.roomId()).append("owner","java").append("type","CALL_MISSED")
                .append("roomId",proof.roomId()).append("userId",proof.userId()).append("consultantId",proof.consultantId()).append("attemptId",proof.attemptId())
                .append("callType","call").append("redisKey","timer:"+proof.roomId()).append("dueAt",intent.get("dueAt")).append("status","ARMING")
                .append("generation",UUID.randomUUID().toString()).append("revision",revision).append("attempts",0)
                .append("openingId",proof.operationId()).append("openingClockId",intent.get("id")).append("createdAt",at).append("updatedAt",at);
        if(existing==null)mongo.getCollection(Collections.JAVA_CALL_TIMERS).insertOne(reserved);
        else if(mongo.getCollection(Collections.JAVA_CALL_TIMERS).replaceOne(version(existing),reserved).getMatchedCount()!=1)throw new IllegalStateException("CALL_OPEN_CLOCK_RESERVATION_LOST");
        Document filter=parent(proof).append("session_info.opening.clockId",new Document("$exists",false));
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter,new Document("$set",new Document("session_info.opening.clockId",intent.get("id"))
                .append("session_info.opening.clockDigest",clockDigest(intent)))).getMatchedCount()!=1)throw review("CALL_OPEN_CLOCK_PARENT_CHANGED");
        outbox.updateWork(job,"openingClock",intent);outbox.updateWork(job,"openingTimer",reference(reserved));
        return new Clock(intent,reserved,false);
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public Clock revise(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof,Clock clock){
        var state=admissions.fenceCurrent(job,proof);if(state==null)return null;
        Clock current=checked(state,proof,clock.intent());if(current.inherited())return current;
        Document changed=mongo.getCollection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(version(current.timer())
                .append("status",new Document("$in",List.of("ARMING","PENDING","FAILED_TO_ARM"))),
                new Document("$inc",new Document("revision",1L)).append("$set",new Document("generation",UUID.randomUUID().toString()).append("status","ARMING").append("updatedAt",new Date()))
                        .append("$unset",new Document("claimToken","").append("nextAttemptAt","")),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(changed==null)throw new IllegalStateException("CALL_OPEN_CLOCK_REVISION_BUSY");
        outbox.updateWork(job,"openingTimer",reference(changed));return new Clock(current.intent(),changed,false);
    }
    public void armed(Clock clock){
        if(!clock.inherited())mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(version(clock.timer()).append("status","ARMING"),
                new Document("$set",new Document("status","PENDING").append("updatedAt",new Date())));
    }
    public Document actor(String role,String id){return mongo.getCollection("user".equals(role)?Collections.USERS:Collections.CONSULTANTS).find(new Document("_id",new ObjectId(id))).first();}
    static List<?> steps(Document work){return work.get("completedSteps") instanceof List<?> list?list:List.of();}
    static long revision(Document timer){if(!(timer.get("revision") instanceof Number n)||n.longValue()<1)throw review("CALL_OPEN_TIMER_REVISION_INVALID");return ((Number)timer.get("revision")).longValue();}
    private Clock checked(CallOpeningAdmissionStore.Current state,CallOpeningAdmissionEvidence proof,Document intent){
        Document anchor=doc(doc(state.row().get("session_info")).get("opening"));long seconds="exotel".equals(state.plan().get("courier"))?com.vedicmeet.appserver.telephony.ExotelLegTimeout.seconds(exotelRingSeconds):60;
        if(!"opening-clock-v1".equals(intent.get("policy"))||!proof.operationId().equals(intent.get("operationId"))
                ||!proof.admissionId().equals(intent.get("admissionId"))||!proof.attemptId().equals(intent.get("attemptId"))
                ||!Objects.equals(intent.get("id"),anchor.get("clockId"))||!clockDigest(intent).equals(anchor.get("clockDigest"))
                ||!(intent.get("scheduledAt") instanceof Date at)||at.getTime()<proof.startedAt().getTime()
                ||!(intent.get("sourceSeconds") instanceof Number n)||n.longValue()!=seconds
                ||!new Date(at.getTime()+seconds*1000).equals(intent.get("dueAt"))
                ||!new Date(at.getTime()+(Boolean.TRUE.equals(state.plan().get("needLatency"))&&seconds==60?7000:0)).equals(intent.get("consultantNotBefore")))
            throw review("CALL_OPEN_CLOCK_RECEIPT_INVALID");
        Document current=timer(proof.roomId()),ref=doc(doc(state.work().get("work")).get("openingTimer"));
        if(current==null||!timerBound(current,proof))throw review("CALL_OPEN_TIMER_BINDING_CHANGED");
        if(!(ref.get("generation") instanceof String)||!(ref.get("revision") instanceof Number refRevision)||refRevision.longValue()<1)
            throw review("CALL_OPEN_TIMER_CHECKPOINT_MISSING");
        boolean same=Objects.equals(ref.get("generation"),current.get("generation"))&&Objects.equals(ref.get("revision"),current.get("revision"));
        if(!same){if(revision(current)<=refRevision.longValue())throw review("CALL_OPEN_TIMER_REVISION_CHANGED");
            return new Clock(intent,current,true);} // callback/accept/terminal owns the newer revision; never restore old deadline
        if(!intent.get("id").equals(current.get("openingClockId"))||!proof.operationId().equals(current.get("openingId"))||!intent.get("dueAt").equals(current.get("dueAt")))
            throw review("CALL_OPEN_TIMER_INTENT_CHANGED");
        return new Clock(intent,current,false);
    }
    private Document timer(String room){return mongo.getCollection(Collections.JAVA_CALL_TIMERS).find(new Document("_id","CALL_MISSED:"+room)).first();}
    private boolean timerBound(Document timer,CallOpeningAdmissionEvidence proof){return "java".equals(timer.get("owner"))&&proof.roomId().equals(timer.get("roomId"))
            &&proof.attemptId().equals(timer.get("attemptId"))&&proof.userId().equals(timer.get("userId"))&&proof.consultantId().equals(timer.get("consultantId"));}
    private Document parent(CallOpeningAdmissionEvidence p){return new Document("_id",new ObjectId(p.roomId())).append("status","initiated")
            .append("session_info.callOwner","java").append("session_info.callAttemptId",p.attemptId()).append("session_info.opening.id",p.operationId());}
    private Document version(Document timer){return new Document("_id",timer.get("_id")).append("owner","java").append("attemptId",timer.get("attemptId"))
            .append("generation",timer.get("generation")).append("revision",timer.get("revision"));}
    private Document reference(Document timer){return new Document("generation",timer.get("generation")).append("revision",timer.get("revision"));}
    static String clockDigest(Document intent){return CallOpeningPayloads.fingerprint("opening","clock",intent.toJson());}
}
