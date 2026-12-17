package com.vedicmeet.appserver.consultant;

import com.mongodb.MongoException;
import com.mongodb.client.model.*;
import com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.Window;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.*;

/** Bounded source aggregations followed by a separate atomic reset+publication transaction. */
@Repository
public class ConsultantStatisticsStore {
    private final MongoTemplate mongo;
    private final long maxSeconds;
    public ConsultantStatisticsStore(MongoTemplate mongo,
            @Value("${vedicmeet.cron.consultant-statistics-query-seconds:30}")long maxSeconds) {
        if(maxSeconds<1||maxSeconds>300)throw new IllegalArgumentException("INVALID_STATISTICS_QUERY_BUDGET");
        this.mongo=mongo;this.maxSeconds=maxSeconds;
    }
    public List<Document> waitlistRows(Window window) {
        return mongo.getCollection(Collections.WAITLISTS).aggregate(waitlistPipeline(window))
            .maxTime(maxSeconds,TimeUnit.SECONDS).into(new ArrayList<>());
    }
    public List<Document> onlineRows(Window window) {
        return mongo.getCollection(Collections.ONLINE_RECORDS).aggregate(onlinePipeline(window))
            .maxTime(maxSeconds,TimeUnit.SECONDS).into(new ArrayList<>());
    }
    @Transactional(transactionManager="mongoTransactionManager")
    public long publish(Window window,List<Document> operations,Date publishedAt) {
        List<WriteModel<Document>> writes=validatedWrites(window,operations,publishedAt);
        Document filter=new Document("_id",window.period().name()).append("$or",List.of(
            new Document("windowEnd",new Document("$lte",window.end())),new Document("windowEnd",new Document("$exists",false))));
        Document update=new Document("$set",new Document("windowStart",window.start()).append("windowEnd",window.end()).append("updatedAt",publishedAt))
            .append("$inc",new Document("revision",1)).append("$setOnInsert",new Document("createdAt",publishedAt));
        try {
            Document fence=mongo.getCollection(Collections.JAVA_CONSULTANT_STATISTICS_RUNS).findOneAndUpdate(filter,update,
                new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
            if(fence==null)throw new SupersededWindow();
        }catch(MongoException conflict){if(conflict.getCode()==11000)throw new SupersededWindow();throw conflict;}
        // Both the period fence and the complete ordered bulk belong to this Spring Mongo transaction.
        return mongo.getCollection(Collections.CONSULTANTS).bulkWrite(writes,new BulkWriteOptions().ordered(true)).getModifiedCount();
    }
    static List<WriteModel<Document>> validatedWrites(Window window,List<Document> operations,Date at) {
        if(window==null||!window.start().before(window.end())||at==null||operations==null||operations.isEmpty())throw new IllegalArgumentException("INVALID_STATISTICS_PUBLICATION");
        List<WriteModel<Document>> writes=new ArrayList<>();Set<String> expected=new HashSet<>(fields(window.period()));
        for(int index=0;index<operations.size();index++) {
            Document operation=operations.get(index);String kind=index==0?"updateMany":"updateOne";
            if(operation==null||!operation.keySet().equals(Set.of(kind)))throw new IllegalArgumentException("INVALID_STATISTICS_OPERATION");
            Object raw=operation.get(kind);if(!(raw instanceof Document body)||!body.keySet().equals(Set.of("filter","update")))throw new IllegalArgumentException("INVALID_STATISTICS_OPERATION");
            if(!(body.get("filter") instanceof Document filter)||index==0&&!filter.isEmpty()
                ||index>0&&(!filter.keySet().equals(Set.of("_id"))||!(filter.get("_id") instanceof ObjectId)))throw new IllegalArgumentException("INVALID_STATISTICS_FILTER");
            if(!(body.get("update") instanceof Document change)||!change.keySet().equals(Set.of("$set"))
                ||!(change.get("$set") instanceof Document metrics)||!metrics.keySet().equals(expected))throw new IllegalArgumentException("INVALID_STATISTICS_FIELDS");
            for(Object value:metrics.values())if(!(value instanceof Number n)||!Double.isFinite(n.doubleValue()))throw new IllegalArgumentException("INVALID_STATISTICS_NUMBER");
            Document set=new Document(metrics).append("updatedAt",new Date(at.getTime()));
            Document safeUpdate=new Document("$set",set);
            writes.add(index==0?new UpdateManyModel<>(new Document(filter),safeUpdate):new UpdateOneModel<>(new Document(filter),safeUpdate));
        }
        return writes;
    }
    public static final class SupersededWindow extends IllegalStateException {
        public SupersededWindow(){super("STATISTICS_WINDOW_SUPERSEDED");}
    }
}
