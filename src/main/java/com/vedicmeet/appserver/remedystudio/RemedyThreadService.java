package com.vedicmeet.appserver.remedystudio;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static com.vedicmeet.appserver.ecommerce.EcommerceValues.first;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.truthy;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.*;

/**
 * Port of the chat-thread half of Node RemedyStudioService: resolveSharedThread, assignRemedyThreadToOrder,
 * feedInitialRemedyThreadMessages, resolveInitialRemedyFormData and the two system-message senders.
 *
 * Node tries the chat-server REST API first and falls back to writing {@code threads}/{@code messages} directly;
 * the HTTP leg here is gated by {@code vedicmeet.remedy.outbound-enabled} (default false), the Mongo leg is the
 * same fallback Node uses when no chat URL is configured.
 */
@Service
public class RemedyThreadService {
    private static final Logger log = LoggerFactory.getLogger(RemedyThreadService.class);
    private static final String ADMIN_ID = "000000000000000000000000";
    private static final String ADMIN_NAME = "Vedicmeet Admin";
    private static final String ADMIN_IMG = "https://vedicmeet.com/statics/vedic-meet_title-logo.webp";
    private static final Pattern ISO_DOB = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    private final RemedyStudioStore store;
    private final ChatServerClient chat;
    private final boolean outbound;

    public RemedyThreadService(RemedyStudioStore store, ChatServerClient chat,
                               @Value("${vedicmeet.remedy.outbound-enabled:false}") boolean outbound) {
        this.store = store;
        this.chat = chat;
        this.outbound = outbound;
    }

    private boolean chatHttp() {
        return outbound && chat != null && chat.isReady();
    }

    /** Message dispatch used by share: returns the chat-server reply or null when HTTP is off/failed. */
    public Map<String, Object> sendChatMessage(Map<String, Object> payload) {
        if (!chatHttp()) return null;
        try {
            return chat.sendMessageUsingRestApi(payload);
        } catch (RuntimeException error) {
            log.warn("remedy chat message dispatch failed");
            return null;
        }
    }

    // ---- initial form -------------------------------------------------------------------------------------

    private Document latestForm(Document filter) {
        Document wl = store.findOne(RemedyStudioStore.WAITLISTS, filter, new Document("createdAt", -1),
                RemedyStudioStore.fields("request_form"));
        return wl != null && wl.get("request_form") instanceof Map<?, ?> m ? new Document(castMap(m)) : null;
    }

    Document resolveInitialRemedyFormData(Object userIdRaw, Object consultantIdRaw, Object suggestionIdRaw,
                                          Object waitlistIdRaw, Document orderDoc) {
        String userId = oidHex(first(userIdRaw, orderDoc == null ? null : orderDoc.get("userId")));
        String sugId = oidHex(first(suggestionIdRaw, orderDoc == null ? null : orderDoc.get("suggestionId")));
        String waitlistId = oidHex(waitlistIdRaw);
        String consId = oidHex(first(consultantIdRaw, orderDoc == null ? null : orderDoc.get("referringConsultantId"),
                orderDoc == null ? null : orderDoc.get("performerConsultantId")));
        Document rawForm = null;

        if (sugId != null) {
            Document sug = store.byId(RemedyStudioStore.SUGGESTIONS, sugId,
                    RemedyStudioStore.fields("waitlistId", "threadId", "referringConsultantId"));
            if (sug != null && sug.get("waitlistId") != null) {
                Document wl = store.byId(RemedyStudioStore.WAITLISTS, sug.get("waitlistId"),
                        RemedyStudioStore.fields("request_form"));
                if (wl != null && wl.get("request_form") instanceof Map<?, ?> m) rawForm = new Document(castMap(m));
            }
            if (rawForm == null && sug != null && truthy(sug.get("threadId"))) {
                rawForm = latestForm(new Document("threadId", sug.get("threadId")).append("request_form", new Document("$ne", null)));
            }
            if (rawForm == null && userId != null && sug != null && sug.get("referringConsultantId") != null) {
                rawForm = latestForm(new Document("user_id", userId)
                        .append("consultant_id", String.valueOf(sug.get("referringConsultantId")))
                        .append("used_for", new Document("$ne", "remedy_session"))
                        .append("request_form", new Document("$ne", null)));
            }
        }
        if (rawForm == null && waitlistId != null) {
            Document wl = store.byId(RemedyStudioStore.WAITLISTS, waitlistId, RemedyStudioStore.fields("request_form"));
            if (wl != null && wl.get("request_form") instanceof Map<?, ?> m) rawForm = new Document(castMap(m));
        }
        if (rawForm == null && userId != null && consId != null) {
            rawForm = latestForm(new Document("user_id", userId).append("consultant_id", consId)
                    .append("used_for", new Document("$ne", "remedy_session"))
                    .append("request_form", new Document("$ne", null)));
        }
        if (rawForm == null && userId != null) {
            rawForm = latestForm(new Document("user_id", userId).append("used_for", new Document("$ne", "remedy_session"))
                    .append("request_form", new Document("$ne", null)));
        }

        if (rawForm != null && (truthy(rawForm.get("firstName")) || truthy(rawForm.get("dateOfBirth"))
                || truthy(rawForm.get("concern")))) {
            Document out = new Document(rawForm);
            for (String k : List.of("firstName", "lastName", "gender", "dateOfBirth", "timeOfBirth", "placeOfBirth",
                    "maritalStatus", "concern", "language")) {
                out.put(k, rawForm.get(k) == null ? "" : rawForm.get(k));
            }
            return out;
        }

        Document userDoc = userId == null ? null : store.byId(RemedyStudioStore.USERS, userId,
                RemedyStudioStore.fields("name", "details"));
        String fullName = str(first(path(orderDoc, "devoteeDetails.devoteeName"), path(userDoc, "details.name"),
                userDoc == null ? null : userDoc.get("name"), "Devotee")).strip();
        String[] parts = fullName.split("\\s+");
        String firstName = parts.length == 0 || parts[0].isEmpty() ? "Devotee" : parts[0];
        String rest = parts.length > 1 ? String.join(" ", List.of(parts).subList(1, parts.length)) : "";
        String rawDob = str(first(path(orderDoc, "devoteeDetails.dateOfBirth"), path(userDoc, "details.dob"))).strip();
        return new Document("firstName", firstName).append("lastName", rest)
                .append("gender", str(path(userDoc, "details.gender")))
                .append("dateOfBirth", ISO_DOB.matcher(rawDob).matches() ? rawDob : "")
                .append("timeOfBirth", str(path(userDoc, "details.birthTime")))
                .append("placeOfBirth", str(first(path(orderDoc, "devoteeDetails.place"), path(userDoc, "details.birthPlace"))))
                .append("maritalStatus", str(path(userDoc, "details.maritalStatus")))
                .append("concern", str(first(path(orderDoc, "devoteeDetails.sankalp"), orderDoc == null ? null : orderDoc.get("title"))))
                .append("language", str(path(userDoc, "details.language")));
    }

    // ---- system messages ----------------------------------------------------------------------------------

    static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    boolean sendFirstFormMessage(String threadId, Document form) {
        if (chatHttp()) {
            try {
                Map<String, Object> resp = chat.feedFirstMessageForm(new LinkedHashMap<>(Map.of("threadId", threadId, "form", form)));
                if (Boolean.TRUE.equals(resp.get("success"))) return true;
            } catch (RuntimeException error) {
                log.warn("remedy first form HTTP fallback");
            }
        }
        ObjectId threadOid = new ObjectId(threadId);
        Date now = new Date();
        Document seq = store.c(RemedyStudioStore.THREADS).findOneAndUpdate(new Document("_id", threadOid),
                new Document("$inc", new Document("messageCount", 1).append("lastSeq", 1))
                        .append("$set", new Document("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        Object lastSeq = seq == null ? null : seq.get("lastSeq");
        long nextSeq = lastSeq instanceof Number n && n.longValue() != 0 ? n.longValue() : 1;
        String dob = "";
        Object rawDob = form.get("dateOfBirth");
        if (rawDob instanceof String s && s.contains("-")) {
            String[] p = s.split("-", -1);
            if (p.length >= 3) dob = p[2] + "-" + p[1] + "-" + p[0];
        }
        String html = "<div style=\"font-family: Arial, sans-serif; padding: 20px; border: 1px solid #e0e0e0; border-radius: 8px; background-color: #fafafa; box-shadow: 0 2px 4px rgba(0,0,0,0.1);\">"
                + "<h3 style=\"margin-top: 0; color: #2c3e50; border-bottom: 2px solid #3498db; padding-bottom: 10px;\">User Details</h3>"
                + row("Name", escapeHtml(str(form.get("firstName")) + " " + str(form.get("lastName"))))
                + row("Gender", escapeHtml(str(form.get("gender"))))
                + row("Date of Birth", escapeHtml(dob))
                + row("Time of Birth", escapeHtml(str(form.get("timeOfBirth"))))
                + row("Place of Birth", escapeHtml(str(form.get("placeOfBirth"))))
                + row("Marital Status", escapeHtml(str(form.get("maritalStatus"))))
                + row("Concern", escapeHtml(str(form.get("concern"))))
                + row("Language", escapeHtml(str(form.get("language"))))
                + "<div style=\"margin-top: 20px; font-style: italic; color: #7f8c8d; text-align: right;\">Message by system</div></div>";
        store.c(RemedyStudioStore.MESSAGES).insertOne(new Document("threadId", threadOid)
                .append("from", new Document("id", ADMIN_ID).append("name", ADMIN_NAME).append("profileImg", ADMIN_IMG))
                .append("content", "").append("type", "html").append("seq", nextSeq).append("status", "SERVER_ACK")
                .append("metaEditor", new Document("html", html)).append("metadata", null).append("communityId", null)
                .append("createdAt", now).append("updatedAt", now));
        return true;
    }

    private static String row(String label, String value) {
        return "<div style=\"margin-bottom: 12px; display: flex;\"><strong style=\"min-width: 140px; color: #34495e;\">"
                + label + ":</strong><span style=\"color: #2c3e50;\">" + value + "</span></div>";
    }

    boolean sendSystemTextMessage(String threadId, String content, Map<String, Object> metadata) {
        String escaped = escapeHtml(content).replace("\n", "<br/>");
        String html = "<div style=\"font-family: Arial, sans-serif; color: #2c3e50; line-height: 1.45;\"><div>" + escaped
                + "</div><div style=\"margin-top: 10px; font-style: italic; color: #7f8c8d; text-align: right;\">Message by system</div></div>";
        if (chatHttp()) {
            try {
                Map<String, Object> message = new LinkedHashMap<>();
                message.put("threadId", threadId);
                message.put("from", new LinkedHashMap<>(Map.of("id", ADMIN_ID, "name", ADMIN_NAME, "profileImg", ADMIN_IMG)));
                message.put("content", content);
                message.put("type", "html");
                message.put("metaEditor", Map.of("html", html));
                if (metadata != null) message.put("metadata", metadata);
                Map<String, Object> resp = chat.sendMessageUsingRestApi(Map.of("message", message));
                if (Boolean.TRUE.equals(resp.get("success"))) return true;
            } catch (RuntimeException error) {
                log.warn("remedy system message HTTP fallback");
            }
        }
        ObjectId threadOid = new ObjectId(threadId);
        Date now = new Date();
        Document seq = store.c(RemedyStudioStore.THREADS).findOneAndUpdate(new Document("_id", threadOid),
                new Document("$inc", new Document("messageCount", 1).append("lastSeq", 1))
                        .append("$set", new Document("lastMsg", content).append("lastMsgTime", now).append("updatedAt", now)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        Object lastSeq = seq == null ? null : seq.get("lastSeq");
        long nextSeq = lastSeq instanceof Number n && n.longValue() != 0 ? n.longValue() : 1;
        store.c(RemedyStudioStore.MESSAGES).insertOne(new Document("threadId", threadOid)
                .append("from", new Document("id", new ObjectId(ADMIN_ID)).append("name", ADMIN_NAME).append("profileImg", ADMIN_IMG))
                .append("content", content).append("type", "html").append("seq", nextSeq).append("status", "SERVER_ACK")
                .append("replyTo", null).append("specialType", null).append("metaEditor", new Document("html", html))
                .append("metadata", metadata == null ? null : new Document(metadata))
                .append("createdAt", now).append("updatedAt", now));
        return true;
    }

    // ---- initial feed -------------------------------------------------------------------------------------

    boolean feedInitialRemedyThreadMessages(String threadId, Object userId, Object consultantId, Object suggestionId,
                                            Object waitlistId, Document orderDoc) {
        if (threadId == null || !ObjectId.isValid(threadId)) return false;
        ObjectId threadOid = new ObjectId(threadId);
        long existing = store.c(RemedyStudioStore.MESSAGES).countDocuments(new Document("threadId", threadOid));
        if (existing > 0) {
            try {
                store.c(RemedyStudioStore.THREADS).updateOne(
                        new Document("_id", threadOid).append("remedyInitialFeedDone", new Document("$ne", true)),
                        new Document("$set", new Document("remedyInitialFeedDone", true)));
            } catch (RuntimeException ignored) {
                // best effort
            }
            return false;
        }
        Document claimed = store.c(RemedyStudioStore.THREADS).findOneAndUpdate(
                new Document("_id", threadOid).append("remedyInitialFeedDone", new Document("$ne", true)),
                new Document("$set", new Document("remedyInitialFeedDone", true).append("updatedAt", new Date())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.BEFORE));
        if (claimed == null) return false;
        try {
            Document form = resolveInitialRemedyFormData(userId, consultantId, suggestionId, waitlistId, orderDoc);
            String serviceName = trim(orderDoc == null ? null : orderDoc.get("title"));
            if (serviceName.isEmpty()) {
                String sugId = oidHex(first(suggestionId, orderDoc == null ? null : orderDoc.get("suggestionId")));
                if (sugId != null) {
                    Document sug = store.byId(RemedyStudioStore.SUGGESTIONS, sugId, RemedyStudioStore.fields("items.title"));
                    List<Document> items = sug == null ? List.of() : docs(sug.get("items"));
                    serviceName = items.isEmpty() ? "" : trim(items.get(0).get("title"));
                }
            }
            if (serviceName.isEmpty()) {
                String uid = oidHex(first(userId, orderDoc == null ? null : orderDoc.get("userId")));
                String cid = oidHex(first(consultantId, orderDoc == null ? null : orderDoc.get("performerConsultantId")));
                if (uid != null && cid != null) {
                    Document latest = store.findOne(RemedyStudioStore.ORDERS, new Document("userId", new ObjectId(uid))
                            .append("paymentStatus", "PAID")
                            .append("$or", List.of(new Document("performerConsultantId", new ObjectId(cid)),
                                    new Document("performerMode", "SELF").append("referringConsultantId", new ObjectId(cid)))),
                            new Document("createdAt", -1), RemedyStudioStore.fields("title"));
                    serviceName = latest == null ? "" : trim(latest.get("title"));
                }
            }
            if (serviceName.isEmpty()) serviceName = "Remedy Service";

            sendFirstFormMessage(threadId, form);
            sendSystemTextMessage(threadId, "\uD83D\uDE4F Your " + serviceName
                    + " has officially begun! Your consultant is performing it with dedication and positive intentions. Wishing you peace, positivity and the best outcomes.",
                    new LinkedHashMap<>(Map.of("targetAudience", "user")));
            sendSystemTextMessage(threadId, "Your " + serviceName
                    + " is being performed by your consultant with your consent and personal choice. Results may vary, and 100% guaranteed outcomes cannot be promised. Thank you for your trust!",
                    new LinkedHashMap<>(Map.of("targetAudience", "user")));
            return true;
        } catch (RuntimeException error) {
            long after = 1;
            try {
                after = store.c(RemedyStudioStore.MESSAGES).countDocuments(new Document("threadId", threadOid));
            } catch (RuntimeException ignored) {
                // Node defaults the count to 1 when the count itself fails
            }
            if (after == 0) {
                try {
                    store.c(RemedyStudioStore.THREADS).updateOne(new Document("_id", threadOid),
                            new Document("$set", new Document("remedyInitialFeedDone", false)));
                } catch (RuntimeException ignored) {
                    // best effort
                }
            }
            log.warn("remedy initial feed non-fatal: {}", error.getClass().getSimpleName());
            return false;
        }
    }

    // ---- thread resolution --------------------------------------------------------------------------------

    public String resolveSharedThread(Object userIdRaw, Object consultantIdRaw, Object suggestionId, Object waitlistId,
                                      Document orderDoc) {
        String userId = oidHex(userIdRaw);
        String consId = oidHex(consultantIdRaw);
        if (userId == null || consId == null) return "";
        try {
            Document existing = store.findOne(RemedyStudioStore.THREADS, new Document("type", "private")
                    .append("threadType", "remedy")
                    .append("$or", List.of(new Document("userId", userId).append("consultantId", consId),
                            new Document("users.id", new Document("$all", List.of(userId, consId))))),
                    new Document("lastMsgTime", -1).append("updatedAt", -1).append("createdAt", -1), null);
            if (existing != null && existing.get("_id") != null) {
                String tid = String.valueOf(existing.get("_id"));
                if (!truthy(existing.get("remedyInitialFeedDone"))) {
                    feedInitialRemedyThreadMessages(tid, userId, consId, suggestionId, waitlistId, orderDoc);
                }
                return tid;
            }

            Document prior = store.findOne(RemedyStudioStore.ORDERS, new Document("userId", new ObjectId(userId))
                    .append("$or", List.of(new Document("performerConsultantId", new ObjectId(consId)),
                            new Document("performerMode", "SELF").append("referringConsultantId", new ObjectId(consId))))
                    .append("threadId", new Document("$ne", null)), new Document("updatedAt", -1),
                    RemedyStudioStore.fields("threadId"));
            if (prior != null && prior.get("threadId") != null && ObjectId.isValid(String.valueOf(prior.get("threadId")))) {
                ObjectId candidate = new ObjectId(String.valueOf(prior.get("threadId")));
                Document priorThread = store.byId(RemedyStudioStore.THREADS, candidate,
                        RemedyStudioStore.fields("threadType", "remedyInitialFeedDone"));
                if (priorThread != null) {
                    if (!"remedy".equals(priorThread.get("threadType"))) {
                        store.c(RemedyStudioStore.THREADS).updateOne(new Document("_id", candidate),
                                new Document("$set", new Document("threadType", "remedy").append("updatedAt", new Date())));
                    }
                    if (!truthy(priorThread.get("remedyInitialFeedDone"))) {
                        feedInitialRemedyThreadMessages(candidate.toHexString(), userId, consId, suggestionId, waitlistId, orderDoc);
                    }
                    return candidate.toHexString();
                }
            }

            Document userDoc = store.byId(RemedyStudioStore.USERS, userId, RemedyStudioStore.fields("name", "profileImage"));
            Document consDoc = store.byId(RemedyStudioStore.CONSULTANTS, consId,
                    RemedyStudioStore.fields("name", "accountName", "profileImage"));
            String userName = str(first(userDoc == null ? null : userDoc.get("name"), "User"));
            String consName = str(first(consDoc == null ? null : consDoc.get("accountName"),
                    consDoc == null ? null : consDoc.get("name"), "Consultant"));
            String userImg = userDoc == null ? "" : str(userDoc.get("profileImage"));
            String consImg = consDoc == null ? "" : str(consDoc.get("profileImage"));

            if (chatHttp()) {
                try {
                    Map<String, Object> resp = chat.createThreadForRemedy(Map.of(
                            "user", Map.of("_id", userId, "profileImage", userImg, "name", userName),
                            "cons", Map.of("_id", consId, "profileImage", consImg, "name", consName)));
                    Object data = resp.get("data");
                    Object remote = data instanceof Map<?, ?> m ? first(m.get("_id"), m.get("id")) : first(data, resp.get("threadId"));
                    if (truthy(remote) && ObjectId.isValid(String.valueOf(remote))) {
                        String tid = String.valueOf(remote);
                        feedInitialRemedyThreadMessages(tid, userId, consId, suggestionId, waitlistId, orderDoc);
                        return tid;
                    }
                } catch (RuntimeException error) {
                    log.warn("remedy create-thread fallback");
                }
            }

            Date now = new Date();
            ObjectId threadId = new ObjectId();
            store.c(RemedyStudioStore.THREADS).insertOne(new Document("_id", threadId).append("type", "private")
                    .append("threadType", "remedy").append("title", userName + " & " + consName)
                    .append("userId", userId).append("consultantId", consId).append("userLastSeen", now)
                    .append("consultantLastSeen", now)
                    .append("users", List.of(
                            new Document("id", userId).append("name", userName).append("profileImg", userImg).append("lastSeen", now),
                            new Document("id", consId).append("name", consName).append("profileImg", consImg).append("lastSeen", now)))
                    .append("owner", new ObjectId(userId)).append("lastMsg", "").append("lastMsgTime", now)
                    .append("messageCount", 0).append("lastSeq", 0).append("status", "active")
                    .append("createdAt", now).append("updatedAt", now));
            feedInitialRemedyThreadMessages(threadId.toHexString(), userId, consId, suggestionId, waitlistId, orderDoc);
            return threadId.toHexString();
        } catch (RuntimeException error) {
            log.warn("remedy resolveSharedThread non-fatal: {}", error.getClass().getSimpleName());
            return "";
        }
    }

    /** Ensures the order has a remedy thread; assigns it (and mutates {@code order.threadId}) when new. */
    public String assignRemedyThreadToOrder(Document order) {
        if (order == null) return "";
        Object performer = first(order.get("performerConsultantId"), order.get("referringConsultantId"));
        String performerId = oidHex(performer);
        String ownerId = oidHex(order.get("userId"));

        if (truthy(order.get("threadId"))) {
            String existingId = String.valueOf(order.get("threadId"));
            if (ObjectId.isValid(existingId)) {
                ObjectId existingOid = new ObjectId(existingId);
                Document thread = null;
                try {
                    thread = store.byId(RemedyStudioStore.THREADS, existingOid,
                            RemedyStudioStore.fields("threadType", "remedyInitialFeedDone"));
                } catch (RuntimeException ignored) {
                    // Node: .catch(() => null)
                }
                if (thread != null) {
                    if (!"remedy".equals(thread.get("threadType"))) {
                        try {
                            store.c(RemedyStudioStore.THREADS).updateOne(new Document("_id", existingOid),
                                    new Document("$set", new Document("threadType", "remedy").append("updatedAt", new Date())));
                        } catch (RuntimeException ignored) {
                            // best effort
                        }
                    }
                    if (!truthy(thread.get("remedyInitialFeedDone")) && performerId != null && ownerId != null) {
                        feedInitialRemedyThreadMessages(existingId, ownerId, performerId, order.get("suggestionId"), null, order);
                    }
                    return existingId;
                }
            }
        }
        if (performerId == null || ownerId == null) return "";
        try {
            String threadId = resolveSharedThread(ownerId, performerId, order.get("suggestionId"), null, order);
            if (!threadId.isEmpty() && ObjectId.isValid(threadId)) {
                try {
                    store.c(RemedyStudioStore.ORDERS).updateOne(new Document("_id", order.get("_id")),
                            new Document("$set", new Document("threadId", new ObjectId(threadId))));
                } catch (RuntimeException ignored) {
                    // Node: .catch(() => {})
                }
                order.put("threadId", new ObjectId(threadId));
            }
            return threadId;
        } catch (RuntimeException error) {
            return "";
        }
    }

    /** Distinct helper so list endpoints can run assign for every row without aborting on one failure. */
    public void assignAll(List<Document> orders) {
        for (Document o : orders) {
            try {
                assignRemedyThreadToOrder(o);
            } catch (RuntimeException ignored) {
                // Node: .catch(() => {})
            }
        }
    }

}
