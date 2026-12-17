package com.vedicmeet.appserver.ecommerce;

import com.mongodb.client.model.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.*;

/** Complete COD source path in one Mongo transaction; no provider, stock or wallet mutation. */
@Repository
public class EcommerceCodStore {
    private final MongoTemplate mongo;private final EcommerceCartStore carts;private final EcommerceCartEngine engine;private final EcommerceOrderModels models;
    public EcommerceCodStore(MongoTemplate mongo,EcommerceCartStore carts,EcommerceCartEngine engine,EcommerceOrderModels models){this.mongo=mongo;this.carts=carts;this.engine=engine;this.models=models;}
    /** listIndexes is deliberately OUTSIDE a transaction; no automatic production index creation. */
    public Set<String> verifyUniqueOrderIndex(){List<Document> indexes=mongo.getCollection(EcommerceOrderModels.collection()).listIndexes().maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());Set<String> names=new LinkedHashSet<>();for(Document i:indexes)if(Boolean.TRUE.equals(i.get("unique"))&&!Boolean.TRUE.equals(i.get("sparse"))&&!i.containsKey("partialFilterExpression")&&new Document("orderNo",1).equals(i.get("key"))&&i.get("name") instanceof String name&&!name.isBlank())names.add(name);if(names.isEmpty())throw new IllegalStateException("ECOMMERCE_ORDER_UNIQUE_INDEX_REVIEW_REQUIRED");return Set.copyOf(names);}
    @Transactional(transactionManager="mongoTransactionManager")
    public Map<String,Object> commit(Map<String,Object> input,Actor actor,Date now,String number,ObjectId orderId){
        if(actor==null||actor.id()==null)throw new Rejected("USER_NOT_FOUND");EcommerceCodPlan.shipping(input);
        Map<String,Object> summary=carts.execute("checkout-summary",Map.of("platform",first(input.get("platform"))),actor,now);if(list(summary.get("items")).isEmpty())throw new Rejected("CART_EMPTY");
        Map<String,Object> fallback=null;String code=code(first(input.get("couponCode"),summary.get("couponCode")));if(!code.isEmpty()&&!(summary.get("coupon") instanceof Map<?,?>))fallback=engine.quote(map("code",code,"items",list(summary.get("items")).stream().map(v->{var item=object(v);return map("productId",item.get("productId"),"quantity",item.get("quantity"),"addons",item.get("addons"));}).toList(),"platform",input.get("platform")),actor.id(),now,carts);
        Map<String,Object> coupon=summary.get("coupon") instanceof Map<?,?>?object(summary.get("coupon")):fallback==null?null:object(fallback.get("coupon"));
        Document order=models.document(EcommerceCodPlan.order(summary,input,actor,fallback,now,number,orderId),now);Document couponAuthority=null;
        if(coupon!=null){couponAuthority=new Document(coupon);couponAuthority.put("_id",id(coupon.get("_id")));consumeCoupon(couponAuthority,now);}
        mongo.getCollection(EcommerceOrderModels.collection()).insertOne(order);
        // COD remains PENDING: source settleConsultantCouponShare performs no credit or notification.
        if(couponAuthority!=null)carts.syncUsage(couponAuthority,now);
        carts.execute("clear",Map.of(),actor,now);
        carts.event(actor,map("eventType","order_place","screen","checkout","orderId",orderId,"metadata",map("orderNo",number,"total",order.get("total"),"itemCount",summary.get("itemCount"))),now);
        return models.json(order,now);
    }
    void consumeCoupon(Document coupon,Date now){long version=coupon.get("__v") instanceof Number n?n.longValue()+1:1;
        Document used=new Document("$ifNull",List.of("$usedCount",0)),reserved=new Document("$ifNull",List.of("$reservedCount",0));
        Document capacity=new Document("$expr",new Document("$lt",List.of(new Document("$add",List.of(used,reserved)),"$usageLimit")));
        Document q=new Document("_id",coupon.get("_id")).append("__v",version).append("status",true).append("isDeleted",false).append("$or",List.of(new Document("usageLimit",new Document("$lte",0)),capacity));
        if(mongo.getCollection(EcommerceCatalogModels.collection("coupon")).updateOne(q,new Document("$inc",new Document("usedCount",1)).append("$set",new Document("updatedAt",now))).getMatchedCount()!=1)throw new Rejected("COUPON_LIMIT_EXCEEDED");}
}
