package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Port of consultant-online-time + consultant-insights-service at 735a12d.
 * Runs inside the caller's fenced Mongo transaction: scheduled terminal settlement,
 * or original-receipt ordinary completion reporting. Never an unfenced delayed effect.
 */
@Repository
public class CallTerminalAvailabilityStore {
    private static final ZoneId IST=ZoneId.of("Asia/Kolkata");
    private static final Map<String,String> TYPES=Map.of("CHAT","chatOnlineMinutes","CALL","callOnlineMinutes",
            "VIDEO","videoOnlineMinutes","BOTH","bothOnlineMinutes","ANY","anyOnlineMinutes");
    private final MongoTemplate mongo;
    public CallTerminalAvailabilityStore(MongoTemplate mongo){this.mongo=mongo;}

    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public void stopAll(String consultant,Date endedAt){
        for(var type:TYPES.entrySet()){
            // Node stops the latest open row per availability type, not APP or busy sessions.
            Document open=mongo.getCollection(Collections.ONLINE_RECORDS).findOneAndUpdate(
                    new Document("consultantId",id(consultant)).append("type",type.getKey()).append("endTime",null),
                    new Document("$set",new Document("endTime",endedAt).append("status",false)),
                    new FindOneAndUpdateOptions().sort(new Document("_id",-1)).returnDocument(ReturnDocument.BEFORE));
            if(open==null)continue;
            Date start=date(open.get("lastFlushedAt"),date(open.get("startTime"),endedAt));
            if(start.after(endedAt))start=endedAt;
            for(var day:minutesAcrossDays(start,endedAt).entrySet()){
                Document defaults=dailyDefaults(id(consultant),day.getKey(),endedAt);
                defaults.remove(type.getValue()); // no conflicting $inc and $setOnInsert paths
                mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).updateOne(
                        new Document("consultantId",id(consultant)).append("date",day.getKey()),
                        new Document("$inc",new Document(type.getValue(),day.getValue()))
                                .append("$set",new Document("updatedAt",endedAt)).append("$setOnInsert",defaults),new UpdateOptions().upsert(true));
            }
            double full=minutes(endedAt.getTime()-date(open.get("startTime"),start).getTime());
            if(mongo.getCollection(Collections.ONLINE_RECORDS).updateOne(new Document("_id",open.get("_id")),
                    new Document("$set",new Document("lastFlushedAt",endedAt).append("durationMinutes",full).append("updatedAt",endedAt))).getMatchedCount()!=1)
                throw new IllegalStateException("TERMINAL_AVAILABILITY_CLOSE_LOST");
        }
        stopChatInsights(consultant,endedAt);
    }

    /** Source consultantOnlineTime.trackBusy, called only after the winning settlement claim. */
    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public void recordBusy(String consultant,String mode,Date startedAt,Date endedAt,double durationSeconds,String room){
        String type=switch(String.valueOf(mode).toLowerCase(java.util.Locale.ROOT)){case "audio","call","voice"->"BUSY_CALL";case "video"->"BUSY_VIDEO";default->"BUSY_CHAT";};
        String minutesField=switch(type){case "BUSY_CALL"->"callBusyMinutes";case "BUSY_VIDEO"->"videoBusyMinutes";default->"chatBusyMinutes";};
        String countField=switch(type){case "BUSY_CALL"->"callBusyCount";case "BUSY_VIDEO"->"videoBusyCount";default->"chatBusyCount";};
        Date from=startedAt==null?new Date(endedAt.getTime()-(long)(durationSeconds*1000)):startedAt;
        double total=minutes(endedAt.getTime()-from.getTime());if(total==0)total=minutes((long)(durationSeconds*1000));
        if(total<=0)return;
        String first=from.toInstant().atZone(IST).toLocalDate().toString();
        mongo.getCollection(Collections.ONLINE_RECORDS).insertOne(new Document("_id",new ObjectId()).append("consultantId",id(consultant)).append("type",type)
                .append("status",false).append("startTime",from).append("endTime",endedAt).append("durationMinutes",total).append("lastFlushedAt",endedAt)
                .append("dateKey",first).append("meta",new Document("waitlistId",room)).append("createdAt",endedAt).append("updatedAt",endedAt));
        for(var day:minutesAcrossDays(from,endedAt).entrySet()){
            Document defaults=dailyDefaults(id(consultant),day.getKey(),endedAt);defaults.remove(minutesField);
            mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).updateOne(new Document("consultantId",id(consultant)).append("date",day.getKey()),
                    new Document("$inc",new Document(minutesField,day.getValue())).append("$set",new Document("updatedAt",endedAt)).append("$setOnInsert",defaults),new UpdateOptions().upsert(true));
        }
        Document defaults=dailyDefaults(id(consultant),first,endedAt);defaults.remove(countField);
        mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).updateOne(new Document("consultantId",id(consultant)).append("date",first),
                new Document("$inc",new Document(countField,1)).append("$set",new Document("updatedAt",endedAt)).append("$setOnInsert",defaults),new UpdateOptions().upsert(true));
    }

    private void stopChatInsights(String consultant,Date now){
        // stats is strict:false in Node: userID is the supplied string, not an ObjectId.
        Document prior=mongo.getCollection(Collections.STATS).findOneAndUpdate(new Document("userType","cons")
                        .append("userID",consultant).append("for","app_chat_online").append("isOnline",true),
                new Document("$set",new Document("isOnline",false).append("lastActiveTime",null)
                        .append("lastUpdated",now).append("updatedAt",now)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.BEFORE));
        if(prior==null)return;
        List<Document> history=new ArrayList<>();
        if(prior.get("last7DaysOnlineTime") instanceof List<?> rows)for(Object row:rows)if(row instanceof Document d)history.add(new Document(d));
        Date started=date(prior.get("lastActiveTime"),null);
        history.add(new Document("date",now.toInstant().atZone(ZoneOffset.UTC).toLocalDate().toString())
                .append("duration",started==null?0L:now.getTime()-started.getTime()).append("startTime",started).append("endTime",now));
        long cutoff=now.getTime()-7*86_400_000L;
        history.removeIf(row->{try{return LocalDate.parse(row.getString("date")).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()<cutoff;}
            catch(RuntimeException invalid){return true;}});
        if(mongo.getCollection(Collections.STATS).updateOne(new Document("_id",prior.get("_id")),
                new Document("$set",new Document("last7DaysOnlineTime",history))).getMatchedCount()!=1)
            throw new IllegalStateException("TERMINAL_INSIGHTS_CLOSE_LOST");
    }

    /** Node rounds each IST-day slice independently and uses endOf(day), i.e. midnight minus 1ms. */
    static Map<String,Double> minutesAcrossDays(Date from,Date to){
        Map<String,Double> result=new LinkedHashMap<>();if(!to.after(from))return result;
        LocalDate first=from.toInstant().atZone(IST).toLocalDate(),last=to.toInstant().atZone(IST).toLocalDate();
        for(LocalDate day=first;!day.isAfter(last);day=day.plusDays(1)){
            long start=Math.max(from.getTime(),day.atStartOfDay(IST).toInstant().toEpochMilli());
            long end=Math.min(to.getTime(),day.plusDays(1).atStartOfDay(IST).toInstant().toEpochMilli()-1);
            double value=minutes(end-start);if(value>0)result.put(day.toString(),value);
        }return result;
    }
    static double minutes(long milliseconds){return milliseconds>0?Math.round(milliseconds/60000.0*100)/100.0:0;}
    private static Document dailyDefaults(Object consultant,String day,Date now){
        Document d=new Document("consultantId",consultant).append("date",day).append("createdAt",now);
        for(String field:List.of("chatOnlineMinutes","callOnlineMinutes","videoOnlineMinutes","bothOnlineMinutes","anyOnlineMinutes",
                "appUsageMinutes","chatBusyMinutes","callBusyMinutes","videoBusyMinutes","chatSessionCount","callSessionCount",
                "videoSessionCount","bothSessionCount","anySessionCount","appSessionCount","chatBusyCount","callBusyCount","videoBusyCount"))d.put(field,0);
        return d;
    }
    private static Date date(Object value,Date fallback){return value instanceof Date d?d:fallback;}
    private static Object id(String value){return ObjectId.isValid(value)?new ObjectId(value):value;}
}
