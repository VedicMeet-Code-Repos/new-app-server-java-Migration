package com.vedicmeet.appserver.notification;

import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/** {@code models.consultant.updateOne({_id}, {$pull:{'device.fcmToken':{$in:dead}}})}, keyed by token. */
@Component
public class MongoFcmDeadTokenSink implements FcmDeadTokenSink {
    private final MongoTemplate mongo;

    public MongoFcmDeadTokenSink(MongoTemplate mongo) { this.mongo = mongo; }

    @Override
    public void consultantTokenDead(String token) {
        if (token == null || token.isBlank()) return;
        // $pull is atomic and idempotent; a token that is already gone matches nothing.
        mongo.getCollection(AppConstants.Collections.CONSULTANTS).updateMany(
                new Document("device.fcmToken", token),
                new Document("$pull", new Document("device.fcmToken", token)));
    }
}
