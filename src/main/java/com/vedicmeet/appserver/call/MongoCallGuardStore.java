package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Gated runtime guard. Opening uses the reviewed private preparation/delivery protocol;
 * tracked booking intake HTTP must finish before initiation effects are allowed.
 */
@Repository
public class MongoCallGuardStore implements CallGuardStore {

    private static final Logger log = LoggerFactory.getLogger(MongoCallGuardStore.class);

    private final MongoTemplate mongo;
    private final CallOpenService callOpen;
    private final CallQueueService queue;
    private final PushNotificationService push;
    private final ObjectProvider<CallLifecycleService> lifecycleProvider;
    private WaitlistEntryTrackingService waitlistTracking;

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    public MongoCallGuardStore(MongoTemplate mongo, CallOpenService callOpen,
                               CallQueueService queue,
                               PushNotificationService push,
                               ObjectProvider<CallLifecycleService> lifecycleProvider) {
        this.mongo = mongo;
        this.callOpen = callOpen;
        this.queue = queue;
        this.push = push;
        this.lifecycleProvider = lifecycleProvider;
    }

    @Override
    public void requireBookingIntake(String roomId,String userId,String consultantId){
        Document row=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(roomId))).first();
        com.vedicmeet.appserver.session.BookingIntakeOrder.require(mongo,row,roomId,userId,consultantId,false);
    }
    @Override
    public Document loadUser(String userId) {
        return mongo.getCollection(Collections.USERS)
                .find(new Document("_id", new ObjectId(userId)).append("isDeleted", false)).first();
    }

    @Override
    public Document loadConsultant(String consultantId) {
        return mongo.getCollection(Collections.CONSULTANTS)
                .find(new Document("_id", new ObjectId(consultantId))).first();
    }

    @Override
    public String loadWaitlistStatus(String roomId) {
        Document w = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("_id", new ObjectId(roomId))).projection(new Document("status", 1)).first();
        return w == null ? null : w.getString("status");
    }

    @Override
    public boolean hasMinimumBalance(Document user, Document consultant, String callMode, String roomId) {
        Document w = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("_id", new ObjectId(roomId)))
                .projection(new Document("requested_time", 1).append("coupon", 1)
                        .append("session_info", 1).append("used_for", 1)).first();
        if (w == null) return true; // Node optional chaining lets the missing projection fall through.
        double wallet = num(user.get("wallet"));
        double requestedTime = w == null ? 0 : num(w.get("requested_time"));
        Document price = consultant.get("price") instanceof Document ? (Document) consultant.get("price") : null;
        double pricePerUnit = price == null ? 0 : num(price.get("default"));
        Document coupon = w.get("coupon") instanceof Document d ? d : null;
        Document session = w.get("session_info") instanceof Document d ? d : new Document();

        if (coupon != null && "first_purchase".equals(coupon.getString("type"))) {
            Document settings = mongo.getCollection(Collections.SEED_MASTERS)
                    .find(new Document("for", "forFirstEndlessConsultation")).first();
            Document data = settings != null && settings.get("data") instanceof Document d ? d : null;
            if (data == null) return true;
            double required = "chat".equals(callMode)
                    ? num(data.get("chatSessionTime")) : num(data.get("AudioSessionTime")) * 5;
            return wallet >= required;
        }

        if (coupon != null && "second_purchase".equals(coupon.getString("type"))) {
            Document settings = mongo.getCollection(Collections.SEED_MASTERS)
                    .find(new Document("for", "forSecondEndlessConsultation")).first();
            Document data = settings != null && settings.get("data") instanceof Document d ? d : null;
            if (data == null) return true;
            double required = "5COINSPERMINUTE".equals(session.getString("bookType"))
                    ? num(data.get("chatSessionTime")) * 5 : 99;
            return wallet >= required;
        }

        if (coupon != null && "5COINSPERMIN_99AUDIOENDLESS".equals(coupon.getString("code"))) {
            double required = "5COINSPERMINUTE".equals(session.getString("bookType")) ? 25 : 99;
            return wallet >= required;
        }

        // Node 52abc61: a discount snapshot locked at book time whose offer is no longer returned by
        // getActiveOffer keeps gating on the booked holdAmount instead of the (now undiscounted) price.
        if (coupon != null && !"session".equals(w.getString("used_for")) && session.get("holdAmount") != null) {
            return wallet >= num(session.get("holdAmount"));
        }

        if (coupon == null && !"session".equals(w.getString("used_for"))) {
            double requiredBalance = (requestedTime / 60.0) * pricePerUnit * 0.75;
            return wallet >= requiredBalance;
        }
        return true;
    }

    private double num(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return v == null ? 0 : Double.parseDouble(String.valueOf(v)); } catch (Exception e) { return 0; }
    }

    @Override
    public String busyParty(String userId, String consultantId) {
        Document busy = mongo.getCollection(Collections.WAITLISTS).find(new Document("$or", Arrays.asList(
                new Document("user_id", userId).append("status", "progress"),
                new Document("consultant_id", consultantId)
                        .append("status", new Document("$in", Arrays.asList("progress", "initiated")))))).first();
        if (busy == null) return null;
        return userId.equals(busy.getString("user_id")) ? "user" : "consultant";
    }

    @Override
    public Document loadWaitlist(String roomId) {
        return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", new ObjectId(roomId))).first();
    }

    @Override
    public void cancelUnavailableWaitlist(String roomId) {
        mongo.getCollection(Collections.WAITLISTS).updateOne(
                new Document("_id", new ObjectId(roomId))
                        .append("status", new Document("$in", Arrays.asList("waiting", "missed"))),
                new Document("$set", new Document("status", "canceled"))
                        .append("$push", new Document("logs", new Document("callStatus",
                                "cancelled - consultant no longer available for this mode")
                                .append("timestamp", new Date().getTime()))));
    }

    @Override
    public void cancelWaitlist(String roomId, String logMessage) {
        mongo.getCollection(Collections.WAITLISTS).updateOne(
                new Document("_id", new ObjectId(roomId)),
                new Document("$set", new Document("status", "canceled"))
                        .append("$push", new Document("logs",
                                new Document("callStatus", logMessage).append("timestamp", new Date().getTime()))));
    }

    @Override
    public void cancelInsufficientBalanceWaitlist(String roomId) {
        Document filter = new Document("_id", new ObjectId(roomId));
        Document update = new Document("$set", new Document("status", "canceled"))
                .append("$push", new Document("logs",
                        new Document("callStatus", "cancelled due to insufficient balance")
                                .append("timestamp", System.currentTimeMillis())));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document result = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter, update);
        if (result != null && waitlistTracking != null) waitlistTracking.updated(previous, update);
    }

    @Override
    public void setMissed(String roomId, String logMessage) {
        mongo.getCollection(Collections.WAITLISTS).updateOne(
                new Document("_id", new ObjectId(roomId)).append("status", "waiting"),
                new Document("$set", new Document("status", "missed"))
                        .append("$push", new Document("logs",
                                new Document("callStatus", logMessage).append("timestamp", new Date().getTime()))));
    }

    @Override
    public void callToNextUser(String consultantId, String reason) {
        Document consultant = loadConsultant(consultantId);
        CallQueueService.NextCaller next = consultant == null ? null : queue.sendCallNotificationToNextUser(consultant);
        CallLifecycleService lifecycle = lifecycleProvider.getIfAvailable();
        // Node callToNextUser: the next caller is checked against its own mode before initiating.
        boolean live = next != null && CallLifecycleService.isModeLive(consultant, next.callMode);
        if (next != null && live && lifecycle != null) {
            lifecycle.initiateCallAs(next.callBy, next.userId, next.consultantId, next.roomId, next.callMode);
        } else {
            log.debug("no next waiting user consultantId={} reason={}", consultantId, reason);
        }
    }

    @Override
    public void openCall(String roomId, String userId, String consultantId, String callMode) {
        openCallAs("user", roomId, userId, consultantId, callMode);
    }

    @Override
    public void openCallAs(String callBy, String roomId, String userId, String consultantId, String callMode) {
        callOpen.openCall(callBy, userId, consultantId, roomId, callMode, true);
    }

    @Override
    public String validateUserReachability(Document user, Document consultant,
                                           String userId, String consultantId, String roomId) {
        Document device = user.get("device") instanceof Document d ? d : new Document();
        Object rawTokens = device.get("fcmToken");
        List<?> tokens = rawTokens instanceof List<?> list ? list : List.of();
        String lastToken = tokens.isEmpty() || tokens.get(tokens.size() - 1) == null
                ? null : String.valueOf(tokens.get(tokens.size() - 1));
        if (lastToken == null || lastToken.isBlank()) {
            clearTokenCancelAndContinue(userId, consultantId, roomId, "no FCM token", true);
            return "no FCM token";
        }

        boolean delivered = push.send("user", lastToken, "Good News!",
                string(consultant.get("accountName"), "Consultant") + " is available for call",
                Map.of(), null, false, Map.of());
        if (!delivered) {
            clearTokenCancelAndContinue(userId, consultantId, roomId, "user uninstalled", false);
            return "user uninstalled";
        }
        return null;
    }

    private void clearTokenCancelAndContinue(String userId, String consultantId, String roomId,
                                             String reason, boolean currentOnly) {
        Document filter = currentOnly
                ? new Document("_id", new ObjectId(roomId))
                : new Document("user_id", userId)
                        .append("status", new Document("$in", List.of("waiting", "missed")));
        mongo.getCollection(Collections.WAITLISTS).updateMany(filter,
                new Document("$set", new Document("status", "canceled"))
                        .append("$push", new Document("logs", new Document("callStatus",
                                        "cancelled due to " + reason)
                                .append("callEndedBy", "user")
                                .append("timestamp", System.currentTimeMillis()))));
        mongo.getCollection(Collections.USERS).updateOne(new Document("_id", new ObjectId(userId)),
                new Document("$set", new Document("device.fcmToken", List.of())));
        callToNextUser(consultantId, "due to " + reason);
    }

    private String string(Object value, String fallback) {
        String text = value == null ? "" : String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }
}
