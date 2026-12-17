package com.vedicmeet.appserver.consultant;

import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

/** Native collection writes participate in MongoTransactionManager's bound ClientSession. */
@Repository
public class ConsultantDirectCallStore {
    private final MongoTemplate mongo;
    public ConsultantDirectCallStore(MongoTemplate mongo) { this.mongo = mongo; }

    public Document waitlist(String waitlistId, String consultantId) {
        if (!ObjectId.isValid(waitlistId)) throw new IllegalArgumentException("Invalid waitlistId");
        return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", new ObjectId(waitlistId))
                .append("consultant_id", consultantId)).first();
    }
    public Document user(Object id) {
        return mongo.getCollection(Collections.USERS).find(new Document("_id", MongoIds.id(id))).first();
    }
    public Document settings() {
        return mongo.getCollection(Collections.MASTERS).find().projection(new Document("consultantDailyCallProps", 1)).first();
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public Document reserve(ObjectId consultantId, ObjectId userId, ObjectId waitlistId, String dayKey,
                            double dailyMax, double perUserMax, Date now) {
        // One shared write per consultant/day prevents two Java transactions from passing the
        // same count/recent-call checks with write skew. A write conflict aborts BEFORE any dial.
        mongo.getCollection(Collections.JAVA_DIRECT_CALL_CLAIMS).updateOne(
                new Document("_id", consultantId + ":" + dayKey),
                new Document("$inc", new Document("version", 1)).append("$set", new Document("updatedAt", now)),
                new UpdateOptions().upsert(true));
        Document completed = new Document("consultantId", consultantId).append("dayKey", dayKey).append("status", "completed");
        if (mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).countDocuments(completed) >= dailyMax) {
            throw new IllegalArgumentException("You have reached the daily maximum limit of " + numeric(dailyMax) + " calls.");
        }
        if (mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).countDocuments(
                new Document(completed).append("userId", userId)) >= perUserMax) {
            throw new IllegalArgumentException("You have already completed the maximum limit of " + numeric(perUserMax)
                    + " call(s) with this user today.");
        }
        Document recent = mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).find(
                new Document("consultantId", consultantId).append("userId", userId).append("dayKey", dayKey)
                        .append("status", "initiated").append("createdAt", new Document("$gte", new Date(now.getTime() - 180000)))).first();
        if (recent != null) throw new IllegalArgumentException("A call to this user is already in progress. Please wait.");
        Document record = new Document("_id", new ObjectId()).append("consultantId", consultantId)
                .append("userId", userId).append("waitlistId", waitlistId).append("dayKey", dayKey)
                .append("status", "initiated").append("callSid", null).append("duration", 0)
                .append("recordingUrl", null).append("metadata", new Document()).append("owner", "java")
                .append("createdAt", now).append("updatedAt", now).append("__v", 0);
        mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).insertOne(record);
        return record;
    }

    public void attachSid(ObjectId callId, String sid) {
        mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).updateOne(
                new Document("_id", callId).append("owner", "java")
                        .append("$or", java.util.List.of(new Document("callSid", null), new Document("callSid", sid))),
                new Document("$set", new Document("callSid", sid).append("updatedAt", new Date())));
    }
    public void submissionFailure(ObjectId callId, boolean unknown) {
        Document fields = new Document("metadata.submissionOutcome", unknown ? "UNKNOWN" : "REJECTED")
                .append("metadata.error", unknown ? "EXOTEL_OUTCOME_UNKNOWN" : "EXOTEL_SUBMISSION_REJECTED")
                .append("updatedAt", new Date());
        if (!unknown) fields.append("status", "failed");
        mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).updateOne(new Document("_id", callId)
                .append("owner", "java").append("status", "initiated"), new Document("$set", fields));
    }
    private static String numeric(double value) { return value == (long) value ? Long.toString((long) value) : Double.toString(value); }
}
