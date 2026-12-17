package com.vedicmeet.appserver.integrations;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Faithful port of POST /v1/meta/purchase-event (rest-apis/index.js L170-305).
 *
 * The route is a top-level Express handler with NO auth middleware, so the controller carries
 * no {@code @RequireRole}. The write (marking metaEventFired) is gated by {@code @MigrationWrite}
 * on the controller, and the outbound Meta Conversions call is independently gated by
 * {@code vedicmeet.integrations.meta.enabled:false} inside {@link MetaConversionsClient}.
 *
 * Node returned HTTP 400/404/500 with {success,message,error,data?,warning?}. We map every
 * branch onto the universal HTTP-200 {success,code,message,result} envelope: apps switch on
 * {@code success}, so the sibling {@code error}/{@code warning} fields (which have no envelope
 * slot) are intentionally dropped while {@code data} is preserved as {@code result}.
 */
@Service
public class MetaPurchaseService {

    private final MongoTemplate mongo;
    private final MetaConversionsClient meta;

    public MetaPurchaseService(MongoTemplate mongo, MetaConversionsClient meta) {
        this.mongo = mongo;
        this.meta = meta;
    }

    /** success == Node's res.json success flag; data == Node's `data` object (null when absent). */
    public record Result(boolean success, String message, Object data) {
    }

    public Result firePurchaseEvent(String transactionId) {
        try {
            // if (!transactionId) -> 'Transaction ID is required'
            if (transactionId == null || transactionId.isEmpty()) {
                return new Result(false, "Transaction ID is required", null);
            }

            // Node: transactionModel.findOne({ $or: [{ orderId }, { _id }] }) where the `_id`
            // path is an ObjectId. Mongoose casts the {_id} branch and throws a CastError for any
            // transactionId that is not a valid ObjectId, which Node's catch converts into
            // 'Internal server error'. Preserve that (a plain orderId string that is not 24-hex
            // therefore reaches the catch, exactly like Node).
            if (!ObjectId.isValid(transactionId)) {
                return new Result(false, "Internal server error", null);
            }

            Document transaction = mongo.getCollection(Collections.TRANSACTIONS)
                    .find(new Document("$or", Arrays.asList(
                            new Document("orderId", transactionId),
                            new Document("_id", new ObjectId(transactionId)))))
                    .first();

            // if (!transaction) -> 'Transaction not found'
            if (transaction == null) {
                return new Result(false, "Transaction not found", null);
            }

            // status must be COMPLETED or paid
            String status = transaction.getString("status");
            if (!"COMPLETED".equals(status) && !"paid".equals(status)) {
                return new Result(false, "Transaction is not completed", null);
            }

            // previousPayment = findOne({...}).countDocuments() -> Mongoose rewrites the op to a
            // count with the SAME filter, so this counts ALL completed/paid txns for the user.
            Object userId = transaction.get("userId");
            long previousPayment = mongo.getCollection(Collections.TRANSACTIONS).countDocuments(
                    new Document("userId", userId)
                            .append("status", new Document("$in", Arrays.asList("COMPLETED", "paid"))));
            if (previousPayment > 1) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("transactionId", orderIdOrId(transaction));
                return new Result(true, "Meta purchase event already fired for this user more than once", data);
            }

            // already fired on this transaction
            if (truthy(transaction.get("metaEventFired"))) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("transactionId", orderIdOrId(transaction));
                data.put("metaEventFired", true);
                // Node sets `metaEventFiredAt: transaction.metaEventFiredAt`; JSON.stringify drops
                // the key only when the value is undefined (field absent on the lean doc).
                if (transaction.containsKey("metaEventFiredAt")) {
                    data.put("metaEventFiredAt", transaction.get("metaEventFiredAt"));
                }
                return new Result(true, "Meta purchase event already fired for this transaction", data);
            }

            double value = toNumber(transaction.get("paidAmount"));
            String currencyRaw = transaction.getString("currency");
            String currency = (currencyRaw == null || currencyRaw.isEmpty() ? "INR" : currencyRaw)
                    .toUpperCase(Locale.ROOT);
            ObjectId txObjectId = transaction.getObjectId("_id");
            String orderIdField = transaction.getString("orderId");
            String orderId = (orderIdField != null && !orderIdField.isEmpty())
                    ? orderIdField : txObjectId.toString();
            String userIdString = userId == null ? null : userId.toString();

            // Send purchase event to Meta. The Java client returns void and throws when the
            // integration is disabled/unconfigured or Meta rejects the event, which maps onto
            // Node's `result.success === false` path (no flag write).
            try {
                meta.purchase(transaction, userIdString);
            } catch (RuntimeException sendFailure) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("transactionId", orderId);
                return new Result(false, "Failed to send Meta purchase event", data);
            }

            // Atomic flag write (prevents duplicates) — behind @MigrationWrite on the controller.
            mongo.getCollection(Collections.TRANSACTIONS).findOneAndUpdate(
                    new Document("_id", txObjectId).append("metaEventFired", new Document("$ne", true)),
                    new Document("$set", new Document("metaEventFired", true)
                            .append("metaEventFiredAt", new Date())),
                    new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("transactionId", orderId);
            // Node uses event_id = orderId for dedup and echoes result.eventId; the Java client
            // returns no id, so the dedup id (orderId) is the faithful event id.
            data.put("eventId", orderId);
            data.put("value", jsonNumber(value));
            data.put("currency", currency);
            data.put("userId", userIdString);
            data.put("metaEventFired", true);
            return new Result(true, "Meta purchase event sent successfully", data);

        } catch (RuntimeException error) {
            // Node catch -> 'Internal server error'
            return new Result(false, "Internal server error", null);
        }
    }

    /** transaction.orderId || transaction._id (ObjectId -> hex via Express). */
    private static Object orderIdOrId(Document transaction) {
        String orderId = transaction.getString("orderId");
        if (orderId != null && !orderId.isEmpty()) {
            return orderId;
        }
        ObjectId id = transaction.getObjectId("_id");
        return id == null ? null : id.toHexString();
    }

    /** JS truthiness for the metaEventFired guard. */
    private static boolean truthy(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String s) {
            return !s.isEmpty();
        }
        if (value instanceof Number n) {
            return n.doubleValue() != 0;
        }
        return true;
    }

    /** Number(x) || 0 — numbers pass through, numeric strings parse, everything else is 0. */
    private static double toNumber(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s) {
            String trimmed = s.trim();
            if (trimmed.isEmpty()) {
                return 0;
            }
            try {
                return Double.parseDouble(trimmed);
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** Match JSON.stringify: integral JS numbers print without a trailing ".0". */
    private static Object jsonNumber(double v) {
        if (!Double.isNaN(v) && !Double.isInfinite(v) && v == Math.rint(v)
                && Math.abs(v) < 9.007199254740992E15) {
            return (long) v;
        }
        return v;
    }
}
