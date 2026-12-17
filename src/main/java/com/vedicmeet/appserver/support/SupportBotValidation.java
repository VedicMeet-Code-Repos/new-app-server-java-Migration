package com.vedicmeet.appserver.support;

import com.vedicmeet.appserver.web.JoiValidation;
import com.vedicmeet.appserver.web.ValidationException;
import java.util.*;

/** Declaration order and nullable/empty allowances match support-validation.js. */
final class SupportBotValidation {
    private SupportBotValidation() { }
    static void check(Map<String, Object> input) {
        for (String key : List.of("consultationId", "transactionId", "waitlistId")) string(input, key, true, false);
        if (input.containsKey("input") && !(input.get("input") instanceof Map<?, ?>)) throw new ValidationException("\"input\" must be of type object");
    }
    static void ticket(Map<String, Object> input) {
        for (String key : List.of("mainCategory", "subCategory", "selectedQuery", "selectedQueryCode")) {
            if (input.containsKey(key) && input.get(key) == null) throw new ValidationException("\"" + key + "\" must be a string");
            JoiValidation.requireString(input, key);
        }
        string(input, "associatedWaitlistId", true, true); string(input, "associatedPaymentId", true, true); string(input, "comments", true, false);
        Set<String> known = Set.of("mainCategory", "subCategory", "selectedQuery", "selectedQueryCode", "associatedWaitlistId", "meta", "associatedPaymentId", "checkSnapshot", "checkInput", "comments", "file");
        for (String key : input.keySet()) if (!known.contains(key)) throw new ValidationException("\"" + key + "\" is not allowed");
    }
    private static void string(Map<String, Object> input, String key, boolean empty, boolean nullable) {
        if (!input.containsKey(key)) return;
        Object value = input.get(key); if (value == null && nullable) return;
        if (!(value instanceof String s)) throw new ValidationException("\"" + key + "\" must be a string");
        if (!empty && s.isEmpty()) throw new ValidationException("\"" + key + "\" is not allowed to be empty");
    }
}
