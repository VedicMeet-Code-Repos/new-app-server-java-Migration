package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Records source notification history and required delivery in the terminal transaction.
 * Device tokens are deliberately NOT persisted in operational intents/outbox payloads.
 */
@Repository
public class CallTerminalNotificationStore {
    record Notice(String key,String role,String actor,String title,String body,Document data,String style,boolean saveMessage,String pushType) {}
    private static final String RETRY="Consultant tried to call you. The system will retry within 30 minutes. Please be available to accept the call";
    private final MongoTemplate mongo;
    private final CallIntegrationOutboxService outbox;
    public CallTerminalNotificationStore(MongoTemplate mongo,CallIntegrationOutboxService outbox){this.mongo=mongo;this.outbox=outbox;}

    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public void record(String intent,MongoCallTerminalStore.Request request,CallTerminalPolicy.Plan plan,boolean earlyUserMiss,Date now){
        Document user=actor("user",request.userId()),cons=actor("cons",request.consultantId());
        for(Notice notice:plan(request,plan,earlyUserMiss,user)){
            if(tokens("user".equals(notice.role())?user:cons).isEmpty())continue;
            Document history=new Document("_id",new ObjectId()).append("receiverId",id(notice.actor()))
                    .append("title",notice.title()).append("userType",notice.role()).append("senderType","system").append("type","other")
                    .append("data",notice.data()).append("isRead",false).append("status",true).append("readByReceiver",List.of()).append("adminReceiverId",List.of())
                    .append("expireAt",new Date(now.getTime()+86_400_000L)).append("createdAt",now).append("updatedAt",now);
            if(notice.saveMessage())history.put("message",notice.body());
            mongo.getCollection(Collections.NOTIFICATIONS).insertOne(history);
            outbox.enqueue(intent+":NOTICE:"+notice.key(),"CALL_TERMINAL_NOTIFICATION",new Document("intentId",intent)
                    .append("actorId",notice.actor()).append("role",notice.role()).append("title",notice.title()).append("body",notice.body())
                    .append("data",notice.data()).append("style",notice.style()).append("pushType",notice.pushType()));
        }
        if(plan.userMissedHelper() && !earlyUserMiss)
            outbox.enqueue(intent+":INTERAKT","CALL_TERMINAL_INTERAKT",new Document("intentId",intent).append("userId",request.userId()));
    }

    /** handleCallTimeout data-only call-ended pushes have NO notification-history insert. */
    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public void recordSessionEnded(String intent,MongoCallTerminalStore.Request r,Document row,Date now){
        if(!List.of("audio","video").contains(String.valueOf(CallTerminalPolicy.doc(row.get("session_info")).get("mode"))))return;
        Document user=actor("user",r.userId()),cons=actor("cons",r.consultantId());
        for(String role:List.of("cons","user")){
            if(tokens("user".equals(role)?user:cons).isEmpty())continue;
            String name="cons".equals(role)?text(user,"name","User"):text(cons,"accountName","Consultant");
            outbox.enqueue(intent+":ENDED:"+role,"CALL_TERMINAL_NOTIFICATION",new Document("intentId",intent)
                    .append("actorId","user".equals(role)?r.userId():r.consultantId()).append("role",role).append("title","Call Ended")
                    .append("body",name+" ended the call").append("style","data-only")
                    .append("data",new Document("type","session_ended").append("sessionId",r.roomId())));
        }
    }
    private static String text(Document actor,String key,String fallback){Object value=actor==null?null:actor.get(key);return value==null || String.valueOf(value).isBlank()?fallback:String.valueOf(value);}

    static List<Notice> plan(MongoCallTerminalStore.Request r,CallTerminalPolicy.Plan plan,boolean early,Document user){
        List<Notice> notices=new ArrayList<>();
        String name=user!=null && user.get("name")!=null && !String.valueOf(user.get("name")).isBlank()?String.valueOf(user.get("name")):"User";
        if(plan.flagConsultant()){
            boolean cancel=r.kind()==CallTerminalPolicy.Kind.CANCEL;
            String helperName=plan.consultantHelperHasUser()?name:"User";
            Document data=new Document("screen","waitlist-history").append("userName",cancel?null:helperName);
            notices.add(new Notice("consultant-helper","cons",r.consultantId(),cancel?"Call Cancelled":"Missed Call Alert",
                    cancel?"Consultant cancelled the call.":helperName+" tried to call you. The system will retry within 30 minutes. Please be available to accept the call..",
                    data,"fcm",cancel,"cons"));
            if(!cancel && plan.consultantHelperHasUser())notices.add(userNotice("consultant-helper-user",r.userId(),true,"fcm"));
        }
        if(plan.userMissedHelper() && !early)notices.add(userNotice("user-missed",r.userId(),"MISSED_BOTH".equals(plan.outcome()),"direct"));
        if(r.kind()==CallTerminalPolicy.Kind.CANCEL && "user".equals(plan.cancelledBy())){
            // Source accidentally looks the user up by consultant id and dereferences null before
            // its duplicate refund blocks. Use the already-bound caller; never reproduce that crash.
            notices.add(new Notice("user-cancel-consultant","cons",r.consultantId(),"User Missed the Call",name+" missed your call.",
                    new Document("screen","waitlist-history").append("userName",name),"fcm",true,""));
        }
        return notices;
    }
    private static Notice userNotice(String key,String user,boolean consultant,String style){return new Notice(key,"user",user,"Vedic Meet",
            RETRY+(consultant?"":".."),new Document("screen","order-history"),style,true,"user");}
    private Document actor(String role,String key){return mongo.getCollection("user".equals(role)?Collections.USERS:Collections.CONSULTANTS).find(new Document("_id",id(key))).first();}
    static List<String> tokens(Document actor){
        if(actor==null || !(actor.get("device") instanceof Document d) || !(d.get("fcmToken") instanceof List<?> values))return List.of();
        return values.stream().filter(v->v instanceof String s && !s.isBlank()).map(String::valueOf).distinct().toList();
    }
    private static Object id(String value){return ObjectId.isValid(value)?new ObjectId(value):value;}
}
