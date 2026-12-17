package com.vedicmeet.appserver.session;

import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService.ClaimedJob;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** The unchanged chat append API cannot promise exactly-once delivery. Never blindly replay
 * an append whose outcome is unknown. Only this service may consume version-1 booking form jobs. */
@Service
public class BookingChatFormDeliveryService {
    public static final String TYPE="BOOKING_CHAT_FORM";
    public static class ReviewRequired extends IllegalStateException {
        public ReviewRequired(String code){super(code);}
    }
    public static class Paused extends IllegalStateException {
        public Paused(){super("BOOKING_CHAT_DELIVERY_PAUSED");}
    }
    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    private final ChatServerClient chat;
    private final boolean enabled,approved,writes;
    private final String owner;
    public BookingChatFormDeliveryService(MongoTemplate mongo,CallIntegrationOutboxService outbox,ChatServerClient chat,
            @Value("${vedicmeet.session.chat-form-delivery-enabled:false}")boolean enabled,
            @Value("${vedicmeet.session.booking-review-approved:false}")boolean approved,
            @Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,
            @Value("${vedicmeet.ownership.call:}")String owner){
        this.mongo=mongo;this.outbox=outbox;this.chat=chat;this.enabled=enabled;this.approved=approved;this.writes=writes;this.owner=owner;
    }
    void requireEnabled(){if(!enabled||!approved||!writes||!"java".equals(owner))throw new Paused();}
    @PostConstruct public void activation(){
        if(!enabled)return;requireEnabled();
        if(!chat.isReady())throw new IllegalStateException("BOOKING_CHAT_NOT_CONFIGURED");
        if(!mongo.getCollectionNames().containsAll(Set.of(Collections.JAVA_INTEGRATION_OUTBOX,Collections.WAITLISTS,Collections.JAVA_BOOKING_CLAIMS)))throw new IllegalStateException("BOOKING_CHAT_COLLECTION_REVIEW_REQUIRED");
        for(Document index:mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).listIndexes())if(index.containsKey("expireAfterSeconds"))throw new IllegalStateException("BOOKING_CHAT_RETENTION_REVIEW_REQUIRED");
        for(Document index:mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).listIndexes())if(index.containsKey("expireAfterSeconds"))throw new IllegalStateException("BOOKING_CHAT_RETENTION_REVIEW_REQUIRED");
    }
    public static Document payload(Document row,Document form){
        Document snapshot=Document.parse(form.toJson());
        return new Document("deliveryVersion",1).append("waitlistId",text(row.get("_id")))
                .append("userId",row.get("user_id")).append("consultantId",row.get("consultant_id"))
                .append("threadId",row.get("threadId")).append("form",snapshot).append("formHash",hash(snapshot));
    }
    public void deliver(ClaimedJob job){
        requireEnabled();
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())throw review("BOOKING_CHAT_CANNOT_DISPATCH_IN_TRANSACTION");
        if(job==null||!TYPE.equals(job.type()))throw review("BOOKING_CHAT_JOB_INVALID");
        // A ClaimedJob snapshot, client-supplied form, or lost worker token is not current authority.
        Document current=outbox.currentClaim(job),p=doc(current.get("payload"));
        if(!TYPE.equals(current.get("type"))||!"java".equals(current.get("owner"))||!"RUNNING".equals(current.get("status")))throw review("BOOKING_CHAT_JOB_INVALID");
        String waitlistId=required(p,"waitlistId"),threadId=required(p,"threadId"),digest=required(p,"formHash");
        if(!Objects.equals(p.get("deliveryVersion"),1)||!ObjectId.isValid(waitlistId)||!ObjectId.isValid(threadId)
                ||!("BOOKING_CHAT_FORM:"+waitlistId).equals(job.id())||!digest.matches("[0-9a-f]{64}")
                ||!ObjectId.isValid(text(p.get("userId")))||!ObjectId.isValid(text(p.get("consultantId"))))throw review("BOOKING_CHAT_BINDING_REVIEW_REQUIRED");
        Document marker=doc(doc(current.get("work")).get("bookingChat"));
        if(!marker.isEmpty()){
            requireMarker(marker,p,threadId,digest);
            if("ACKED".equals(marker.get("state"))&&validMessage(marker.get("messageId")))return;
            throw review("BOOKING_CHAT_DELIVERY_OUTCOME_UNKNOWN");
        }
        if(!(p.get("form") instanceof Document form)||!digest.equals(hash(form)))throw review("BOOKING_CHAT_FORM_REVIEW_REQUIRED");
        Document row=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(waitlistId))).first();
        if(row==null||!Objects.equals(p.get("userId"),row.get("user_id"))||!Objects.equals(p.get("consultantId"),row.get("consultant_id"))
                ||!threadId.equals(row.get("threadId"))||!ObjectId.isValid(text(p.get("userId")))||!ObjectId.isValid(text(p.get("consultantId"))))throw review("BOOKING_CHAT_BINDING_REVIEW_REQUIRED");
        Object callOwner=doc(row.get("session_info")).get("callOwner");
        if(callOwner!=null&&!"java".equals(callOwner))throw review("BOOKING_CHAT_BINDING_REVIEW_REQUIRED");
        Document expected=new Document(form).append("phoneNumber",doc(row.get("request_form")).get("phoneNumber"));
        if(!expected.equals(row.get("request_form")))throw review("BOOKING_CHAT_FORM_REVIEW_REQUIRED");
        if(!chat.isReady())throw new Paused(); // no dispatch marker yet: safely resume after config repair
        String dispatch=UUID.randomUUID().toString();
        Document sent=new Document("state","DISPATCHING").append("dispatchId",dispatch).append("threadId",threadId)
                .append("waitlistId",waitlistId).append("userId",p.get("userId")).append("consultantId",p.get("consultantId"))
                .append("formHash",digest).append("dispatchedAt",new Date());
        Document filter=claim(job).append("payload",p).append("work.bookingChat",new Document("$exists",false));
        if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).findOneAndUpdate(filter,
                new Document("$set",new Document("work.bookingChat",new Document(sent)).append("updatedAt",new Date())),
                new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER))==null)throw review("BOOKING_CHAT_DISPATCH_NOT_PROVEN");
        // The marker is durable BEFORE the POST, outside any booking/money transaction.
        try{
            Map<String,Object> response=chat.feedFirstMessageForm(Map.of("threadId",threadId,"form",form));
            if(response!=null){
                // Source ordering waits for HTTP fulfillment, NOT body.success. Keep that proof
                // distinct from ACKED, which still requires a valid saved-message identity.
                Document returned=new Document(sent).append("httpReturned",true).append("httpReturnedAt",new Date());
                if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(dispatch(job,dispatch),
                        new Document("$set",new Document("work.bookingChat",new Document(returned)).append("updatedAt",new Date()))).getMatchedCount()!=1)throw review("BOOKING_CHAT_HTTP_RETURN_NOT_PROVEN");
                sent=returned;
            }
            if(response==null||!Boolean.TRUE.equals(response.get("success"))||!validMessage(response.get("data")))throw review("BOOKING_CHAT_RESPONSE_UNPROVEN");
            Document ack=new Document(sent).append("state","ACKED").append("messageId",response.get("data")).append("acknowledgedAt",new Date());
            if(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(dispatch(job,dispatch),
                    new Document("$set",new Document("work.bookingChat",ack).append("updatedAt",new Date()))
                            .append("$unset",new Document("payload.form",""))).getMatchedCount()!=1)throw review("BOOKING_CHAT_ACK_NOT_PROVEN");
        }catch(RuntimeException uncertain){
            // Neither a timeout nor success:false proves that the remote save did not commit.
            // Do not persist the provider body, exception text, form or phone in diagnostics.
            try{mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(dispatch(job,dispatch),
                    new Document("$set",new Document("work.bookingChat.state","REVIEW")
                            .append("work.bookingChat.reason","BOOKING_CHAT_DELIVERY_OUTCOME_UNKNOWN").append("updatedAt",new Date())));}
            catch(RuntimeException ignored){/* The pre-send marker still prevents a blind replay. */}
            throw review("BOOKING_CHAT_DELIVERY_OUTCOME_UNKNOWN");
        }
    }
    private void requireMarker(Document marker,Document p,String threadId,String digest){
        if(!Objects.equals(p.get("waitlistId"),marker.get("waitlistId"))||!Objects.equals(p.get("userId"),marker.get("userId"))||!Objects.equals(p.get("consultantId"),marker.get("consultantId"))
                ||!threadId.equals(marker.get("threadId"))||!digest.equals(marker.get("formHash"))||!(marker.get("dispatchId") instanceof String id)||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw review("BOOKING_CHAT_RECEIPT_REVIEW_REQUIRED");
    }
    private Document dispatch(ClaimedJob job,String dispatch){return claim(job).append("work.bookingChat.state","DISPATCHING").append("work.bookingChat.dispatchId",dispatch);}
    private Document claim(ClaimedJob job){
        Object token=job.raw()==null?null:job.raw().get("claimToken");
        if(!(token instanceof String s)||s.isBlank())throw review("BOOKING_CHAT_CLAIM_REQUIRED");
        return new Document("_id",job.id()).append("owner","java").append("type",TYPE).append("status","RUNNING").append("claimToken",token);
    }
    private static boolean validMessage(Object id){return id instanceof String s&&ObjectId.isValid(s);}
    private static String required(Document d,String key){Object value=d.get(key);if(!(value instanceof String s)||s.isBlank())throw review("BOOKING_CHAT_BINDING_REVIEW_REQUIRED");return s;}
    private static String hash(Document form){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(form.toJson().getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    private static Document doc(Object value){return value instanceof Document d?d:new Document();}
    private static String text(Object value){return value==null?"":String.valueOf(value);}
    private static ReviewRequired review(String code){return new ReviewRequired(code);}
}
