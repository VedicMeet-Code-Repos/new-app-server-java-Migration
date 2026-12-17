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
import static com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.*;

@Repository
public class EcommerceWalletStore {
    public static final String NOTICES="java_ecommerce_coupon_notices";
    private final MongoTemplate mongo;private final EcommerceCartStore carts;private final EcommerceCodStore checkout;private final EcommerceOrderModels models;
    public EcommerceWalletStore(MongoTemplate mongo,EcommerceCartStore carts,EcommerceCodStore checkout,EcommerceOrderModels models){this.mongo=mongo;this.carts=carts;this.checkout=checkout;this.models=models;}
    /** Mongo rounds the guarded balance and final subtraction exactly as the source pipeline. */
    public static Document debitFilter(ObjectId user,double amount){return new Document("_id",user).append("$expr",new Document("$gte",List.of(new Document("$round",List.of(new Document("$toDouble",new Document("$ifNull",List.of("$wallet",0))),2)),numeric(amount))));}
    public static List<Document> debitPipeline(double amount){return List.of(new Document("$set",new Document("wallet",new Document("$round",List.of(new Document("$subtract",List.of(new Document("$toDouble",new Document("$ifNull",List.of("$wallet",0))),numeric(amount))),2)))));}
    @Transactional(transactionManager="mongoTransactionManager")
    public Map<String,Object> commit(Map<String,Object> input,Actor actor,Date now,String no,ObjectId orderId,ObjectId debitId){
        if(actor==null||actor.id()==null||!"user".equals(actor.role()))throw new Rejected("USER_NOT_FOUND");EcommerceCodPlan.shipping(input);
        Map<String,Object> summary=carts.execute("checkout-summary",Map.of("platform",first(input.get("platform"))),actor,now);
        if(list(summary.get("items")).isEmpty())throw new Rejected("CART_EMPTY");double amount=EcommerceWalletPlan.amount(summary);
        Document user=mongo.getCollection(Collections.USERS).find(new Document("_id",actor.id())).projection(new Document("wallet",1)).maxTime(5,TimeUnit.SECONDS).first();
        if(user==null)throw new Rejected("USER_NOT_FOUND");double balance=EcommerceWalletPlan.coins(user.get("wallet"));if(balance<amount)throw new EcommerceWalletPlan.Insufficient(balance,amount);
        Document coupon=summary.get("coupon") instanceof Map<?,?>?new Document(object(summary.get("coupon"))):null;
        if(coupon!=null){coupon.put("_id",id(coupon.get("_id")));checkout.consumeCoupon(coupon,now);}
        Document debited=mongo.getCollection(Collections.USERS).findOneAndUpdate(debitFilter(actor.id(),amount),debitPipeline(amount),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER).maxTime(5,TimeUnit.SECONDS));
        if(debited==null)throw new EcommerceWalletPlan.Insufficient(balance,amount);
        double remaining=EcommerceWalletPlan.coins(debited.get("wallet"));String merchant=EcommerceWalletPlan.merchant(actor.id(),now);
        Document ledger=models.ledger(EcommerceWalletPlan.debit(actor.id(),debitId,orderId,no,merchant,summary.get("cartId"),amount,now),now);
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(ledger);
        // Public couponCode/private proof never reaches this trusted paid-order construction.
        Map<String,Object> shippingOnly=new LinkedHashMap<>(EcommerceCodPlan.shipping(input));shippingOnly.put("platform",first(input.get("platform")));
        Document raw=EcommerceCodPlan.order(summary,shippingOnly,actor,null,now,no,orderId);
        raw.append("paymentMethod","WALLET").append("paymentStatus","PAID").append("paymentGateway","WALLET").append("walletTransactionId",debitId).append("merchantOrderId",merchant).append("gatewayOrderId",debitId.toHexString()).append("gatewayTransactionId",debitId.toHexString()).append("paidAt",now);
        Document order=models.document(raw,now);mongo.getCollection(EcommerceOrderModels.collection()).insertOne(order);
        settlePaidShare(order,now);
        if(coupon!=null)carts.syncUsage(coupon,now);
        carts.execute("clear",Map.of(),actor,now);
        carts.event(actor,map("eventType","order_place","screen","checkout","orderId",orderId,"metadata",map("orderNo",no,"total",order.get("total"),"itemCount",summary.get("itemCount"))),now);
        carts.event(actor,map("eventType","payment_wallet","screen",first(input.get("screen"),"checkout"),"orderId",orderId,"metadata",map("orderNo",no,"amount",numeric(amount),"walletBalance",numeric(remaining),"paymentMethod","WALLET","paymentGateway","WALLET")),now);
        Map<String,Object> result=new LinkedHashMap<>(models.json(order,now));result.put("walletBalance",numeric(remaining));return result;
    }
    void settlePaidShare(Document order,Date now){ObjectId cons=id(order.get("consultantId"));double raw=number(first(order.get("consultantShareAmount"),0));if(!Double.isFinite(raw))throw new Rejected("INVALID_CONSULTANT_SHARE");double coins=Math.floor(raw+0.5);if(cons==null||coins<=0)return;
        Document current=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",cons)).projection(new Document("wallet",1)).maxTime(5,TimeUnit.SECONDS).first();
        if(current==null||current.containsKey("wallet")&&(!(current.get("wallet") instanceof Number n)||!Double.isFinite(n.doubleValue())))throw new Rejected("CONSULTANT_WALLET_REVIEW_REQUIRED");
        Document set=new Document("consultantShareCredited",true).append("consultantShareHeld",false).append("consultantShareCreditedAt",now).append("updatedAt",now).append(EcommerceSharePlan.GENERATION,1L);
        Document locked=mongo.getCollection(EcommerceOrderModels.collection()).findOneAndUpdate(new Document("_id",order.get("_id")).append("paymentStatus","PAID").append("orderStatus",new Document("$nin",List.of("CANCELLED","RETURNED","RTO"))).append("consultantShareCredited",new Document("$ne",true)).append("consultantId",cons).append("consultantShareAmount",new Document("$gt",0)),new Document("$set",set),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(locked==null)throw new Rejected("CONSULTANT_SHARE_CHANGED_RETRY");
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(models.ledger(EcommerceWalletPlan.commission(order,new ObjectId(),coins,now),now));
        if(mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",cons),new Document("$inc",new Document("wallet",numeric(coins)))).getMatchedCount()!=1)throw new Rejected("CONSULTANT_WALLET_REVIEW_REQUIRED");
        order.putAll(set);mongo.getCollection(NOTICES).insertOne(EcommerceWalletPlan.notification(order,coins,now));
    }
}
