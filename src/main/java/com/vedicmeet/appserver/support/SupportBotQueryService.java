package com.vedicmeet.appserver.support;

import org.bson.Document;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;

import static com.vedicmeet.appserver.support.SupportBotValues.*;

@Service
public class SupportBotQueryService {
    private final SupportBotStore store;
    private final SupportBotChecks checks;
    private final SupportCheckExecutor executor;
    public SupportBotQueryService(SupportBotStore store, SupportBotChecks checks, SupportCheckExecutor executor) {
        this.store = store; this.checks = checks; this.executor = executor;
    }
    public record CheckResult(int status, Map<String, Object> data) { }
    public CheckResult check(String queryCode, Map<String, Object> body, Object actorId, String actorRole) {
        try {
            if (queryCode == null || queryCode.isEmpty()) return new CheckResult(400, map("error", "QUERY_CODE_REQUIRED", "message", "queryCode is required."));
            // Explicit isolation fix: Node omitted the role constraint on this lookup.
            Document query = store.first(SupportBotStore.QUERY_MASTERS,
                    new Document("queryCode", queryCode).append("status", true).append("userType", role(actorRole)), null);
            if (query == null) return new CheckResult(404, map("error", "QUERY_NOT_FOUND", "message", "Support query not found or inactive."));
            if (!SupportBotCatalogService.system(query)) return ok(map("outcome", "ok", "message", query.get("answer"), "data", Map.of(), "canRaiseTicket", false));
            String handler = handler(query);
            if (!checks.supported(handler)) return ok(map("outcome", "unsupported", "message", "This check is currently undergoing maintenance. Please raise a ticket below.", "data", Map.of(), "canRaiseTicket", true));
            Map<String, Object> input = body == null ? Map.of() : body;
            if (checks.requiresSelection(handler) && !truth(input.get("consultationId"))) {
                try {
                    List<Map<String, Object>> options = checks.options(handler, actorId);
                    if (options.isEmpty()) return ok(map("outcome", "no_data", "message", "You don't have any recent records on this account to verify. If you need assistance, please raise a ticket below.", "data", Map.of(), "canRaiseTicket", true));
                    return ok(map("outcome", "input_required", "input", map("field", "consultationId", "label", checks.label(handler), "options", options)));
                } catch (RuntimeException failure) {
                    return ok(map("outcome", "error", "message", "We could not fetch your recent records right now. Please raise a ticket below.", "data", Map.of(), "canRaiseTicket", true));
                }
            }
            try {
                Map<String, Object> result = executor.run(() -> checks.run(handler, actorId, input));
                String outcome = text(result.get("outcome")), message = text(result.get("message"));
                Object data = result.get("data") == null ? Map.of() : result.get("data");
                Object response = at(query, "responses." + outcome);
                boolean ownMessage = "OFFER".equals(query.get("actionType")) || "OFFER_STATUS".equals(handler)
                        || "PAYMENT".equals(query.get("actionType")) || List.of("PAYMENT_STATUS", "PAYMENT_PENDING", "PAYMENT_REFUND").contains(handler);
                if (!ownMessage) {
                    boolean durationMissing = text(response).contains("{{duration}}") && !(data instanceof Map<?, ?> m && m.containsKey("duration"));
                    message = render(truth(result.get("message")) && (!truth(response) || durationMissing) ? result.get("message")
                            : or(response, result.get("message"), ""), data);
                }
                return ok(map("outcome", outcome, "message", or(message, result.get("message"), "Verification complete."),
                        "data", data, "canRaiseTicket", !"ok".equals(outcome)));
            } catch (RuntimeException failure) { return error(); }
        } catch (RuntimeException failure) { return error(); }
    }

    static String handler(Document query) {
        String key = text(query.get("checkKey"));
        String context = (text(query.get("mainCategory")) + " " + text(query.get("subCategory")) + " " + text(query.get("question"))).toLowerCase(Locale.ROOT);
        boolean call = context.contains("call") || context.contains("audio") || context.contains("voice") || context.contains("calling");
        if (call && List.of("CHAT_CONSULTATION_RELATED", "CHAT_DURATION_MISMATCH").contains(key)) key = "CALL_DURATION_MISMATCH";
        if ("OFFER".equals(query.get("actionType")) || List.of("OFFER_STATUS", "USER_OFFER_STATUS", "OFFER_CHECK").contains(key) || key.isEmpty() && context.contains("offer")) key = "OFFER_STATUS";
        if ("PAYMENT".equals(query.get("actionType")) || List.of("PAYMENT_PENDING", "PAYMENT_STATUS", "PAYMENT_REFUND").contains(key)) key = "PAYMENT_STATUS";
        if ("HISTORY".equals(query.get("actionType")) || List.of("CHAT_HISTORY", "BOTH_HISTORY").contains(key)) {
            if ("CHAT_HISTORY".equals(key) || !"BOTH_HISTORY".equals(key) && context.contains("chat") && !context.contains("call") && !context.contains("consultation")) key = "CHAT_HISTORY";
            else if (!"BOTH_HISTORY".equals(key)) key = context.contains("chat") ? "CHAT_HISTORY" : "BOTH_HISTORY";
        }
        return key;
    }
    static String render(Object template, Object data) {
        if (!(template instanceof String text)) return "";
        var matcher = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_]+)\\s*}}").matcher(text);
        return matcher.replaceAll(match -> java.util.regex.Matcher.quoteReplacement(data instanceof Map<?, ?> map ? text(map.get(match.group(1))) : ""));
    }
    private CheckResult ok(Map<String, Object> result) { return new CheckResult(200, result); }
    private CheckResult error() { return ok(map("outcome", "error", "message", "We could not verify this right now. Please raise a ticket.", "data", Map.of(), "canRaiseTicket", true)); }
}
