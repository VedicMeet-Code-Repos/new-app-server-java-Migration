package com.vedicmeet.appserver.offer;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Clock;
import java.util.Date;

/** Node cancelActiveOffer effects, with explicit all-or-nothing Mongo cancellation safety. */
@Repository
public class OfferCancellationStore {
    private final MongoTemplate mongo;
    private final Clock clock;
    @Autowired public OfferCancellationStore(MongoTemplate mongo){this(mongo,Clock.systemUTC());}
    public OfferCancellationStore(MongoTemplate mongo,Clock clock){this.mongo=mongo;this.clock=clock;}

    @Transactional(transactionManager="mongoTransactionManager")
    public boolean cancel(Object userId,Object offerRuleId,Object variantId){
        if(!TransactionSynchronizationManager.isActualTransactionActive()
                ||!TransactionSynchronizationManager.hasResource(mongo.getMongoDatabaseFactory())){
            throw new IllegalStateException("OFFER_CANCELLATION_TRANSACTION_REQUIRED");
        }
        // Mongoose casts query fields in reverse insertion order. Cast all inputs BEFORE either
        // update: unlike source Promise.all, malformed offer IDs cannot partly deactivate coupons.
        ObjectId variant=present(variantId)?id(variantId,"variantId"):null;
        ObjectId rule=present(offerRuleId)?id(offerRuleId,"offerRuleId"):null;
        ObjectId user=id(userId,"userId");
        MongoDiscountWriteFence.touch(mongo,user);
        var filter=new Document("userId",user).append("isActive",true);
        if(rule!=null)filter.put("offerRuleId",rule);
        if(variant!=null)filter.put("variantId",variant);
        Date now=Date.from(clock.instant());
        long offers=mongo.getCollection(Collections.USER_OFFER_STATES).updateMany(filter,deactivate(now)).getModifiedCount();
        long coupons=mongo.getCollection(Collections.USER_COUPON_STATES)
                .updateMany(new Document("userId",user).append("isActive",true),deactivate(now)).getModifiedCount();
        return offers>0||coupons>0;
    }
    private static Document deactivate(Date now){
        // Source Mongoose timestamps adds both operators, even without an upsert.
        return new Document("$set",new Document("isActive",false).append("updatedAt",now))
                .append("$setOnInsert",new Document("createdAt",now));
    }
    private static boolean present(Object value){return value!=null&&!"".equals(value)&&!Boolean.FALSE.equals(value);}
    private static ObjectId id(Object value,String field){
        if(value instanceof ObjectId oid)return oid;
        if(value instanceof String text&&ObjectId.isValid(text))return new ObjectId(text);
        // HTTP removeSchema permits only Strings. Preserve supported source CastError messages;
        // other direct/internal Java input shapes are not an alternative public request contract.
        throw new IllegalArgumentException("Cast to ObjectId failed for value \""+value+"\" (type string) at path \""+field+"\" for model \"user_offer_state\"");
    }
}
