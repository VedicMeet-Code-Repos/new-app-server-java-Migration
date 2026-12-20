package com.vedicmeet.appserver.payment;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

import static com.vedicmeet.appserver.payment.RechargeClockPlan.*;

/** Mongo-only financial admission + fenced recovery. No Redis/network operation belongs here. */
@Repository
public class RechargeExtensionStore {
    public static final String POLICY="recharge-clock-v1";
    private final MongoTemplate mongo;
    private final boolean enabled;
    private WaitlistEntryTrackingService waitlistTracking;
    public RechargeExtensionStore(MongoTemplate mongo,@Value("${vedicmeet.payment.recharge-extension.enabled:false}") boolean enabled) {
        this.mongo=mongo;this.enabled=enabled;
    }

    @Autowired
    public void setWaitlistTracking(WaitlistEntryTrackingService waitlistTracking) {
        this.waitlistTracking = waitlistTracking;
    }

    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public long stage(Object ledgerId,Object userId,double coins) {
        ObjectId ledger=oid(ledgerId),user=oid(userId);
        if(!Double.isFinite(coins)||coins<0)throw review("CREDIT_INVALID");
        Document credit=mongo.getCollection(Collections.WALLET_TRANSACTIONS).find(new Document("_id",ledger)
                .append("userId",user).append("transactionType",0).append("userType","user")).first();
        if(credit==null || !Double.isFinite(number(credit.get("coins"))) || number(credit.get("coins"))<coins)throw review("LEDGER_NOT_PROVEN");
        String id="RECHARGE:"+ledger.toHexString();
        Document existing=receipt(id);
        if(existing!=null){
            if(!"java".equals(existing.get("owner"))||!POLICY.equals(existing.get("policy"))||"PREPARING".equals(existing.get("status"))||!user.toHexString().equals(existing.get("userId"))
                    ||!ledger.equals(existing.get("ledgerId"))||Double.compare(number(existing.get("coins")),coins)!=0)throw review("RECEIPT_CHANGED");
            return existing.get("addedMillis") instanceof Number n?n.longValue():0;
        }
        Date now=new Date();
        Document work=new Document("_id",id).append("owner","java").append("policy",POLICY).append("ledgerId",ledger)
                .append("userId",user.toHexString()).append("coins",coins).append("status","PREPARING")
                .append("attempts",0).append("createdAt",now).append("updatedAt",now);
        // _id uniqueness is the admission guard; a concurrent same-ledger stage aborts, never re-adds time.
        mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).insertOne(work);
        if(coins==0){record(id,"NO_ACTIVE_CALL","ZERO_BASE_COINS");return 0;}
        List<Document> rows=mongo.getCollection(Collections.WAITLISTS).find(new Document("user_id",user.toHexString()).append("status","progress"))
                .limit(2).into(new ArrayList<>());
        if(rows.isEmpty()){record(id,"NO_ACTIVE_CALL",null);return 0;}
        if(rows.size()!=1){record(id,"REVIEW_REQUIRED","MULTIPLE_ACTIVE_CALLS");return 0;}
        Document row=rows.get(0),info=doc(row.get("session_info")),rejoin=doc(info.get("scheduledRejoin"));
        if(!"java".equals(info.get("callOwner"))){record(id,"REVIEW_REQUIRED","CALL_NOT_JAVA_OWNED");return 0;}
        if(!enabled)throw review("EXTENSION_DISABLED");
        if(!(row.get("_id") instanceof ObjectId)||!(info.get("callAttemptId") instanceof String)
                ||!(row.get("consultant_id") instanceof String)||!(doc(row.get("timeLap")).get("startTime") instanceof Date)
                ||Boolean.TRUE.equals(info.get("terminalEffectsPending"))||Boolean.TRUE.equals(info.get("completionEffectsPending"))
                ||!validRejoin(rejoin)) {
            record(id,"REVIEW_REQUIRED","CALL_BINDING_INVALID");return 0;
        }
        String room=row.get("_id").toString(),attempt=info.getString("callAttemptId"),cons=row.getString("consultant_id");
        Document timer=timer(room);
        if(timer==null||!timerBound(timer,room,user.toHexString(),cons,attempt,rejoin.getString("id"))
                ||!Set.of("PENDING","RUNNING","RECHARGE_PENDING").contains(String.valueOf(timer.get("status")))
                ||!(timer.get("dueAt") instanceof Date due)) {record(id,"REVIEW_REQUIRED","TIMER_NOT_PROVEN");return 0;}
        if(!due.after(now)){record(id,"EXPIRED","EXPIRED_BEFORE_CREDIT");return 0;}
        Document consultant=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",oid(cons))).first();
        double rate=number(doc(consultant==null?null:consultant.get("price")).get("default"));
        if(!Double.isFinite(rate)||rate<=0){record(id,"REVIEW_REQUIRED","PRICE_INVALID");return 0;}
        // Node 87622a7: Math.floor(amount * 60 / price); fewer than one whole second buys no call time
        // (no requested_time/holdAmount change, no log) although the wallet credit itself stands.
        if(!(wholeSeconds(coins,rate)>=1)){record(id,"NO_EXTENSION","ADDED_SECONDS_BELOW_ONE");return 0;}
        double seconds=seconds(coins,rate);
        long delta=millis(seconds),sequence=Math.addExact(sequence(timer,"rechargeSequence"),1);
        if(sequence>MAX_SAFE)throw review("SEQUENCE_OVERFLOW");
        if(!Double.isFinite(number(row.get("requested_time")))||number(row.get("requested_time"))<0
                ||!Double.isFinite(number(info.get("holdAmount")))||number(info.get("holdAmount"))<0
                ||!Double.isFinite(number(row.get("requested_time"))+seconds)||!Double.isFinite(number(info.get("holdAmount"))+coins)){
            record(id,"REVIEW_REQUIRED","SESSION_AMOUNT_INVALID");return 0;}
        Document extension="RECHARGE_PENDING".equals(timer.get("status"))?new Document(doc(timer.get("recharge")))
                :new Document("groupId",UUID.randomUUID().toString()).append("baseSequence",sequence-1)
                    .append("anchorMillis",due.getTime()).append("totalMillis",0L);
        long total=Math.addExact(integer(extension.get("totalMillis")),delta);
        extension.put("totalMillis",total);
        Document next=new Document(timer).append("status","RECHARGE_PENDING").append("rechargeSequence",sequence)
                .append("dueAt",new Date(Math.addExact(integer(extension.get("anchorMillis")),total))).append("recharge",extension);
        RechargeClockPlan plan=RechargeClockPlan.from(next);
        Document filter = parent(row);
        Document update = new Document("$inc",new Document("requested_time",seconds).append("session_info.holdAmount",coins))
                        .append("$push",new Document("logs",new Document("callStatus","added_to_wallet").append("actionBy","user")
                                .append("actionTimeAdded",seconds).append("actionValue",coins).append("timestamp",now.getTime())))
                        .append("$set",new Document("updatedAt",now));
        Document previous = waitlistTracking == null ? null : waitlistTracking.beforeUpdate(filter);
        Document changed=mongo.getCollection(Collections.WAITLISTS).findOneAndUpdate(filter,update,after());
        if(changed==null)throw review("CALL_CHANGED_DURING_CREDIT");
        if(waitlistTracking != null) waitlistTracking.updated(previous,update);
        Document timerFilter=version(timer).append("status",timer.get("status"));
        if(mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(timerFilter,
                new Document("$set",new Document("status","RECHARGE_PENDING").append("rechargeSequence",sequence)
                        .append("dueAt",new Date(plan.dueMillis())).append("recharge",extension).append("updatedAt",now))
                        .append("$unset",new Document("claimToken","").append("nextAttemptAt",""))).getMatchedCount()!=1)throw review("TIMER_CHANGED_DURING_CREDIT");
        Document set=new Document("status","PENDING").append("roomId",room).append("consultantId",cons).append("attemptId",attempt)
                .append("rejoinId",rejoin.get("id")).append("startedAt",doc(row.get("timeLap")).get("startTime"))
                .append("timerRevision",plan.revision()).append("timerGeneration",plan.generation())
                .append("sequence",sequence).append("sourcePrice",rate).append("ledgerCoins",number(credit.get("coins")))
                .append("addedSeconds",seconds).append("addedMillis",delta).append("nextAttemptAt",now).append("updatedAt",now);
        if(mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).updateOne(new Document("_id",id).append("status","PREPARING"),new Document("$set",set)).getMatchedCount()!=1)
            throw review("RECEIPT_NOT_STAGED");
        return delta;
    }

    public Document claim() {
        Date now=new Date();Document due=new Document("$or",List.of(new Document("status",new Document("$in",List.of("PENDING","RETRY")))
                .append("nextAttemptAt",new Document("$lte",now)),new Document("status","RUNNING").append("claimedAt",new Document("$lte",new Date(now.getTime()-60_000)))));
        return mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).findOneAndUpdate(due.append("owner","java").append("policy",POLICY),
                new Document("$set",new Document("status","RUNNING").append("claimToken",UUID.randomUUID().toString()).append("claimedAt",now).append("updatedAt",now))
                        .append("$inc",new Document("attempts",1)),new FindOneAndUpdateOptions().sort(new Document("nextAttemptAt",1)).returnDocument(ReturnDocument.AFTER));
    }

    /** null means terminal or already applied. Never authorizes a Redis write from a stale lease. */
    @Transactional(transactionManager="mongoTransactionManager")
    public RechargeClockPlan prepare(Document lease) {
        Document work=current(lease);validateCredit(work);
        Document row=work.get("roomId") instanceof String s?waitlist(s):null;
        if(!parentMatches(row,work)){finish(lease,"SUPERSEDED","CALL_ENDED_OR_REPLACED");return null;}
        Document timer=timer(work.getString("roomId"));
        if(timer==null || !timerBound(timer,work.getString("roomId"),work.getString("userId"),work.getString("consultantId"),work.getString("attemptId"),work.getString("rejoinId"))) {
            finish(lease,"SUPERSEDED","TIMER_ENDED_OR_REPLACED");return null;
        }
        if(sequence(timer,"rechargeAppliedSequence")>=integer(work.get("sequence"))
                &&Objects.equals(timer.get("rechargeAppliedGeneration"),work.get("timerGeneration"))) {
            finish(lease,"APPLIED",null);return null;
        }
        if(!"RECHARGE_PENDING".equals(timer.get("status"))||!Objects.equals(timer.get("generation"),work.get("timerGeneration"))
                ||integer(timer.get("revision"))!=integer(work.get("timerRevision")))throw review("TIMER_AUTHORITY_CHANGED");
        RechargeClockPlan plan=RechargeClockPlan.from(timer);
        if(plan.sequence()<integer(work.get("sequence")))throw review("SEQUENCE_REGRESSED");
        return plan;
    }

    @Transactional(transactionManager="mongoTransactionManager")
    public void applied(Document lease,RechargeClockPlan plan,boolean expired) {
        Document work=current(lease);validateCredit(work);
        if(!Objects.equals(work.get("roomId"),plan.roomId())||!Objects.equals(work.get("userId"),plan.userId())
                ||!Objects.equals(work.get("consultantId"),plan.consultantId())||!Objects.equals(work.get("attemptId"),plan.attemptId())
                ||!Objects.equals(work.get("rejoinId"),plan.rejoinId())||!Objects.equals(work.get("timerGeneration"),plan.generation())
                ||integer(work.get("timerRevision"))!=plan.revision()||integer(work.get("sequence"))>plan.sequence())throw review("CHECKPOINT_BINDING_INVALID");
        Document row=waitlist(plan.roomId());
        if(!parentMatches(row,work)){finish(lease,"SUPERSEDED","CALL_ENDED_OR_REPLACED");return;}
        // The parent WRITE serializes this checkpoint with completion/rejoin/ownership changes.
        if(mongo.getCollection(Collections.WAITLISTS).updateOne(parent(row),new Document("$inc",new Document("session_info.rechargeClockCheckpoints",1L))).getMatchedCount()!=1)throw review("CHECKPOINT_PARENT_CHANGED");
        Document f=new Document("_id","CALL_TIMEOUT:"+plan.roomId()).append("owner","java").append("attemptId",plan.attemptId())
                .append("generation",plan.generation()).append("revision",plan.revision()).append("status","RECHARGE_PENDING")
                .append("rechargeSequence",plan.sequence()).append("recharge.groupId",plan.groupId()).append("dueAt",new Date(plan.dueMillis()));
        if(mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(f,new Document("$set",new Document("status","PENDING")
                .append("rechargeAppliedSequence",plan.sequence()).append("rechargeAppliedGeneration",plan.generation())
                .append("updatedAt",new Date()))).getMatchedCount()!=1)throw new RetryLater();
        finish(lease,expired?"APPLIED_EXPIRED":"APPLIED",null);
    }

    public void retry(Document lease,boolean review) {
        long attempts=lease.get("attempts") instanceof Number n?n.longValue():1;
        long delay=Math.min(30,1L<<Math.min(5,attempts));
        mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).updateOne(leaseFilter(lease),new Document("$set",new Document("status",review?"REVIEW_REQUIRED":"RETRY")
                .append("reason",review?"CLOCK_AUTHORITY_REVIEW":"RETRYABLE_HANDOFF_FAILURE")
                .append("nextAttemptAt",new Date(System.currentTimeMillis()+delay*1000)).append("updatedAt",new Date()))
                .append("$unset",new Document("claimToken","")));
    }
    public void superseded(Document lease){finish(lease,"SUPERSEDED","CLOCK_RETIRED_OR_REPLACED");}
    private Document current(Document lease){Document d=mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).find(leaseFilter(lease)).first();if(d==null)throw new RetryLater();return d;}
    private void validateCredit(Document work){
        ObjectId ledger=oid(work.get("ledgerId")),user=oid(work.get("userId"));
        if(!("RECHARGE:"+ledger.toHexString()).equals(work.get("_id")))throw review("RECEIPT_BINDING_INVALID");
        double expectedSeconds=seconds(number(work.get("coins")),number(work.get("sourcePrice")));
        if(Double.compare(number(work.get("addedSeconds")),expectedSeconds)!=0||integer(work.get("addedMillis"))!=millis(expectedSeconds))throw review("RECEIPT_DURATION_CHANGED");
        Document credit=mongo.getCollection(Collections.WALLET_TRANSACTIONS).find(new Document("_id",ledger).append("userId",user)
                .append("transactionType",0).append("userType","user")).first();
        if(credit==null||!Double.isFinite(number(credit.get("coins")))||number(credit.get("coins"))<number(work.get("coins"))
                ||Double.compare(number(credit.get("coins")),number(work.get("ledgerCoins")))!=0)throw review("LEDGER_CHANGED");
    }
    private void finish(Document lease,String status,String reason){
        if(mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).updateOne(leaseFilter(lease),new Document("$set",new Document("status",status).append("reason",reason).append("updatedAt",new Date())))
                .getMatchedCount()!=1)throw new RetryLater();
    }
    private Document receipt(String id){return mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).find(new Document("_id",id)).first();}
    private Document timer(String room){return mongo.getCollection(Collections.JAVA_CALL_TIMERS).find(new Document("_id","CALL_TIMEOUT:"+room)).first();}
    private Document waitlist(String room){return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",oid(room))).first();}
    private void record(String id,String status,String reason){mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).updateOne(new Document("_id",id),new Document("$set",new Document("status",status).append("reason",reason).append("updatedAt",new Date())));}
    private boolean timerBound(Document t,String room,String user,String cons,String attempt,String rejoin){return "java".equals(t.get("owner"))&&"CALL_TIMEOUT".equals(t.get("type"))
            &&room.equals(t.get("roomId"))&&user.equals(t.get("userId"))&&cons.equals(t.get("consultantId"))&&attempt.equals(t.get("attemptId"))&&Objects.equals(rejoin,t.get("rejoinId"));}
    private boolean parentMatches(Document row,Document w){if(row==null)return false;Document i=doc(row.get("session_info")),r=doc(i.get("scheduledRejoin"));return Objects.equals(String.valueOf(row.get("_id")),w.get("roomId"))&&"progress".equals(row.get("status"))&&"java".equals(i.get("callOwner"))
            &&Objects.equals(w.get("userId"),row.get("user_id"))&&Objects.equals(w.get("consultantId"),row.get("consultant_id"))
            &&Objects.equals(w.get("attemptId"),i.get("callAttemptId"))&&Objects.equals(w.get("startedAt"),doc(row.get("timeLap")).get("startTime"))
            &&Objects.equals(w.get("rejoinId"),r.get("id"))&&validRejoin(r)&&!Boolean.TRUE.equals(i.get("terminalEffectsPending"))&&!Boolean.TRUE.equals(i.get("completionEffectsPending"));}
    private static boolean validRejoin(Document r){return r.isEmpty()||"ACCEPTED".equals(r.get("state"))&&r.get("id") instanceof String id&&id.matches("SESSION_REJOIN:[a-f0-9]{64}");}
    private Document parent(Document row){Document i=doc(row.get("session_info"));return new Document("_id",row.get("_id")).append("status","progress").append("user_id",row.get("user_id"))
            .append("consultant_id",row.get("consultant_id")).append("session_info.callOwner","java").append("session_info.callAttemptId",i.get("callAttemptId"))
            .append("timeLap.startTime",doc(row.get("timeLap")).get("startTime")).append("session_info.scheduledRejoin.id",doc(i.get("scheduledRejoin")).get("id"))
            .append("session_info.scheduledRejoin.state",doc(i.get("scheduledRejoin")).get("state"))
            .append("session_info.terminalEffectsPending",new Document("$ne",true)).append("session_info.completionEffectsPending",new Document("$ne",true));}
    private Document version(Document t){return new Document("_id",t.get("_id")).append("owner","java").append("attemptId",t.get("attemptId"))
            .append("generation",t.get("generation")).append("revision",t.get("revision")).append("rechargeSequence",t.get("rechargeSequence"));}
    private Document leaseFilter(Document d){if(!(d.get("_id") instanceof String)||!(d.get("claimToken") instanceof String token)||token.isBlank())throw review("LEASE_INVALID");
        return new Document("_id",d.get("_id")).append("owner","java").append("policy",POLICY).append("status","RUNNING").append("claimToken",d.get("claimToken"));}
    private static long sequence(Document d,String key){return d.containsKey(key)?integer(d.get(key)):0;}
    private static ObjectId oid(Object value){if(value instanceof ObjectId id)return id;if(value instanceof String s&&ObjectId.isValid(s))return new ObjectId(s);throw review("IDENTIFIER_INVALID");}
    private static double number(Object value){return value instanceof Number n?n.doubleValue():Double.NaN;}
    private static FindOneAndUpdateOptions after(){return new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER);}
    public static final class RetryLater extends IllegalStateException { public RetryLater(){super("RECHARGE_RETRY_REQUIRED");} }
}
