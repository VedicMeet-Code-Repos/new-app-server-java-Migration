package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

/** Atomically applies the special post-call coin return and its ledger row exactly once. */
@Service
public class CallPostCallMoneyService {

    static final String STEP = "special-session-reward";
    private final MongoTemplate mongo;
    private final CallPostCallStore store;

    public CallPostCallMoneyService(MongoTemplate mongo,CallPostCallStore store) {
        this.mongo = mongo;
        this.store = store;
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public double apply(CallIntegrationOutboxService.ClaimedJob job) {
        var claim=store.claimReward(job);
        Document payload=claim.payload();double reward=claim.reward();
        if (claim.apply()) {
            Object userId = id(payload.get("userId"));
            if(mongo.getCollection(Collections.USERS).updateOne(new Document("_id", userId),
                    new Document("$inc", new Document("wallet", reward))).getMatchedCount()!=1)
                throw new PostCallEvidence.ReviewRequired("POST_CALL_REWARD_USER_MISSING");
            Date now = new Date();
            mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(
                    new Document("userId", userId).append("userType", "user")
                            .append("transactionFor", "wallet_add").append("coins", reward)
                            .append("transactionType", 0).append("isConsTransfer", false)
                            .append("meta", new Document("sessionId", payload.get("waitlistId"))
                                    .append("callDuration", number(payload.get("callDurationSeconds")) / 60.0))
                            .append("createdAt", now).append("updatedAt", now));
        }
        return reward;
    }

    static double reward(Document payload) {
        double seconds = number(payload.get("callDurationSeconds"));
        if(!Double.isFinite(seconds)||seconds<0)throw new PostCallEvidence.ReviewRequired("POST_CALL_REWARD_DURATION_INVALID");
        // Pinned 735a12d atCallEndSendNotificationAndSendCoins ignores bookType/sessionType.
        return Math.floor(seconds/60.0);
    }

    private static Object id(Object value) {
        if (value instanceof ObjectId) return value;
        String text = text(value);
        return ObjectId.isValid(text) ? new ObjectId(text) : value;
    }

    private static double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        try { return value == null ? 0 : Double.parseDouble(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
