package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.admin.AdminCountTrackingService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.media.MediaUploadService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

import static com.vedicmeet.appserver.support.SupportBotValues.*;

@Service
public class SupportBotTicketService {
    private final SupportBotTicketStore tickets;
    private final SupportBotStore reads;
    private final MediaUploadService media;
    private final ChatServerClient chat;
    private final AdminCountTrackingService tracking;
    private final ObjectMapper mapper;
    private final String mediaUrl;
    public SupportBotTicketService(SupportBotTicketStore tickets, SupportBotStore reads, MediaUploadService media,
            ChatServerClient chat, AdminCountTrackingService tracking, ObjectMapper mapper, AppConstants constants) {
        this.tickets = tickets; this.reads = reads; this.media = media; this.chat = chat; this.tracking = tracking;
        this.mapper = mapper; this.mediaUrl = constants.mediaUrl;
    }
    public Map<String, Object> raise(Map<String, Object> input, Document user, String actorRole, MultipartFile file) {
        boolean cons = role(actorRole).equals("cons"); Object actor = user.get("_id");
        String target = text(or(input.get("associatedWaitlistId"), input.get("associatedPaymentId"), "general"));
        String dedupe = text(actor) + ":" + text(or(input.get("selectedQueryCode"), "GEN")) + ":" + target;
        Document old = tickets.existing(dedupe); if (old != null) return result(old, true);
        // Associated records must belong to the authenticated actor; client checkSnapshot is not proof.
        Object waitlist = association(input.get("associatedWaitlistId"), Collections.WAITLISTS, cons ? "consultant_id" : "user_id", actor, true);
        Object payment = association(input.get("associatedPaymentId"), Collections.WALLET_TRANSACTIONS, cons ? "consultantId" : "userId", actor, false);
        Object meta = json(input.get("meta")), checkInput = json(input.get("checkInput")), snapshotInput = json(input.get("checkSnapshot"));
        Object snapshot = null;
        if (snapshotInput instanceof Map<?, ?> snapshotMap) {
            Object outcome = snapshotMap.get("outcome");
            if (outcome != null && !(outcome instanceof String || outcome instanceof Number || outcome instanceof Boolean)) {
                throw new IllegalArgumentException("Invalid support check outcome");
            }
            snapshot = map("outcome", outcome == null ? null : text(outcome), "data", snapshotMap.containsKey("data") ? snapshotMap.get("data") : Map.of());
        }
        String screenshot = file == null ? "" : media.upload(file, "support/ticket");
        Date now = new Date();
        Document candidate = new Document("_id", new ObjectId()).append(cons ? "consultantId" : "userId", actor)
                .append("userType", cons ? "cons" : "user").append("mainCategory", input.get("mainCategory")).append("subCategory", input.get("subCategory"))
                .append("selectedQuery", input.get("selectedQuery")).append("selectedQueryCode", input.get("selectedQueryCode"))
                .append("associatedWaitlistId", waitlist).append("associatedPaymentId", payment).append("meta", meta).append("checkInput", checkInput)
                .append("dedupeKey", dedupe).append("comments", or(input.get("comments"), ""))
                .append("screenshotUrl", screenshot).append("title", or(input.get("selectedQuery"), "Support Query"))
                .append("description", or(input.get("comments"), input.get("selectedQuery"))).append("supportType", "QUERY")
                .append("status", "open").append("isResolved", false).append("isAdminReply", false).append("threadId", "").append("language", 1)
                .append("closedAt", null).append("createdAt", now).append("updatedAt", now).append("__v", 0)
                .append("adminReadStatus", map("isRead", false, "readAt", null, "readBy", null, "lastViewedBy", null, "lastViewedAt", null))
                .append("adminMetadata", map("priority", "medium", "tags", List.of(), "notes", "", "assignedTo", null));
        // Mongoose's nested-path assignment ignores nonobject booleans/arrays but retains explicit null.
        if (snapshotInput == null || snapshotInput instanceof Map<?, ?>) candidate.put("checkSnapshot", snapshot);
        SupportBotTicketStore.Admission admission;
        try { admission = admit(candidate); }
        catch (RuntimeException failure) { reconcile(screenshot, actor, "SUPPORT_TICKET_ADMISSION_FAILED"); throw failure; }
        if (admission.existing()) { reconcile(screenshot, actor, "SUPPORT_TICKET_UPLOAD_NOT_ADOPTED"); return result(admission.ticket(), true); }
        Document created = admission.ticket();
        try {
            Document admin = reads.first(Collections.ADMINS, new Document("status", true).append("role", "admin"), null);
            if (admin != null) tracking.trackSupport(text(admin.get("_id")), text(created.get("_id")));
        } catch (RuntimeException ignored) { /* Source post-save tracking is best effort. */ }
        try {
            String image = text(user.get("profileImage"));
            Map<String, Object> response = chat.createThreadSupport(map("user", map("_id", actor, "name", or(user.get("name"), user.get("userName"), cons ? "Consultant" : "User"),
                            "profileImage", image.startsWith("https") ? image : mediaUrl + image),
                    "admin", map("_id", "000000000000000000000000", "name", "Vedicmeet Support", "profileImage", "https://vedicmeet.com/statics/vedic-meet_title-logo.webp"),
                    "ticketNumber", text(created.get("_id"))));
            if (Boolean.TRUE.equals(response.get("success"))) tickets.thread(created, response.get("data"));
        } catch (RuntimeException ignored) { /* Node keeps the ticket on a failed chat-server POST. TLS verification stays ON. */ }
        return result(created, false);
    }
    private Object association(Object raw, String collection, String field, Object actor, boolean mixedId) {
        if (!truth(raw)) return null;
        if (!ObjectId.isValid(text(raw))) throw new IllegalArgumentException("Invalid associated support record");
        Document filter = mixedId ? owner(field, actor) : new Document(field, actor); filter.put("_id", new ObjectId(text(raw)));
        if (reads.first(collection, filter, null) == null) throw new IllegalArgumentException("Associated support record does not belong to this account");
        return new ObjectId(text(raw));
    }
    private Object json(Object value) {
        if (!truth(value)) return new Document();
        if (!(value instanceof String string)) return value;
        try { return mapper.readValue(string, Object.class); } catch (Exception bad) { throw new IllegalArgumentException("Invalid support context JSON"); }
    }
    private Map<String, Object> result(Document ticket, boolean existing) {
        Map<String, Object> response = map("ticketId", text(ticket.get("_id")), "ticketNumber", ticket.get("ticketNumber"), "status", ticket.get("status"),
                "createdAt", ticket.get("createdAt"), "screenshotUrl", ticket.get("screenshotUrl"));
        if (existing) response.put("isExisting", true); return response;
    }
    private void reconcile(String key, Object actor, String reason) {
        try { tickets.unusedUpload(key, actor, reason); }
        catch (RuntimeException failure) { throw new IllegalStateException("Support upload requires reconciliation", failure); }
    }
    private SupportBotTicketStore.Admission admit(Document candidate) {
        for (int attempt = 0; ; attempt++) {
            try { return tickets.admit(candidate); }
            catch (RuntimeException failure) {
                boolean transientAbort = false, unknownCommit = false;
                Throwable cause = failure;
                for (int depth = 0; cause != null && depth < 12; depth++, cause = cause.getCause()) {
                    if (cause instanceof com.mongodb.MongoException mongo) {
                        transientAbort |= mongo.hasErrorLabel("TransientTransactionError");
                        unknownCommit |= mongo.hasErrorLabel("UnknownTransactionCommitResult");
                    }
                }
                // Only a known aborted local transaction may retry. Upload/tracking/chat are not repeated.
                if (attempt >= 2 || !transientAbort || unknownCommit) throw failure;
            }
        }
    }
}
