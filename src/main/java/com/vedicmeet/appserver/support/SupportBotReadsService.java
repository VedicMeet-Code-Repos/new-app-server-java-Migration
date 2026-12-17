package com.vedicmeet.appserver.support;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.stereotype.Service;

import java.util.*;

import static com.vedicmeet.appserver.support.SupportBotValues.*;

@Service
public class SupportBotReadsService {
    private final SupportBotStore store;
    private final String mediaUrl;
    public SupportBotReadsService(SupportBotStore store, AppConstants constants) { this.store = store; this.mediaUrl = constants.mediaUrl; }

    public List<Map<String, Object>> consultations(Object actorId, String filterMode) {
        Document filter = new Document("user_id", text(actorId));
        String normalized = text(filterMode).trim().toLowerCase(Locale.ROOT);
        if (List.of("call", "audio", "voice").contains(normalized)) {
            filter.put("$or", List.of(new Document("session_info.mode", new Document("$in", List.of("audio", "call", "voice"))),
                    new Document("session_info.callModeCourier", "exotel"), new Document("session_info.callModeCourier", "livekit")));
        } else if ("chat".equals(normalized)) {
            filter.put("session_info.mode", "chat"); filter.put("session_info.callModeCourier", new Document("$nin", List.of("exotel", "livekit")));
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Document row : store.find(Collections.WAITLISTS, filter, NEWEST, 5, null)) {
            Document consultant = truth(row.get("consultant_id")) ? store.first(Collections.CONSULTANTS, id(row.get("consultant_id")),
                    new Document("name", 1).append("userName", 1).append("profileImage", 1)) : null;
            Map<String, Object> profile = profile(consultant);
            double minutes = round(number(or(row.get("requested_time"), 0)) / 60);
            Map<String, Object> raw = new LinkedHashMap<>(row); raw.put("consultant", List.of(map("accountName", profile.get("name"), "profileImage", profile.get("image"))));
            Map<String, Object> entry = map("id", row.get("_id"), "date", row.get("createdAt"), "consultantName", profile.get("name"),
                    "profileImage", profile.get("image"), "mode", audio(row, true) ? "Call" : "Chat", "duration", text(minutes) + "m",
                    "charge", minutes * number(or(at(row, "session_info.price"), 0)), "rawItem", raw);
            if (row.containsKey("status")) entry.put("status", row.get("status"));
            if (row.containsKey("session_info")) entry.put("session_info", row.get("session_info"));
            result.add(entry);
        }
        return result;
    }
    public List<Map<String, Object>> payments(Object actorId) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Document row : store.find(Collections.WALLET_TRANSACTIONS, new Document("userId", actorId), NEWEST, 5, null)) {
            String reason = text(row.get("transactionFor"));
            boolean credit = List.of("topup", "refund", "wallet_refund", "wallet_add").contains(reason)
                    || row.get("transactionType") instanceof Number n && n.doubleValue() == 0;
            Object title = switch (reason) {
                case "topup", "wallet_add" -> "Recharge";
                case "refund", "wallet_refund" -> "Refund";
                case "consult", "session_book" -> "Consultation Deduction";
                case "gift" -> "Gift Deduction";
                default -> or(row.get("walletDeductReason"), row.get("walletAddReason"), credit ? "Recharge" : "Deduction");
            };
            String label = reason.isEmpty() ? credit ? "Credit" : "Debit"
                    : reason.substring(0, 1).toUpperCase(Locale.ROOT) + reason.substring(1).replaceFirst("_", " ");
            Map<String, Object> item = map("id", row.get("_id"), "title", title,
                    "amount", or(row.get("coins"), row.get("totalAmountPayToPlateform"), 0), "type", credit ? "Credit" : "Debit",
                    "status", label, "transactionId", or(row.get("transactionId"), row.get("_id")), "date", row.get("createdAt"));
            if (row.containsKey("transactionType")) item.put("transactionType", row.get("transactionType"));
            if (row.containsKey("transactionFor")) item.put("transactionFor", row.get("transactionFor"));
            result.add(item);
        }
        return result;
    }
    Map<String, Object> profile(Document consultant) {
        Object name = consultant == null ? "Consultant" : or(consultant.get("name"), consultant.get("userName"), "Consultant");
        String image = consultant == null ? "" : text(consultant.get("profileImage"));
        if (!image.isEmpty() && !image.startsWith("http")) image = mediaUrl + image;
        return map("name", name, "image", image);
    }
}
