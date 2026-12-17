package com.vedicmeet.appserver.payment;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

@Repository
public class InternalPaymentOrderReader {
    private final MongoTemplate mongo;
    public InternalPaymentOrderReader(MongoTemplate mongo) { this.mongo = mongo; }

    public Document unique(String orderId) {
        // Never silently install an index on the shared legacy collection. An ordinary read/count
        // cannot prevent a concurrent duplicate insert; require actual uniqueness enforcement.
        boolean indexed = mongo.getCollection(Collections.TRANSACTIONS).listIndexes().into(new ArrayList<>()).stream()
                .anyMatch(index -> Boolean.TRUE.equals(index.get("unique"))
                        && index.get("key") instanceof Document key && key.size() == 1
                        && key.get("orderId") instanceof Number direction && direction.doubleValue() == 1
                        && !Boolean.TRUE.equals(index.get("sparse")) && !index.containsKey("partialFilterExpression")
                        && (!index.containsKey("collation") || index.get("collation") instanceof Document collation
                            && "simple".equals(collation.get("locale"))));
        if (!indexed) throw new InternalPaymentService.Rejected("Payment order uniqueness has not been verified");
        List<Document> rows = mongo.getCollection(Collections.TRANSACTIONS)
                .find(new Document("orderId", orderId)).limit(2).into(new ArrayList<>());
        if (rows.size() != 1) throw new InternalPaymentService.Rejected("Payment order is missing or ambiguous");
        return rows.get(0);
    }
}
