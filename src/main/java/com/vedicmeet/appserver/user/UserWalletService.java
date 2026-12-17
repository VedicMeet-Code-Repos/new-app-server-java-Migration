package com.vedicmeet.appserver.user;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.call.TimerWriteService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.payment.RazorpayOrderService;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of Node modules/user/wallet.js GET /pending-purchase (mounted at /user/wallet, so exposed under
 * both /v2/user/wallet and /v2/v1/user/wallet).
 *
 * Node reads the caller's most recent "fired" completed transaction
 * ({userId, eventQueuedFired:true, status:{$in:['COMPLETED','paid']}}), flips eventQueuedFired to false
 * and returns the (now-false) document; otherwise returns {success:false, message:'No pending purchase found'}.
 *
 * Rule C (money/transaction state must be atomic, never find-then-update): Node does
 * findOne -> set -> save(); here it is a single atomic {@code findOneAndUpdate($set eventQueuedFired=false)}
 * returning the post-update document, which is behaviourally equivalent (same returned doc with the flag
 * cleared, same resulting DB state). {@code updatedAt} is also set so the row matches what Mongoose's
 * timestamped {@code save()} would have written.
 *
 * The route carries {@code @MigrationWrite} (default OFF) because it mutates the transactions collection.
 */
@Service
public class UserWalletService {

    private final MongoTemplate mongo;
    private final RazorpayOrderService razorpayOrderService;
    private final TimerWriteService timers;
    private final boolean walletExecutionEnabled;
    private WaitlistEntryTrackingService waitlistTracking;

    public UserWalletService(MongoTemplate mongo,
                             RazorpayOrderService razorpayOrderService,
                             TimerWriteService timers,
                             @Value("${vedicmeet.wallet.execution-enabled:false}") boolean walletExecutionEnabled) {
        this.mongo = mongo;
        this.razorpayOrderService = razorpayOrderService;
        this.timers = timers;
        this.walletExecutionEnabled = walletExecutionEnabled;
    }

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    public Map<String, Object> pendingPurchase(Document user) {
        Date now = new Date();
        Document previousPayment = mongo.getCollection(Collections.TRANSACTIONS).findOneAndUpdate(
                new Document("userId", user.getObjectId("_id"))
                        .append("eventQueuedFired", true)
                        .append("status", new Document("$in", Arrays.asList("COMPLETED", "paid"))),
                new Document("$set", new Document("eventQueuedFired", false).append("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));

        Map<String, Object> response = new LinkedHashMap<>();
        if (previousPayment != null) {
            response.put("success", true);
            response.put("message", "Pending purchase fetched successfully");
            response.put("data", previousPayment);
            return response;
        }
        response.put("success", false);
        response.put("message", "No pending purchase found");
        return response;
    }

    /**
     * ⚠ MONEY. Port of Node modules/user/wallet.js POST /create-order: builds a Razorpay order for
     * {@code req.body.amount} with receipt = the caller's _id, delegating to the already-ported
     * {@link RazorpayOrderService} and payment-service. Returns the raw order so the
     * controller can emit Node's {success:true, message:'Order created successfully', data:order} body.
     *
     * Double-gated: the route carries {@code @MigrationWrite} (global writes OFF by default) and this method
     * additionally refuses to run unless {@code vedicmeet.wallet.execution-enabled} is true, so the external
     * payment gateway is never contacted until wallet is signed off one-at-a-time.
     */
    public Map<String, Object> createOrder(Document user, Map<String, Object> body) {
        requireWalletExecution();
        Object amount = body.get("amount");
        String receipt = String.valueOf(user.get("_id"));
        return razorpayOrderService.createOrder(amount, null, receipt);
    }

    /**
     * ⚠ MONEY/CALL-STATE. Port of Node modules/user/wallet.js POST /playstore-review-added: an Android user
     * who leaves a Play Store review is granted 5 extra minutes (300s) on their one ongoing consultation.
     *
     * FAITHFUL(node-quirks), preserved exactly:
     *  - header {@code platform-type} must equal 'android' (any other/absent value → {success:false,
     *    message:'This feature is only available for Android users!'}, still HTTP 200, no data key);
     *  - a user with >=1 'completed' waitlist is refused ('You have already taken a single consultation!');
     *  - the ongoing-session lookup AND the update both carry the {@code logs.callStatus $ne
     *    'playstore_review_added'} guard, which is what makes the grant single-apply — a second call matches
     *    no session and silently writes nothing, yet STILL returns success (idempotent in effect, never in
     *    response);
     *  - {@code requested_time} is set to the value READ by the lookup plus 300 (Node's read-then-$set, not
     *    $inc); the {@code $ne} guard is the sole concurrency control, so only one writer can apply it;
     *  - the log {@code timestamp} is {@code Date.now()} — a millisecond NUMBER, not an ISODate;
     *  - on any error the controller catch returns HTTP 500 with the copy-pasted message 'Error creating order'.
     *
     * Also double-gated behind {@code @MigrationWrite} and {@code vedicmeet.wallet.execution-enabled} so the
     * live call timer is never touched while the switch is false.
     */
    public Map<String, Object> playstoreReviewAdded(Document user, String platform) {
        requireWalletExecution();
        if (!"android".equals(platform)) {
            return failEnvelope("This feature is only available for Android users!");
        }
        String userId = String.valueOf(user.get("_id"));
        long singleConsultancyTaken = mongo.getCollection(Collections.WAITLISTS).countDocuments(
                new Document("user_id", userId).append("status", "completed"));
        if (singleConsultancyTaken >= 1) {
            return failEnvelope("You have already taken a single consultation!");
        }

        Document ongoing = mongo.getCollection(Collections.WAITLISTS).find(
                new Document("user_id", userId).append("status", "progress")
                        .append("logs.callStatus", new Document("$ne", "playstore_review_added")))
                .first();
        if (ongoing != null) {
            long addedSeconds = 60L * 5;
            Document log = new Document("callStatus", "playstore_review_added")
                    .append("actionBy", "user")
                    .append("actionValue", 60 * 5)
                    .append("timestamp", System.currentTimeMillis());
            Document filter = new Document("user_id", userId).append("status", "progress")
                    .append("logs.callStatus", new Document("$ne", "playstore_review_added"));
            Document update = new Document("$set", new Document("requested_time",
                    addSeconds(ongoing.get("requested_time"), addedSeconds)))
                    .append("$push", new Document("logs", log));
            Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
            Document changed = mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter, update);
            if (changed != null && waitlistTracking != null) waitlistTracking.updated(previous, update);
            String roomId = String.valueOf(ongoing.get("_id")) + ":duration";
            timers.extendTimer(roomId, addedSeconds);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("message", "verified successfully");
        response.put("data", null);
        return response;
    }

    private void requireWalletExecution() {
        if (!walletExecutionEnabled) {
            throw new IllegalStateException("Wallet execution is disabled pending verification");
        }
    }

    private static Map<String, Object> failEnvelope(String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", false);
        response.put("message", message);
        return response;
    }

    /** JS {@code Number()} coercion for req.body.amount: numbers pass through, numeric strings parse, else NaN. */
    private static double jsNumber(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException ignored) {
                return Double.NaN;
            }
        }
        return Double.NaN;
    }

    /** requested_time + seconds, preserving the stored numeric type (Node adds two JS numbers). */
    private static Object addSeconds(Object requestedTime, long seconds) {
        if (requestedTime instanceof Integer i) {
            return i + (int) seconds;
        }
        if (requestedTime instanceof Long l) {
            return l + seconds;
        }
        if (requestedTime instanceof Number n) {
            return n.doubleValue() + seconds;
        }
        return Double.NaN;
    }
}
