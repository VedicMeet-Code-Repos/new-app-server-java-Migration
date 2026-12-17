package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.util.Map;

/**
 * Production {@link WalletGateway} over MongoTemplate. Each method is a 1:1 mapping of the Node
 * driver call in transaction.js. Deliberately thin (no business logic) — the idempotency logic lives
 * in {@link PaymentWebhookService}, which is what the JUnit suite exercises against a fake gateway.
 *
 * SHADOW-ONLY: the route is present but migration writes remain disabled. No activation is implied.
 */
@Repository
public class MongoWalletGateway implements WalletGateway {

    private final MongoTemplate mongo;
    private final ObjectMapper mapper;
    private final OngoingSessionExtensionService extensions;
    private final PaymentReceiptStore receipts;

    @org.springframework.beans.factory.annotation.Autowired
    public MongoWalletGateway(MongoTemplate mongo, ObjectMapper mapper,OngoingSessionExtensionService extensions,PaymentReceiptStore receipts) {
        this.mongo = mongo;
        this.mapper = mapper;
        this.extensions=extensions;
        this.receipts=receipts;
    }
    public MongoWalletGateway(MongoTemplate mongo,ObjectMapper mapper,OngoingSessionExtensionService extensions){this(mongo,mapper,extensions,null);}
    /** Query/shape tests only; any attempt to stage a real extension fails closed. */
    MongoWalletGateway(MongoTemplate mongo,ObjectMapper mapper){this(mongo,mapper,null);}

    @Override
    public void saveWebhookAudit(Map<String, Object> requestData) {
        // Node: requestData.payload = JSON.stringify(requestData.payload); new webhookModel(requestData).save()
        Document doc = new Document();
        for (String field : java.util.List.of("payload", "entity", "account_id", "event", "razorpayEventId")) {
            if (requestData.containsKey(field)) doc.put(field, requestData.get(field));
        }
        Object payload = doc.get("payload");
        if (payload != null && !(payload instanceof String)) {
            try {
                doc.put("payload", mapper.writeValueAsString(payload));
            } catch (Exception ignore) {
                doc.put("payload", String.valueOf(payload));
            }
        }
        java.util.Date now = new java.util.Date();
        doc.put("createdAt", now); doc.put("updatedAt", now); doc.put("__v", 0);
        mongo.getCollection(Collections.PAYMENT_WEBHOOKS).insertOne(doc);
    }

    @Override
    public Document findTransactionByOrderId(String orderId) {
        return mongo.getCollection(Collections.TRANSACTIONS)
                .find(new Document("orderId", orderId)).first();
    }

    @Override
    public Document atomicCompleteInitiated(Object transactionId, String paymentId) {
        return mongo.getCollection(Collections.TRANSACTIONS).findOneAndUpdate(
                new Document("_id", transactionId).append("status", "INITIATED"),
                new Document("$set", new Document("paymentId", paymentId).append("status", "COMPLETED")),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
    }

    @Override
    public boolean atomicFailInitiated(Object transactionId, String paymentId) {
        Document updated = mongo.getCollection(Collections.TRANSACTIONS).findOneAndUpdate(
                new Document("_id", transactionId).append("status", "INITIATED"),
                new Document("$set", new Document("paymentId", paymentId).append("status", "FAILED")),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        return updated != null;
    }

    @Override
    public Document atomicCompleteVerified(PaymentConfirmationSnapshot authority, String paymentId) {
        return mongo.getCollection(Collections.TRANSACTIONS).findOneAndUpdate(authority.claimFilter(),
                new Document("$set", new Document("paymentId", paymentId).append("status", "COMPLETED")
                        .append("metaEventFired", false).append("updatedAt", new java.util.Date())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
    }

    @Override
    public boolean atomicFailVerified(PaymentConfirmationSnapshot authority, String paymentId) {
        return mongo.getCollection(Collections.TRANSACTIONS).findOneAndUpdate(authority.claimFilter(),
                new Document("$set", new Document("paymentId", paymentId).append("status", "FAILED")
                        .append("updatedAt", new java.util.Date())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER)) != null;
    }

    @Override
    public Document findUser(Object userId) {
        return mongo.getCollection(Collections.USERS).find(new Document("_id", userId)).first();
    }

    @Override
    public double creditUserWallet(Object userId, double coins) {
        Document updated = mongo.getCollection(Collections.USERS).findOneAndUpdate(
                new Document("_id", userId),
                new Document("$inc", new Document("wallet", coins)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER)
                        .projection(new Document("wallet", 1)));
        if (updated == null) throw new IllegalStateException("PAYMENT_USER_NOT_FOUND");
        return num(updated.get("wallet"));
    }

    @Override
    public void insertWalletLedger(Document payloadForWallet) {
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(payloadForWallet);
    }

    @Override public void stageRechargeExtension(Object userId,double coins,Object ledgerId) {
        if(extensions==null)throw new IllegalStateException("RECHARGE_EXTENSION_NOT_WIRED");
        extensions.extend(userId,coins,ledgerId);
    }

    @Override public void stagePaymentReceipt(Document payment,Document user,Map<String,Object> entity,Object ledgerId){
        if(receipts==null)throw new IllegalStateException("PAYMENT_RECEIPT_NOT_WIRED");
        receipts.stage(payment,user,entity,ledgerId);
    }

    private double num(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return v == null ? 0 : Double.parseDouble(String.valueOf(v)); } catch (Exception e) { return 0; }
    }
}
