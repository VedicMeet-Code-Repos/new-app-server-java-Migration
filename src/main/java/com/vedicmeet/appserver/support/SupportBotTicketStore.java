package com.vedicmeet.appserver.support;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Atomic Java-owned ticket dedupe. No external IO inside the transaction and no shared-index DDL. */
@Repository
public class SupportBotTicketStore {
    public static final List<String> OPEN = List.of("open", "in_progress", "pending");
    private final MongoTemplate mongo;
    public SupportBotTicketStore(MongoTemplate mongo) { this.mongo = mongo; }
    public record Admission(Document ticket, boolean existing) { }

    public Document existing(String dedupe) {
        return mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).find(open(dedupe)).first();
    }
    @Transactional(transactionManager = "mongoTransactionManager")
    public Admission admit(Document candidate) {
        String dedupe = candidate.getString("dedupeKey");
        var tickets = mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES);
        var claims = mongo.getCollection(Collections.JAVA_SUPPORT_TICKET_CLAIMS);
        Document legacy = tickets.find(open(dedupe)).first();
        Object proposed = legacy == null ? candidate.get("_id") : legacy.get("_id");
        String claimId = "dedupe:" + digest(dedupe);
        Document claim = claims.findOneAndUpdate(new Document("_id", claimId),
                new Document("$setOnInsert", new Document("ticketId", proposed).append("createdAt", new Date())),
                new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
        Object currentId = claim.get("ticketId");
        Document current = tickets.find(new Document("_id", currentId)).first();
        if (current != null && !Objects.equals(current.get("dedupeKey"), dedupe)) throw new IllegalStateException("Support ticket claim requires review");
        if (current != null && OPEN.contains(current.getString("status"))) return new Admission(current, true);
        if (!Objects.equals(currentId, candidate.get("_id"))) {
            if (current == null) throw new IllegalStateException("Support ticket claim requires review");
            long changed = claims.updateOne(new Document("_id", claimId).append("ticketId", currentId),
                    new Document("$set", new Document("ticketId", candidate.get("_id")))).getModifiedCount();
            if (changed != 1) throw new IllegalStateException("Support ticket changed; retry");
        }
        // Preserve the human-facing #QUERY_ prefix. The counter is atomic among Java bot writers.
        Document latest = tickets.find().sort(new Document("createdAt", -1)).limit(1).first();
        long floor = 0;
        if (latest != null && latest.get("ticketNumber") instanceof String number) {
            try { floor = Long.parseLong(number.substring(number.lastIndexOf('_') + 1)); }
            catch (NumberFormatException bad) { throw new IllegalStateException("Support ticket numbering requires review"); }
        }
        claims.findOneAndUpdate(new Document("_id", "ticket-number"), new Document("$max", new Document("sequence", floor)),
                new FindOneAndUpdateOptions().upsert(true));
        Document sequence = claims.findOneAndUpdate(new Document("_id", "ticket-number"), new Document("$inc", new Document("sequence", 1L)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        candidate.put("ticketNumber", "#QUERY_" + sequence.get("sequence", Number.class).longValue());
        tickets.insertOne(candidate);
        return new Admission(candidate, false);
    }
    public void thread(Document ticket, Object threadId) {
        if (!(threadId instanceof String value) || value.isEmpty()) return;
        mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).updateOne(new Document("_id", ticket.get("_id")).append("threadId", ""),
                new Document("$set", new Document("threadId", value).append("updatedAt", new Date())));
    }
    public void unusedUpload(String key, Object actor, String reason) {
        if (key == null || key.isEmpty()) return;
        mongo.getCollection(Collections.JAVA_MEDIA_RECONCILIATION).insertOne(new Document("key", key).append("actorId", actor)
                .append("reason", reason).append("status", "REVIEW_REQUIRED").append("createdAt", new Date()));
    }
    private Document open(String dedupe) { return new Document("dedupeKey", dedupe).append("status", new Document("$in", OPEN)); }
    private String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
