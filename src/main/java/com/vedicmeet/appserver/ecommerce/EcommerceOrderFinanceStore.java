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
import static com.vedicmeet.appserver.ecommerce.EcommerceSharePlan.*;

/** One order's share transition is atomic. Never invokes a provider or repairs old balances. */
@Repository
public class EcommerceOrderFinanceStore {
    private final MongoTemplate mongo;
    private final EcommerceCartStore actors;
    private final EcommerceOrderModels models;
    public EcommerceOrderFinanceStore(MongoTemplate mongo,EcommerceCartStore actors,EcommerceOrderModels models){this.mongo=mongo;this.actors=actors;this.models=models;}

    @Transactional(transactionManager="mongoTransactionManager")
    public Document settle(ObjectId orderId,EcommerceCartEngine.Actor actor,Date now){
        if(actor==null||actor.id()==null||!"user".equals(actor.role()))throw new Rejected("USER_NOT_FOUND");
        actors.fence(actor);
        var orders=mongo.getCollection(EcommerceOrderModels.collection());
        Document owned=new Document("_id",orderId).append("userId",actor.id());
        Document order=orders.find(owned).maxTime(5,TimeUnit.SECONDS).first();
        if(order==null)throw new Rejected("ORDER_NOT_FOUND");
        return transition(order,now);
    }
    /** Package-only persistence helper: caller must own an authorized Mongo transaction. */
    Document transition(Document order,Date now){
        return transition(order,now,string(first(order.get("orderStatus"),"cancelled")));
    }
    /** Admin cancellation saves state first for atomic recount; Node's reversal label reads pre-save state. */
    Document transition(Document order,Date now,String reversalStatus){
        ObjectId orderId=id(order.get("_id"));
        var orders=mongo.getCollection(EcommerceOrderModels.collection());
        Action action=action(order);if(action==Action.NONE)return order;
        ObjectId consultant=id(order.get("consultantId"));
        if(action!=Action.RELEASE_HOLD){
            List<Document> entries=mongo.getCollection(Collections.WALLET_TRANSACTIONS).find(new Document("transactionFor","ecommerce_coupon").append("meta.orderId",new Document("$in",List.of(orderId,orderId.toHexString())))).limit(501).maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());
            evidence(order,action,entries);
            Document cons=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",consultant)).projection(new Document("wallet",1)).maxTime(5,TimeUnit.SECONDS).first();
            if(cons==null||cons.containsKey("wallet")&&(!(cons.get("wallet") instanceof Number value)||!Double.isFinite(value.doubleValue())))throw review();
        }
        Document filter=new Document("_id",order.get("_id")).append("userId",order.get("userId")).append(VERSION,order.get(VERSION));
        for(String key:List.of("paymentStatus","orderStatus","consultantId","consultantShareAmount","consultantShareCredited","consultantShareHeld"))filter.put(key,order.get(key));
        Document set=changes(order,action,now);
        Document changed=orders.findOneAndUpdate(filter,new Document("$set",set).append("$inc",new Document(VERSION,1)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER).maxTime(5,TimeUnit.SECONDS));
        if(changed==null)throw new Rejected("ECOMMERCE_ORDER_CHANGED_RETRY");
        if(action!=Action.RELEASE_HOLD){
            Document entry=ledger(order,action,new ObjectId(),now);
            if(action==Action.REVERSE)entry.put("walletDeductReason",("Ecommerce order "+reversalStatus+" "+string(first(order.get("orderNo")))).strip());
            mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(models.ledger(entry,now));
            double delta=action==Action.CREDIT?coins(order):-coins(order);
            if(mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",consultant),new Document("$inc",new Document("wallet",numeric(delta)))).getMatchedCount()!=1)throw review();
            if(action==Action.CREDIT){
                Document notice=EcommerceWalletPlan.notification(changed,coins(order),now);
                notice.put("_id",orderId.toHexString()+":share-credit:"+generation(changed));
                mongo.getCollection(EcommerceWalletStore.NOTICES).insertOne(notice);
            }
        }
        return changed;
    }
}
