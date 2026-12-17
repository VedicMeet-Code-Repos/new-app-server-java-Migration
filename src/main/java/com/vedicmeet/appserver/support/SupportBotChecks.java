package com.vedicmeet.appserver.support;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.*;

import static com.vedicmeet.appserver.support.SupportBotValues.*;

/** Whitelisted READ-ONLY support checks ported from support-checks/*.js. Never settles/refunds money. */
@Service
public class SupportBotChecks {
    private record Handler(String kind, String mode) { }
    private static final Map<String, Handler> REGISTRY = registry();
    private final SupportBotStore store;
    private final SupportBotReadsService reads;
    private final Clock clock;
    private final Locale displayLocale;
    private final ZoneId displayZone;
    @Autowired public SupportBotChecks(SupportBotStore store, SupportBotReadsService reads,
            @Value("${vedicmeet.support.display-locale:en-US}") String locale,
            @Value("${vedicmeet.support.display-zone:UTC}") String zone) {
        this(store, reads, Clock.systemUTC(), Locale.forLanguageTag(locale), ZoneId.of(zone));
    }
    SupportBotChecks(SupportBotStore store, SupportBotReadsService reads, Clock clock) { this(store, reads, clock, Locale.US, ZoneOffset.UTC); }
    SupportBotChecks(SupportBotStore store, SupportBotReadsService reads, Clock clock, Locale locale, ZoneId zone) {
        this.store = store; this.reads = reads; this.clock = clock; this.displayLocale = locale; this.displayZone = zone;
    }
    private String shortDate(Object value) { return SupportBotValues.shortDate(value, displayLocale, displayZone); }
    private String indiaDate(Object value) { return SupportBotValues.indiaDate(value, displayZone); }
    private static Map<String, Handler> registry() {
        Map<String, Handler> result = new LinkedHashMap<>();
        for (String key : List.of("CHAT_CONSULTATION_RELATED", "CHAT_CONSULTATION")) result.put(key, new Handler("duration", "chat"));
        for (String key : List.of("CALL_CONSULTATION_RELATED", "CALL_DURATION_MISMATCH")) result.put(key, new Handler("duration", "call"));
        result.put("BOTH_CONSULTATION_RELATED", new Handler("duration", "both")); result.put("CHAT_HISTORY", new Handler("history", "chat"));
        for (String key : List.of("BOTH_HISTORY", "HISTORY_CHECK")) result.put(key, new Handler("history", "both"));
        for (String key : List.of("PAYMENT_PENDING", "PAYMENT_STATUS")) result.put(key, new Handler("payment", ""));
        for (String key : List.of("REFUND_STATUS", "PAYMENT_REFUND")) result.put(key, new Handler("refund", ""));
        for (String key : List.of("OFFER_STATUS", "USER_OFFER_STATUS", "OFFER_CHECK")) result.put(key, new Handler("offer", ""));
        return Map.copyOf(result);
    }
    public boolean supported(String key) { return REGISTRY.containsKey(key); }
    public boolean requiresSelection(String key) { return List.of("duration", "history", "refund").contains(REGISTRY.get(key).kind()); }
    public String label(String key) {
        Handler handler = REGISTRY.get(key);
        if (handler.kind().equals("refund")) return "Select the consultation for refund verification";
        if (handler.kind().equals("history")) return handler.mode().equals("chat") ? "Select the chat consultation you are looking for" : "Select the consultation you are looking for";
        return handler.mode().equals("both") ? "Select the consultation" : "Select the " + handler.mode() + " consultation";
    }

    public List<Map<String, Object>> options(String key, Object userId) {
        try {
            if (!truth(userId)) return List.of();
            Handler handler = REGISTRY.get(key);
            Document owner = owner("user_id", userId), mode = new Document();
            if (handler.mode().equals("chat")) mode.append("session_info.mode", "chat").append("session_info.callModeCourier", new Document("$ne", "exotel"));
            if (handler.mode().equals("call")) mode.put("$or", List.of(new Document("session_info.mode", "audio"), new Document("session_info.callModeCourier", "exotel")));
            // Node spread overwrites the owner's $or for call mode. Keep BOTH constraints; never leak another account's options.
            Document filter = mode.isEmpty() ? owner : new Document("$and", List.of(owner, mode));
            List<Map<String, Object>> result = new ArrayList<>();
            for (Document row : store.find(Collections.WAITLISTS, filter, NEWEST, 5, null)) {
                Map<String, Object> profile = profile(row);
                String name = text(profile.get("name")), image = text(profile.get("image"));
                if (handler.kind().equals("refund")) {
                    Object amount = at(row, "onCompletion.amountToDeduct");
                    String charge = amount != null ? fixed(amount) : truth(at(row, "session_info.price")) ? text(at(row, "session_info.price")) + " coins" : "0";
                    Map<String, Object> entry = map("id", text(row.get("_id")), "title", name + " Consultation", "subtitle", shortDate(row.get("createdAt")) + " | Charge: ₹" + charge + " | Status: " + text(or(row.get("status"), "completed")),
                            "consultantName", name, "profileImage", image, "charge", charge, "date", row.get("createdAt"), "rawItem", row);
                    if (row.containsKey("status")) entry.put("status", row.get("status")); result.add(entry);
                } else {
                    String modeLabel = audio(row, false) ? "Call" : "Chat", duration = duration(row), charge = charged(row);
                    Map<String, Object> raw = new LinkedHashMap<>(row); raw.put("consultant", List.of(map("accountName", name, "profileImage", image)));
                    result.add(map("id", text(row.get("_id")), "title", name + " (" + modeLabel.toUpperCase(Locale.ROOT) + ")",
                            "subtitle", shortDate(row.get("createdAt")) + " | " + duration + " | ₹" + charge,
                            "consultantName", name, "profileImage", image, "mode", modeLabel, "status", or(row.get("status"), "completed"),
                            "duration", duration, "charge", charge, "date", row.get("createdAt"), "rawItem", raw));
                }
            }
            return result;
        } catch (RuntimeException failure) { return List.of(); }
    }

    public Map<String, Object> run(String key, Object userId, Map<String, Object> input) {
        Handler handler = REGISTRY.get(key);
        if (handler == null) throw new IllegalArgumentException("Unsupported support check");
        try {
            return switch (handler.kind()) {
                case "payment" -> payments(userId);
                case "offer" -> offers(userId);
                case "refund" -> refund(userId, input);
                default -> session(handler, userId, input);
            };
        } catch (RuntimeException failure) {
            String message = switch (handler.kind()) {
                case "payment" -> "Could not verify payment status right now. Please raise a ticket below.";
                case "offer" -> "We could not fetch your offer status right now. Please try again later.";
                case "refund" -> "Could not verify refund status right now. Please raise a ticket.";
                case "history" -> "We could not verify your consultation history right now. Please raise a ticket below.";
                default -> "We could not verify this consultation right now. Please raise a ticket.";
            };
            return response("error", message, Map.of());
        }
    }

    private Map<String, Object> session(Handler handler, Object userId, Map<String, Object> input) {
        Object selected = input.get("consultationId");
        if (!truth(selected) || !ObjectId.isValid(text(selected))) return response("not_found", null, Map.of());
        Document row = store.first(Collections.WAITLISTS, owner("user_id", userId).append("_id", new ObjectId(text(selected))), null);
        if (row == null) return response("not_found", handler.kind().equals("history")
                ? "We could not locate this consultation record in your account history." : "We could not find this consultation session record on your account.", map("consultationId", selected));
        if (handler.kind().equals("duration")) {
            Instant created = instant(row.get("createdAt"));
            if (created != null && created.isBefore(clock.instant().minus(Duration.ofDays(7)))) return response("not_eligible", "This consultation is outside the eligible 7-day dispute window. If you still need help, please raise a ticket below.", map("reason", "Older than 7 days"));
            return durationCheck(row, selected);
        }
        String name = text(profile(row).get("name")), mode = audio(row, false) ? "Call" : "Chat", dur = duration(row), amount = "₹" + charged(row);
        String status = capital(or(row.get("status"), "completed")), date = indiaDate(or(row.get("createdAt"), Date.from(clock.instant())));
        Map<String, Object> data = map("consultationId", selected, "consultantName", name, "mode", mode, "duration", dur, "amount", amount, "status", status, "date", date);
        return response("ok", "We found your " + mode + " consultation with " + name + " on " + date + " recorded in our system.\n\n• Mode: " + mode + "\n• Consultant: " + name + "\n• Duration: " + dur + "\n• Amount: " + amount + "\n• Status: " + status + "\n\nYou can view full details in Profile → Consultation History. If it is still missing on your screen, please raise a ticket below.", data);
    }
    private Map<String, Object> durationCheck(Document row, Object selected) {
        double price = number(or(at(row, "session_info.price"), 0)); String coins = charged(row);
        Object seconds = at(row, "onCompletion.callDurationInSeconds"); if (seconds == null) seconds = at(row, "onCompletion.duration");
        double actual = number(seconds) > 0 ? Math.ceil(number(seconds) / 60) : Math.ceil(number(or(row.get("requested_time"), 0)) / 60);
        double billed = price > 0 ? round(number(coins) / price) : actual, diff = Math.max(0, billed - actual);
        Object offer = "No offer applied";
        if (truth(row.get("coupon"))) {
            offer = or(at(row, "coupon.couponCode"), at(row, "coupon.description"), at(row, "coupon.title"), "Offer Applied");
            if (truth(at(row, "coupon.discount"))) offer = text(offer) + " (" + text(at(row, "coupon.discount")) + "% OFF)";
        }
        String disconnect = null;
        if (row.get("logs") instanceof List<?> logs) for (int i = logs.size() - 1; i >= 0; i--) {
            Object ended = at(logs.get(i), "callEndedBy"); if (!truth(ended)) continue;
            disconnect = switch (text(ended).trim().toLowerCase(Locale.ROOT)) {
                case "user" -> "Disconnected by User"; case "cons", "consultant" -> "Disconnected by Consultant";
                case "system" -> "Disconnected by System"; case "admin" -> "Disconnected by Admin"; default -> "Disconnected by " + text(ended);
            }; break;
        }
        if (disconnect == null) disconnect = switch (text(row.get("status"))) {
            case "completed" -> "Normal Disconnect"; case "canceled", "cancelled" -> "User Canceled"; case "missed" -> "Missed Call";
            default -> text(or(row.get("status"), "Session Completed"));
        };
        Map<String, Object> data = map("diff", diff, "billedMinutes", billed, "actualMinutes", actual, "duration", duration(row),
                "consultantFees", price > 0 ? "₹" + text(at(row, "session_info.price")) + "/min" : "N/A", "amount", "₹" + coins,
                "offer", offer, "disconnectReason", disconnect, "consultationId", selected);
        return response(diff > 0 ? "issue_found" : "ok", (diff > 0 ? "We found a difference of {{diff}} min in your consultation." : "The recorded consultation duration matches the billed amount.")
                + "\n\n• Duration: {{duration}}\n• Consultant Fees: {{consultantFees}}\n• Amount: {{amount}}\n• Offer: {{offer}}\n• Disconnect Reason: {{disconnectReason}}", data);
    }

    private Map<String, Object> payments(Object userId) {
        if (!truth(userId)) return response("not_found", "We could not find your user account details. Please ensure you are logged in or raise a ticket below.", Map.of());
        List<Document> rows = store.find(Collections.TRANSACTIONS, owner("userId", userId), NEWEST, 5, null);
        if (rows.isEmpty()) return response("not_found", "We could not find any recharge transactions on this account. If you recharged recently under a different number or account, please check that account or raise a ticket below.", map("transactions", List.of()));
        boolean initiated = false, completed = false, failed = false;
        List<Map<String, Object>> formatted = new ArrayList<>(); StringBuilder message = new StringBuilder("Here is the status of your recent recharge transactions:\n\n");
        for (Document row : rows) {
            String raw = text(or(row.get("status"), "INITIATED")).toUpperCase(Locale.ROOT).trim();
            String gateway = truth(row.get("paymentGateway")) ? capital(text(row.get("paymentGateway")).toLowerCase(Locale.ROOT)) : "Razorpay";
            String label, note;
            if (List.of("COMPLETED", "SUCCESS").contains(raw)) { completed = true; label = "Completed"; note = "Your wallet has been credited successfully."; }
            else if (List.of("INITIATED", "PENDING").contains(raw)) { initiated = true; label = "Initiated"; note = "Once your payment is confirmed on " + gateway + ", your wallet will be credited automatically."; }
            else if (List.of("FAILED", "FAILURE").contains(raw)) { failed = true; label = "Failed"; note = "Payment failed. If money was deducted, your bank will refund it within 5-7 business days."; }
            else { label = raw; note = "Transaction is currently being processed."; }
            Object amount = or(row.get("paidAmount"), row.get("rechargeAmount"), row.get("baseAmount"), 0), coins = or(row.get("coins"), 0);
            String date = indiaDate(or(row.get("createdAt"), row.get("orderCreatedDate"), Date.from(clock.instant())));
            int index = formatted.size() + 1;
            formatted.add(map("index", index, "id", text(row.get("_id")), "amount", amount, "coins", coins, "status", label,
                    "date", date, "gateway", gateway, "note", note, "rawStatus", raw));
            message.append(index).append(". ₹").append(text(amount)).append(" Recharge").append(truth(coins) ? " (" + text(coins) + " Coins)" : "")
                    .append("\n• Date: ").append(date).append("\n• Status: ").append(label).append("\n• Note: ").append(note).append("\n\n");
        }
        message.append("If your transaction status is still not updated after some time, please raise a ticket below.");
        return response(initiated ? "pending_gateway" : failed && !completed ? "issue_found" : "ok", message.toString().trim(),
                map("transactions", formatted, "latestStatus", formatted.get(0).get("status"), "hasInitiated", initiated, "hasCompleted", completed, "hasFailed", failed));
    }

    private Map<String, Object> refund(Object userId, Map<String, Object> input) {
        Object selected = input.get("consultationId");
        if (!truth(selected) || !ObjectId.isValid(text(selected))) return response("not_found", null, Map.of());
        Document row = store.first(Collections.WAITLISTS, owner("user_id", userId).append("_id", new ObjectId(text(selected))), null);
        if (row == null) return response("not_found", "We could not find this consultation record on your account.", map("consultationId", selected));
        Object amount = or(at(row, "onCompletion.amountToDeduct"), 0);
        if (ObjectId.isValid(text(userId))) {
            try {
                List<Document> references = new ArrayList<>(List.of(new Document("waitlistId", new ObjectId(text(selected)))));
                if (ObjectId.isValid(text(row.get("consultantformrequestId")))) references.add(id(row.get("consultantformrequestId")));
                Document form = store.first(Collections.CONSULTANT_FORM_REQUESTS, new Document("userId", new ObjectId(text(userId))).append("$or", references), null);
                if (truth(at(form, "isAmountRefunded"))) return response("refund_processed", null, map("amount", or(at(form, "refundDetail.refundAmount"), amount),
                        "date", shortDate(or(at(form, "refundDetail.refundDate"), Date.from(clock.instant()))), "consultationId", selected));
            } catch (RuntimeException ignored) { /* Node treats optional form lookup as best effort. */ }
            try {
                Document filter = new Document("userId", new ObjectId(text(userId))).append("transactionFor", new Document("$in", List.of("refund", "wallet_refund")));
                if (truth(row.get("createdAt"))) filter.put("createdAt", new Document("$gte", Date.from(instant(row.get("createdAt")))));
                Document tx = store.first(Collections.WALLET_TRANSACTIONS, filter, null);
                // Source is not session-specific; this is support guidance, never a verified refund instruction.
                if (tx != null) return response("refund_processed", null, map("amount", or(tx.get("coins"), amount), "date", shortDate(or(tx.get("createdAt"), Date.from(clock.instant()))), "consultationId", selected));
            } catch (RuntimeException ignored) { /* Source best-effort ledger lookup. */ }
        }
        if (List.of("canceled", "missed").contains(text(row.get("status")))) return response("refund_in_review", null, map("amount", amount, "consultationId", selected));
        Map<String, Object> data = map("amount", amount, "consultationId", selected); if (row.containsKey("status")) data.put("status", row.get("status"));
        return response("ok", null, data);
    }

    private Map<String, Object> offers(Object userId) {
        if (!truth(userId) || !ObjectId.isValid(text(userId))) return response("not_found", "User not found. Please log in to check your offers.", Map.of());
        Document uid = new Document("userId", new ObjectId(text(userId))), sorted = new Document("updatedAt", -1);
        List<Map<String, Object>> active = offerItems(store.find(Collections.USER_OFFER_STATES, new Document(uid).append("isActive", true).append("isExhausted", false), sorted, 0, null), true);
        List<Map<String, Object>> used = offerItems(store.find(Collections.USER_OFFER_STATES, new Document(uid).append("$or", List.of(new Document("isExhausted", true), new Document("timesUsed", new Document("$gt", 0)))), sorted, 0, null), false);
        String activeText = active.isEmpty() ? "No active offer or coupon is currently Available." : String.join("\n", active.stream().map(item -> "• " + text(item.get("name"))).toList());
        String usedText = used.isEmpty() ? "None" : String.join("\n", used.stream().map(item -> "• " + text(item.get("name")) + " (Used " + text(item.get("timesUsed")) + " time" + (number(item.get("timesUsed")) > 1 ? "s" : "") + (truth(item.get("lastUsedAt")) ? " on " + shortDate(item.get("lastUsedAt")) : "") + ")").toList());
        return response("ok", "Here is your offer summary:\n\n🎉 Active Offer / Coupon:\n" + activeText + "\n\n✅ Used Offers / Coupons:\n" + usedText,
                map("activeItems", active, "activeItem", active.isEmpty() ? null : active.get(0), "activeText", activeText, "usedItems", used, "usedText", usedText));
    }
    private List<Map<String, Object>> offerItems(List<Document> states, boolean active) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Document state : states) {
            if (!truth(state.get("offerRuleId"))) continue;
            Document rule = store.first(Collections.OFFER_RULES, id(state.get("offerRuleId")), null), variant = null;
            Object variantId = state.get("variantId");
            if (!truth(variantId) && at(rule, "variants") instanceof List<?> variants && !variants.isEmpty()) variantId = variants.get(0);
            if (truth(variantId)) variant = store.first(Collections.OFFER_VARIANTS, id(variantId), null);
            Map<String, Object> item = map("type", "OFFER", "name", offerLabel(rule, variant));
            if (active) { item.put("description", or(at(rule, "description"), "")); item.put("variant", or(at(variant, "name"), "")); item.put("state", state); }
            else { item.put("timesUsed", or(state.get("timesUsed"), 1)); if (state.containsKey("lastUsedAt") || state.containsKey("updatedAt")) item.put("lastUsedAt", or(state.get("lastUsedAt"), state.get("updatedAt"))); if (state.containsKey("isExhausted")) item.put("isExhausted", state.get("isExhausted")); }
            result.add(item);
        }
        return result;
    }
    static String offerLabel(Document rule, Document variant) {
        if (variant != null) {
            double minutes = truth(variant.get("duration")) ? round(number(variant.get("duration")) / 60) : 0;
            String duration = minutes > 0 ? " (First " + text(minutes) + " mins)" : "", price = variant.containsKey("price") ? variant.get("price") == null ? "null" : text(variant.get("price")) : "undefined";
            String type = text(variant.get("type"));
            if (type.equals("PER_MINUTE")) return "₹" + price + "/min" + duration;
            if (type.equals("PERCENT")) return price + "% OFF" + duration;
            if (type.equals("FIXED")) return "₹" + price + " Flat" + duration;
        }
        if (truth(at(rule, "description"))) return text(at(rule, "description"));
        if (truth(at(rule, "name"))) return text(at(rule, "name")).replaceFirst("(?i)^[A-Z0-9_-]+\\s*[—–-]\\s*", "").trim();
        return "Special Offer";
    }
    private Map<String, Object> profile(Document row) {
        try { return reads.profile(ObjectId.isValid(text(row.get("consultant_id"))) ? store.first(Collections.CONSULTANTS, id(row.get("consultant_id")), new Document("name", 1).append("userName", 1).append("profileImage", 1)) : null); }
        catch (RuntimeException ignored) { return reads.profile(null); }
    }
    private Map<String, Object> response(String outcome, String message, Object data) {
        Map<String, Object> result = map("outcome", outcome, "data", data); if (message != null) result.put("message", message); return result;
    }
}
