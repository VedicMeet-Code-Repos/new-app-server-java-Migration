package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@Repository
public class EcommerceHistoryStore {
    private final MongoTemplate mongo;
    public EcommerceHistoryStore(MongoTemplate mongo){this.mongo=mongo;}
    public record Page(List<Document> rows,long total){}
    public Page list(ObjectId owner,int offset,int limit){Document q=new Document("userId",owner);var collection=mongo.getCollection(EcommerceOrderModels.collection());List<Document> rows=collection.find(q).sort(new Document("createdAt",-1)).skip(offset).limit(limit).maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());long count=collection.countDocuments(q,new com.mongodb.client.model.CountOptions().maxTime(5,TimeUnit.SECONDS));return new Page(rows,count);}
    public Document owned(ObjectId id,ObjectId owner){Document row=mongo.getCollection(EcommerceOrderModels.collection()).find(new Document("_id",id).append("userId",owner)).maxTime(5,TimeUnit.SECONDS).first();if(row==null)throw new Rejected("ORDER_NOT_FOUND");return row;}
}
