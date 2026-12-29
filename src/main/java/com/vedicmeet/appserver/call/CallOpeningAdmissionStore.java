package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.UUID;
import static com.vedicmeet.appserver.call.CallOpeningEvidence.*;

/** Pins original admission before any Redis/provider effect. Delivery wiring is still gated. */
@Repository
public class CallOpeningAdmissionStore {
    private static final String POLICY="opening-admission-v1";
    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    public CallOpeningAdmissionStore(MongoTemplate mongo,CallIntegrationOutboxService outbox){this.mongo=mongo;this.outbox=outbox;}

    public record Current(Document plan,Document row,Document work,Document admission) {
        @Override public String toString(){return "OpeningCurrent[redacted]";}
    }
    /** Read-only current authority check; it never reconstructs a missing admission. */
    public Current current(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof) {
        Document work=outbox.currentClaim(job),plan=privatePlan(work);
        if(!job.id().equals(work.get("_id"))||!CallOpeningPreparationStore.TYPE.equals(job.type()))throw review("CALL_OPEN_WORK_ID_INVALID");
        Document row=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(plan.getString("roomId")))).first();
        if(superseded(row,plan))return null;
        verify(row,work);
        if(!snapshot(row).equals(plan.get("parentSnapshot")))throw review("CALL_OPEN_PARENT_CHANGED");
        Document admission=doc(doc(work.get("work")).get("openingAdmission"));
        if(!original(plan,doc(doc(row.get("session_info")).get("opening")),admission).equals(proof))throw review("CALL_OPEN_ADMISSION_CHANGED");
        return new Current(plan,row,work,admission);
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public Current fenceCurrent(CallIntegrationOutboxService.ClaimedJob job,CallOpeningAdmissionEvidence proof) {
        outbox.fenceClaim(job);Current state=current(job,proof);if(state==null)return null;
        Document anchor=doc(doc(state.row().get("session_info")).get("opening"));
        Document filter=CallOpeningModes.fence(new Document("_id",new ObjectId(proof.roomId())).append("status","initiated")
                .append("user_id",proof.userId()).append("consultant_id",proof.consultantId())
                .append("session_info.callOwner","java").append("session_info.callAttemptId",proof.attemptId())
                .append("session_info.opening.id",proof.operationId()).append("session_info.opening.planDigest",proof.planDigest())
                .append("session_info.opening.admissionId",proof.admissionId()).append("session_info.opening.admissionDigest",anchor.get("admissionDigest"))
                .append("session_info.terminalEffectsPending",new Document("$ne",true)).append("session_info.scheduledRejoin",new Document("$exists",false)),state.row());
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter,new Document("$inc",new Document("session_info.opening.executionRevision",1L))).getMatchedCount()!=1)
            throw review("CALL_OPEN_EXECUTION_AUTHORITY_CHANGED");
        return state;
    }

    @Transactional(transactionManager="mongoTransactionManager")
    public CallOpeningAdmissionEvidence begin(CallIntegrationOutboxService.ClaimedJob job) {
        outbox.fenceClaim(job);
        Document work=outbox.currentClaim(job);
        if(!CallOpeningPreparationStore.TYPE.equals(job.type())||!job.id().equals(work.get("_id")))
            throw review("CALL_OPEN_WORK_ID_INVALID");
        Document unverified=privatePlan(work);String room=text(unverified.get("roomId"));
        if(room==null||!ObjectId.isValid(room))throw review("CALL_OPEN_PRIVATE_PLAN_INVALID");
        Document row=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(room))).first();
        if(superseded(row,unverified))return null;
        com.vedicmeet.appserver.session.BookingIntakeOrder.require(mongo,row,room,unverified.getString("userId"),unverified.getString("consultantId"),true);
        Document plan=verify(row,work),info=doc(row.get("session_info")),anchor=doc(info.get("opening"));
        if(!snapshot(row).equals(plan.get("parentSnapshot")))throw review("CALL_OPEN_PARENT_CHANGED");
        Document checkpoints=doc(work.get("work"));
        if(checkpoints.get("openingAdmission") instanceof Document prior)return original(plan,anchor,prior);
        if(anchor.containsKey("admissionId")||anchor.containsKey("admissionDigest"))
            throw review("CALL_OPEN_ADMISSION_CHECKPOINT_MISSING");
        Date started=new Date();String admissionId="OPEN_ADMISSION:"+UUID.randomUUID();
        Document admission=new Document("policy",POLICY).append("id",admissionId).append("operationId",plan.get("id"))
                .append("attemptId",plan.get("attemptId")).append("planDigest",digest(plan))
                .append("startedAt",started).append("pendingId",new ObjectId());
        Document filter=CallOpeningModes.fence(new Document("_id",new ObjectId(room)).append("status","initiated")
                .append("user_id",plan.get("userId")).append("consultant_id",plan.get("consultantId"))
                .append("session_info.callOwner","java").append("session_info.callAttemptId",plan.get("attemptId"))
                .append("session_info.opening.id",plan.get("id")).append("session_info.opening.planDigest",digest(plan))
                .append("session_info.opening.admissionId",new Document("$exists",false))
                .append("session_info.opening.admissionDigest",new Document("$exists",false))
                .append("session_info.scheduledRejoin",new Document("$exists",false))
                .append("session_info.terminalEffectsPending",new Document("$ne",true))
                .append("session_info.completionEffectsPending",new Document("$ne",true)),row);
        String signature=admissionDigest(admission);
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(filter,new Document("$set",
                new Document("session_info.opening.admissionId",admissionId).append("session_info.opening.admissionDigest",signature))).getMatchedCount()!=1)
            throw review("CALL_OPEN_ADMISSION_CLAIM_LOST");
        outbox.updateWork(job,"openingAdmission",admission);
        Document bound=new Document(anchor).append("admissionId",admissionId).append("admissionDigest",signature);
        return original(plan,bound,admission);
    }

    private CallOpeningAdmissionEvidence original(Document plan,Document anchor,Document admission) {
        if(!POLICY.equals(admission.get("policy"))||!plan.get("id").equals(admission.get("operationId"))
                ||!plan.get("attemptId").equals(admission.get("attemptId"))||!digest(plan).equals(admission.get("planDigest"))
                ||!(admission.get("pendingId") instanceof ObjectId)||!(admission.get("id") instanceof String admissionId)
                ||!admissionId.equals(anchor.get("admissionId"))
                ||!admissionDigest(admission).equals(anchor.get("admissionDigest"))
                ||!(admission.get("startedAt") instanceof Date at)||at.getTime()<=0||at.getTime()>System.currentTimeMillis()+1000)
            throw review("CALL_OPEN_ADMISSION_CHECKPOINT_INVALID");
        return new CallOpeningAdmissionEvidence(plan.getString("id"),admission.getString("id"),plan.getString("roomId"),
                plan.getString("userId"),plan.getString("consultantId"),plan.getString("attemptId"),digest(plan),at,
                plan.getString("callBy"));
    }
    static String admissionDigest(Document value){return CallOpeningPayloads.fingerprint("opening","admission",value.toJson());}
}
