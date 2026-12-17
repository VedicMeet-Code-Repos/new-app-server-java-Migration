package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.bson.types.ObjectId;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Source event fields with explicit privacy/size protections. Events are never financial authority. */
public final class EcommerceEventPlan {
    private static final ObjectMapper JSON = new ObjectMapper();
    private EcommerceEventPlan() {}

    public static Map<String,Object> payload(Map<String,Object> body, ObjectId actor,
                                             String deviceHeader, String platformHeader) {
        if (body == null) body = Map.of();
        try {
            if (JSON.writeValueAsBytes(body).length > 65_536) throw new Rejected("STORE_EVENT_TOO_LARGE");
        } catch (Rejected known) { throw known; }
        catch (Exception invalid) { throw new Rejected("INVALID_STORE_EVENT"); }
        Map<String,Object> input = new LinkedHashMap<>();
        // Deliberate security difference: a guest cannot attribute an event to body.userId.
        input.put("userId", actor);
        input.put("eventType", first(body.get("eventType"), body.get("action"), "event"));
        input.put("screen", first(body.get("screen"), ""));
        input.put("productId", id(body.get("productId")));
        input.put("cartItemId", first(body.get("cartItemId"), ""));
        input.put("orderId", id(body.get("orderId")));
        input.put("metadata", scrub(first(body.get("metadata"), new Document()), 0, new int[]{0}));
        input.put("deviceId", first(body.get("device_id"), deviceHeader, ""));
        input.put("platform", first(body.get("platform"), platformHeader, ""));
        Map<String,Integer> limits = Map.of("eventType",128,"screen",512,"cartItemId",256,"deviceId",512,"platform",64);
        limits.forEach((key,limit)-> {
            Object value = input.get(key);
            if (!(value instanceof Map<?,?>) && !(value instanceof List<?>) && string(value).length() > limit)
                throw new Rejected("STORE_EVENT_FIELD_TOO_LONG");
        });
        return input;
    }

    private static Object scrub(Object value, int depth, int[] count) {
        if (depth > 12 || ++count[0] > 2_048) throw new Rejected("STORE_EVENT_TOO_COMPLEX");
        if (value instanceof Map<?,?> map) {
            Map<String,Object> safe = new LinkedHashMap<>();
            for (var entry : map.entrySet()) {
                String key = string(entry.getKey());
                if (key.startsWith("$") || key.contains(".") || key.indexOf('\0') >= 0)
                    throw new Rejected("INVALID_STORE_EVENT_METADATA_KEY");
                String compact = key.replaceAll("[^a-zA-Z0-9]", "").toLowerCase(Locale.ROOT);
                if (compact.matches(".*(password|passwd|secret|token|authorization|credential|apikey|privatekey|cookie).*")) continue;
                safe.put(key, scrub(entry.getValue(), depth+1, count));
            }
            return safe;
        }
        if (value instanceof List<?> values) {
            List<Object> safe = new ArrayList<>();
            for (Object item : values) safe.add(scrub(item, depth+1, count));
            return safe;
        }
        if (value == null || value instanceof String || value instanceof Boolean) return value;
        if (value instanceof Number number && Double.isFinite(number.doubleValue())) return value;
        throw new Rejected("INVALID_STORE_EVENT_METADATA");
    }

    /** Mongoose minimize=true removes empty plain objects, but does not walk arrays here. */
    static void minimize(Map<String,Object> object) {
        for (var entry : new ArrayList<>(object.entrySet())) {
            if (entry.getValue() instanceof Map<?,?> map) {
                Map<String,Object> nested=EcommerceOrderModels.object(map);
                minimize(nested);
                if (nested.isEmpty()) object.remove(entry.getKey()); else object.put(entry.getKey(),nested);
            }
        }
    }
}
