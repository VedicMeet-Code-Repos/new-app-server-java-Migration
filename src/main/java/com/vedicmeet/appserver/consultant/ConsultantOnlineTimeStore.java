package com.vedicmeet.appserver.consultant;

import com.mongodb.client.model.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.vedicmeet.appserver.consultant.ConsultantOnlineTimeDashboard.*;

/** The Node dashboard repairs tracking records: this GET is transactional and write-gated. */
@Repository
public class ConsultantOnlineTimeStore {
    private final MongoTemplate mongo;
    public ConsultantOnlineTimeStore(MongoTemplate mongo){this.mongo=mongo;}

    /** Joins availability's transaction; a caller/cache snapshot is never tracking authority. */
    @Transactional(transactionManager="mongoTransactionManager")
    public void reconcileAvailability(ObjectId actor,Document ignoredSessionsStatus,Date now){
        Document status=doc(claimConsultant(actor).get("sessionsStatus"));
        boolean chat=ConsultantHistoryInput.truthy(status.get("isChatLive"));
        boolean call=ConsultantHistoryInput.truthy(status.get("isVoiceLive"));
        boolean video=ConsultantHistoryInput.truthy(status.get("isVideoLive"));
        boolean[] live={chat,call,video,chat&&call,chat||call||video};
        for(int i=0;i<live.length;i++)repair(actor,i,live[i],now);
    }

    @Transactional(transactionManager="mongoTransactionManager")
    public int flushOpenSessions(Date now){
        List<Document> open=mongo.getCollection(Collections.ONLINE_RECORDS)
                .find(new Document("endTime",null)).maxTime(30,TimeUnit.SECONDS).into(new ArrayList<>());
        int flushed=0;
        for(Document session:open){
            Date start=date(session.get("startTime"));
            Date from=date(session.get("lastFlushedAt"));
            if(from==null)from=start;
            if(from==null)from=now;
            if(from.after(now))from=now;
            Object rawType=session.get("type");
            int type=TYPES.indexOf(String.valueOf(rawType));
            Object consultant=session.get("consultantId");
            if(type>=0&&consultant instanceof ObjectId consultantId){
                for(var day:acrossDays(from,now).entrySet()){
                    daily(consultantId,day.getKey(),MINUTES.get(type),day.getValue(),now);
                }
            }
            Date fullStart=start==null?from:start;
            Document set=new Document("lastFlushedAt",now)
                    .append("durationMinutes",number(minutes(now.getTime()-fullStart.getTime())))
                    .append("updatedAt",now);
            if(mongo.getCollection(Collections.ONLINE_RECORDS).updateOne(
                    new Document("_id",session.get("_id")).append("endTime",null),
                    new Document("$set",set)).getMatchedCount()!=1){
                throw new IllegalStateException("ONLINE_TIME_FLUSH_AUTHORITY_CHANGED");
            }
            flushed++;
        }
        return flushed;
    }

    @Transactional(transactionManager="mongoTransactionManager")
    public Map<String,Object> dashboard(ObjectId actor,String range,Date now){
        // First write serializes Java repairs for this consultant; no unauthorised snapshot from a body/cache.
        Document current=claimConsultant(actor);
        if(ConsultantHistoryInput.truthy(current.get("sessionsStatus"))){Document status=doc(current.get("sessionsStatus"));boolean chat=ConsultantHistoryInput.truthy(status.get("isChatLive")),call=ConsultantHistoryInput.truthy(status.get("isVoiceLive")),video=ConsultantHistoryInput.truthy(status.get("isVideoLive"));boolean[] live={chat,call,video,chat&&call,chat||call||video};for(int i=0;i<5;i++)repair(actor,i,live[i],now);}
        Bounds b=bounds(range,now);Document query=new Document("consultantId",actor).append("startTime",new Document("$lte",b.end())).append("$or",List.of(new Document("endTime",null),new Document("endTime",new Document("$gte",b.start()))));
        List<Document> sessions=mongo.getCollection(Collections.ONLINE_RECORDS).find(query).projection(new Document("type",1).append("startTime",1).append("endTime",1)).sort(new Document("startTime",-1)).limit(10001).maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());
        List<Document> progress=mongo.getCollection(Collections.WAITLISTS).find(new Document("consultant_id",actor.toHexString()).append("status","progress")).projection(new Document("session_info.mode",1).append("timeLap.startTime",1)).limit(1001).maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());
        if(sessions.size()>10000||progress.size()>1000)throw new IllegalStateException("ONLINE_TIME_RESULT_LIMIT_REVIEW");
        return build(range,now,sessions,progress); // serialization prerequisites checked before TX commits
    }
    private Document claimConsultant(ObjectId actor){
        Document current=mongo.getCollection(Collections.CONSULTANTS).findOneAndUpdate(
                new Document("_id",actor).append("status",true).append("isAdminVerify",true)
                        .append("isDeleted",new Document("$ne",true)),
                new Document("$inc",new Document("__v",1)),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
        if(current==null)throw new IllegalStateException("ONLINE_TIME_ACCOUNT_UNAVAILABLE");
        return current;
    }
    private void repair(ObjectId actor,int type,boolean live,Date now){
        Document filter=new Document("consultantId",actor).append("type",TYPES.get(type)).append("endTime",null);
        Document open=mongo.getCollection(Collections.ONLINE_RECORDS).find(filter).sort(new Document("_id",-1)).maxTime(5,TimeUnit.SECONDS).first();
        if(live){if(open!=null)return;String key=now.toInstant().atZone(IST).toLocalDate().toString();
            mongo.getCollection(Collections.ONLINE_RECORDS).insertOne(new Document("_id",new ObjectId()).append("consultantId",actor).append("type",TYPES.get(type)).append("status",true).append("startTime",now).append("endTime",null).append("durationMinutes",0).append("lastFlushedAt",now).append("dateKey",key).append("meta",null).append("createdAt",now).append("updatedAt",now).append("__v",0));
            daily(actor,key,COUNTS.get(type),1,now);return;}
        if(open==null)return;Date start=date(open.get("startTime")),from=date(open.get("lastFlushedAt"));if(from==null)from=start;if(from==null||from.after(now))from=now;
        var days=acrossDays(from,now);Document set=new Document("lastFlushedAt",now).append("durationMinutes",number(minutes(now.getTime()-(start==null?from:start).getTime()))).append("endTime",now).append("status",false).append("updatedAt",now);
        for(var day:days.entrySet())daily(actor,day.getKey(),MINUTES.get(type),day.getValue(),now);
        // Keep source flush-before-close ordering; the surrounding transaction rolls BOTH back on a lost close.
        if(mongo.getCollection(Collections.ONLINE_RECORDS).updateOne(new Document(filter).append("_id",open.get("_id")),new Document("$set",set)).getMatchedCount()!=1)throw new IllegalStateException("ONLINE_TIME_CLOSE_AUTHORITY_CHANGED");
    }
    private void daily(ObjectId actor,String day,String field,Number value,Date now){
        value=number(value.doubleValue());
        Document defaults=new Document("consultantId",actor).append("date",day).append("createdAt",now).append("__v",0);for(String key:MINUTES)defaults.put(key,0);for(String key:COUNTS)defaults.put(key,0);defaults.remove(field);
        mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).updateOne(new Document("consultantId",actor).append("date",day),new Document("$inc",new Document(field,value)).append("$set",new Document("updatedAt",now)).append("$setOnInsert",defaults),new UpdateOptions().upsert(true));
    }
}
