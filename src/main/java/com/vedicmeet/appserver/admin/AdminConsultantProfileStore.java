package com.vedicmeet.appserver.admin;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.auth.repository.AuthRepository;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;
import java.util.Map;

/** Account + wallet + boost/referral are one Mongo transaction; no S3 calls inside it. */
@Repository
public class AdminConsultantProfileStore {
    private final MongoTemplate mongo;
    private final AuthRepository identities;
    public AdminConsultantProfileStore(MongoTemplate mongo, AuthRepository identities) { this.mongo = mongo; this.identities = identities; }

    public Document existing(String id) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("CONSULTANT_ID_REQUIRED");
        if (!ObjectId.isValid(id)) throw new IllegalArgumentException("CONSULTANT_NOT_EXIST");
        Document record = mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id", new ObjectId(id))).first();
        if (record == null) throw new IllegalArgumentException("CONSULTANT_NOT_EXIST");
        return record;
    }
    public void preflight(Map<String, Object> input, ObjectId except, boolean create) {
        if (create && AdminConsultantProfileMapper.truthy(input.get("referCode")) && identities.findConsultantByReferCode(input.get("referCode").toString()) == null) throw new IllegalArgumentException("REFER_NOT_VALID");
        duplicate("details.phone", input.get("mobile"), except, "MOBILE_NUMBER_EXIST");
        duplicate("details.email", input.get("email"), except, "EMAIL_EXIST");
        duplicate(create ? "accountName" : "userName", input.get("userName"), except, "USER_NAME_EXIST");
    }
    private void duplicate(String field, Object value, ObjectId except, String message) {
        if (!AdminConsultantProfileMapper.truthy(value)) return;
        Document filter = new Document(field, value).append("isDeleted", false);
        if (except != null) filter.put("_id", new Document("$ne", except));
        if (mongo.getCollection(Collections.CONSULTANTS).find(filter).first() != null) throw new IllegalArgumentException(message);
    }
    private void fence() {
        mongo.getCollection(Collections.JAVA_CONSULTANT_PROFILE_CLAIMS).updateOne(new Document("_id", "admin-profile-writes"),
                new Document("$inc", new Document("version", 1)).append("$set", new Document("updatedAt", new Date())), new UpdateOptions().upsert(true));
    }
    @Transactional(transactionManager = "mongoTransactionManager")
    public Document create(Map<String, Object> input, String image, Date now) {
        AdminConsultantProfileValidator.validate(input, true);
        fence(); preflight(input, null, true);
        Document consultant = AdminConsultantProfileMapper.create(input, identities.nextConsultantId(), identities.generateReferCode(4), image, now);
        consultant.put("_id", new ObjectId()); consultant.put("__v", 0);
        mongo.getCollection(Collections.CONSULTANTS).insertOne(consultant);
        ObjectId id = consultant.getObjectId("_id");
        if (AdminConsultantProfileMapper.truthy(input.get("referCode"))) {
            Document referrer = identities.findConsultantByReferCode(input.get("referCode").toString());
            if (referrer == null) throw new IllegalArgumentException("REFER_NOT_VALID");
            identities.createConsultantReferral(referrer.getObjectId("_id"), id, input.get("referCode").toString());
        }
        identities.createWalletForConsultant(id); identities.createConsultantBoost(id);
        return consultant;
    }
    @Transactional(transactionManager = "mongoTransactionManager")
    public Document update(Map<String, Object> input, String image, String profileImage) {
        AdminConsultantProfileValidator.validate(input, false);
        fence();
        Document before = existing(String.valueOf(input.getOrDefault("consultantId", "")));
        preflight(input, before.getObjectId("_id"), false);
        Document mapped = AdminConsultantProfileMapper.update(input, before, image, profileImage);
        Document updated = mongo.getCollection(Collections.CONSULTANTS).findOneAndUpdate(new Document("_id", before.get("_id")),
                new Document("$set", AdminConsultantProfileMapper.partialSet(mapped, before)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if (updated == null) throw new IllegalArgumentException("CONSULTANT_NOT_EXIST");
        return updated;
    }
    public void reconcileMedia(List<String> newKeys, String action) {
        if (newKeys.isEmpty()) return;
        // Never delete on an ambiguous Mongo commit: the committed account might reference them.
        mongo.getCollection(Collections.JAVA_MEDIA_RECONCILIATION).insertOne(new Document("_id", new ObjectId())
                .append("newKeys", newKeys).append("action", action).append("status", "REVIEW_REQUIRED")
                .append("reason", "DATABASE_OR_UPLOAD_OUTCOME_REQUIRES_REFERENCE_CHECK").append("createdAt", new Date()));
    }
}
