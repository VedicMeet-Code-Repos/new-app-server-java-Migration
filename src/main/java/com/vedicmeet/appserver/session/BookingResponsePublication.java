package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.call.CallOpeningPayloads;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;

/** Publication authority for /book's OWN detached continuation, not other call origins. */
@Service
public class BookingResponsePublication {
    public static final String POLICY="BOOKING_RESPONSE_WRITE_V1";
    private final MongoTemplate mongo;private final BookingChatFormDeliveryService forms;
    public BookingResponsePublication(MongoTemplate mongo,BookingChatFormDeliveryService forms){this.mongo=mongo;this.forms=forms;}

    public static final class Ticket {
        private final Document origin,payload;private final Date callCreated;
        private Ticket(Document origin,Document call){this.origin=copy(origin);this.payload=copy(doc(call.get("payload")));this.callCreated=new Date(call.getDate("createdAt").getTime());}
        String room(){return origin.getString("waitlistId");}
        @Override public String toString(){return "BookingResponseTicket[redacted]";}
    }
    public static Document registration(Document origin,boolean planned){
        return copy(origin).append("responsePolicy",POLICY).append("responseId",UUID.randomUUID().toString())
                .append("responseCallPlanned",planned).append("responseState",planned?"AWAITING_HTTP_RESPONSE":"NOT_APPLICABLE");
    }
    public static void bindCall(Document origin,Document payload){origin.put("responseCallHash",hash(payload));}
    public static boolean heldCall(String type,Document payload){return "CALL_INITIATE".equals(type)&&payload!=null&&POLICY.equals(payload.get("responsePolicy"));}

    public Ticket prepare(Document booked,String user){
        forms.requireEnabled();
        if(TransactionSynchronizationManager.isActualTransactionActive())throw review("BOOKING_PUBLICATION_TRANSACTION_FORBIDDEN");
        if(booked==null||!(booked.get("_id") instanceof ObjectId room)||!user.equals(booked.get("user_id")))throw review("BOOKING_PUBLICATION_BINDING_INVALID");
        State state=read(mongo,room.toHexString());Document origin=state.origin(),call=state.call();
        requireOrigin(origin,room.toHexString(),user,String.valueOf(booked.get("consultant_id")));
        if(!Objects.equals(booked.get("threadId"),origin.get("threadId")))throw review("BOOKING_PUBLICATION_BINDING_INVALID");
        proof(state,room.toHexString());
        if(Boolean.FALSE.equals(origin.get("responseCallPlanned"))){
            if(!"NOT_APPLICABLE".equals(origin.get("responseState"))||call!=null)throw review("BOOKING_PUBLICATION_UNEXPECTED_CALL");
            return null;
        }
        requireCall(origin,call,room.toHexString());
        if("PUBLISHED".equals(origin.get("responseState")))requireReceipt(origin,call);
        else requireHeld(origin,call);
        return new Ticket(origin,call);
    }

    /** Called ONLY after the synchronous booking writer serialized, flushed AND closed its response stream. */
    @Transactional(transactionManager="mongoTransactionManager")
    public void publish(Ticket ticket){
        forms.requireEnabled();if(ticket==null)throw review("BOOKING_PUBLICATION_TICKET_REQUIRED");
        if(!TransactionSynchronizationManager.isActualTransactionActive()||!TransactionSynchronizationManager.hasResource(mongo.getMongoDatabaseFactory()))throw review("BOOKING_PUBLICATION_TRANSACTION_REQUIRED");
        State state=read(mongo,ticket.room());Document origin=state.origin(),call=state.call();
        requireOrigin(origin,ticket.room(),ticket.origin.getString("userId"),ticket.origin.getString("consultantId"));requireCall(origin,call,ticket.room());
        for(String field:ORIGIN_FIELDS)if(!Objects.equals(ticket.origin.get(field),origin.get(field)))throw review("BOOKING_PUBLICATION_TICKET_CHANGED");
        if(!ticket.payload.equals(call.get("payload"))||!ticket.callCreated.equals(call.get("createdAt")))throw review("BOOKING_PUBLICATION_CALL_CHANGED");
        if("PUBLISHED".equals(origin.get("responseState"))){requireReceipt(origin,call);return;}
        requireHeld(origin,call);
        BookingIntakeOrder.Receipt intake=proof(state,ticket.room());
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",intake.jobId()).append("owner","java")
                .append("type",BookingChatFormDeliveryService.TYPE).append("payload",intake.payload()).append("work.bookingChat",intake.marker()),
                new Document("$inc",new Document("responsePublicationFence",1L))).getMatchedCount()!=1)throw review("BOOKING_PUBLICATION_INTAKE_CHANGED");
        Date at=new Date();Document receipt=new Document("policy",POLICY).append("responseId",origin.get("responseId"))
                .append("callHash",origin.get("responseCallHash")).append("serializedAt",at);
        Document filter=originFilter(origin).append("responseState","AWAITING_HTTP_RESPONSE");
        if(mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).updateOne(filter,new Document("$set",new Document("responseState","PUBLISHED").append("responseReceipt",receipt))).getMatchedCount()!=1)throw review("BOOKING_PUBLICATION_ORIGIN_CHANGED");
        Document jobFilter=new Document("_id",call.get("_id")).append("type","CALL_INITIATE").append("owner","java").append("status","HELD")
                .append("payload",ticket.payload).append("createdAt",ticket.callCreated).append("claimToken",new Document("$exists",false));
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(jobFilter,new Document("$set",new Document("status","PENDING").append("nextAttemptAt",at).append("updatedAt",at))).getMatchedCount()!=1)throw review("BOOKING_PUBLICATION_CALL_CHANGED");
    }

    /** Current booking job must not bypass response authority even if wrongly exposed as PENDING. */
    public static void requirePublished(MongoTemplate mongo,Document payload){
        String room=String.valueOf(payload.get("waitlistId"));Document origin=mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).find(new Document("_id","BOOKING_INTAKE:"+room)).first();
        if(payload.get("responsePolicy")==null&&payload.get("responseId")==null&&(origin==null||origin.get("responsePolicy")==null&&origin.get("responseId")==null&&origin.get("responseState")==null))return; // old jobs retain their source protocol
        requireOrigin(origin,room,String.valueOf(payload.get("userId")),String.valueOf(payload.get("consultantId")));
        Document call=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id","CALL_INITIATE:"+room)).first();
        requireCall(origin,call,room);if(!payload.equals(call.get("payload")))throw review("BOOKING_PUBLICATION_CALL_CHANGED");
        requireReceipt(origin,call);
    }
    private record State(Document row,Document origin,Document form,Document call,Document post){}
    private static State read(MongoTemplate mongo,String room){
        if(!ObjectId.isValid(room))throw review("BOOKING_PUBLICATION_BINDING_INVALID");var jobs=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX);
        return new State(mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(room))).first(),
                mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).find(new Document("_id","BOOKING_INTAKE:"+room)).first(),
                jobs.find(new Document("_id","BOOKING_CHAT_FORM:"+room)).first(),jobs.find(new Document("_id","CALL_INITIATE:"+room)).first(),jobs.find(new Document("_id","BOOKING_POST:"+room)).first());
    }
    private static BookingIntakeOrder.Receipt proof(State state,String room){
        Document origin=state.origin();BookingIntakeOrder.Receipt result=BookingIntakeOrder.evaluateRegistered(state.row(),state.form(),state.call(),state.post(),origin,
                room,origin.getString("userId"),origin.getString("consultantId"),new Date());
        if(result==null)throw review("BOOKING_PUBLICATION_INTAKE_MISSING");return result;
    }
    private static final List<String> ORIGIN_FIELDS=List.of("_id","owner","purpose","waitlistId","userId","consultantId","threadId","formHash","createdAt","responsePolicy","responseId","responseCallPlanned","responseCallHash");
    private static Document originFilter(Document origin){Document filter=new Document();for(String key:ORIGIN_FIELDS)filter.put(key,origin.get(key));return filter;}
    private static void requireOrigin(Document origin,String room,String user,String cons){
        if(origin==null||!("BOOKING_INTAKE:"+room).equals(origin.get("_id"))||!"java".equals(origin.get("owner"))||!BookingIntakeOrder.ORIGIN_POLICY.equals(origin.get("purpose"))
                ||!POLICY.equals(origin.get("responsePolicy"))||!room.equals(origin.get("waitlistId"))||!user.equals(origin.get("userId"))||!cons.equals(origin.get("consultantId"))
                ||!ObjectId.isValid(room)||!ObjectId.isValid(user)||!ObjectId.isValid(cons)||!ObjectId.isValid(String.valueOf(origin.get("threadId")))
                ||!(origin.get("formHash") instanceof String h)||!h.matches("[a-f0-9]{64}")||!(origin.get("createdAt") instanceof Date created)||created.getTime()<=0||created.getTime()>System.currentTimeMillis()
                ||!(origin.get("responseCallPlanned") instanceof Boolean)||!(origin.get("responseId") instanceof String id)||!id.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"))throw review("BOOKING_PUBLICATION_ORIGIN_INVALID");
    }
    private static void requireCall(Document origin,Document call,String room){
        Document p=doc(call==null?null:call.get("payload"));
        if(!Boolean.TRUE.equals(origin.get("responseCallPlanned"))||call==null||!("CALL_INITIATE:"+room).equals(call.get("_id"))||!"java".equals(call.get("owner"))||!"CALL_INITIATE".equals(call.get("type"))
                ||!POLICY.equals(p.get("responsePolicy"))||!Objects.equals(origin.get("responseId"),p.get("responseId"))||!room.equals(p.get("waitlistId"))
                ||!Objects.equals(origin.get("userId"),p.get("userId"))||!Objects.equals(origin.get("consultantId"),p.get("consultantId"))
                ||!List.of("chat","audio","video").contains(String.valueOf(p.get("callMode")))||!hash(p).equals(origin.get("responseCallHash"))
                ||!(call.get("createdAt") instanceof Date at)||at.getTime()<=0)throw review("BOOKING_PUBLICATION_CALL_INVALID");
    }
    private static void requireReceipt(Document origin,Document call){
        Document r=doc(origin.get("responseReceipt"));
        if(!"PUBLISHED".equals(origin.get("responseState"))||!POLICY.equals(r.get("policy"))||!Objects.equals(origin.get("responseId"),r.get("responseId"))
                ||!Objects.equals(origin.get("responseCallHash"),r.get("callHash"))||!(r.get("serializedAt") instanceof Date at)
                ||at.before(origin.getDate("createdAt"))||at.getTime()>System.currentTimeMillis()+1000
                ||!List.of("PENDING","RUNNING","RETRY","COMPLETED","FAILED").contains(String.valueOf(call.get("status"))))throw review("BOOKING_PUBLICATION_NOT_PUBLISHED");
    }
    private static void requireHeld(Document origin,Document call){
        if(!"AWAITING_HTTP_RESPONSE".equals(origin.get("responseState"))||origin.containsKey("responseReceipt")||!"HELD".equals(call.get("status"))
                ||call.containsKey("claimToken")||!(call.get("attempts") instanceof Number n)||n.intValue()!=0
                ||!(call.get("completedSteps") instanceof List<?> steps)||!steps.isEmpty())throw review("BOOKING_PUBLICATION_NOT_HELD");
    }
    static String hash(Document payload){return CallOpeningPayloads.fingerprint("booking","response-call",payload.toJson());}
    private static Document doc(Object value){return value instanceof Document d?d:new Document();}
    private static Document copy(Document value){return Document.parse(value.toJson());}
    private static BookingIntakeOrder.ReviewRequired review(String code){return new BookingIntakeOrder.ReviewRequired(code);}
}
