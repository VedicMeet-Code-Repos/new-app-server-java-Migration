package com.vedicmeet.appserver.discovery;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.vedicmeet.appserver.discovery.ConsultantListQuery.*;

/**
 * Pinned UserService.consultantList: mode-aware discovery + page-batched review enrichment.
 * No Redis/timer reads or writes.
 */
@Service
public class ConsultantListService {
    private final MongoTemplate mongo;
    private final boolean nodeDrift;
    private final Random random;
    /** Pinned 735a12d behaviour (kept for the source-method parity fixture). */
    public ConsultantListService(MongoTemplate mongo) {this(mongo,false,new Random());}
    /**
     * @param nodeDrift Node 554e0d9 list: remedy chats do not make a consultant busy, the ranking drops the weekly
     *                  statistics and ties break on isTop, and online consultants are shuffled after the page is cut
     */
    @Autowired
    public ConsultantListService(MongoTemplate mongo,
            @Value("${vedicmeet.discovery.consultant-list-node-drift-enabled:true}") boolean nodeDrift) {
        this(mongo,nodeDrift,new Random());
    }
    ConsultantListService(MongoTemplate mongo,boolean nodeDrift,Random random) {
        this.mongo=mongo;this.nodeDrift=nodeDrift;this.random=random;
    }

    public Map<String,Object> consultantList(Map<String,Object> input,Document user) {
        var parameters=parameters(input); // Reject source-invalid values before any DB read.
        List<Document> progress=mongo.getCollection(Collections.WAITLISTS)
            .find(progressFilter()).projection(new Document("consultant_id",1)).into(new ArrayList<>());
        Document settings=mongo.getCollection(Collections.SEED_MASTERS)
            .find(new Document("for","consultantMasterSettings")).first();
        Set<String> busyStrings=new HashSet<>();List<ObjectId> busyIds=new ArrayList<>();
        for(Document row:progress) {
            Object id=row.get("consultant_id");if(id==null)continue;String text=string(id);
            if(!text.isEmpty()){busyStrings.add(text);ObjectId oid=objectId(text);if(oid!=null)busyIds.add(oid);}
        }
        // Primary fallback matches Node with no MONGO_READ_URI; separate replica routing is not claimed.
        Document facet=mongo.getCollection(Collections.CONSULTANTS).aggregate(pipeline(parameters,busyIds,nodeDrift)).first();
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
        if(nodeDrift)shuffleOnline(list);
        Map<String,Object> membership=new LinkedHashMap<>();
        boolean active=user!=null&&truthy(user.get("isMembership"));membership.put("isMembership",active);
        if(active)for(String field:List.of("planType","discountPercentage"))if(user.containsKey(field))membership.put(field,user.get(field));
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("list",list);result.put("total",total);result.put("userMembership",membership);return result;
    }
    /** Busy = an ongoing session; Node 554e0d9 ignores remedy chat sessions (only remedy audio/video block). */
    private Document progressFilter() {
        Document filter=new Document("status","progress");
        if(nodeDrift)filter.append("$or",List.of(
            new Document("used_for",new Document("$ne","remedy_session")),
            new Document("used_for","remedy_session").append("session_info.mode",new Document("$in",List.of("audio","video")))));
        return filter;
    }
    /**
     * Node: ranked online consultants first (as sorted), then a random 5 of the isTop online consultants, then the
     * remaining top and other online consultants shuffled together, then everyone offline/busy as sorted.
     */
    void shuffleOnline(List<Document> list) {
        if(list.isEmpty())return;
        List<Document> ranked=new ArrayList<>(),top=new ArrayList<>(),others=new ArrayList<>(),rest=new ArrayList<>();
        for(Document c:list) {
            boolean online=isZero(c.get("sortPriority")),rankedFirst=isZero(c.get("rankingPriority"));
            if(online&&rankedFirst)ranked.add(c);
            else if(online&&Boolean.TRUE.equals(c.get("isTop")))top.add(c);
            else if(online)others.add(c);
            else rest.add(c);
        }
        java.util.Collections.shuffle(top,random);
        List<Document> top5=new ArrayList<>(top.subList(0,Math.min(5,top.size())));
        List<Document> remaining=new ArrayList<>(top.subList(Math.min(5,top.size()),top.size()));
        remaining.addAll(others);
        java.util.Collections.shuffle(remaining,random);
        list.clear();list.addAll(ranked);list.addAll(top5);list.addAll(remaining);list.addAll(rest);
    }
    private static boolean isZero(Object v){return v instanceof Number n&&n.doubleValue()==0;}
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
