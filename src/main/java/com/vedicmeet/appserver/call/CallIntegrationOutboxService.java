package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Durable, Java-owned replacement for the disabled Node call-completion Bull queue.
 * Claims are atomic, stale RUNNING jobs are recovered, and each business step is recorded so a
 * retry cannot repeat already-finished work during an ordinary provider outage.
 */
@Service
public class CallIntegrationOutboxService {

    public record ClaimedJob(String id, String type, Document payload, int attempts,
                             List<String> completedSteps, Document raw) {}

    private final MongoTemplate mongo;

    public CallIntegrationOutboxService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Idempotently enqueue a Java-owned integration job in the caller's Mongo transaction. */
    public void enqueue(String id, String type, Document payload) {
        Date now = new Date();
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(
                new Document("_id", id),
                new Document("$setOnInsert", new Document("type", type)
                        .append("payload", payload == null ? new Document() : payload)
                        .append("status", com.vedicmeet.appserver.session.BookingResponsePublication.heldCall(type,payload)?"HELD":"PENDING").append("owner", "java")
                        .append("attempts", 0).append("completedSteps", List.of())
                        .append("nextAttemptAt", now).append("createdAt", now)
                        .append("updatedAt", now)),
                new UpdateOptions().upsert(true));
    }

    /** Idempotently schedule a Java-owned job for a future instant. */
    public void enqueueDelayed(String id, String type, Document payload, Date dueAt) {
        if (dueAt == null) throw new IllegalArgumentException("OUTBOX_DUE_AT_REQUIRED");
        Date now = new Date();
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(
                new Document("_id", id),
                new Document("$setOnInsert", new Document("type", type)
                        .append("payload", payload == null ? new Document() : payload)
                        .append("status", "PENDING").append("owner", "java")
                        .append("attempts", 0).append("completedSteps", List.of())
                        .append("nextAttemptAt", dueAt).append("createdAt", now)
                        .append("updatedAt", now)),
                new UpdateOptions().upsert(true));
    }

    public ClaimedJob claimNextDue() {
        Date now = new Date();
        Date stale = Date.from(Instant.now().minusSeconds(5 * 60));
        // List.of rejects null at runtime. Use an explicit OR so legacy records with no owner
        // remain claimable without constructing a null-hostile Java collection.
        Document owner = new Document("$or", List.of(
                new Document("owner", "java"),
                new Document("owner", new Document("$exists", false)),
                new Document("owner", null)));
        Document ready = new Document("$or", List.of(
                new Document("status", new Document("$in", List.of("PENDING", "RETRY")))
                        .append("$or", List.of(
                                new Document("nextAttemptAt", new Document("$lte", now)),
                                new Document("nextAttemptAt", new Document("$exists", false)))),
                new Document("status", "RUNNING").append("$or",List.of(
                        new Document("type",CallJoinDeliveryStore.TYPE).append("claimedAt",new Document("$lte",Date.from(Instant.now().minusSeconds(30)))),
                        new Document("type",new Document("$ne",CallJoinDeliveryStore.TYPE)).append("claimedAt",new Document("$lte",stale))))));
        Document claimed = mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)
                .findOneAndUpdate(new Document("$and", List.of(owner, ready)),
                        new Document("$set", new Document("status", "RUNNING")
                                .append("owner", "java")
                                .append("claimToken", UUID.randomUUID().toString())
                                .append("claimedAt", now).append("updatedAt", now))
                                .append("$inc", new Document("attempts", 1)),
                        new FindOneAndUpdateOptions().sort(new Document("nextAttemptAt", 1)
                                        .append("createdAt", 1))
                                .returnDocument(ReturnDocument.AFTER));
        return claimed == null ? null : toJob(claimed);
    }

    public boolean stepCompleted(ClaimedJob job, String step) {
        return job.completedSteps() != null && job.completedSteps().contains(step);
    }

    /** Foreground booking response may claim only its own original, unsent intake work. */
    public ClaimedJob claimBookingForm(String room,Document payload,Date createdAt){
        if(room==null||!org.bson.types.ObjectId.isValid(room)||payload==null||!room.equals(payload.get("waitlistId"))
                ||!Integer.valueOf(1).equals(payload.get("deliveryVersion"))||createdAt==null||createdAt.getTime()<=0
                ||createdAt.getTime()>System.currentTimeMillis()+1000)throw new IllegalArgumentException("BOOKING_RESPONSE_CLAIM_INVALID");
        Date now=new Date();
        Document filter=new Document("_id","BOOKING_CHAT_FORM:"+room).append("owner","java").append("type","BOOKING_CHAT_FORM")
                .append("payload",payload).append("createdAt",createdAt).append("status",new Document("$in",List.of("PENDING","RETRY")))
                .append("work.bookingChat",new Document("$exists",false)).append("$or",List.of(
                        new Document("nextAttemptAt",new Document("$lte",now)),new Document("nextAttemptAt",new Document("$exists",false))));
        Document claimed=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).findOneAndUpdate(filter,
                new Document("$set",new Document("status","RUNNING").append("claimToken",UUID.randomUUID().toString())
                        .append("claimedAt",now).append("updatedAt",now)).append("$inc",new Document("attempts",1)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        return claimed==null?null:toJob(claimed);
    }

    /** Unknown append outcomes are retained, never made into a new foreground send. */
    public void retainBookingFormReview(ClaimedJob job){
        if(job==null||!"BOOKING_CHAT_FORM".equals(job.type()))throw new IllegalArgumentException("BOOKING_CHAT_JOB_REQUIRED");
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job).append("type","BOOKING_CHAT_FORM"),
                new Document("$set",new Document("status","FAILED").append("lastError","BOOKING_CHAT_REVIEW_REQUIRED")
                        .append("updatedAt",new Date()))).getMatchedCount()!=1)throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }

    public void markStep(String jobId, String step) {
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(
                new Document("_id", jobId).append("status", "RUNNING"),
                new Document("$addToSet", new Document("completedSteps", step))
                        .append("$set", new Document("updatedAt", new Date())));
    }

    /** Fenced variants for terminal work: a stale worker cannot checkpoint a newer lease. */
    public void requireClaim(ClaimedJob job){
        currentClaim(job);
    }
    public Document currentClaim(ClaimedJob job){
        Document current=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(claimFilter(job)).first();
        if(current==null)throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
        return current;
    }
    /** Write-fence when a business transaction must not race an outbox lease takeover. */
    public void fenceClaim(ClaimedJob job){
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job),
                new Document("$inc",new Document("executionVersion",1L)).append("$set",new Document("updatedAt",new Date()))).getMatchedCount()!=1)
            throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }
    public void markStep(ClaimedJob job,String step){
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job),
                new Document("$addToSet",new Document("completedSteps",step)).append("$set",new Document("updatedAt",new Date()))).getMatchedCount()!=1)
            throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }
    public void updateWork(ClaimedJob job,String field,Object value){
        if(!field.matches("[A-Za-z][A-Za-z0-9_]{0,63}"))throw new IllegalArgumentException("INVALID_CALL_OUTBOX_WORK_FIELD");
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job),
                new Document("$set",new Document("work."+field,value).append("updatedAt",new Date()))).getMatchedCount()!=1)
            throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }
    public void markCompleted(ClaimedJob job){
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job),
                new Document("$set",new Document("status","COMPLETED").append("completedAt",new Date()).append("updatedAt",new Date()))).getMatchedCount()!=1)
            throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }
    /** Pausing form delivery must not discard committed work or exhaust its retry budget. */
    public void deferBookingForm(ClaimedJob job){
        if(!"BOOKING_CHAT_FORM".equals(job.type()))throw new IllegalArgumentException("BOOKING_CHAT_JOB_REQUIRED");
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job),new Document("$set",
                new Document("status","PENDING").append("nextAttemptAt",Date.from(Instant.now().plusSeconds(30))).append("updatedAt",new Date()))
                .append("$inc",new Document("attempts",-1)).append("$unset",new Document("claimToken",""))).getMatchedCount()!=1)throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }
    public void deferBookingIntake(ClaimedJob job,Date due){
        long now=System.currentTimeMillis();
        if(due==null||due.getTime()>now+30_000)throw new IllegalArgumentException("BOOKING_INTAKE_DEFER_INVALID");
        Date next=new Date(Math.max(due.getTime(),now+250));
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job),
                new Document("$set",new Document("status","PENDING").append("nextAttemptAt",next).append("updatedAt",new Date()))
                        .append("$inc",new Document("attempts",-1)).append("$unset",new Document("claimToken",""))).getMatchedCount()!=1)throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }
    public void deferOpening(ClaimedJob job,Date due){
        if(!CallOpeningPreparationStore.TYPE.equals(job.type())||due==null)throw new IllegalArgumentException("OPENING_DEFER_REQUIRED");
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job),new Document("$set",
                new Document("status","PENDING").append("nextAttemptAt",due).append("updatedAt",new Date()))
                .append("$inc",new Document("attempts",-1)).append("$unset",new Document("claimToken",""))).getMatchedCount()!=1)
            throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }
    /** An expected rejoin wait is not a failed attempt; retain claim fencing and error budget. */
    public void deferRejoin(ClaimedJob job){
        if(!"CALL_SESSION_REJOIN".equals(job.type()))throw new IllegalArgumentException("REJOIN_JOB_REQUIRED");
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(claimFilter(job),
                new Document("$set",new Document("status","PENDING").append("nextAttemptAt",Date.from(Instant.now().plusSeconds(2))).append("updatedAt",new Date()))
                        .append("$inc",new Document("attempts",-1)).append("$unset",new Document("claimToken",""))).getMatchedCount()!=1)
            throw new IllegalStateException("CALL_OUTBOX_CLAIM_LOST");
    }
    private Document claimFilter(ClaimedJob job){
        String token=job.raw()==null?null:job.raw().getString("claimToken");
        if(token==null || token.isBlank())throw new IllegalStateException("CALL_OUTBOX_CLAIM_EVIDENCE_MISSING");
        return new Document("_id",job.id()).append("owner","java").append("status","RUNNING").append("claimToken",token);
    }

    public void updateWork(String jobId, String field, Object value) {
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(
                new Document("_id", jobId).append("status", "RUNNING"),
                new Document("$set", new Document("work." + field, value)
                        .append("updatedAt", new Date())));
    }

    public void markCompleted(String jobId) {
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(
                new Document("_id", jobId).append("status", "RUNNING"),
                new Document("$set", new Document("status", "COMPLETED")
                        .append("completedAt", new Date()).append("updatedAt", new Date())));
    }

    public void retryOrFail(ClaimedJob job, RuntimeException failure, int maxAttempts) {
        boolean retry = job.attempts() < maxAttempts;
        long delay = Math.min(300, 1L << Math.min(job.attempts(), 8));
        Document set = new Document("status", retry ? "RETRY" : "FAILED")
                .append("lastError", safeMessage(failure)).append("updatedAt", new Date());
        if (retry) set.append("nextAttemptAt", Date.from(Instant.now().plusSeconds(delay)));
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(
                job.raw()!=null && job.raw().get("claimToken")!=null?claimFilter(job):new Document("_id", job.id()).append("status", "RUNNING"),
                new Document("$set", set));
    }

    @SuppressWarnings("unchecked")
    private ClaimedJob toJob(Document value) {
        Object steps = value.get("completedSteps");
        List<String> completed = steps instanceof List<?> list
                ? list.stream().map(String::valueOf).toList() : List.of();
        return new ClaimedJob(value.getString("_id"), value.getString("type"),
                value.get("payload") instanceof Document d ? d : new Document(),
                number(value.get("attempts")), completed, value);
    }

    private int number(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private String safeMessage(Throwable error) {
        String message = error == null ? "unknown" : error.getMessage();
        if (message == null) message = error.getClass().getSimpleName();
        return message.length() > 500 ? message.substring(0, 500) : message;
    }
}
