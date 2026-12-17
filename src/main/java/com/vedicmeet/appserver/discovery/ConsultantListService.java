package com.vedicmeet.appserver.discovery;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.vedicmeet.appserver.discovery.ConsultantListQuery.*;

/**
 * Pinned UserService.consultantList: mode-aware discovery + page-batched review enrichment.
 * No Redis/timer reads or writes. See consultant-discovery-parity-20261117.md for limits.
 */
@Service
public class ConsultantListService {
    private final MongoTemplate mongo;
    public ConsultantListService(MongoTemplate mongo) {this.mongo=mongo;}

    public Map<String,Object> consultantList(Map<String,Object> input,Document user) {
        var parameters=parameters(input); // Reject source-invalid values before any DB read.
        List<Document> progress=mongo.getCollection(Collections.WAITLISTS)
            .find(new Document("status","progress")).projection(new Document("consultant_id",1)).into(new ArrayList<>());
        Document settings=mongo.getCollection(Collections.SEED_MASTERS)
            .find(new Document("for","consultantMasterSettings")).first();
        Set<String> busyStrings=new HashSet<>();List<ObjectId> busyIds=new ArrayList<>();
        for(Document row:progress) {
            Object id=row.get("consultant_id");if(id==null)continue;String text=string(id);
            if(!text.isEmpty()){busyStrings.add(text);ObjectId oid=objectId(text);if(oid!=null)busyIds.add(oid);}
        }
        // Primary fallback matches Node with no MONGO_READ_URI; separate replica routing is not claimed.
        Document facet=mongo.getCollection(Collections.CONSULTANTS).aggregate(pipeline(parameters,busyIds)).first();
        List<Document> list=documents(facet==null?null:facet.get("list"));
        List<Document> count=documents(facet==null?null:facet.get("count"));
        Object total=count.isEmpty()?0:count.get(0).get("total");if(!truthy(total))total=0;
        List<ObjectId> pageIds=new ArrayList<>();
        for(Document consultant:list){ObjectId id=objectId(consultant.get("_id"));if(id!=null)pageIds.add(id);}
        Map<String,Object> reviews=new HashMap<>();
        if(!pageIds.isEmpty()) {
            List<Document> rows=mongo.getCollection(Collections.REVIEW_AND_RATINGS).aggregate(List.of(
                new Document("$match",new Document("consultantId",new Document("$in",pageIds)).append("status",true)),
                new Document("$group",new Document("_id","$consultantId").append("total",new Document("$sum",1)))
            )).into(new ArrayList<>());
            for(Document row:rows)if(truthy(row.get("_id")))reviews.put(string(row.get("_id")),truthy(row.get("total"))?row.get("total"):0);
        }
        Object config=property(property(settings,"data"),"AddReviews");
        for(Document consultant:list) {
            Object rawId=consultant.get("_id");String id=rawId==null?"undefined":string(rawId);
            Object group=property(consultant.get("extras"),"group");
            double extra=100;
            if(truthy(group)&&hasProperty(config,string(group))) {
                extra=number(property(config,string(group)));if(Double.isNaN(extra)||extra==0)extra=0;
            }
            Object base=reviews.get(id);if(!truthy(base))base=0;
            consultant.put("totalReviewsOfConsultant",add(base,extra));
            boolean busy=busyStrings.contains(id);consultant.put("isBusy",busy);
            Document status=new Document("status",new Document("isBusy",busy));
            if(consultant.containsKey("_id"))status.put("consultantId",rawId);
            consultant.put("_consultantWaitlistStatus",status);
        }
        Map<String,Object> membership=new LinkedHashMap<>();
        boolean active=user!=null&&truthy(user.get("isMembership"));membership.put("isMembership",active);
        if(active)for(String field:List.of("planType","discountPercentage"))if(user.containsKey(field))membership.put(field,user.get(field));
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("list",list);result.put("total",total);result.put("userMembership",membership);return result;
    }
    private static ObjectId objectId(Object value) {
        if(value instanceof ObjectId id)return id;
        return value instanceof String s&&ObjectId.isValid(s)?new ObjectId(s):null;
    }
    @SuppressWarnings("unchecked")
    private static List<Document> documents(Object raw) {
        if(!(raw instanceof List<?> rows))return new ArrayList<>();
        List<Document> result=new ArrayList<>();for(Object row:rows)result.add(row instanceof Document d?d:new Document((Map<String,Object>)row));return result;
    }
}
