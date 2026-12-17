package com.vedicmeet.appserver.offer;

import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.MongoDatabaseUtils;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Date;
import java.util.List;

/**
 * A per-user write conflict point shared by Java discount writers, in THEIR Mongo transaction.
 * Not a Redis lease or a billing clock. No automatic retry, startup DDL or legacy-document fields.
 * Provision/review this additive namespace and unified Java ownership before enabling writers.
 */
public final class MongoDiscountWriteFence {
    private MongoDiscountWriteFence() {}

    public static void touch(MongoTemplate mongo, Object actor) {
        var factory = mongo.getMongoDatabaseFactory();
        boolean active = false;
        if (factory != null && TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.hasResource(factory)) {
            try { active = MongoDatabaseUtils.isTransactionActive(factory); }
            catch (ClassCastException invalidResourceBinding) { /* A flag/random bound object is not a Mongo session. */ }
        }
        if (!active) throw new IllegalStateException("DISCOUNT_MUTATION_MONGO_TRANSACTION_REQUIRED");
        final String key;
        if (actor instanceof ObjectId id) key = id.toHexString();
        else if (actor instanceof String text && ObjectId.isValid(text)) key = new ObjectId(text).toHexString();
        else throw new IllegalArgumentException("DISCOUNT_MUTATION_ACTOR_REQUIRED");

        Date now = new Date();
        var filter = new Document("_id", key).append("$or", List.of(
                new Document("version", new Document("$exists", false)),
                new Document("version", new Document("$type", "long").append("$gte", 0L).append("$lt", Long.MAX_VALUE))));
        var result = mongo.getCollection(Collections.JAVA_DISCOUNT_WRITE_FENCES).updateOne(filter,
                new Document("$inc", new Document("version", 1L))
                        .append("$set", new Document("updatedAt", now))
                        .append("$setOnInsert", new Document("createdAt", now)), new UpdateOptions().upsert(true));
        if (result == null || !result.wasAcknowledged()
                || (result.getMatchedCount() != 1 && result.getUpsertedId() == null)) {
            throw new IllegalStateException("DISCOUNT_MUTATION_FENCE_NOT_ACKNOWLEDGED");
        }
    }

    /** consume catches infrastructure/conflict failures into a Map; those must not commit earlier writes. */
    public static void rollbackCaughtFailure() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            // If no Spring interceptor owns the status, throw rather than silently commit an outer TX.
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
    }
}
