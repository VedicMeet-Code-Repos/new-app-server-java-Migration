package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;

/** Source /book awaits chat HTTP before initiating. HTTP fulfillment is NOT proof of a saved
 * form: Node ignores the body. Private receipts distinguish those two authorities. */
public final class BookingIntakeOrder {
    private BookingIntakeOrder(){}
    public static final long MAX_WAIT_MILLIS=120_000;
    public static final String ORIGIN_POLICY="BOOKING_INTAKE_ORDER_V1";
    public static Document registration(Document row,Document payload,Date now){return new Document("_id","BOOKING_INTAKE:"+row.get("_id"))
            .append("owner","java").append("purpose",ORIGIN_POLICY).append("waitlistId",payload.get("waitlistId"))
            .append("userId",payload.get("userId")).append("consultantId",payload.get("consultantId"))
            .append("threadId",payload.get("threadId")).append("formHash",payload.get("formHash")).append("createdAt",now);}
    public static class Waiting extends IllegalStateException {
        private final Date due;
        public Waiting(Date due){super("BOOKING_INTAKE_PENDING");this.due=new Date(due.getTime());}
        public Date due(){return new Date(due.getTime());}
    }
    public static class ReviewRequired extends IllegalStateException {
        public ReviewRequired(String reason){super(reason);}
    }
    public record Receipt(String jobId,Document payload,Document marker){
        public Receipt{payload=copy(payload);marker=copy(marker);}
        @Override public Document payload(){return copy(payload);}
        @Override public Document marker(){return copy(marker);}
        @Override public String toString(){return "BookingIntakeOrderReceipt[redacted]";}
    }
    public static void require(MongoTemplate mongo,Document row,String room,String user,String consultant,boolean fence){
        Date now=new Date();
        if(row!=null&&List.of("canceled","completed").contains(String.valueOf(row.get("status"))))return;
        var jobs=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX);
        Document form=jobs.find(new Document("_id","BOOKING_CHAT_FORM:"+room)).first();
        Document call=jobs.find(new Document("_id","CALL_INITIATE:"+room)).first();
        Document post=jobs.find(new Document("_id","BOOKING_POST:"+room)).first();
        Document origin=mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).find(new Document("_id","BOOKING_INTAKE:"+room)).first();
        Receipt proof=evaluateRegistered(row,form,call,post,origin,room,user,consultant,now);
        if(proof==null||!fence)return;
        if(!TransactionSynchronizationManager.isActualTransactionActive()||!TransactionSynchronizationManager.hasResource(mongo.getMongoDatabaseFactory()))throw review("BOOKING_INTAKE_TRANSACTION_REQUIRED");
        // A shared write inside opening's transaction prevents a stale read from authorizing it.
        if(jobs.updateOne(new Document("_id",proof.jobId()).append("owner","java").append("type",BookingChatFormDeliveryService.TYPE)
                .append("payload",proof.payload()).append("work.bookingChat",proof.marker()),
                new Document("$inc",new Document("bookingAdmissionFence",1L))).getMatchedCount()!=1)throw review("BOOKING_INTAKE_AUTHORITY_CHANGED");
    }
    public static Receipt evaluateRegistered(Document row,Document form,Document call,Document post,Document origin,String room,String user,String consultant,Date now){
        if(origin!=null){
            if(form==null)throw review("BOOKING_INTAKE_RECEIPT_MISSING");
            Document p=doc(form.get("payload"));
            if(!("BOOKING_INTAKE:"+room).equals(origin.get("_id"))||!"java".equals(origin.get("owner"))||!ORIGIN_POLICY.equals(origin.get("purpose")))throw review("BOOKING_INTAKE_ORIGIN_INVALID");
            for(String field:List.of("waitlistId","userId","consultantId","threadId","formHash"))if(!Objects.equals(origin.get(field),p.get(field)))throw review("BOOKING_INTAKE_ORIGIN_INVALID");
        }else if(form!=null&&doc(form.get("payload")).get("originPolicy")!=null)throw review("BOOKING_INTAKE_ORIGIN_MISSING");
        if(form!=null&&doc(form.get("payload")).get("originPolicy")!=null&&!ORIGIN_POLICY.equals(doc(form.get("payload")).get("originPolicy")))throw review("BOOKING_INTAKE_ORIGIN_INVALID");
        return evaluate(row,form,call,post,room,user,consultant,now);
    }
    public static Receipt evaluate(Document row,Document form,Document call,Document post,String room,String user,String consultant,Date now){
        if(form==null&&call==null&&post==null)return null; // Other origins have their own chat protocol.
        if(form==null)throw review("BOOKING_INTAKE_RECEIPT_MISSING");
        Document p=doc(form.get("payload"));
        if(row==null||!ObjectId.isValid(room)||!ObjectId.isValid(user)||!ObjectId.isValid(consultant)
                ||!new ObjectId(room).equals(row.get("_id"))||!user.equals(row.get("user_id"))||!consultant.equals(row.get("consultant_id"))
                ||!"java".equals(form.get("owner"))||!BookingChatFormDeliveryService.TYPE.equals(form.get("type"))
                ||!("BOOKING_CHAT_FORM:"+room).equals(form.get("_id"))||!Objects.equals(p.get("deliveryVersion"),1)
                ||!room.equals(p.get("waitlistId"))||!user.equals(p.get("userId"))||!consultant.equals(p.get("consultantId"))
                ||!Objects.equals(row.get("threadId"),p.get("threadId"))||!ObjectId.isValid(text(p.get("threadId")))
                ||!(p.get("formHash") instanceof String hash)||!hash.matches("[0-9a-f]{64}"))throw review("BOOKING_INTAKE_BINDING_INVALID");
        if(!List.of("PENDING","RUNNING","RETRY","COMPLETED","FAILED").contains(text(form.get("status"))))throw review("BOOKING_INTAKE_STATE_INVALID");
        if(!(form.get("createdAt") instanceof Date created)||created.getTime()<=0||created.getTime()>now.getTime()+1000)throw review("BOOKING_INTAKE_TIME_INVALID");
        if(row.get("session_info") instanceof Document info&&info.get("callOwner")!=null&&!"java".equals(info.get("callOwner")))throw review("BOOKING_INTAKE_OWNER_CHANGED");
        if(call!=null)requireRelated(call,"CALL_INITIATE:","CALL_INITIATE",room,user,consultant);
        if(post!=null)requireRelated(post,"BOOKING_POST:","BOOKING_POST_PROCESSING",room,user,consultant);
        Document marker=doc(doc(form.get("work")).get("bookingChat"));
        if(!marker.isEmpty()){
            if(!List.of("DISPATCHING","ACKED","REVIEW").contains(text(marker.get("state"))))throw review("BOOKING_INTAKE_STATE_INVALID");
            for(String field:List.of("waitlistId","userId","consultantId","threadId","formHash"))if(!Objects.equals(p.get(field),marker.get(field)))throw review("BOOKING_INTAKE_RECEIPT_INVALID");
            if(!(marker.get("dispatchId") instanceof String dispatch)||!dispatch.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw review("BOOKING_INTAKE_RECEIPT_INVALID");
            if(!(marker.get("dispatchedAt") instanceof Date sent)||sent.getTime()<=0||sent.getTime()>now.getTime()+1000)throw review("BOOKING_INTAKE_TIME_INVALID");
            boolean returned=Boolean.TRUE.equals(marker.get("httpReturned"));
            if(marker.containsKey("httpReturned")&&!returned)throw review("BOOKING_INTAKE_RECEIPT_INVALID");
            if(returned){if(!(marker.get("httpReturnedAt") instanceof Date at)||at.before(sent)||at.getTime()>now.getTime()+1000)throw review("BOOKING_INTAKE_TIME_INVALID");return new Receipt(form.getString("_id"),p,marker);}
            // A spec58 exact saved-message ACK also necessarily followed successful HTTP.
            if("ACKED".equals(marker.get("state"))&&marker.get("messageId") instanceof String id&&ObjectId.isValid(id)
                    &&marker.get("acknowledgedAt") instanceof Date at&&!at.before(sent)&&at.getTime()<=now.getTime()+1000)return new Receipt(form.getString("_id"),p,marker);
            if(!"DISPATCHING".equals(marker.get("state")))throw review("BOOKING_INTAKE_DELIVERY_REVIEW_REQUIRED");
        }
        if(List.of("COMPLETED","FAILED").contains(text(form.get("status"))))throw review("BOOKING_INTAKE_DELIVERY_REVIEW_REQUIRED");
        long deadline=Math.addExact(created.getTime(),MAX_WAIT_MILLIS);
        if(now.getTime()>=deadline)throw review("BOOKING_INTAKE_WAIT_EXPIRED");
        throw new Waiting(new Date(Math.min(deadline,now.getTime()+2000)));
    }
    private static void requireRelated(Document job,String prefix,String type,String room,String user,String consultant){Document p=doc(job.get("payload"));if(!(prefix+room).equals(job.get("_id"))||!type.equals(job.get("type"))||!"java".equals(job.get("owner"))||!room.equals(p.get("waitlistId"))||!user.equals(p.get("userId"))||!consultant.equals(p.get("consultantId")))throw review("BOOKING_INTAKE_RELATED_JOB_CHANGED");}
    private static Document doc(Object o){return o instanceof Document d?d:new Document();}
    private static String text(Object o){return o==null?"":String.valueOf(o);}
    private static Document copy(Document d){return Document.parse(d.toJson());}
    private static ReviewRequired review(String code){return new ReviewRequired(code);}
}
