package com.vedicmeet.appserver.support;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Read-only Mongo port shared by bot checks. No provider, wallet or session writes. */
@Repository
public class SupportBotStore {
    public static final String QUERY_MASTERS = "support_query_masters";
    private final MongoTemplate mongo;
    public SupportBotStore(MongoTemplate mongo) { this.mongo = mongo; }

    public List<Document> find(String collection, Document filter, Document sort, int limit, Document projection) {
        var query = mongo.getCollection(collection).find(filter).maxTime(4, TimeUnit.SECONDS);
        if (sort != null) query = query.sort(sort);
        if (limit > 0) query = query.limit(limit);
        if (projection != null) query = query.projection(projection);
        return query.into(new ArrayList<>());
    }
    public Document first(String collection, Document filter, Document projection) {
        var rows = find(collection, filter, null, 1, projection);
        return rows.isEmpty() ? null : rows.get(0);
    }
    public List<String> distinct(String field, Document filter) {
        return mongo.getCollection(QUERY_MASTERS).distinct(field, filter, String.class)
                .maxTime(4, TimeUnit.SECONDS).into(new ArrayList<>());
    }
}
