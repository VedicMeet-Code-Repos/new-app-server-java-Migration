package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Parent claim and private recovery plan in one transaction. The entry creates ready work;
 * diagnostic staged preparation remains HELD and cannot be promoted by a replay.
 */
@Repository
public class CallOpeningPreparationStore {
    public static final String POLICY = "call-opening-preparation-v3";
    public static final String TYPE = "CALL_OPEN_RECOVERY";
    private static final String FENCE = "CALL_OPEN_PREPARATION_FENCE";

    public record Request(String roomId, String userId, String consultantId, String callBy,
                          String mode, String courier, boolean needLatency) {
        public Request {
            roomId = canonical(roomId); userId = canonical(userId); consultantId = canonical(consultantId);
            if (userId.equals(consultantId) || !List.of("user","cons","system").contains(String.valueOf(callBy))
                    || !List.of("chat","audio","video","session").contains(String.valueOf(mode))
                    || !List.of("app","exotel").contains(String.valueOf(courier))
                    || "exotel".equals(courier) && !"audio".equals(mode))
                throw new ReviewRequired("CALL_OPEN_REQUEST_INVALID");
        }
        @Override public String toString() { return "CallOpeningRequest[redacted]"; }
    }
    public static final class ReviewRequired extends IllegalStateException {
        public ReviewRequired(String code) { super(code); }
    }

    private final MongoTemplate mongo;
    private WaitlistEntryTrackingService waitlistTracking;

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    public CallOpeningPreparationStore(MongoTemplate mongo) { this.mongo = mongo; }

    @Transactional(transactionManager = "mongoTransactionManager")
    public Document prepare(Request request) {
        return prepareInternal(request,false);
    }
    @Transactional(transactionManager = "mongoTransactionManager")
    public Document prepareReady(Request request) {
        return prepareInternal(request,true);
    }
    private Document prepareInternal(Request request,boolean ready) {
        Document row = find(Collections.WAITLISTS, request.roomId());
        if (row == null || !request.userId().equals(row.get("user_id")) || !request.consultantId().equals(row.get("consultant_id")))
            throw new ReviewRequired("CALL_OPEN_WAITLIST_BINDING_INVALID");
        Document info = doc(row.get("session_info"));
        com.vedicmeet.appserver.session.BookingIntakeOrder.require(mongo,row,request.roomId(),request.userId(),request.consultantId(),true);
        CallOpeningModes.require(request,row);
        if ("initiated".equals(row.get("status"))) return original(request,row,ready?"READY":"HELD");
        if (!List.of("waiting","missed").contains(String.valueOf(row.get("status")))
                || info.get("callOwner") != null && !"java".equals(info.get("callOwner"))
                || Boolean.TRUE.equals(info.get("terminalEffectsPending")) || Boolean.TRUE.equals(info.get("completionEffectsPending"))
                || info.containsKey("scheduledRejoin"))
            throw new ReviewRequired("CALL_OPEN_NOT_PREPARABLE");
        if (info.get("opening") instanceof Document priorAnchor) {
            Document priorWork=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",priorAnchor.get("id"))).first();
            Document prior=CallOpeningEvidence.verify(row,priorWork);
            if (!(prior.get("needLatency") instanceof Boolean latency))
                throw new ReviewRequired("CALL_OPEN_PRIOR_WORK_UNRECONCILED");
            original(new Request(request.roomId(),request.userId(),request.consultantId(),prior.getString("callBy"),
                    prior.getString("mode"),prior.getString("courier"),latency),row,"COMPLETED");
        }

        // Writes serialize competing transactions without modifying public user/consultant data.
        // Snapshot reads before these writes cannot bypass Mongo's write-conflict protection.
        fence("user", request.userId());
        fence("consultant", request.consultantId());
        Document busy = new Document("$or",List.of(
                new Document("user_id",request.userId()).append("status",new Document("$in",List.of("progress","initiated"))),
                new Document("consultant_id",request.consultantId()).append("status",new Document("$in",List.of("progress","initiated")))))
                .append("_id",new Document("$ne",new ObjectId(request.roomId())));
        if (mongo.getCollection(Collections.WAITLISTS).find(busy).first() != null)
            throw new ReviewRequired("CALL_OPEN_PARTY_BUSY");

        Document user = find(Collections.USERS,request.userId()), consultant = find(Collections.CONSULTANTS,request.consultantId());
        if (user == null || !Boolean.FALSE.equals(user.get("isDeleted")) || consultant == null)
            throw new ReviewRequired("CALL_OPEN_PARTY_MISSING");
        boolean pstn = "exotel".equals(request.courier());
        if (pstn && (ExotelConsultationDialService.phone(user) == null || ExotelConsultationDialService.phone(consultant) == null))
            throw new ReviewRequired("CALL_OPEN_PHONE_INVALID");
        if (!(row.get("requested_time") instanceof Number duration) || !Double.isFinite(duration.doubleValue()) || duration.doubleValue() <= 0)
            throw new ReviewRequired("CALL_OPEN_DURATION_INVALID");
        Date prepared = new Date();
        String attempt = UUID.randomUUID().toString(), operation = TYPE + ":" + request.roomId() + ":" + attempt;
        Document receipt = binding(request,operation,attempt).append("callBy",request.callBy()).append("mode",request.mode())
                .append("courier",request.courier()).append("needLatency",request.needLatency()).append("preparedAt",prepared)
                .append("parentSnapshot",CallOpeningEvidence.snapshot(row))
                .append("userPayload",CallOpeningPayloads.user(request.roomId(),request.callBy(),request.mode(),pstn,consultant,prepared.getTime()))
                .append("consultantPayload",CallOpeningPayloads.consultant(request.roomId(),request.callBy(),request.mode(),pstn,user,prepared.getTime()))
                .append("userAudience",CallOpeningPayloads.audience(user,"user"))
                .append("consultantAudience",CallOpeningPayloads.audience(consultant,"cons"));
        if(info.get("terminalIntentId") instanceof String terminalId && info.get("callAttemptId") instanceof String oldAttempt){
            Document terminal=mongo.getCollection(Collections.JAVA_CALL_TERMINALS).find(new Document("_id",terminalId)).first();
            if(terminal!=null && "java".equals(terminal.get("owner")) && "COMMITTED".equals(terminal.get("state"))
                    && Boolean.TRUE.equals(terminal.get("effectsCompleted")) && "MISS".equals(terminal.get("kind"))
                    && request.roomId().equals(terminal.get("roomId")) && request.userId().equals(terminal.get("userId"))
                    && request.consultantId().equals(terminal.get("consultantId")) && oldAttempt.equals(terminal.get("attemptId"))
                    && "missed".equals(doc(terminal.get("result")).get("status")))
                receipt.put("predecessor",new Document("attemptId",oldAttempt).append("terminalId",terminalId));
        }

        Document filter = CallOpeningModes.fence(new Document("_id",new ObjectId(request.roomId())).append("status",row.get("status"))
                .append("user_id",request.userId()).append("consultant_id",request.consultantId())
                .append("session_info.callOwner",info.get("callOwner"))
                .append("session_info.callAttemptId",info.get("callAttemptId"))
                .append("session_info.terminalEffectsPending",new Document("$ne",true))
                .append("session_info.completionEffectsPending",new Document("$ne",true))
                .append("session_info.scheduledRejoin",new Document("$exists",false)),row);
        Document update = new Document("$set",new Document("status","initiated").append("session_info.callOwner","java")
                        .append("session_info.callAttemptId",attempt).append("session_info.opening",CallOpeningEvidence.anchor(receipt)))
                        .append("$push",new Document("logs",new Document("callBy",request.callBy()).append("callStatus","initiated").append("timestamp",prepared.getTime())));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document claimed = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter, update,
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (claimed == null) throw new ReviewRequired("CALL_OPEN_CLAIM_LOST");
        if (waitlistTracking != null) waitlistTracking.updated(previous, update);

        // Staged preparation stays HELD. The replacement entry alone creates fresh ready work.
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).insertOne(new Document("_id",operation).append("type",TYPE)
                .append("owner","java").append("status",ready?"PENDING":"HELD").append("attempts",0).append("completedSteps",List.of())
                .append("nextAttemptAt",prepared)
                .append("payload",binding(request,operation,attempt).append("planDigest",CallOpeningEvidence.digest(receipt))).append("plan",receipt)
                .append("createdAt",prepared).append("updatedAt",prepared));
        return new Document(receipt);
    }

    private Document original(Request request, Document row) {
        return original(request,row,"HELD");
    }
    private Document original(Request request, Document row, String expectedWorkStatus) {
        Document info=doc(row.get("session_info")),anchor=doc(info.get("opening"));
        Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",anchor.get("id"))).first();
        Document receipt=CallOpeningEvidence.verify(row,work);
        if(Boolean.TRUE.equals(info.get("terminalEffectsPending")) || Boolean.TRUE.equals(info.get("completionEffectsPending"))
                || info.containsKey("scheduledRejoin") || !("READY".equals(expectedWorkStatus)?List.of("PENDING","RETRY","RUNNING","COMPLETED").contains(String.valueOf(work.get("status"))):expectedWorkStatus.equals(work.get("status")))
                || !request.callBy().equals(receipt.get("callBy")) || !request.mode().equals(receipt.get("mode"))
                || !request.courier().equals(receipt.get("courier")) || !Objects.equals(request.needLatency(),receipt.get("needLatency"))
                || !"COMPLETED".equals(expectedWorkStatus) && !receipt.get("parentSnapshot").equals(CallOpeningEvidence.snapshot(row)))
            throw new ReviewRequired("CALL_OPEN_ORIGINAL_WORK_INVALID");
        return new Document(receipt);
    }
    private void fence(String role, String party) {
        Document record = mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).findOneAndUpdate(
                new Document("_id",FENCE + ":" + role + ":" + party).append("type",FENCE).append("owner","java").append("status","FENCE"),
                new Document("$inc",new Document("revision",1L)).append("$set",new Document("updatedAt",new Date()))
                        .append("$setOnInsert",new Document("createdAt",new Date())),
                new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
        if (record == null) throw new ReviewRequired("CALL_OPEN_FENCE_FAILED");
    }
    private static Document binding(Request r, String operation, String attempt) {
        return new Document("id",operation).append("policy",POLICY).append("roomId",r.roomId())
                .append("userId",r.userId()).append("consultantId",r.consultantId()).append("attemptId",attempt);
    }
    private Document find(String collection, String id) { return mongo.getCollection(collection).find(new Document("_id",new ObjectId(id))).first(); }
    private static String canonical(String value) {
        if (value == null || !ObjectId.isValid(value)) throw new ReviewRequired("CALL_OPEN_ID_INVALID");
        return new ObjectId(value).toHexString();
    }
    private static Document doc(Object value) { return value instanceof Document d ? d : new Document(); }
}
