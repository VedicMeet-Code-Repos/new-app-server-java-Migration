package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** One native insert, no implicit collection/index creation, and no money, provider or outbox writes. */
@Repository
public class EcommerceEventStore {
    private final MongoTemplate mongo;
    public EcommerceEventStore(MongoTemplate mongo) { this.mongo = mongo; }
    public void verifyNamespace() {
        if (!mongo.getCollectionNames().contains(EcommerceAdminModels.collection("event")))
            throw new Rejected("ECOMMERCE_EVENT_COLLECTION_REVIEW_REQUIRED");
    }
    public void verifyIndexes() {
        Set<String> needed = new HashSet<>(List.of("userId","eventType","productId"));
        for (Document index : mongo.getCollection(EcommerceAdminModels.collection("event")).listIndexes()) {
            if (index.containsKey("partialFilterExpression") || Boolean.TRUE.equals(index.get("sparse")) || Boolean.TRUE.equals(index.get("hidden")) || Boolean.TRUE.equals(index.get("unique"))) continue;
            if (!(index.get("key") instanceof Map<?,?> keys) || keys.size()!=2) continue;
            List<?> names = new ArrayList<>(keys.keySet());
            String first = string(names.get(0));
            if (needed.contains(first) && "createdAt".equals(names.get(1)) && number(keys.get(first))==1 && number(keys.get("createdAt"))==-1) needed.remove(first);
        }
        if (!needed.isEmpty()) throw new Rejected("ECOMMERCE_EVENT_INDEX_REVIEW_REQUIRED");
    }
    public void insert(Document event) {
        mongo.getCollection(EcommerceAdminModels.collection("event")).insertOne(event);
    }
}
