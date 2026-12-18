package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.media.LiveKitProvider;
import com.vedicmeet.appserver.media.LiveKitEgressProjection;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

/** LiveKit token and egress operations from production consultant/session.js. */
@Service
public class ConsultantRecordingService {

    private static final Logger log = LoggerFactory.getLogger(ConsultantRecordingService.class);
    public record RouteResult(int status, Map<String, Object> body) {}
    private record StartResult(String message, Document data) {}
    public record StopResult(String message, Object data) {}

    private final MongoTemplate mongo;
    private final LiveKitProvider liveKit;
    private final AppConstants constants;

    public ConsultantRecordingService(MongoTemplate mongo, LiveKitProvider liveKit, AppConstants constants) {
        this.mongo = mongo;
        this.liveKit = liveKit;
        this.constants = constants;
    }

    public Map<String, Object> token(Document actor, Map<String, Object> input) {
        String actorId = requiredActor(actor);
        input = input == null ? Map.of() : input;
        String waitlistId = text(input.get("waitlistId"));
        if (!waitlistId.isBlank()) requireOwnedWaitlist(actor, waitlistId);
        String roomName = text(input.get("roomName"));
        if (roomName.isBlank()) roomName = "room_" + ThreadLocalRandom.current().nextInt(1, 1_000_001);
        String participant = actorId;
        boolean canPublish = !Boolean.FALSE.equals(input.get("canPublish"));
        return liveKit.participantToken(roomName, participant, canPublish);
    }

    public RouteResult tokenRoute(Document actor, Map<String, Object> input) {
        try {
            return new RouteResult(200, success("Successfully created!", token(actor, input)));
        } catch (RuntimeException failure) {
            return new RouteResult(500, failure(message(failure)));
        }
    }

    public RouteResult startRoute(Document actor, Map<String, Object> input) {
        input = input == null ? Map.of() : input;
        if (!truthy(input.get("roomName"))) {
            return new RouteResult(400, failure("roomName required"));
        }
        try {
            StartResult result = startWithResult(actor, input);
            return new RouteResult(200, success(result.message(), result.data()));
        } catch (RuntimeException failure) {
            return new RouteResult(500, failure(message(failure)));
        }
    }

    public RouteResult stopRoute(Document actor, Map<String, Object> input) {
        try {
            StopResult result = stop(actor, input);
            return new RouteResult(200, success(result.message(), result.data()));
        } catch (RuntimeException failure) {
            return new RouteResult(500, failure(message(failure)));
        }
    }

    public Document start(Document actor, Map<String, Object> input) {
        return startWithResult(actor, input).data();
    }

    private StartResult startWithResult(Document actor, Map<String, Object> input) {
        requiredActor(actor);
        input = input == null ? Map.of() : input;
        String roomName = text(input.get("roomName"));
        if (!truthy(input.get("roomName"))) throw new IllegalArgumentException("roomName required");
        String waitlistObjectId = waitlistObjectId(input);
        boolean canUpdateWaitlist = ObjectId.isValid(waitlistObjectId);
        // Node 554e0d9: the video egress records one participant, chosen from the waitlist's consultant and user
        Document waitlist = canUpdateWaitlist
                ? mongo.getCollection(Collections.WAITLISTS).find(new Document("_id", new ObjectId(waitlistObjectId))).first()
                : null;
        String consultantIdentity = identityText(waitlist == null ? null : waitlist.get("consultant_id"));
        if (consultantIdentity == null) consultantIdentity = identityText(actor.get("_id"));
        String userIdentity = identityText(waitlist == null ? null : waitlist.get("user_id"));
        List<Document> activeEgresses;
        try {
            activeEgresses = liveKit.activeRecordings(roomName);
        } catch (RuntimeException lookupFailure) {
            // FAITHFUL(node-bug): Node logs and ignores active-recording lookup failures, then starts another egress.
            log.warn("LiveKit active-recording lookup failed; starting a new egress ({})",
                    lookupFailure.getClass().getSimpleName());
            activeEgresses = null;
        }
        if (activeEgresses != null && activeEgresses.stream().anyMatch(ConsultantRecordingService::active)) {
            // FAITHFUL(node-bug): Node returns element zero, even when a later element is the active egress.
            return new StartResult("Recording already active for this room", activeEgresses.get(0));
        }

        Document recording = liveKit.startRecording(roomName,
                waitlistObjectId.isEmpty() ? null : waitlistObjectId,
                Boolean.TRUE.equals(input.get("isVideo")), consultantIdentity, userIdentity);
        String egressId = firstText(recording.get("egressId"), recording.get("egress_id"));
        String url = recordingUrl(recording);
        if (canUpdateWaitlist) {
            // FAITHFUL(node-bug): Node updates recordings by waitlist _id without checking consultant ownership.
            Document set = new Document("egressId", emptyToNull(egressId)).append("egressStatus", "active");
            Document update = new Document("$set", set);
            if (url != null) {
                set.put("recordingUrl", url);
                update.put("$addToSet", new Document("recordingUrls", url));
                update.put("$push", new Document("recordings", new Document("egressId", emptyToNull(egressId))
                        .append("url", url).append("startedAt", new java.util.Date()).append("status", "active")));
            }
            mongo.getCollection(Collections.WAITLISTS).updateOne(
                    new Document("_id", new ObjectId(waitlistObjectId)), update);
        }
        return new StartResult("Recording started successfully", recording);
    }

    private static String identityText(Object value) {
        return value == null || String.valueOf(value).isEmpty() ? null : String.valueOf(value);
    }

    public StopResult stop(Document actor, Map<String, Object> input) {
        requiredActor(actor);
        input = input == null ? Map.of() : input;
        String waitlistObjectId = waitlistObjectId(input);
        boolean canUpdateWaitlist = ObjectId.isValid(waitlistObjectId);
        Document waitlist = !canUpdateWaitlist ? null : mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("_id", new ObjectId(waitlistObjectId)))
                .projection(new Document("egressId", 1).append("recordingUrl", 1).append("egressStatus", 1))
                .first();
        String requestedEgress = text(input.get("egressId"));
        String roomName = text(input.get("roomName"));
        String storedEgress = waitlist == null ? "" : text(waitlist.get("egressId"));

        String egressId = !requestedEgress.isBlank() ? requestedEgress : storedEgress;
        if (egressId.isBlank() && !roomName.isBlank()) {
            List<Document> active = liveKit.activeRecordings(roomName);
            Document activeRecording = active == null ? null : active.stream()
                    .filter(item -> item != null && roomName.equals(text(item.get("roomName"))))
                    .findFirst().orElse(active.isEmpty() ? null : active.get(0));
            if (activeRecording != null) {
                egressId = firstText(activeRecording.get("egressId"), activeRecording.get("egress_id"));
            }
        }
        if (canUpdateWaitlist && waitlist != null && !requestedEgress.isBlank() && storedEgress.isBlank()) {
            return new StopResult("Recording already stopped", null);
        }
        if (egressId.isBlank()) return new StopResult("No active recording found to stop", null);

        Document stopped;
        try {
            stopped = liveKit.stopRecording(egressId);
        } catch (RuntimeException stopFailure) {
            // FAITHFUL(node-bug): Node returns success with null data when the provider stop call fails.
            log.warn("LiveKit recording stop failed; returning success with null data ({})",
                    stopFailure.getClass().getSimpleName());
            stopped = null;
        }
        String url = recordingUrl(stopped);
        if (url == null && waitlist != null) url = text(waitlist.get("recordingUrl"));
        if (canUpdateWaitlist) {
            // FAITHFUL(node-bug): Node clears egress state by _id without checking consultant ownership.
            Document set = new Document("egressStatus", "ending");
            Document update = new Document("$set", set).append("$unset", new Document("egressId", ""));
            if (url != null && !url.isBlank()) {
                set.put("recordingUrl", url);
                update.put("$addToSet", new Document("recordingUrls", url));
            }
            mongo.getCollection(Collections.WAITLISTS).updateOne(
                    new Document("_id", new ObjectId(waitlistObjectId)), update);
        }
        return new StopResult("Recording stopped", stopped);
    }

    private Document requireOwnedWaitlist(Document actor, String waitlistId) {
        if (!ObjectId.isValid(waitlistId)) throw new IllegalArgumentException("Valid waitlistId is required");
        Document value = mongo.getCollection(Collections.WAITLISTS).find(ownedFilter(actor, waitlistId)).first();
        if (value == null) throw new IllegalArgumentException("Waitlist not found");
        return value;
    }

    private Document ownedFilter(Document actor, String waitlistId) {
        return new Document("_id", new ObjectId(waitlistId))
                .append("consultant_id", new Document("$in", MongoIds.variants(actor.get("_id"))));
    }

    private String waitlistObjectId(Map<String, Object> input) {
        String value = text(input.get("waitlistId"));
        if (value.isBlank()) value = text(input.get("roomId"));
        return value;
    }

    private String recordingUrl(Document egress) {
        if (egress == null) return null;
        Document json = document(egress.get("toJson"));
        egress = LiveKitEgressProjection.sourceAccessors(egress);
        Object[] candidates = {
                nested(egress, "fileResults", 0, "location"),
                nested(egress, "fileResults", 0, "filename"),
                nested(egress, "result", "value", "location"),
                nested(egress, "result", "value", "filename"),
                nested(egress, "request", "value", "file", "filepath"),
                nested(egress, "request", "value", "fileOutputs", 0, "filepath"),
                nested(json, "fileResults", 0, "location"),
                nested(json, "fileResults", 0, "filename"),
                nested(json, "result", "value", "location"),
                nested(json, "result", "value", "filename"),
                nested(json, "request", "value", "file", "filepath"),
                nested(json, "request", "value", "fileOutputs", 0, "filepath")
        };
        for (Object value : candidates) {
            String candidate = text(value);
            String normalized = normalize(candidate);
            if (normalized != null) return normalized;
        }
        return null;
    }

    private String normalize(String value) {
        if (value == null || value.isEmpty()) return null;
        if (value.startsWith("http://") || value.startsWith("https://")) return value;
        var s3 = java.util.regex.Pattern.compile("^s3://([^/]+)/([^\\r\\n\\u2028\\u2029]+)$").matcher(value);
        if (s3.matches()) {
                String bucket = s3.group(1);
                String key = s3.group(2);
                int marker = constants.mediaUrl.indexOf(".s3.");
                String suffix = marker < 0 ? "" : constants.mediaUrl.substring(marker);
                return "https://" + bucket + suffix + encodeUri(key);
        }
        int marker = constants.mediaUrl.indexOf(".s3.");
        String bucketPrefix = marker < 0 ? "" :
                constants.mediaUrl.substring("https://".length(), marker) + "/";
        String key = !bucketPrefix.isEmpty() && value.startsWith(bucketPrefix)
                ? value.substring(bucketPrefix.length()) : value.replaceFirst("^/+", "");
        return constants.mediaUrl + encodeUri(key);
    }

    private String encodeUri(String input) {
        StringBuilder encoded = new StringBuilder();
        for (int offset = 0; offset < input.length();) {
            int codePoint = input.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint < 128 && (Character.isLetterOrDigit(codePoint)
                    || ";,/?:@&=+$-_.!~*'()#".indexOf(codePoint) >= 0)) {
                encoded.append((char) codePoint);
            } else {
                for (byte value : new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8)) {
                    encoded.append('%').append(String.format("%02X", value & 0xff));
                }
            }
        }
        return encoded.toString();
    }

    private Object emptyToNull(String value) { return value == null || value.isBlank() ? null : value; }
    private String requiredActor(Document actor) {
        String id = actor == null ? "" : text(actor.get("_id"));
        if (id.isBlank()) throw new IllegalStateException("Consultant not found");
        return id;
    }
    private static String text(Object value) { return value == null ? "" : String.valueOf(value); }

    private static String firstText(Object first, Object second) {
        String value = text(first);
        return value.isBlank() ? text(second) : value;
    }

    private static Object nested(Object value, Object... path) {
        Object current = value;
        for (Object part : path) {
            if (part instanceof Integer index) {
                if (!(current instanceof List<?> list) || index >= list.size()) return null;
                current = list.get(index);
            } else {
                current = document(current).get(String.valueOf(part));
            }
        }
        return current;
    }

    private static Document document(Object value) {
        if (value instanceof Document document) return document;
        if (value instanceof Map<?, ?> map) {
            Document result = new Document();
            map.forEach((key, item) -> result.put(String.valueOf(key), item));
            return result;
        }
        return new Document();
    }

    private static boolean truthy(Object value) {
        if (value == null || Boolean.FALSE.equals(value)) return false;
        if (value instanceof Number number) return number.doubleValue() != 0;
        return !(value instanceof String text) || !text.isEmpty();
    }

    private static boolean active(Document egress) {
        Object status = egress.get("status");
        return "EGRESS_ACTIVE".equals(status) || "EGRESS_STARTING".equals(status)
                || status instanceof Number number && (number.intValue() == 0 || number.intValue() == 1);
    }

    private static Map<String, Object> success(String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("message", message);
        body.put("data", data);
        return body;
    }

    private static Map<String, Object> failure(String message) {
        return Map.of("success", false, "message", message);
    }

    private static String message(RuntimeException failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
