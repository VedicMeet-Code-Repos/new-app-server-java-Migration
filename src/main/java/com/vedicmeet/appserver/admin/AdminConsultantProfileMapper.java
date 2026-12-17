package com.vedicmeet.appserver.admin;

import org.bson.Document;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

/** Pure mapping from the pinned consultant-service.js admin create/update methods. */
final class AdminConsultantProfileMapper {
    private static final Map<String, String> DETAIL_FIELDS = new LinkedHashMap<>();
    static {
        DETAIL_FIELDS.put("mobile", "phone"); DETAIL_FIELDS.put("email", "email"); DETAIL_FIELDS.put("countryCode", "phonePrefix");
        for (String field : List.of("gender", "dob", "problems", "address", "city", "state", "country")) DETAIL_FIELDS.put(field, field);
        DETAIL_FIELDS.put("pincode", "zip");
    }
    static Document create(Map<String, Object> input, String userId, String referId, String image, Date now) {
        Document result = new Document(input);
        if (input.containsKey("userName")) result.put("accountName", input.get("userName")); else result.remove("accountName");
        result.put("availability", new Document()); result.put("availabilitySessions", new Document()); result.put("consType", "");
        result.put("deviceToken", List.of()); result.put("deviceType", "android");
        result.put("education", new Document("highestQualification", "").append("degreeDiploma", "").append("college", "").append("certificate", List.of()));
        for (String field : List.of("emergencyCall", "freeTrailOffer", "greenTick", "inEventTakeCall", "isAvailabilityCopyToMonthly",
                "isAvailabilityCopyToWeekly", "isLiveOngoing", "isOnline", "isCallLive", "isChatLive", "isVideoLive")) result.put(field, false);
        result.put("isFake", null);
        result.put("limit", new Document("flags", new Document("max", 0).append("current", 0))
                .append("liveSessions", new Document("max", 0).append("current", 0)).append("missedCallCount", 0));
        for (String field : List.of("rating", "reviewFlagCount", "totalOrders", "wallet")) result.put(field, 0);
        result.put("sessionNextAvailableTime", new Document("isChatLive", null).append("isVoiceLive", null).append("isVideoLive", null));
        result.put("quickStats", new Document());
        result.put("boostSessionsStatus", new Document("isVoiceLive", false).append("isChatLive", false).append("isVideoLive", false));
        result.put("sessionsStatus", new Document("canGoOffline", false).append("isChatLive", false).append("isVoiceLive", false)
                .append("isVideoLive", false).append("isGoLive", false));
        result.put("logs", new Document("app", List.of())); result.put("created_at", now);
        normalizeCommon(result);
        if (truthy(input.get("highestQualification"))) result.put("qualification", "");
        if (truthy(input.get("price"))) result.put("price", new Document("default", input.get("price")).append("privateCallOnLive", 29).append("platformShare", 50));
        result.put("referId", referId); result.put("lastPriceChangeDate", now); result.put("userId", userId);
        Document details = new Document();
        for (Map.Entry<String, String> field : DETAIL_FIELDS.entrySet()) {
            if ("countryCode".equals(field.getKey()) || "dob".equals(field.getKey())) continue;
            if (input.containsKey(field.getKey())) details.put(field.getValue(), input.get(field.getKey()));
        }
        details.put("phonePrefix", "91"); details.put("dateOfBirth", date(input.get("dateOfBirth")));
        result.put("details", details);
        result.put("device", new Document("fcmToken", truthy(input.get("fcmToken")) ? List.of(input.get("fcmToken")) : List.of())
                .append("uuid", truthy(input.get("uuid")) ? List.of(input.get("uuid")) : List.of()).append("lastDevice", truthy(input.get("lastDevice")) ? input.get("lastDevice") : ""));
        result.put("isAdminVerify", false); result.put("status", true); result.put("isDeleted", false); result.put("isActive", "offline");
        result.put("certificate", List.of());
        if (image != null) result.put("profileImage", image);
        return result;
    }

    static Document update(Map<String, Object> input, Document existing, String image, String profileImage) {
        Document result = new Document(input); normalizeCommon(result);
        if (truthy(input.get("qualification")) && !"Others".equals(input.get("qualification"))) result.put("highestQualification", "");
        if (truthy(input.get("price"))) {
            Document price = copy(existing.get("price")); price.put("default", input.get("price")); result.put("price", price);
        }
        Document details = copy(existing.get("details"));
        DETAIL_FIELDS.forEach((source, target) -> { if (truthy(input.get(source))) details.put(target, input.get(source)); });
        if (truthy(input.get("dateOfBirth"))) details.put("dateOfBirth", date(input.get("dateOfBirth")));
        result.put("details", details);
        // Node throws when these arrive without input.device. Merge the existing device instead;
        // device fields that the request did not edit must never be erased.
        Document device = copy(existing.get("device")); boolean changed = false;
        for (String field : List.of("fcmToken", "uuid", "lastDevice")) if (truthy(input.get(field))) {
            device.put(field, "lastDevice".equals(field) ? input.get(field) : List.of(input.get(field))); changed = true;
        }
        if (changed) result.put("device", device);
        if (image != null) result.put("image", image);
        if (profileImage != null) result.put("profileImage", profileImage);
        return result;
    }

    static Document partialSet(Document mapped, Document existing) {
        Document set = new Document();
        mapped.forEach((field, value) -> {
            if (Set.of("details", "price", "device").contains(field) && value instanceof Document nested && existing.get(field) instanceof Document before) {
                nested.forEach((key, item) -> { if (!Objects.equals(before.get(key), item)) set.put(field + "." + key, item); });
            } else set.put(field, value);
        });
        return set;
    }
    private static void normalizeCommon(Document input) {
        Object score = input.get("score");
        if (!truthy(score)) input.put("score", 0);
        else {
            var match = java.util.regex.Pattern.compile("^[\\s]*([+-]?\\d+)").matcher(score.toString());
            if (!match.find()) input.put("score", null);
            else {
                double number = Double.parseDouble(match.group(1));
                if (!Double.isFinite(number)) input.put("score", null);
                else if (number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE) input.put("score", (int) number);
                else input.put("score", number);
            }
        }
        if ("No".equals(input.get("otherOnlinePlatformWork"))) { input.put("onlinePlatformWork", ""); input.put("onlinePlatformName", ""); }
        for (String key : List.of("otherSkills", "primarySkills", "language", "expertise")) {
            if (truthy(input.get(key)) && input.get(key) instanceof String value) input.put(key, List.of(value));
        }
    }
    static boolean truthy(Object value) {
        if (value == null || Boolean.FALSE.equals(value)) return false;
        if (value instanceof Number number) return number.doubleValue() != 0 && !Double.isNaN(number.doubleValue());
        return !(value instanceof String string) || !string.isEmpty();
    }
    private static Document copy(Object value) { return value instanceof Map<?, ?> map ? new Document((Map<String, Object>) map) : new Document(); }
    private static Date date(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        try { return Date.from(value.toString().length() == 10 ? LocalDate.parse(value.toString()).atStartOfDay().toInstant(ZoneOffset.UTC) : Instant.parse(value.toString())); }
        catch (RuntimeException invalid) { throw new IllegalArgumentException("Invalid dateOfBirth"); }
    }
}
