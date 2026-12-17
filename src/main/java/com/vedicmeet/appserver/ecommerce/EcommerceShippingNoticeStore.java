package com.vedicmeet.appserver.ecommerce;

import com.mongodb.MongoWriteException;
import com.mongodb.client.model.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;

/** Durable callback inbox. All financial operations use the existing order/ledger transaction root. */
@Repository
public class EcommerceShippingNoticeStore {
    public record Work(Document receipt,Document order,Document providerOrder){public Work{receipt=EcommerceOnlinePlan.copy(receipt);order=EcommerceOnlinePlan.copy(order);providerOrder=EcommerceOnlinePlan.copy(providerOrder);}}
    private final MongoTemplate mongo;private final EcommerceOrderModels models;private final EcommerceOrderFinanceStore finance;private final EcommerceCancelStore cancellation;
    public EcommerceShippingNoticeStore(MongoTemplate mongo,EcommerceOrderModels models,EcommerceOrderFinanceStore finance,EcommerceCancelStore cancellation){this.mongo=mongo;this.models=models;this.finance=finance;this.cancellation=cancellation;}
    public void verify(){
        if(!mongo.getCollectionNames().containsAll(Set.of(EcommerceShippingNoticePlan.COLLECTION,COLLECTION,EcommerceOrderModels.collection(),EcommerceCancelPlan.COMMANDS,com.vedicmeet.appserver.config.AppConstants.Collections.USERS,com.vedicmeet.appserver.config.AppConstants.Collections.CONSULTANTS,com.vedicmeet.appserver.config.AppConstants.Collections.WALLET_TRANSACTIONS,EcommerceAdminModels.collection("coupon"),EcommerceWalletStore.NOTICES)))throw new Rejected("SHIPPING_WEBHOOK_COLLECTION_REVIEW_REQUIRED");
        boolean recovery=false;for(Document index:mongo.getCollection(EcommerceShippingNoticePlan.COLLECTION).listIndexes()){
            if(index.containsKey("expireAfterSeconds"))throw new Rejected("SHIPPING_WEBHOOK_INDEX_REVIEW_REQUIRED");
            if(index.containsKey("partialFilterExpression")||Boolean.TRUE.equals(index.get("hidden"))||Boolean.TRUE.equals(index.get("sparse"))||Boolean.TRUE.equals(index.get("unique")))continue;
            if(index.get("key") instanceof Map<?,?> key&&new ArrayList<>(key.keySet()).equals(List.of("phase","nextAttemptAt"))&&number(key.get("phase"))==1&&number(key.get("nextAttemptAt"))==1)recovery=true;
        }if(!recovery)throw new Rejected("SHIPPING_WEBHOOK_INDEX_REVIEW_REQUIRED");
    }
    public Document accept(Document body,Document identities,String authKind,String keyId,Date now){
        String id=EcommerceShippingNoticePlan.id(body);Document receipt=new Document("_id",id).append("body",body).append("identities",identities).append("authKind",authKind).append("authKeyId",keyId).append("phase","RECEIVED").append("attempts",0).append("nextAttemptAt",now).append("createdAt",now).append("updatedAt",now);
        try{mongo.getCollection(EcommerceShippingNoticePlan.COLLECTION).insertOne(receipt);return receipt;}catch(MongoWriteException duplicate){if(duplicate.getError().getCode()!=11000)throw duplicate;Document old=receipt(id);if(!Objects.equals(body,old.get("body"))||!Objects.equals(identities,old.get("identities")))throw new Rejected("SHIPPING_WEBHOOK_HASH_CONFLICT");return old;}
    }
    public Document receipt(String id){Document row=mongo.getCollection(EcommerceShippingNoticePlan.COLLECTION).find(new Document("_id",id)).maxTime(5,TimeUnit.SECONDS).first();if(row==null)throw new Rejected("SHIPPING_WEBHOOK_RECEIPT_NOT_FOUND");return row;}
    private Document leaseFilter(Document job,Date now){return new Document("_id",job.get("_id")).append("leaseToken",job.get("leaseToken")).append("leaseUntil",new Document("$gt",now));}
    private Document lease(Document job,Date now){if(job==null)throw new Rejected("SHIPPING_WEBHOOK_LEASE_LOST");Document current=receipt(job.getString("_id"));if(!Objects.equals(job.get("leaseToken"),current.get("leaseToken"))||!(current.get("leaseUntil") instanceof Date until)||!until.after(now))throw new Rejected("SHIPPING_WEBHOOK_LEASE_LOST");return current;}
    public Document claim(String id,Date now){Document q=new Document("phase",new Document("$in",List.of("RECEIVED","BOUND"))).append("nextAttemptAt",new Document("$lte",now)).append("$or",List.of(new Document("leaseUntil",new Document("$exists",false)),new Document("leaseUntil",new Document("$lte",now))));if(id!=null)q.put("_id",id);return mongo.getCollection(EcommerceShippingNoticePlan.COLLECTION).findOneAndUpdate(q,new Document("$set",new Document("leaseToken",UUID.randomUUID().toString()).append("leaseUntil",new Date(now.getTime()+120000))).append("$inc",new Document("attempts",1)),new FindOneAndUpdateOptions().sort(new Document("nextAttemptAt",1)).returnDocument(ReturnDocument.AFTER));}
    public void defer(Document job,Date now,String review){int attempt=((Number)job.get("attempts")).intValue();Document set=new Document("updatedAt",now).append("nextAttemptAt",new Date(now.getTime()+Math.min(600000,30000L*Math.max(1,attempt))));if(review!=null||attempt>=48)set.append("phase","REVIEW").append("reviewReason",review==null?"RECOVERY_ATTEMPTS_EXHAUSTED":review);if(mongo.getCollection(EcommerceShippingNoticePlan.COLLECTION).updateOne(leaseFilter(job,now),new Document("$set",set).append("$unset",new Document("leaseToken","").append("leaseUntil",""))).getMatchedCount()!=1)throw new Rejected("SHIPPING_WEBHOOK_LEASE_LOST");}
    private Document order(ObjectId id){Document row=mongo.getCollection(EcommerceOrderModels.collection()).find(new Document("_id",id)).maxTime(5,TimeUnit.SECONDS).first();if(row==null)throw new Rejected("SHIPPING_WEBHOOK_ORDER_PENDING");return row;}
    @Transactional(transactionManager="mongoTransactionManager")
    public Work reserve(Document job,Date now){
        Document receipt=lease(job,now),ids=new Document(EcommerceOrderModels.object(receipt.get("identities"))),row;
        if(receipt.get("orderId") instanceof ObjectId id)row=order(id);else{
            List<Document> candidates=mongo.getCollection(EcommerceOrderModels.collection()).find(new Document("$or",EcommerceShippingNoticePlan.choices(ids))).limit(3).maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());
            if(candidates.isEmpty())throw new Rejected("SHIPPING_WEBHOOK_ORDER_PENDING");if(candidates.size()!=1)throw new Rejected("SHIPPING_WEBHOOK_ORDER_AMBIGUOUS");row=candidates.get(0);
        }
        String noticeId=receipt.getString("_id"),pointer=string(first(row.get(POINTER)));Document parked=null;
        if(!pointer.isEmpty()&&!noticeId.equals(pointer)){
            if(pointer.startsWith("NOTICE:"))throw new Rejected("SHIPPING_WEBHOOK_ORDER_PENDING");parked=mongo.getCollection(COLLECTION).find(new Document("_id",pointer)).first();
            if(parked==null||!Objects.equals(row.get("_id"),parked.get("orderId"))||!binding(row).equals(parked.get("binding"))||!(parked.get("adminId") instanceof ObjectId)||!List.of("admin","sub-admin").contains(string(parked.get("adminRole"))))throw new Rejected("SHIPPING_WEBHOOK_COMMAND_REVIEW_REQUIRED");
            if(live(parked,now)||"READY".equals(parked.get("phase")))throw new Rejected("SHIPPING_WEBHOOK_ORDER_PENDING");
            if(Boolean.TRUE.equals(parked.get("force"))||!List.of("DISPATCHING","UNKNOWN","VERIFIED","REVIEW").contains(parked.get("phase")))throw new Rejected("SHIPPING_WEBHOOK_COMMAND_REVIEW_REQUIRED");
        }
        boolean provisional=parked!=null&&"CREATE".equals(parked.get("operation"))||receipt.containsKey("parkedCommandId")&&Boolean.TRUE.equals(receipt.get("provisionalCreate"));
        if((!truthy(row.get("shiprocketOrderId"))||!truthy(row.get("shiprocketShipmentId")))&&!provisional)throw new Rejected("SHIPPING_WEBHOOK_ORDER_PENDING");
        EcommerceShippingNoticePlan.matches(ids,row,provisional);
        Document cancel=mongo.getCollection(EcommerceCancelPlan.COMMANDS).find(new Document("_id",row.get("_id"))).first();if(cancel!=null&&!"COMPLETED".equals(cancel.get("phase"))&&live(cancel,now))throw new Rejected("SHIPPING_WEBHOOK_ORDER_PENDING");
        if(noticeId.equals(pointer)){
            if(!binding(row).equals(receipt.get("binding")))throw new Rejected("SHIPPING_WEBHOOK_ORDER_CHANGED");return new Work(receipt,row,providerOrder(receipt,row));
        }
        Document won=mongo.getCollection(EcommerceOrderModels.collection()).findOneAndUpdate(orderFence(row),new Document("$set",new Document(POINTER,noticeId)).append("$inc",new Document(EcommerceSharePlan.VERSION,1)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));if(won==null)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");
        Document fields=new Document("phase","BOUND").append("orderId",row.get("_id")).append("binding",binding(won)).append("updatedAt",now);
        if(parked!=null){
            Document q=new Document("_id",pointer).append("phase",parked.get("phase")).append("binding",parked.get("binding"));if(mongo.getCollection(COLLECTION).updateOne(q,new Document("$set",new Document("phase","AWAITING_PROVIDER_NOTICE").append("noticeId",noticeId).append("parkedPhase",parked.get("phase")).append("updatedAt",now))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_CLAIM_LOST");
            fields.append("parkedCommandId",pointer).append("provisionalCreate",provisional).append("parkedAck",sanitized(EcommerceOrderModels.object(parked.get("ack"))));
        }
        if(mongo.getCollection(EcommerceShippingNoticePlan.COLLECTION).updateOne(leaseFilter(job,now),new Document("$set",fields)).getMatchedCount()!=1)throw new Rejected("SHIPPING_WEBHOOK_LEASE_LOST");receipt.putAll(fields);return new Work(receipt,won,providerOrder(receipt,won));
    }
    private boolean live(Document command,Date now){return command.get("leaseUntil") instanceof Date lease&&lease.after(now)||"DISPATCHING".equals(command.get("phase"))&&command.get("dispatchAt") instanceof Date sent&&sent.after(new Date(now.getTime()-120000));}
    static Document providerOrder(Document receipt,Document order){
        Document candidate=EcommerceOnlinePlan.copy(order);Document ack=new Document(EcommerceOrderModels.object(receipt.get("parkedAck"))),ids=new Document(EcommerceOrderModels.object(receipt.get("identities")));
        if(Boolean.TRUE.equals(receipt.get("provisionalCreate"))){
            if(!truthy(candidate.get("shiprocketOrderId"))){Object parent=first(ack.get("order_id"),ack.get("orderId"),list(ids.get("provider")).stream().findFirst().orElse(null));if(truthy(parent))candidate.put("shiprocketOrderId",providerNumber(parent));}
            if(!truthy(candidate.get("shiprocketShipmentId"))){Object child=first(ack.get("shipment_id"),ack.get("shipmentId"),list(ids.get("shipment")).stream().findFirst().orElse(null));if(truthy(child))candidate.put("shiprocketShipmentId",providerNumber(child));}
        }
        // Empty native AWB may legitimately be assigned between CREATE and this receipt.
        return candidate;
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public Document complete(Document job,EcommerceShipmentGateway.Proof proof,Date now){
        Document receipt=lease(job,now),before=order(receipt.getObjectId("orderId"));String noticeId=receipt.getString("_id"),priorState=string(first(before.get("orderStatus"),"cancelled"));
        if(!"BOUND".equals(receipt.get("phase"))||!noticeId.equals(before.get(POINTER))||!binding(before).equals(receipt.get("binding")))throw new Rejected("SHIPPING_WEBHOOK_ORDER_CHANGED");
        EcommerceShippingNoticePlan.proof(receipt,before,providerOrder(receipt,before),proof,now);
        if(EcommerceSharePlan.flag(before.get("walletRefunded"))&&!EcommerceCancelPlan.cancelled(before))throw new Rejected("SHIPPING_WEBHOOK_REFUNDED_ORDER_REVIEW_REQUIRED");
        if(mongo.getCollection(EcommerceShippingNoticePlan.COLLECTION).updateOne(leaseFilter(job,now),new Document("$inc",new Document("completionFence",1))).getMatchedCount()!=1)throw new Rejected("SHIPPING_WEBHOOK_LEASE_LOST");
        Document tracking=EcommerceShippingNoticePlan.tracking(receipt,proof);boolean cancelled="CANCELLED".equals(EcommerceShipmentPlan.status(tracking.get("status")).get("orderStatus"));
        Document changes=new Document();
        if(Boolean.TRUE.equals(receipt.get("provisionalCreate")))changes.append("shiprocketOrderId",proof.providerId()).append("shiprocketShipmentId",proof.shipmentId()).append("shiprocketChannelOrderId",proof.channelId());
        // For cancellation preserve the source cancellation-history entry,not an extra tracking entry.
        if(!cancelled)changes.putAll(EcommerceShipmentPlan.changes(before,tracking,receipt.get("body"),now,models));
        if(!changes.isEmpty()){stampSavedHistory(before,changes,now);changes.put("updatedAt",now);Document inc=new Document(EcommerceSharePlan.VERSION,1);if(changes.containsKey("statusHistory"))inc.put("__v",1);
            Document written=mongo.getCollection(EcommerceOrderModels.collection()).findOneAndUpdate(orderFence(before),new Document("$set",changes).append("$inc",inc),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));if(written==null)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");before=written;
        }
        Document changed=cancelled?cancellation.applyConfirmedProviderCancellation(before,string(first(tracking.get("message"),"Cancelled on Shiprocket")),now):finance.transition(before,now,priorState);
        finishPendingCancellation(receipt,changed,cancelled,now);
        String restore=resolveParked(receipt,changed,proof,now);Document q=orderFence(changed),update=new Document("$inc",new Document(EcommerceSharePlan.VERSION,1));
        if(restore==null)update.put("$unset",new Document(POINTER,""));else update.put("$set",new Document(POINTER,restore));
        Document cleared=mongo.getCollection(EcommerceOrderModels.collection()).findOneAndUpdate(q,update,new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));if(cleared==null)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");
        if(mongo.getCollection(EcommerceShippingNoticePlan.COLLECTION).updateOne(leaseFilter(job,now),new Document("$set",new Document("phase","COMPLETED").append("proof",proof.document()).append("completedAt",now).append("updatedAt",now)).append("$unset",new Document("leaseToken","").append("leaseUntil",""))).getMatchedCount()!=1)throw new Rejected("SHIPPING_WEBHOOK_LEASE_LOST");return cleared;
    }
    private void finishPendingCancellation(Document receipt,Document changed,boolean cancelled,Date now){
        Document command=mongo.getCollection(EcommerceCancelPlan.COMMANDS).find(new Document("_id",changed.get("_id"))).first();if(command==null||"COMPLETED".equals(command.get("phase")))return;
        if(!(command.get("adminId") instanceof ObjectId)||!List.of("admin","sub-admin").contains(string(command.get("adminRole")))||!"ADMIN".equals(command.get("source"))||!Objects.equals(EcommerceCancelPlan.binding(changed),command.get("binding")))throw new Rejected("SHIPPING_WEBHOOK_CANCELLATION_REVIEW_REQUIRED");
        Document q=new Document("_id",command.get("_id")).append("phase",command.get("phase")).append("binding",command.get("binding"));Document set=new Document("phase",cancelled?"COMPLETED":"REVIEW").append("resolvedByNotice",receipt.get("_id")).append("updatedAt",now);if(!cancelled)set.put("reviewReason","PROVIDER_STATE_REQUIRES_REVIEW");
        if(mongo.getCollection(EcommerceCancelPlan.COMMANDS).updateOne(q,new Document("$set",set).append("$unset",new Document("leaseToken","").append("leaseUntil",""))).getMatchedCount()!=1)throw new Rejected("CANCELLATION_CLAIM_LOST");
    }
    private String resolveParked(Document receipt,Document order,EcommerceShipmentGateway.Proof proof,Date now){
        if(!receipt.containsKey("parkedCommandId"))return null;String id=receipt.getString("parkedCommandId");Document command=mongo.getCollection(COLLECTION).find(new Document("_id",id)).first();if(command==null||!"AWAITING_PROVIDER_NOTICE".equals(command.get("phase"))||!Objects.equals(receipt.get("_id"),command.get("noticeId")))throw new Rejected("SHIPMENT_CLAIM_LOST");
        String state=EcommerceShipmentPlan.status(proof.tracking().get("status")).getString("orderStatus");boolean terminal=List.of("SHIPPED","OUT_FOR_DELIVERY","DELIVERED","CANCELLED","RTO","RETURNED").contains(state);
        boolean fulfilled=switch(Operation.valueOf(command.getString("operation"))){case CREATE,SYNC->true;case PICKUP->terminal||"PACKED".equals(state)||Boolean.TRUE.equals(proof.tracking().get("pickupConfirmed"));case AWB->terminal||!proof.awb().isEmpty()&&(!truthy(command.get("courierId"))||string(command.get("courierId")).equals(string(first(proof.tracking().get("courierCompanyId")))));};
        Document set=new Document("phase",fulfilled?"COMPLETED":"UNKNOWN").append("updatedAt",now).append("resolvedByNotice",receipt.get("_id")).append("noticeProof",proof.document());
        if(fulfilled)set.put("completedAt",now);else set.append("binding",binding(order)).append("nextAttemptAt",now).append("bindingBeforeNotice",command.get("binding"));
        if(mongo.getCollection(COLLECTION).updateOne(new Document("_id",id).append("phase","AWAITING_PROVIDER_NOTICE").append("noticeId",receipt.get("_id")),new Document("$set",set).append("$unset",new Document("leaseToken","").append("leaseUntil",""))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_CLAIM_LOST");return fulfilled?null:id;
    }
    public Document result(Document receipt){if("COMPLETED".equals(receipt.get("phase"))&&receipt.get("orderId") instanceof ObjectId id)return order(id);throw new Rejected("REVIEW".equals(receipt.get("phase"))?"SHIPPING_WEBHOOK_REVIEW_REQUIRED":"SHIPPING_WEBHOOK_PENDING");}
}
