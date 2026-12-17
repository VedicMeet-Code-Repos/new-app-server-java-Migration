package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.LegacySupportRefundService;
import com.vedicmeet.appserver.support.ChatServerClient;
import com.vedicmeet.appserver.support.SupportService;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native port of the fourteen production admin/support routes. */
@Service
public class AdminSupportService {

    private final MongoTemplate mongo;
    private final AdminMongoSupport db;
    private final SupportService support;
    private final ChatServerClient chat;
    private final LegacySupportRefundService legacyRefund;

    public AdminSupportService(MongoTemplate mongo, AdminMongoSupport db, SupportService support,
                               ChatServerClient chat, LegacySupportRefundService legacyRefund) {
        this.mongo = mongo;
        this.db = db;
        this.support = support;
        this.chat = chat;
        this.legacyRefund = legacyRefund;
    }

    public Map<String, Object> masters(Map<String, String> query) {
        Document filter = new Document();
        if (notBlank(query.get("supportType"))) filter.append("supportType", query.get("supportType"));
        if ("TECHNICAL".equals(query.get("supportType")) && notBlank(query.get("userType")))
            filter.append("userType", query.get("userType"));
        db.addSearch(filter, query.get("search"), List.of("question", "description", "mobile"));
        return db.page(Collections.SUPPORT_MASTERS, filter, new Document("createdAt", -1),
                integer(query.get("page"), 1), integer(query.get("limit"), 10));
    }

    public Document addMaster(Map<String, Object> input) {
        String question = AdminResponses.text(input, "question");
        String supportType = AdminResponses.text(input, "supportType");
        Document duplicate = new Document("supportType", supportType).append("question", question);
        if ("TECHNICAL".equals(supportType)) duplicate.append("userType", input.get("userType"));
        if (mongo.getCollection(Collections.SUPPORT_MASTERS).find(duplicate).first() != null)
            throw new IllegalStateException("QUESTION_EXIST");
        Document document = new Document(input).append("createdAt", new Date()).append("updatedAt", new Date());
        mongo.getCollection(Collections.SUPPORT_MASTERS).insertOne(document);
        return document;
    }

    public Document updateMaster(Map<String, Object> input) {
        String id = AdminResponses.text(input, "supportId");
        db.requireById(Collections.SUPPORT_MASTERS, id, "SUPPORT_NOT_EXIST");
        if (input.get("question") != null) {
            Document duplicate = new Document("_id", new Document("$ne", db.id(id)))
                    .append("question", input.get("question"));
            if ("TECHNICAL".equals(input.get("supportType"))) duplicate.append("userType", input.get("userType"));
            if (mongo.getCollection(Collections.SUPPORT_MASTERS).find(duplicate).first() != null)
                throw new IllegalStateException("QUESTION_EXIST");
        }
        Document changes = new Document(input); changes.remove("supportId"); changes.remove("_id");
        return db.updateById(Collections.SUPPORT_MASTERS, id, changes, "SUPPORT_NOT_EXIST");
    }

    public Map<String, Object> queries(Map<String, String> query) {
        Document filter = new Document();
        if (notBlank(query.get("userType"))) filter.append("userType", query.get("userType"));
        if (notBlank(query.get("problemType"))) filter.append("supportType", query.get("problemType"));
        db.addSearch(filter, query.get("search"), List.of("question", "description", "ticketNumber", "title"));
        Map<String, Object> result = db.page(Collections.CUSTOMER_SUPPORT_QUERIES, filter,
                new Document("createdAt", -1), integer(query.get("page"), 1), integer(query.get("limit"), 10));
        enrichQueries(result);
        return result;
    }

    public Map<String, Object> insights() {
        Date since = new Date(System.currentTimeMillis() - 86400000L);
        var collection = mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES);
        return Map.of("totalQueries", collection.countDocuments(),
                "totalQueriesResolved", collection.countDocuments(new Document("status", "resolved")),
                "totalPending", collection.countDocuments(new Document("status", "pending")),
                "last24HoursTotalQueries", collection.countDocuments(new Document("createdAt", new Document("$gte", since))),
                "last24HoursTotalQueriesResolved", collection.countDocuments(new Document("status", "resolved").append("createdAt", new Document("$gte", since))),
                "last24HoursTotalPending", collection.countDocuments(new Document("status", "pending").append("createdAt", new Document("$gte", since))));
    }

    public Document updateAdminReply(String id) {
        return db.updateById(Collections.CUSTOMER_SUPPORT_QUERIES, id,
                new Document("isAdminReply", true), "QUERY_NOT_EXIST");
    }

    public Document sendChat(Map<String, Object> input, Document admin, MultipartFile file) {
        return support.supportChat(input, admin, "", file);
    }

    public Map<String, Object> chats(String queryId, int page, int limit) {
        return db.page(Collections.CUSTOMER_SUPPORT_CHATS,
                new Document("customerSupportQueryId", db.id(queryId)), new Document("createdAt", -1), page, limit);
    }

    public Document queryDetails(String queryId) {
        Document query = db.requireById(Collections.CUSTOMER_SUPPORT_QUERIES, queryId, "Query not found");
        enrichQuery(query);
        return query;
    }

    public Document updateQueryStatus(String queryId, String status, Object closedAt) {
        Document changes = new Document("isResolved", true);
        if (notBlank(status)) changes.append("status", status);
        if (closedAt != null) changes.append("closedAt", closedAt);
        return db.updateById(Collections.CUSTOMER_SUPPORT_QUERIES, queryId, changes, "QUERY_NOT_EXIST");
    }

    /** Same observed failure as mobile support; never add a Java-only balance update. */
    public Document refund(Map<String, Object> input) {
        return legacyRefund.refund(input);
    }

    public void deleteMaster(String supportId) {
        db.requireById(Collections.SUPPORT_MASTERS, supportId, "SUPPORT_NOT_EXIST");
        mongo.getCollection(Collections.SUPPORT_MASTERS).deleteOne(new Document("_id", db.id(supportId)));
    }

    public Document initiateQuery(Map<String, Object> input) {
        String userType = AdminResponses.text(input, "userType");
        Object targetId = db.id(AdminResponses.text(input, "userId"));
        Document filter = new Document("supportType", input.get("supportType")).append("isResolved", false)
                .append("title", input.get("title"));
        if ("admin".equals(userType)) {
            filter.append("userId", targetId); input.put("userId", targetId);
        } else {
            filter.append("consultantId", targetId); input.put("consultantId", targetId);
        }
        if (mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).find(filter).first() != null)
            throw new IllegalStateException("Query is already exist in pending state");
        input.put("ticketNumber", nextTicket());
        Date now = new Date();
        Document query = new Document(input).append("createdAt", now).append("updatedAt", now);
        mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).insertOne(query);
        return query;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> chatHistory(String threadId, int page, int limit) {
        Map<String, Object> response = chat.threadMessages(threadId, page, limit);
        if (!Boolean.TRUE.equals(response.get("success"))) throw new IllegalStateException("Failed to get thread messages!");
        Object raw = response.get("data");
        Map<String, Object> data = raw instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
        long total = data.get("total") instanceof Number n ? n.longValue() : 0;
        return Map.of("messages", data.getOrDefault("messages", List.of()), "total", total,
                "page", page, "limit", limit, "totalPages", (long) Math.ceil(total / (double) Math.max(1, limit)));
    }

    @SuppressWarnings("unchecked")
    private void enrichQueries(Map<String, Object> result) {
        List<Document> list = (List<Document>) result.getOrDefault("list", List.of());
        list.forEach(this::enrichQuery);
    }

    private void enrichQuery(Document query) {
        Document user = db.findById(Collections.USERS, query.get("userId"));
        Document consultant = db.findById(Collections.CONSULTANTS, query.get("consultantId"));
        if (user != null) query.put("userDetails", actor(user));
        if (consultant != null) query.put("consultantDetails", actor(consultant));
    }

    private Document actor(Document value) {
        Document details = value.get("details") instanceof Document d ? d : new Document();
        return new Document("_id", value.get("_id")).append("name", first(value.get("userName"), value.get("name")))
                .append("email", first(details.get("email"), value.get("email"))).append("mobile", details.get("phone"))
                .append("userId", value.get("userId")).append("profileImage", first(value.get("profileImage"), value.get("image")));
    }

    private String nextTicket() {
        Document last = mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).find()
                .sort(new Document("createdAt", -1)).projection(new Document("ticketNumber", 1)).first();
        int number = 0;
        if (last != null && last.get("ticketNumber") != null) {
            String[] parts = String.valueOf(last.get("ticketNumber")).split("_");
            try { number = Integer.parseInt(parts[parts.length - 1]); } catch (Exception ignored) {}
        }
        return "#QUERY_" + (number + 1);
    }

    private String optional(Map<String, Object> input, String key) { Object v = input == null ? null : input.get(key); return v == null ? null : String.valueOf(v); }
    private int integer(String raw, int fallback) { try { return raw == null ? fallback : Integer.parseInt(raw); } catch (Exception ignored) { return fallback; } }
    private boolean notBlank(String value) { return value != null && !value.isBlank(); }
    private Object first(Object a, Object b) { return a == null || String.valueOf(a).isBlank() ? b : a; }
}
