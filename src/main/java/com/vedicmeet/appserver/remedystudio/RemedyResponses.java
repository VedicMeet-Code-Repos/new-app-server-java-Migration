package com.vedicmeet.appserver.remedystudio;

import org.springframework.http.ResponseEntity;

import java.util.LinkedHashMap;
import java.util.Map;

/** The two envelope helpers of the Node remedy routes (ok/fail), always HTTP 200 except MIN_15_MINUTES_REQUIRED. */
final class RemedyResponses {
    private RemedyResponses() {}

    static Map<String, Object> ok(String message, Object result, boolean withData) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 200);
        body.put("success", true);
        body.put("message", message);
        body.put("result", result == null ? new LinkedHashMap<>() : result);
        if (withData) body.put("data", result == null ? new LinkedHashMap<>() : result);
        return body;
    }

    /** User routes: {@code fail(res, error, 400)}. */
    static Map<String, Object> userFail(RuntimeException error) {
        RemedyFailure known = error instanceof RemedyFailure f ? f : null;
        boolean insufficient = known != null && "INSUFFICIENT_WALLET_BALANCE".equals(known.code())
                || known != null && "INSUFFICIENT_WALLET_BALANCE".equals(known.getMessage());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 400);
        body.put("success", false);
        body.put("errorCode", known == null ? "" : known.code());
        body.put("message", insufficient ? "INSUFFICIENT_WALLET_BALANCE" : message(error));
        body.put("result", known != null && known.result() != null ? known.result() : new LinkedHashMap<>());
        return body;
    }

    /** Consultant routes: MIN_15_MINUTES_REQUIRED is the only HTTP 403. */
    static ResponseEntity<Map<String, Object>> consultantFail(RuntimeException error) {
        RemedyFailure known = error instanceof RemedyFailure f ? f : null;
        boolean min15 = known != null && "MIN_15_MINUTES_REQUIRED".equals(known.code());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", min15 ? 403 : 400);
        body.put("success", false);
        body.put("message", message(error));
        body.put("errorCode", known == null ? "" : known.code());
        Map<String, Object> result = new LinkedHashMap<>();
        if (known != null && known.eligibility() != null) result.put("eligibility", known.eligibility());
        body.put("result", result);
        return ResponseEntity.status(min15 ? 403 : 200).body(body);
    }

    private static String message(RuntimeException error) {
        if (error instanceof RemedyFailure && error.getMessage() != null && !error.getMessage().isEmpty()) {
            return error.getMessage();
        }
        return "Request failed";
    }
}
