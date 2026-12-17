package com.vedicmeet.appserver.ecommerce;

import com.mongodb.client.model.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;

/** Native-order serialization, durable external outcomes and atomic status/financial completion. */
@Repository
public class EcommerceShipmentStore {
    public record Work(Document order,Document command){public Work{order=EcommerceOnlinePlan.copy(order);command=command==null?null:EcommerceOnlinePlan.copy(command);}}
    private final MongoTemplate mongo;private final EcommerceOrderModels models;
    private final EcommerceOrderFinanceStore finance;private final EcommerceCancelStore cancellations;
    public EcommerceShipmentStore(MongoTemplate mongo,EcommerceOrderModels models,EcommerceOrderFinanceStore finance,EcommerceCancelStore cancellations){this.mongo=mongo;this.models=models;this.finance=finance;this.cancellations=cancellations;}
    public void verifyNamespaces(){if(!mongo.getCollectionNames().containsAll(Set.of(COLLECTION,EcommerceOrderModels.collection(),EcommerceCancelPlan.COMMANDS,Collections.ADMINS,Collections.USERS,Collections.CONSULTANTS,Collections.WALLET_TRANSACTIONS,EcommerceAdminModels.collection("coupon"),EcommerceWalletStore.NOTICES)))throw new Rejected("ECOMMERCE_SHIPPING_COLLECTION_REVIEW_REQUIRED");}
    public void verifyIndexes(){boolean recovery=false;for(Document index:mongo.getCollection(COLLECTION).listIndexes()){
        if(index.containsKey("expireAfterSeconds"))throw new Rejected("ECOMMERCE_SHIPPING_INDEX_REVIEW_REQUIRED");
        if(index.containsKey("partialFilterExpression")||Boolean.TRUE.equals(index.get("sparse"))||Boolean.TRUE.equals(index.get("hidden"))||Boolean.TRUE.equals(index.get("unique")))continue;
        if(index.get("key") instanceof Map<?,?> key&&key.size()==2&&new ArrayList<>(key.keySet()).equals(List.of("phase","nextAttemptAt"))&&number(key.get("phase"))==1&&number(key.get("nextAttemptAt"))==1)recovery=true;
    }if(!recovery)throw new Rejected("ECOMMERCE_SHIPPING_INDEX_REVIEW_REQUIRED");}
    private void admin(EcommerceCancelPlan.Admin actor){
        if(actor==null)throw new Rejected("ADMIN_NOT_FOUND");actor.validate();Document q=new Document("_id",actor.id()).append("status",true).append("isDeleted",new Document("$ne",true));
        if(actor.version()!=null){if(actor.version()==0)q.append("$or",List.of(new Document("authTokenVersion",0),new Document("authTokenVersion",new Document("$exists",false))));else q.append("authTokenVersion",actor.version());}
        if(mongo.getCollection(Collections.ADMINS).findOneAndUpdate(q,new Document("$inc",new Document("javaEcommerceAdminFence",1)))==null)throw new Rejected("ADMIN_NOT_FOUND");
    }
    private Document order(ObjectId id){Document row=mongo.getCollection(EcommerceOrderModels.collection()).find(new Document("_id",id)).maxTime(5,TimeUnit.SECONDS).first();if(row==null)throw new Rejected("ORDER_NOT_FOUND");return row;}
    public Document user(Document order){Document user=mongo.getCollection(Collections.USERS).find(new Document("_id",order.get("userId"))).projection(new Document("name",1).append("userId",1).append("details",1).append("phone",1).append("email",1)).maxTime(5,TimeUnit.SECONDS).first();return user==null?new Document():user;}
    public Work load(String commandId){Document command=mongo.getCollection(COLLECTION).find(new Document("_id",commandId)).maxTime(5,TimeUnit.SECONDS).first();if(command==null)throw new Rejected("SHIPMENT_COMMAND_NOT_FOUND");
        if(!(command.get("orderId") instanceof ObjectId)||!(command.get("adminId") instanceof ObjectId)||!("admin".equals(command.get("adminRole"))||"sub-admin".equals(command.get("adminRole"))))throw new Rejected("SHIPMENT_REVIEW_REQUIRED");
        Document order=order(command.getObjectId("orderId"));if(!"COMPLETED".equals(command.get("phase"))&&(!commandId.equals(order.get(POINTER))||!binding(order).equals(command.get("binding"))))throw new Rejected("SHIPMENT_REVIEW_REQUIRED");return new Work(order,command);
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public Work prepare(ObjectId id,String commandId,Document input,EcommerceCancelPlan.Admin actor,Date now){
        admin(actor);Document row=order(id),prior=mongo.getCollection(COLLECTION).find(new Document("_id",commandId)).first();
        if(prior!=null){if(!id.equals(prior.get("orderId"))||!sameInput(prior,input))throw new Rejected("SHIPMENT_IDEMPOTENCY_CONFLICT");return load(commandId);}
        if(row.get(POINTER)!=null){Work active=load(string(row.get(POINTER)));if("COMPLETED".equals(active.command().get("phase"))||!sameInput(active.command(),input))throw new Rejected("SHIPMENT_PENDING");return active;}
        Document cancel=mongo.getCollection(EcommerceCancelPlan.COMMANDS).find(new Document("_id",id)).first();
        if(cancel!=null&&!"COMPLETED".equals(cancel.get("phase")))throw new Rejected("CANCELLATION_PENDING");
        Operation operation=Operation.valueOf(input.getString("operation"));
        if(operation==Operation.CREATE&&truthy(row.get("shiprocketShipmentId"))&&!Boolean.TRUE.equals(input.get("force")))return new Work(row,null);
        if(operation!=Operation.SYNC&&(EcommerceCancelPlan.cancelled(row)||EcommerceSharePlan.flag(row.get("walletRefunded"))))throw new Rejected("SHIPMENT_CANCELLED_ORDER_REVIEW_REQUIRED");
        if((operation==Operation.AWB||operation==Operation.PICKUP)&&!truthy(row.get("shiprocketShipmentId")))throw new Rejected("SHIPROCKET_SHIPMENT_NOT_CREATED");
        if(operation==Operation.SYNC&&!truthy(row.get("awbCode")))throw new Rejected("AWB_NOT_GENERATED");
        Document won=mongo.getCollection(EcommerceOrderModels.collection()).findOneAndUpdate(orderFence(row),new Document("$set",new Document(POINTER,commandId)).append("$inc",new Document(EcommerceSharePlan.VERSION,1)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(won==null)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");
        Document command=new Document(input).append("_id",commandId).append("orderId",id).append("binding",binding(won)).append("originalProvider",new Document("shiprocketOrderId",row.get("shiprocketOrderId")).append("shiprocketShipmentId",row.get("shiprocketShipmentId")).append("awbCode",row.get("awbCode"))).append("adminId",actor.id()).append("adminRole",actor.role()).append("adminVersion",actor.version())
                .append("phase","READY").append("attempts",0).append("nextAttemptAt",now).append("createdAt",now).append("updatedAt",now);
        mongo.getCollection(COLLECTION).insertOne(command);return new Work(won,command);
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void retireReady(String commandId,EcommerceCancelPlan.Admin actor,Date now){
        admin(actor);Work work=load(commandId);Document c=work.command();
        if(!"READY".equals(c.get("phase"))||c.containsKey("dispatchAt")||c.containsKey("dispatchToken")||c.get("leaseUntil") instanceof Date until&&until.after(now))throw new Rejected("SHIPMENT_RETIRE_REVIEW_REQUIRED");
        if(mongo.getCollection(EcommerceOrderModels.collection()).updateOne(orderFence(work.order()),new Document("$unset",new Document(POINTER,"")).append("$inc",new Document(EcommerceSharePlan.VERSION,1))).getMatchedCount()!=1)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");
        if(mongo.getCollection(COLLECTION).updateOne(new Document("_id",commandId).append("phase","READY").append("dispatchAt",new Document("$exists",false)).append("dispatchToken",new Document("$exists",false)),new Document("$set",new Document("phase","RETIRED").append("retiredBy",actor.id()).append("retiredAt",now).append("updatedAt",now))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_CLAIM_LOST");
    }
    private boolean sameInput(Document a,Document b){for(String field:List.of("operation","force","courierId"))if(!Objects.equals(a.get(field),b.get(field)))return false;return true;}
    private Document leaseFilter(Document job,Date now){return new Document("_id",job.get("_id")).append("leaseToken",job.get("leaseToken")).append("leaseUntil",new Document("$gt",now));}
    private void lease(Document command,Document job,Date now){if(job!=null){if(!Objects.equals(command.get("_id"),job.get("_id"))||mongo.getCollection(COLLECTION).updateOne(leaseFilter(job,now),new Document("$inc",new Document("leaseUses",1))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_LEASE_LOST");}else if(command.get("leaseUntil") instanceof Date until&&until.after(now))throw new Rejected("SHIPMENT_PENDING");}
    @Transactional(transactionManager="mongoTransactionManager")
    public String dispatch(String id,Date now,Document job){Work work=load(id);lease(work.command(),job,now);if(!"READY".equals(work.command().get("phase")))return null;
        Object rawVersion=work.command().get("adminVersion");admin(new EcommerceCancelPlan.Admin(work.command().getObjectId("adminId"),work.command().getString("adminRole"),rawVersion==null?null:((Number)rawVersion).intValue()));
        if(mongo.getCollection(EcommerceOrderModels.collection()).updateOne(orderFence(work.order()),new Document("$inc",new Document(EcommerceSharePlan.VERSION,1))).getMatchedCount()!=1)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");
        String token=UUID.randomUUID().toString();if(mongo.getCollection(COLLECTION).updateOne(new Document("_id",id).append("phase","READY").append("binding",work.command().get("binding")),new Document("$set",new Document("phase","DISPATCHING").append("dispatchToken",token).append("dispatchAt",now).append("nextAttemptAt",new Date(now.getTime()+120000)).append("updatedAt",now))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_PENDING");return token;
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public void acknowledge(String id,String token,Document ack,Date now,Document job){Work w=load(id);lease(w.command(),job,now);Document safe=sanitized(ack);if(mongo.getCollection(COLLECTION).updateOne(new Document("_id",id).append("phase","DISPATCHING").append("dispatchToken",token),new Document("$set",new Document("ack",safe).append("phase","UNKNOWN").append("updatedAt",now).append("nextAttemptAt",new Date(now.getTime()+30000)))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_CLAIM_LOST");}
    public void uncertain(String id,String token,Date now,boolean notSent){mongo.getCollection(COLLECTION).updateOne(new Document("_id",id).append("phase","DISPATCHING").append("dispatchToken",token),new Document("$set",new Document("phase",notSent?"READY":"UNKNOWN").append("updatedAt",now).append("nextAttemptAt",new Date(now.getTime()+30000))));}
    @Transactional(transactionManager="mongoTransactionManager")
    public void observe(String id,EcommerceShipmentGateway.Proof proof,Date now,Document job){Work w=load(id);lease(w.command(),job,now);if("COMPLETED".equals(w.command().get("phase")))return;
        if(!List.of("UNKNOWN","DISPATCHING","VERIFIED").contains(w.command().get("phase")))throw new Rejected("SHIPMENT_PENDING");
        if(proof==null||!List.of("VERIFIED","PENDING","UNAVAILABLE","REVIEW").contains(proof.state()))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        if("VERIFIED".equals(proof.state()))proof(w,proof,now);
        if("VERIFIED".equals(w.command().get("phase"))&&!"VERIFIED".equals(proof.state()))return;
        String phase="VERIFIED".equals(proof.state())?"VERIFIED":"REVIEW".equals(proof.state())?"REVIEW":"UNKNOWN";
        if(mongo.getCollection(COLLECTION).updateOne(new Document("_id",id).append("phase",w.command().get("phase")).append("binding",w.command().get("binding")),new Document("$set",new Document("phase",phase).append("proof",proof.document()).append("updatedAt",now).append("nextAttemptAt",new Date(now.getTime()+30000)))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_CLAIM_LOST");
    }
    static void proof(Work work,EcommerceShipmentGateway.Proof p,Date now){
        Document order=work.order(),command=work.command();Operation op=Operation.valueOf(command.getString("operation"));
        if(!"VERIFIED".equals(p.state())||p.awb()==null||p.observedAt()==null||p.observedAt().before(new Date(now.getTime()-300000))||p.observedAt().after(new Date(now.getTime()+10000))||!EcommerceCancelPlan.channel(order).equals(p.channelId())||providerNumber(p.providerId()).isEmpty()||providerNumber(p.shipmentId()).isEmpty())throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        if(!p.shipmentId().equals(string(first(p.tracking().get("shipmentId"))))||!p.awb().equals(string(first(p.tracking().get("awb"))))||!truthy(p.tracking().get("status")))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        if(op!=Operation.CREATE&&(!EcommerceCancelPlan.providerId(order).equals(p.providerId())||!providerNumber(order.get("shiprocketShipmentId")).equals(p.shipmentId())))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        if(op==Operation.CREATE&&Boolean.TRUE.equals(command.get("force"))&&(p.providerId().equals(string(first(order.get("shiprocketOrderId"))))||p.shipmentId().equals(string(first(order.get("shiprocketShipmentId"))))))throw new Rejected("SHIPMENT_FORCE_REVIEW_REQUIRED");
        if(op==Operation.SYNC&&!string(first(order.get("awbCode"))).equals(p.awb())||op==Operation.AWB&&p.awb().isBlank())throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        String state=EcommerceShipmentPlan.status(verifiedStatus(p.tracking().get("status"))).getString("orderStatus");
        if("CANCELLED".equals(state)&&!Boolean.TRUE.equals(p.tracking().get("parentCancellationConfirmed")))throw new Rejected("SHIPMENT_CANCELLATION_UNCONFIRMED");
        if((op==Operation.CREATE||op==Operation.PICKUP)&&List.of("CANCELLED","SHIPPED","DELIVERED","OUT_FOR_DELIVERY","RTO","RETURNED").contains(state)||op==Operation.AWB&&"CANCELLED".equals(state))throw new Rejected("SHIPMENT_STATE_ADVANCED");
        if(op==Operation.PICKUP&&!"PACKED".equals(state)&&!Boolean.TRUE.equals(p.tracking().get("pickupConfirmed")))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        Map<String,Object> ack=EcommerceOrderModels.object(command.get("ack"));
        if(op==Operation.CREATE){
            String parent=providerNumber(first(ack.get("order_id"),ack.get("orderId"))),shipment=providerNumber(first(ack.get("shipment_id"),ack.get("shipmentId")));
            if(!parent.isEmpty()&&!parent.equals(p.providerId())||!shipment.isEmpty()&&!shipment.equals(p.shipmentId())||truthy(ack.get("channel_order_id"))&&!string(ack.get("channel_order_id")).equals(p.channelId()))throw new Rejected("SHIPMENT_PROOF_MISMATCH");
        }
        if(op==Operation.AWB&&!ack.isEmpty()){
            Document extracted=EcommerceShipmentPlan.extract(EcommerceOrderModels.object(first(ack.get("response"),ack)));
            String ackState=EcommerceShipmentPlan.status(first(extracted.get("status"),"AWB_ASSIGNED")).getString("orderStatus");
            if(!ackState.equals(state)||truthy(extracted.get("awb"))&&!string(extracted.get("awb")).equals(p.awb()))throw new Rejected("SHIPMENT_STATUS_CONTRADICTION");
        }
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public Document complete(String id,RefundMode refundMode,Date now,Document job){
        if(refundMode==null)throw new Rejected("SHIPMENT_REFUND_POLICY_REVIEW_REQUIRED");
        Work work=load(id);Document command=work.command(),before=work.order();if("COMPLETED".equals(command.get("phase")))return before;lease(command,job,now);
        if(!"VERIFIED".equals(command.get("phase")))throw new Rejected("REVIEW".equals(command.get("phase"))?"SHIPMENT_REVIEW_REQUIRED":"SHIPMENT_PENDING");
        var proof=EcommerceShipmentGateway.Proof.from(new Document(EcommerceOrderModels.object(command.get("proof"))));proof(work,proof,now);
        if(mongo.getCollection(COLLECTION).updateOne(new Document("_id",id).append("phase","VERIFIED").append("binding",command.get("binding")),new Document("$inc",new Document("completionFence",1))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_CLAIM_LOST");
        Operation operation=Operation.valueOf(command.getString("operation"));Document changed;
        boolean cancel=operation==Operation.SYNC&&"CANCELLED".equals(EcommerceShipmentPlan.status(proof.tracking().get("status")).get("orderStatus"));
        if(cancel&&refundMode==RefundMode.ATOMIC_ALL)changed=cancellations.applyConfirmedProviderCancellation(before,string(first(proof.tracking().get("message"),"Cancelled on Shiprocket")),now);
        else {
            Document changes=changes(before,command,proof,now);stampSavedHistory(before,changes,now);Document increments=new Document(EcommerceSharePlan.VERSION,1);if(changes.containsKey("statusHistory"))increments.put("__v",1);
            changes.put("updatedAt",now);changed=mongo.getCollection(EcommerceOrderModels.collection()).findOneAndUpdate(orderFence(before),new Document("$set",changes).append("$inc",increments),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
            if(changed==null)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");
            if(operation==Operation.AWB||operation==Operation.SYNC)changed=finance.transition(changed,now,string(first(before.get("orderStatus"),"cancelled")));
        }
        Document cleared=mongo.getCollection(EcommerceOrderModels.collection()).findOneAndUpdate(orderFence(changed),new Document("$unset",new Document(POINTER,"")).append("$inc",new Document(EcommerceSharePlan.VERSION,1)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));if(cleared==null)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");
        if(mongo.getCollection(COLLECTION).updateOne(new Document("_id",id).append("phase","VERIFIED"),new Document("$set",new Document("phase","COMPLETED").append("updatedAt",now).append("completedAt",now)).append("$unset",new Document("leaseToken","").append("leaseUntil",""))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_CLAIM_LOST");return cleared;
    }
    Document changes(Document order,Document command,EcommerceShipmentGateway.Proof proof,Date now){
        Operation op=Operation.valueOf(command.getString("operation"));Document raw=command.get("ack") instanceof Map<?,?> m&&!m.isEmpty()?sanitized(EcommerceOrderModels.object(m)):proof.raw();
        if(op==Operation.SYNC)return EcommerceShipmentPlan.changes(order,proof.tracking(),proof.raw(),now,models);
        if(op==Operation.AWB&&EcommerceOrderModels.object(command.get("ack")).isEmpty())return EcommerceShipmentPlan.changes(order,proof.tracking(),proof.raw(),now,models);
        if(op==Operation.AWB){Document extracted=EcommerceShipmentPlan.extract(EcommerceOrderModels.object(first(raw.get("response"),raw)));extracted.put("status",first(extracted.get("status"),"AWB_ASSIGNED"));extracted.put("shipmentId",proof.shipmentId());extracted.put("awb",proof.awb());extracted.put("courierName",first(extracted.get("courierName"),proof.tracking().get("courierName")));extracted.put("courierCompanyId",first(extracted.get("courierCompanyId"),proof.tracking().get("courierCompanyId")));return EcommerceShipmentPlan.changes(order,extracted,raw,now,models);}
        String status=op==Operation.CREATE?"SHIPROCKET_ORDER_CREATED":"PICKUP_SCHEDULED",message=string(first(raw.get("message"),op==Operation.CREATE?"Shiprocket shipment created":"Shiprocket pickup requested"));
        List<Object> history=new ArrayList<>(list(order.get("statusHistory")));history.add(list(models.document(new Document("statusHistory",List.of(new Document("status",status).append("message",message).append("date",now).append("raw",raw))),now).get("statusHistory")).get(0));
        Document changes=new Document("shippingStatus",status).append("orderStatus",op==Operation.CREATE?"CONFIRMED":"PACKED").append("statusHistory",history);
        if(op==Operation.CREATE){changes.append("shiprocketRaw",raw).append("shiprocketOrderId",proof.providerId()).append("shiprocketShipmentId",proof.shipmentId()).append("shiprocketChannelOrderId",proof.channelId());Object sourceAwb=first(raw.get("awb_code"),EcommerceShipmentPlan.extract(raw).get("awb"));if(truthy(sourceAwb))changes.put("awbCode",string(sourceAwb));else if(EcommerceOrderModels.object(command.get("ack")).isEmpty()&&!proof.awb().isEmpty())changes.put("awbCode",proof.awb());}
        else changes.put("pickupScheduledAt",now);return changes;
    }
    public Document claim(Date now){return claim(now,true);}
    public Document claim(Date now,boolean dispatchAllowed){return mongo.getCollection(COLLECTION).findOneAndUpdate(new Document("phase",new Document("$in",dispatchAllowed?List.of("READY","DISPATCHING","UNKNOWN","VERIFIED"):List.of("DISPATCHING","UNKNOWN","VERIFIED"))).append("nextAttemptAt",new Document("$lte",now)).append("$or",List.of(new Document("leaseUntil",new Document("$exists",false)),new Document("leaseUntil",new Document("$lte",now)))),new Document("$set",new Document("leaseToken",UUID.randomUUID().toString()).append("leaseUntil",new Date(now.getTime()+120000))).append("$inc",new Document("attempts",1)),new FindOneAndUpdateOptions().sort(new Document("nextAttemptAt",1)).returnDocument(ReturnDocument.AFTER));}
    public void renew(Document job,Date now){if(mongo.getCollection(COLLECTION).updateOne(leaseFilter(job,now),new Document("$set",new Document("leaseUntil",new Date(now.getTime()+120000)))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_LEASE_LOST");}
    public void defer(Document job,Date now,String review){int attempts=((Number)job.get("attempts")).intValue();Document set=new Document("updatedAt",now).append("nextAttemptAt",new Date(now.getTime()+Math.min(600000,30000L*Math.max(1,attempts))));if(review!=null||attempts>=48)set.append("phase","REVIEW").append("reviewReason",review==null?"RECOVERY_ATTEMPTS_EXHAUSTED":review);if(mongo.getCollection(COLLECTION).updateOne(leaseFilter(job,now),new Document("$set",set).append("$unset",new Document("leaseToken","").append("leaseUntil",""))).getMatchedCount()!=1)throw new Rejected("SHIPMENT_LEASE_LOST");}
}
