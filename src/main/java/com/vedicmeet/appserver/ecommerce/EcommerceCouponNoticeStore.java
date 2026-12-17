package com.vedicmeet.appserver.ecommerce;

import com.mongodb.client.model.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import java.time.Clock;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Dedicated order-keyed push outbox. It NEVER credits/debits money or uses the call outbox. */
@Repository
public class EcommerceCouponNoticeStore {
    private final MongoTemplate mongo;private final Clock clock;
    @Autowired public EcommerceCouponNoticeStore(MongoTemplate mongo){this(mongo,Clock.systemUTC());}
    EcommerceCouponNoticeStore(MongoTemplate mongo,Clock clock){this.mongo=mongo;this.clock=clock;}
    private Date now(){return new Date(clock.millis());}
    public Document claim(){Date now=now();Document due=new Document("$or",List.of(
        new Document("status",new Document("$in",List.of("PENDING","RETRY"))).append("nextAttemptAt",new Document("$lte",now)),
        new Document("status","RUNNING").append("claimedAt",new Document("$lte",new Date(now.getTime()-120_000)))));
        return mongo.getCollection(EcommerceWalletStore.NOTICES).findOneAndUpdate(due,new Document("$set",new Document("status","RUNNING").append("claimToken",UUID.randomUUID().toString()).append("claimedAt",now).append("updatedAt",now)).append("$inc",new Document("attempts",1)),new FindOneAndUpdateOptions().sort(new Document("nextAttemptAt",1).append("createdAt",1)).returnDocument(ReturnDocument.AFTER));}
    private Document fence(Document job){return new Document("_id",job.get("_id")).append("status","RUNNING").append("claimToken",job.get("claimToken"));}
    public void renew(Document job){update(job,new Document("$set",new Document("claimedAt",now()).append("updatedAt",now())));}
    public void acknowledge(Document job,String tokenHash){update(job,new Document("$addToSet",new Document("sent",tokenHash)).append("$set",new Document("updatedAt",now())));}
    public void complete(Document job,String outcome){update(job,new Document("$set",new Document("status","COMPLETED").append("outcome",outcome).append("updatedAt",now())));}
    public void failed(Document job){int attempts=((Number)job.get("attempts")).intValue();update(job,new Document("$set",new Document("status",attempts>=8?"FAILED":"RETRY").append("nextAttemptAt",new Date(clock.millis()+Math.min(300_000,10_000L*attempts))).append("updatedAt",now())));}
    private void update(Document job,Document change){if(mongo.getCollection(EcommerceWalletStore.NOTICES).updateOne(fence(job),change).getMatchedCount()!=1)throw new IllegalStateException("ECOMMERCE_NOTICE_CLAIM_LOST");}
    public boolean stillCredited(Document job){return eligible(job);}
    private boolean eligible(Document job){var orderId=id(job.containsKey("orderId")?job.get("orderId"):job.get("_id"));if(orderId==null)return false;Document order=mongo.getCollection(EcommerceOrderModels.collection()).find(new Document("_id",orderId).append("consultantId",job.get("consultantId")).append("consultantShareCredited",true)).projection(new Document("paymentStatus",1).append("orderStatus",1).append(EcommerceSharePlan.GENERATION,1)).first();if(order==null||!EcommerceSharePlan.paid(order))return false;if(job.containsKey("creditGeneration")){Object raw=job.get("creditGeneration");if(!(raw instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()<1||n.doubleValue()!=Math.rint(n.doubleValue()))return false;return EcommerceSharePlan.generation(order)==n.doubleValue();}return !order.containsKey(EcommerceSharePlan.GENERATION);}
    public List<String> tokens(Document job){Document consultant=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",job.get("consultantId"))).projection(new Document("device.fcmToken",1).append("fcmToken",1)).first();if(consultant==null)return List.of();Object raw=EcommerceCartEngine.object(consultant.get("device")).get("fcmToken");if(!truthy(raw))raw=consultant.get("fcmToken");List<?> values=raw instanceof List<?> list?list:raw==null?List.of():List.of(raw);if(values.size()>256)throw new IllegalStateException("ECOMMERCE_NOTICE_AUDIENCE_REVIEW");return values.stream().filter(EcommerceValues::truthy).map(EcommerceValues::string).distinct().toList();}
}
