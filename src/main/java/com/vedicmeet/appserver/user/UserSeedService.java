package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Faithful port of the user-app seed reads in Node modules/user/seed.js:
 *   GET /user/seed/get-seed-data  (query `type`)
 *   GET /user/seed/messages
 * Both read the `seed_masters` collection (Node model 'seed_master', mongoose-pluralized;
 * confirmed as AppConstants.Collections.SEED_MASTERS).
 *
 * FAITHFUL(node-envelope): these routes return Node's {success, data, message} shape
 * (note `data`, and no `code`), reproduced raw in UserSeedController — NOT the standard
 * ApiResponse {code, success, message, result}.
 */
@Service
public class UserSeedService {

    private final MongoTemplate mongo;

    public UserSeedService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /**
     * Port of GET /get-seed-data. The caller validates `type` presence first (Node returns
     * 'Type is required' before reaching the DB). Applies Node's fixed-session alias
     * normalization, then seedMasterSchema.findOne({ for: type }); throws 'No data found'
     * when absent (Node: `throw new Error('No data found')`). Returns the stored `data`
     * payload (Node: `_seedData?.data || null`).
     */
    public Object getSeedData(String type) {
        String resolved = type;
        if ("fixed-sessions".equals(resolved) || "fixed_sessions".equals(resolved)) {
            resolved = "fixed_session";
        }
        Document seedData = mongo.getCollection(Collections.SEED_MASTERS)
                .find(new Document("for", resolved)).first();
        if (seedData == null) {
            throw new RuntimeException("No data found");
        }
        return falsyToNull(seedData.get("data"));
    }

    /** Port of GET /messages: seedMasterSchema.findOne({ for: 'seed-messages' }); returns `data` or null. */
    public Object messages() {
        Document seedMessages = mongo.getCollection(Collections.SEED_MASTERS)
                .find(new Document("for", "seed-messages")).first();
        return seedMessages == null ? null : falsyToNull(seedMessages.get("data"));
    }

    // FAITHFUL(node-quirk): Node uses `x?.data || null`; JS falsy (null/""/0/false) collapses to null.
    private Object falsyToNull(Object v) {
        if (v == null) return null;
        if (v instanceof String s) return s.isEmpty() ? null : v;
        if (v instanceof Boolean b) return b ? v : null;
        if (v instanceof Number n) return n.doubleValue() == 0.0 ? null : v;
        return v;
    }

    /**
     * PUT /device (modules/user/seed.js:6) — WRITE on users (device.* fields). Builds the new fcmToken /
     * uuid / voipToken arrays exactly as Node does (filterValid non-blank strings, Set dedupe of fcm,
     * slice(-3) on fcm vs a single shift() on uuid — the asymmetry is preserved), then
     * findOneAndUpdate({_id},{$set:{device.*}}). Collection: users.
     *
     * Idempotency / double-call: re-registering the SAME already-last token updates nothing, so the second
     * call short-circuits to {success:true, message:'No new devices, tokens, or voipToken to update'}
     * (no DB write). Envelopes are returned raw ({success,data,message}) to match Node.
     *
     * FAITHFUL(node-bug): `_voipToken` reads req.user.device?.voipToken (optional-chained, safe), but
     * `_previous_fcm_token = req.user.device.fcmToken` is UNGUARDED, so a user with no `device` subdocument
     * NPEs into the controller catch -> {success:false, message:'Internal server error'}.
     */
    public Map<String, Object> device(Map<String, Object> body, Document user, String language) {
        Object token = body.get("token");
        if (!truthy(token)) { // Node: if (!token)
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", false);
            out.put("message", "Token is required");
            return out;
        }

        Object voipTokenRaw = body.get("voipToken");
        Document deviceOpt = user.get("device") instanceof Document ? (Document) user.get("device") : null; // device?.
        // _voipToken = voipToken ? voipToken : (req.user.device?.voipToken || null)
        Object _voipToken = truthy(voipTokenRaw)
                ? voipTokenRaw
                : jsOr(deviceOpt == null ? null : deviceOpt.get("voipToken"), null);

        // FAITHFUL(node-bug): req.user.device.fcmToken / .uuid are read with NO optional chaining.
        Document deviceStrict = (Document) user.get("device");
        List<Object> newFcmToken = filterValid(deviceStrict.get("fcmToken")); // NPE if device is null (faithful)
        List<Object> newDeviceId = filterValid(deviceStrict.get("uuid"));

        newFcmToken = dedupe(newFcmToken); // [...new Set(...)]

        boolean fcmTokenUpdated = false;
        Object lastToken = newFcmToken.isEmpty() ? null : newFcmToken.get(newFcmToken.size() - 1);

        if (token instanceof String && !((String) token).trim().isEmpty()) {
            if (!newFcmToken.contains(token)) { // Case 1: not present -> append
                newFcmToken.add(token);
                if (newFcmToken.size() > 3) newFcmToken = sliceLast3(newFcmToken);
                fcmTokenUpdated = true;
            } else if (!token.equals(lastToken)) { // Case 2: present but not last -> move to end
                newFcmToken.removeIf(t -> t.equals(token));
                newFcmToken.add(token);
                if (newFcmToken.size() > 3) newFcmToken = sliceLast3(newFcmToken);
                fcmTokenUpdated = true;
            }
        }

        boolean deviceIdUpdated = false;
        Object deviceId = body.get("deviceId");
        if (truthy(deviceId) && !newDeviceId.contains(deviceId)) {
            newDeviceId.add(deviceId);
            if (newDeviceId.size() > 3) newDeviceId.remove(0); // shift() — asymmetric vs fcm's slice(-3)
            deviceIdUpdated = true;
        }

        boolean voipTokenUpdated = false;
        // if (typeof voipToken !== "undefined" && voipToken !== req.user.device?.voipToken)
        if (body.containsKey("voipToken")) {
            Object devVoip = deviceOpt == null ? null : deviceOpt.get("voipToken");
            if (!jsStrictEquals(voipTokenRaw, devVoip)) voipTokenUpdated = true;
        }

        String deviceLanguage = language == null ? "" : language.trim().toLowerCase(Locale.ROOT);
        if (deviceLanguage.isEmpty()) deviceLanguage = "en";
        boolean languageUpdated = !deviceLanguage.equals(deviceOpt == null ? null : deviceOpt.get("lang"));

        if (!fcmTokenUpdated && !deviceIdUpdated && !voipTokenUpdated && !languageUpdated) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", true);
            out.put("message", "No new devices, tokens, or voipToken to update");
            return out;
        }

        Document updated = mongo.getCollection(Collections.USERS).findOneAndUpdate(
                new Document("_id", user.get("_id")),
                new Document("$set", new Document("device.lastDevice", body.get("deviceName"))
                        .append("device.fcmToken", newFcmToken)
                        .append("device.uuid", newDeviceId)
                        .append("device.voipToken", _voipToken)
                        .append("device.lang", deviceLanguage)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("data", updated);
        out.put("message", "Device updated successfully");
        return out;
    }

    /** filterValid: Array.isArray(arr) ? arr.filter(t => typeof t === 'string' && t.trim() !== '') : []. */
    private List<Object> filterValid(Object arr) {
        List<Object> out = new ArrayList<>();
        if (arr instanceof List<?> list) {
            for (Object t : list) {
                if (t instanceof String && !((String) t).trim().isEmpty()) out.add(t);
            }
        }
        return out;
    }

    /** [...new Set(arr)] — dedupe preserving first-seen order. */
    private List<Object> dedupe(List<Object> arr) {
        return new ArrayList<>(new LinkedHashSet<>(arr));
    }

    /** slice(-3) — the last up-to-3 elements as a new list. */
    private List<Object> sliceLast3(List<Object> arr) {
        int from = Math.max(0, arr.size() - 3);
        return new ArrayList<>(arr.subList(from, arr.size()));
    }

    /** JS `a || b`. */
    private Object jsOr(Object a, Object b) {
        return truthy(a) ? a : b;
    }

    /** JS truthiness: null/undefined, "", 0, false are falsy; everything else truthy. */
    private boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof String) return !((String) v).isEmpty();
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).doubleValue() != 0.0;
        return true;
    }

    /** JS strict equality (===) for the JSON scalar types in play (numbers compared numerically). */
    private boolean jsStrictEquals(Object a, Object b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        if (a instanceof Number && b instanceof Number) {
            return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        }
        return a.equals(b);
    }
}
