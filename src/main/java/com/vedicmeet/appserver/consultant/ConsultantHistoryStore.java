package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.mongodb.client.model.CountOptions;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Read-only, actor-scoped history queries; no writes/DDL, external IO or N+1 population. */
@Repository
public class ConsultantHistoryStore {
    public record Slice(List<Document> rows,long total){}
    private final MongoTemplate mongo;
    public ConsultantHistoryStore(MongoTemplate mongo){this.mongo=mongo;}
    public Slice requests(ObjectId actor,boolean bank,ConsultantHistoryInput.Page page){
        Document query=new Document("consultantId",actor).append("requestType",new Document("$in",bank?List.of("BANK","BANK_EDIT"):List.of("PANCARD","PAN_EDIT")));
        var coll=mongo.getCollection(Collections.REQUESTS);List<Document> rows=coll.find(query).projection(new Document("_id",1).append("requestType",1).append("approveStatus",1).append("review",1).append("createdAt",1).append("updatedAt",1).append("currentData",1).append("newData",1))
                .sort(new Document("createdAt",-1)).skip(page.skip()).limit(page.limit()).maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());
        return new Slice(rows,coll.countDocuments(query,new CountOptions().maxTime(5,TimeUnit.SECONDS)));
    }
    public Slice followUps(ObjectId actor,boolean consultant,String search,ConsultantHistoryInput.Page page){
        List<Document> stages=new ArrayList<>();stages.add(new Document("$match",new Document(consultant?"consultantId":"userId",actor)));
        boolean searching=!search.isEmpty();String searchAlias=consultant?"_historyUser":"_historyConsultant";
        if(searching){stages.add(lookup(consultant?Collections.USERS:Collections.CONSULTANTS,consultant?"userId":"consultantId",searchAlias,consultant?userProjection():consultantProjection(),search,consultant));stages.add(new Document("$match",new Document(searchAlias+".0",new Document("$exists",true))));}
        List<Document> rows=new ArrayList<>(List.of(new Document("$sort",new Document("createdAt",-1)),new Document("$skip",page.skip()),new Document("$limit",page.limit())));
        if(!searching||consultant)rows.add(lookup(Collections.CONSULTANTS,"consultantId","_historyConsultant",consultantProjection(),"",false));
        if(!searching||!consultant)rows.add(lookup(Collections.USERS,"userId","_historyUser",userProjection(),"",true));
        rows.add(lookup(Collections.WAITLISTS,"waitlistId","_historyWaitlist",new Document("orderId",1).append("request_form",1).append("session_info",1),"",false));
        stages.add(new Document("$facet",new Document("_count",List.of(new Document("$count","total"))).append("_rows",rows)));
        Document result=mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).aggregate(stages).maxTime(5,TimeUnit.SECONDS).first();
        if(result==null)return new Slice(List.of(),0);List<Document> data=documents(result.get("_rows")),count=documents(result.get("_count"));
        return new Slice(data,count.isEmpty()?0:((Number)count.get(0).get("total")).longValue());
    }
    private static Document lookup(String collection,String field,String alias,Document projection,String search,boolean users){
        List<Document> pipeline=new ArrayList<>();if(!search.isEmpty()){
            List<Document> names=new ArrayList<>();for(String key:users?List.of("name","details.phone"):List.of("name","accountName","userName"))names.add(new Document(key,new Document("$regex",search).append("$options","i")));
            pipeline.add(new Document("$match",new Document("$or",names)));}
        pipeline.add(new Document("$project",projection));return new Document("$lookup",new Document("from",collection).append("localField",field).append("foreignField","_id").append("pipeline",pipeline).append("as",alias));
    }
    private static Document userProjection(){return new Document("name",1).append("image",1).append("details.phone",1).append("isDeleted",1);}
    private static Document consultantProjection(){return new Document("name",1).append("accountName",1).append("userName",1).append("image",1).append("price",1).append("sessionsStatus",1);}
    @SuppressWarnings("unchecked") private static List<Document> documents(Object value){return value instanceof List<?> list?(List<Document>)list:List.of();}
}
