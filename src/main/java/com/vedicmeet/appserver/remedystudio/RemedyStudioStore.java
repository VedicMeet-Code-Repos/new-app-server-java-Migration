package com.vedicmeet.appserver.remedystudio;

import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Thin bounded Mongo access for the remedy_* collections and the shared collections they join. */
@Repository
public class RemedyStudioStore {
    public static final String TYPES = "remedy_types";
    public static final String CATEGORIES = "remedy_categories";
    public static final String ITEMS = "remedy_items";
    public static final String SUGGESTIONS = "remedy_suggestions";
    public static final String ORDERS = "remedy_service_orders";
    public static final String INTENTS = "remedy_service_payment_intents";
    public static final String CALL_LOGS = "remedy_call_logs";
    public static final String CONSULTANTS = "consultants";
    public static final String USERS = "users";
    public static final String WAITLISTS = "waitlists";
    public static final String MASTERS = "masters";
    public static final String SEED_MASTERS = "seed_masters";
    public static final String WALLET_TX = "wallet_transactions";
    public static final String NOTIFICATIONS = "notificationns";
    public static final String THREADS = "threads";
    public static final String MESSAGES = "messages";
    private static final int TIMEOUT_SECONDS = 8;

    private final MongoTemplate mongo;

    public RemedyStudioStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public MongoCollection<Document> c(String name) {
        return mongo.getCollection(name);
    }

    public Document byId(String collection, Object id, Document projection) {
        ObjectId oid = RemedyStudioSupport.oid(id);
        if (oid == null) return null;
        return findOne(collection, new Document("_id", oid), null, projection);
    }

    public Document findOne(String collection, Document filter, Document sort, Document projection) {
        var find = c(collection).find(filter).maxTime(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (sort != null) find = find.sort(sort);
        if (projection != null) find = find.projection(projection);
        return find.first();
    }

    public List<Document> find(String collection, Document filter, Document sort, int limit, Document projection) {
        var find = c(collection).find(filter).maxTime(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (sort != null) find = find.sort(sort);
        if (limit > 0) find = find.limit(limit);
        if (projection != null) find = find.projection(projection);
        return find.into(new ArrayList<>());
    }

    /** Bulk {@code populate}: id -> document for the distinct valid ids. */
    public Map<String, Document> byIds(String collection, Collection<?> ids, Document projection) {
        Set<ObjectId> distinct = new LinkedHashSet<>();
        for (Object id : ids) {
            ObjectId oid = RemedyStudioSupport.oid(id);
            if (oid != null) distinct.add(oid);
        }
        Map<String, Document> out = new HashMap<>();
        if (distinct.isEmpty()) return out;
        for (Document d : find(collection, new Document("_id", new Document("$in", new ArrayList<>(distinct))),
                null, 0, projection)) {
            out.put(d.getObjectId("_id").toHexString(), d);
        }
        return out;
    }

    public static Document fields(String... names) {
        Document d = new Document();
        for (String n : names) d.append(n, 1);
        return d;
    }
}
