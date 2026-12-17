package com.vedicmeet.appserver.payment;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.MetaConversionsClient;
import com.vedicmeet.appserver.payment.PaymentReconciliationService.ReconStatus;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Production {@link ReconciliationStore}. Mirrors the Node worker's Mongo ops. Provider status is
 * independently fetched through fail-closed gateway adapters, and successful reconciliation routes
 * through candidate-bound provider proof and the transactional {@link PaymentConfirmService}.
 * Snapshot/retry/status CAS deliberately tightens Node's ID-only updates; no terminal reopening.
 */
@Repository
public class MongoReconciliationStore implements ReconciliationStore {

    private static final int MAX_RETRIES = 10;
    private static final int BATCH_SIZE = 50;

    private final MongoTemplate mongo;
    private final VerifiedPaymentConfirmationService confirmService;
    private final PhonePeGatewayClient phonePe;
    private final PaytmGatewayClient paytm;
    private final MetaConversionsClient meta;

    public MongoReconciliationStore(
            MongoTemplate mongo,
            VerifiedPaymentConfirmationService confirmService,
            PhonePeGatewayClient phonePe,
            PaytmGatewayClient paytm,
            MetaConversionsClient meta) {
        this.mongo = mongo;
        this.confirmService = confirmService;
        this.phonePe = phonePe;
        this.paytm = paytm;
        this.meta = meta;
    }

    @Override
    public List<Document> getPendingPayments() {
        Document query = new Document("status", "INITIATED")
                .append("metaEventFired", new Document("$ne", true))
                .append("metaEventRetryCount", new Document("$lt", MAX_RETRIES))
                .append("$or", Arrays.asList(
                        new Document("paymentGateway", "phonepe"),
                        new Document("paymentGateway", "paytm"),
                        new Document("paymentGateway", new Document("$in", Arrays.asList(null, "")))
                                .append("orderId", new Document("$not", new Document("$regex", "^order_")))));
        List<Document> out = new ArrayList<>();
        mongo.getCollection(Collections.TRANSACTIONS).find(query)
                .sort(new Document("createdAt", 1)).limit(BATCH_SIZE).into(out);
        return out;
    }

    @Override
    public boolean claimPoll(Document candidate) {
        Long retry = retry(candidate);
        if (retry == null || !eligible(candidate)) return false;
        Document filter = financialFilter(candidate)
                .append("metaEventFired",new Document("$ne",true))
                .append("metaEventRetryCount",new Document("$eq",candidate.get("metaEventRetryCount")).append("$lt",MAX_RETRIES));
        return mongo.getCollection(Collections.TRANSACTIONS).updateOne(filter,
                new Document("$inc",new Document("metaEventRetryCount",1))).getMatchedCount() == 1;
    }

    @Override
    public ReconStatus phonePeStatus(String orderId) {
        ProviderPaymentStatus result=phonePe.statusDetails(orderId);
        return result!=null&&result.available()&&result.status()!=null?result.status():ReconStatus.ERROR;
    }

    @Override
    public ReconStatus paytmStatus(String orderId) {
        ProviderPaymentStatus result=paytm.statusDetails(orderId);
        return result!=null&&result.available()&&result.status()!=null?result.status():ReconStatus.ERROR;
    }

    @Override
    public void markTransactionFailed(Document candidate) {
        Long retry=retry(candidate);
        if(retry==null||!eligible(candidate))return;
        mongo.getCollection(Collections.TRANSACTIONS).updateOne(financialFilter(candidate).append("metaEventRetryCount",retry+1),
                new Document("$set", new Document("status", "FAILED")));
    }

    @Override
    public void confirmPayment(Document candidate) {
        confirmService.reconciliation(candidate);
    }

    @Override public void confirmPayment(Document candidate,ReconciliationExecution execution){confirmService.reconciliation(candidate,execution);}

    @Override
    public boolean isMetaEventFired(Object transactionId) {
        Document tx = mongo.getCollection(Collections.TRANSACTIONS).find(idFilter(transactionId)).first();
        return tx != null && Boolean.TRUE.equals(tx.get("metaEventFired"));
    }

    @Override
    public boolean claimMetaEvent(Document candidate) {
        Document updated = mongo.getCollection(Collections.TRANSACTIONS).findOneAndUpdate(
                financialFilter(candidate).append("status", new Document("$in", List.of("COMPLETED", "paid")))
                        .append("metaEventFired", new Document("$ne", true)),
                new Document("$set", new Document("metaEventFired", true).append("metaEventFiredAt", new java.util.Date())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        return updated != null;
    }

    @Override
    public void fireMetaPurchaseEvent(Document transaction) {
        meta.purchase(transaction, userIdentifier(transaction.get("userId")));
    }

    @Override
    public boolean isMetaPublisherReady() {
        return meta.isReady();
    }

    private String userIdentifier(Object userId) {
        Document user = mongo.getCollection(Collections.USERS)
                .find(idFilter(userId)).projection(new Document("details.phone", 1)).first();
        if (user == null) return userId == null ? null : String.valueOf(userId);
        Document details = user.get("details") instanceof Document value ? value : new Document();
        Object phone = details.get("phone");
        if (phone != null && !String.valueOf(phone).isBlank()) return String.valueOf(phone);
        return String.valueOf(userId);
    }

    private Document financialFilter(Document candidate){return PaymentConfirmationSnapshot.capture(candidate).claimFilter();}
    private Long retry(Document candidate){
        if(candidate==null||!(candidate.get("metaEventRetryCount") instanceof Number n))return null;
        double value=n.doubleValue();
        return Double.isFinite(value)&&value>=0&&value<MAX_RETRIES&&value==Math.rint(value)?(long)value:null;
    }
    private boolean eligible(Document candidate){
        if(!(candidate.get("_id") instanceof ObjectId)||!(candidate.get("userId") instanceof ObjectId)
                ||!"INITIATED".equals(candidate.get("status"))||Boolean.TRUE.equals(candidate.get("metaEventFired"))
                ||!(candidate.get("orderId") instanceof String order)||order.isBlank())return false;
        Object gateway=candidate.get("paymentGateway");
        return "phonepe".equals(gateway)||"paytm".equals(gateway)||((gateway==null||"".equals(gateway))&&!order.startsWith("order_"));
    }

    private Document idFilter(Object transactionId) {
        Object id = transactionId;
        if (transactionId instanceof String && ObjectId.isValid((String) transactionId)) {
            id = new ObjectId((String) transactionId);
        }
        return new Document("_id", id);
    }
}
