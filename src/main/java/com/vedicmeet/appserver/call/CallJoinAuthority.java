package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import java.util.Date;
import java.util.Map;
import java.util.Objects;

/** Internal, original-attempt join authority. No extra fields are added to the mobile payload. */
@Service
public class CallJoinAuthority {
    public record Ticket(String waitlistId,String userId,String consultantId,String target,String attemptId,long startTime) {
        public Ticket {
            if(!id(waitlistId)||!id(userId)||!id(consultantId)||userId.equals(consultantId)
                    ||!Objects.equals(target,userId)&&!Objects.equals(target,consultantId)
                    ||attemptId==null||!attemptId.matches("[A-Za-z0-9-]{1,128}")||startTime<=0)
                throw new IllegalStateException("JOIN_AUTHORITY_INVALID");
        }
        public Document wire(){return new Document("waitlistId",waitlistId).append("userId",userId).append("consultantId",consultantId)
                .append("target",target).append("attemptId",attemptId).append("startTime",startTime);}
        public static Ticket read(Document value){
            if(!(value.get("startTime") instanceof Number n)||n.doubleValue()!=n.longValue())throw new IllegalStateException("JOIN_AUTHORITY_INVALID");
            return new Ticket(value.getString("waitlistId"),value.getString("userId"),value.getString("consultantId"),value.getString("target"),value.getString("attemptId"),n.longValue());
        }
        @Override public String toString(){return "JoinAuthority[redacted]";}
    }
    private final MongoTemplate mongo;private final ObjectMapper mapper;
    public CallJoinAuthority(MongoTemplate mongo,ObjectMapper mapper){this.mongo=mongo;this.mapper=mapper;}
    public Ticket bind(String target,Map<String,Object> payload){
        Object room=payload==null?null:payload.get("waitlistId");if(!(room instanceof String id)||!id(id))throw new IllegalStateException("JOIN_WAITLIST_INVALID");
        Document row=row(id),info=doc(row==null?null:row.get("session_info")),time=doc(row==null?null:row.get("timeLap"));
        if(!(time.get("startTime") instanceof Date start))throw new IllegalStateException("JOIN_PROGRESS_RECEIPT_REQUIRED");
        Ticket ticket=new Ticket(id,row.getString("user_id"),row.getString("consultant_id"),target,info.getString("callAttemptId"),start.getTime());
        if(!matches(row,ticket,payload))throw new IllegalStateException("JOIN_PROGRESS_AUTHORITY_CHANGED");return ticket;
    }
    public boolean current(Ticket ticket,Map<String,Object> payload){return matches(row(ticket.waitlistId()),ticket,payload);}
    private boolean matches(Document row,Ticket ticket,Map<String,Object> payload){
        if(row==null||!"progress".equals(row.get("status")))return false;
        Document info=doc(row.get("session_info"));
        if(!"java".equals(info.get("callOwner"))||!ticket.attemptId().equals(info.get("callAttemptId"))
                ||!ticket.userId().equals(row.get("user_id"))||!ticket.consultantId().equals(row.get("consultant_id"))
                ||!new Date(ticket.startTime()).equals(doc(row.get("timeLap")).get("startTime"))
                ||info.containsKey("scheduledRejoin")||Boolean.TRUE.equals(info.get("terminalEffectsPending"))
                ||Boolean.TRUE.equals(info.get("completionEffectsPending")))return false;
        return mapper.valueToTree(CallAcceptService.joinPayload(row,CallAcceptService.acceptedAccessbilities(row))).equals(mapper.valueToTree(payload));
    }
    private Document row(String id){return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(id))).first();}
    private static Document doc(Object value){return value instanceof Document d?d:new Document();}
    private static boolean id(String value){return value!=null&&ObjectId.isValid(value)&&new ObjectId(value).toHexString().equals(value);}
}
