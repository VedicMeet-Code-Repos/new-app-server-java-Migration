package com.vedicmeet.appserver.payment;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZoneOffset;
import java.util.*;
import static com.vedicmeet.appserver.payment.PaymentReceiptPlan.Channel;

/** Durable non-financial delivery. Stage joins money TX; SMTP/HTTP never belongs in this class. */
@Repository
public class PaymentReceiptStore {
    public static final String POLICY="payment-receipt-v1",COUNTER="invoice-serial-v1";
    private static final List<String> PAYMENT_FIELDS=List.of("_id","orderId","userId","paymentId","paymentMethod","gateway","paymentGateway","paidAmount","currency","coins","baseAmount","gstAmount","couponCode","couponId","extraCoins","status","updatedAt");
    private static final List<String> SOURCE_FIELDS=List.of("_id","owner","policy","transactionId","userId","ledgerId","year","financial","basePayload","targets","event");
    private final MongoTemplate mongo;
    private final String generation;
    public PaymentReceiptStore(MongoTemplate mongo,@Value("${vedicmeet.payment.receipts.counter-generation:}") String generation){this.mongo=mongo;this.generation=generation;}

    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public void stage(Document payment,Document user,Map<String,Object> entity,Object ledgerId){
        ObjectId tx=oid(payment.get("_id")),account=oid(payment.get("userId")),ledger=oid(ledgerId);
        require("COMPLETED".equals(payment.get("status"))&&Objects.equals(payment.get("paymentId"),entity.get("id"))&&user!=null&&account.equals(user.get("_id")),"PAYMENT_NOT_BOUND");
        Document financial=select(payment,PAYMENT_FIELDS),body=PaymentReceiptPayloads.body(payment,user,entity);
        Document details=PaymentReceiptPayloads.doc(user==null?null:user.get("details"));Date now=new Date();
        Document targets=new Document("email",PaymentReceiptPayloads.text(details.get("email"))).append("identity",PaymentReceiptPayloads.text(details.get("phone")));
        Date credited=payment.get("updatedAt") instanceof Date d?d:now;
        Document event=new Document("action","recharge_completed").append("timestamp",new java.time.format.DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(credited.toInstant()))
                .append("source","razorpay").append("amount",body.get("TOTAL_AMOUNT"));
        String year=String.format(Locale.ROOT,"%02d",credited.toInstant().atZone(ZoneOffset.UTC).getYear()%100);
        Document work=new Document("_id","PAYMENT_RECEIPT:"+tx.toHexString()).append("owner","java").append("policy",POLICY)
                .append("transactionId",tx).append("userId",account).append("ledgerId",ledger).append("year",year)
                .append("financial",financial).append("basePayload",body).append("targets",targets).append("event",event);
        validateMoney(work);work.put("sourceHash",sourceHash(work));
        Document previous=find(work.getString("_id"));
        if(previous!=null){require(Objects.equals(previous.get("sourceHash"),work.get("sourceHash")),"REPLAY_CONFLICT");validateSource(previous);return;}
        work.put("deliveries",new Document("email",initial(targets.getString("email"))).append("clevertap",initial(targets.getString("identity"))));
        work.put("createdAt",now);work.put("updatedAt",now);
        mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).insertOne(PaymentReceiptPlan.copy(work));
    }
    private Document initial(String target){return new Document("status",target==null||target.isBlank()?"NO_RECIPIENT":"PENDING").append("attempts",0).append("nextAttemptAt",new Date());}

    /** SENDING is NEVER reclaimed as runnable. Its unknown external outcome needs review. */
    public Document claim(Channel channel){
        String p=path(channel);Date now=new Date();
        Document query=base().append("$or",List.of(new Document(p+".status",new Document("$in",List.of("PENDING","RETRY"))).append(p+".nextAttemptAt",new Document("$lte",now)),
                new Document(p+".status","RUNNING").append(p+".leaseUntil",new Document("$lte",now))));
        Document claimed=mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).findOneAndUpdate(query,new Document("$set",new Document(p+".status","RUNNING")
                .append(p+".token",UUID.randomUUID().toString()).append(p+".leaseUntil",new Date(now.getTime()+60_000)).append("updatedAt",now))
                .append("$inc",new Document(p+".attempts",1)),after());
        if(claimed!=null)claimed.put("claimedChannel",channel.name());return claimed;
    }
    public void recoverAmbiguous(Channel channel){String p=path(channel);mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).updateMany(base().append(p+".status","SENDING")
            .append(p+".dispatchAt",new Document("$lte",new Date(System.currentTimeMillis()-60_000))),
            new Document("$set",new Document(p+".status","REVIEW_REQUIRED").append(p+".reason","DELIVERY_OUTCOME_UNKNOWN").append("updatedAt",new Date())));}

    @Transactional(transactionManager="mongoTransactionManager")
    public PaymentReceiptPlan prepare(Document lease){
        Channel channel=channel(lease);Document work=current(lease,"RUNNING",true);validateSource(work);validateMoney(work);validateRecipient(work);
        if(!work.containsKey("payload")){
            if(generation==null||!generation.matches("[A-Za-z0-9_-]{1,64}"))throw new Retry();
            Document counter=mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).findOneAndUpdate(new Document("_id",COUNTER).append("owner","java")
                    .append("policy",POLICY).append("approved",true).append("generation",generation)
                    .append("lastValue",new Document("$type","long").append("$gte",0L).append("$lt",RechargeClockPlan.MAX_SAFE)),
                    new Document("$inc",new Document("lastValue",1L)),after());
            if(counter==null)throw new Retry();
            long serial=RechargeClockPlan.integer(counter.get("lastValue"));
            Document payload=PaymentReceiptPlan.copy(work.get("basePayload",Document.class));String number="VM-INV"+work.getString("year")+serial;payload.put("INVOICE",number);
            // Persistent primary-key reservation also catches accidental serial reuse after a
            // counter reset. It does not certify/import numbers issued by legacy Node.
            try{mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).insertOne(new Document("_id","NUMBER:"+number).append("owner","java")
                    .append("policy",POLICY).append("receiptId",work.get("_id")).append("generation",generation).append("serial",serial).append("createdAt",new Date()));}
            catch(RuntimeException error){for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof com.mongodb.MongoException e&&e.getCode()==11000
                    ||cause instanceof org.springframework.dao.DuplicateKeyException)throw new Review("SERIAL_REUSE_REVIEW");throw error;}
            work.put("serial",serial);work.put("counterGeneration",generation);work.put("payload",payload);work.put("deliveryHash",deliveryHash(work));
            Document set=new Document("serial",serial).append("counterGeneration",generation).append("payload",payload).append("deliveryHash",work.get("deliveryHash"));
            if(mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).updateOne(leaseFilter(lease,"RUNNING",true).append("payload",new Document("$exists",false)),new Document("$set",set)).getMatchedCount()!=1)throw new Retry();
        }
        validatePrepared(work);return new PaymentReceiptPlan(work,channel,token(lease,channel));
    }

    /** Transactional dispatch boundary; transport begins only AFTER this method commits. */
    @Transactional(transactionManager="mongoTransactionManager")
    public void begin(Document lease,PaymentReceiptPlan plan){
        Document work=current(lease,"RUNNING",true);validatePlan(work,lease,plan);validateMoney(work);validateRecipient(work);
        // Allocation is not perpetual permission. Revocation/reseed must serialize with dispatch.
        if(mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).updateOne(new Document("_id",COUNTER).append("owner","java")
                .append("policy",POLICY).append("approved",true).append("generation",generation)
                .append("lastValue",new Document("$type","long").append("$gte",work.get("serial")).append("$lte",RechargeClockPlan.MAX_SAFE)),
                new Document("$inc",new Document("dispatchVersion",1L))).getMatchedCount()!=1)throw new Review("COUNTER_AUTHORITY_CHANGED");
        if(mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).updateOne(new Document("_id","NUMBER:"+plan.payload().getString("INVOICE"))
                .append("owner","java").append("policy",POLICY).append("receiptId",work.get("_id")).append("generation",generation).append("serial",work.get("serial")),
                new Document("$inc",new Document("dispatchVersion",1L))).getMatchedCount()!=1)throw new Review("SERIAL_AUTHORITY_CHANGED");
        Document financial=work.get("financial",Document.class);
        Document filter=PaymentConfirmationSnapshot.capture(financial).claimFilter();filter.put("status",new Document("$in",List.of("COMPLETED","paid")));
        filter.put("paymentId",financial.get("paymentId"));
        if(mongo.getCollection(Collections.TRANSACTIONS).updateOne(filter,new Document("$inc",new Document("__v",1L))).getMatchedCount()!=1)throw new Review("PAYMENT_CHANGED");
        // A write to the bound ledger serializes dispatch admission with any financial edit.
        if(mongo.getCollection(Collections.WALLET_TRANSACTIONS).updateOne(ledgerFilter(work),new Document("$inc",new Document("__v",1L))).getMatchedCount()!=1)throw new Review("LEDGER_CHANGED");
        Document targets=work.get("targets",Document.class);
        Document recipient=new Document("_id",work.get("userId")).append("isDeleted",new Document("$ne",true)).append("status",new Document("$ne",false))
                .append("details.email",recipientValue(targets.getString("email"))).append("details.phone",recipientValue(targets.getString("identity")));
        // Standard Mongoose version only: do not add private bookkeeping keys to raw API rows.
        if(mongo.getCollection(Collections.USERS).updateOne(recipient,new Document("$inc",new Document("__v",1L))).getMatchedCount()!=1)throw new Review("RECIPIENT_CHANGED");
        String p=path(plan.channel());
        if(mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).updateOne(leaseFilter(lease,"RUNNING",true).append("sourceHash",work.get("sourceHash")).append("deliveryHash",plan.hash()),
                new Document("$set",new Document(p+".status","SENDING").append(p+".dispatchAt",new Date()).append("updatedAt",new Date()))).getMatchedCount()!=1)throw new Retry();
    }
    public void accepted(Document lease,PaymentReceiptPlan plan){
        Document work=current(lease,"SENDING",false);validatePlan(work,lease,plan);String p=path(plan.channel());
        if(mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).updateOne(leaseFilter(lease,"SENDING",false).append("deliveryHash",plan.hash()),
                new Document("$set",new Document(p+".status","DELIVERED").append(p+".deliveredAt",new Date()).append("updatedAt",new Date()))).getMatchedCount()!=1)throw new Retry();
    }
    public void failedBeforeDispatch(Document lease,boolean review){String p=path(channel(lease));mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).updateOne(leaseFilter(lease,"RUNNING",false),
            new Document("$set",new Document(p+".status",review?"REVIEW_REQUIRED":"RETRY").append(p+".reason",review?"BINDING_OR_TARGET_REVIEW":"PRE_DISPATCH_RETRY")
                    .append(p+".nextAttemptAt",new Date(System.currentTimeMillis()+30_000)).append("updatedAt",new Date())));}
    public void ambiguous(Document lease){String p=path(channel(lease));mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).updateOne(leaseFilter(lease,"SENDING",false),new Document("$set",
            new Document(p+".status","REVIEW_REQUIRED").append(p+".reason","DELIVERY_OUTCOME_UNKNOWN").append("updatedAt",new Date())));}

    private void validatePlan(Document work,Document lease,PaymentReceiptPlan plan){validateSource(work);validatePrepared(work);require(plan.channel()==channel(lease)&&token(lease,channel(lease)).equals(plan.token())&&work.get("_id").equals(plan.id())
            &&work.get("deliveryHash").equals(plan.hash())&&token(work,plan.channel()).equals(plan.token()),"DELIVERY_CHANGED");}
    private void validatePrepared(Document work){
        require(generation.equals(work.get("counterGeneration")),"COUNTER_GENERATION_CHANGED");
        long serial=RechargeClockPlan.integer(work.get("serial"));require(serial>0,"SERIAL_INVALID");
        require(("VM-INV"+work.getString("year")+serial).equals(work.get("payload",Document.class).get("INVOICE")),"SERIAL_CHANGED");
        require(Objects.equals(work.get("deliveryHash"),deliveryHash(work)),"DELIVERY_CHANGED");
    }
    private void validateSource(Document work){require("java".equals(work.get("owner"))&&POLICY.equals(work.get("policy"))&&Objects.equals(work.get("sourceHash"),sourceHash(work)),"SOURCE_CHANGED");
        require(("PAYMENT_RECEIPT:"+oid(work.get("transactionId")).toHexString()).equals(work.get("_id")),"IDENTITY_CHANGED");}
    private void validateMoney(Document work){
        Document financial=work.get("financial",Document.class);require(financial!=null,"FINANCIAL_MISSING");
        require(Objects.equals(work.get("transactionId"),financial.get("_id"))&&Objects.equals(work.get("userId"),financial.get("userId")),"FINANCIAL_BINDING_INVALID");
        Document current=mongo.getCollection(Collections.TRANSACTIONS).find(new Document("_id",work.get("transactionId"))).first();
        require(current!=null&&Set.of("COMPLETED","paid").contains(String.valueOf(current.get("status")))&&PaymentConfirmationSnapshot.capture(financial).matches(current)
                &&Objects.equals(current.get("paymentId"),financial.get("paymentId")),"PAYMENT_CHANGED");
        require(mongo.getCollection(Collections.WALLET_TRANSACTIONS).find(ledgerFilter(work)).first()!=null,"LEDGER_CHANGED");
    }
    private Document ledgerFilter(Document work){Document f=work.get("financial",Document.class);return new Document("_id",work.get("ledgerId")).append("transactionId",work.get("transactionId"))
            .append("userId",work.get("userId")).append("userType","user").append("transactionType",0).append("coins",PaymentReceiptPayloads.number(f.get("coins")));}
    private void validateRecipient(Document work){
        Document user=mongo.getCollection(Collections.USERS).find(new Document("_id",work.get("userId"))).first();require(user!=null&&!Boolean.TRUE.equals(user.get("isDeleted"))&&!Boolean.FALSE.equals(user.get("status")),"ACCOUNT_CHANGED");
        Document details=PaymentReceiptPayloads.doc(user.get("details")),targets=work.get("targets",Document.class);
        require(Objects.equals(targets.get("email"),PaymentReceiptPayloads.text(details.get("email")))&&Objects.equals(targets.get("identity"),PaymentReceiptPayloads.text(details.get("phone"))),"RECIPIENT_CHANGED");
    }
    private Document current(Document lease,String status,boolean live){Document d=mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).find(leaseFilter(lease,status,live)).first();if(d==null)throw new Retry();return d;}
    private Document find(String id){return mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).find(base().append("_id",id)).first();}
    private Document leaseFilter(Document lease,String status,boolean live){Channel c=channel(lease);String p=path(c);Document q=base().append("_id",lease.get("_id")).append(p+".status",status).append(p+".token",token(lease,c));
        if(live)q.put(p+".leaseUntil",new Document("$gt",new Date()));return q;}
    static Channel channel(Document lease){try{return Channel.valueOf(lease.getString("claimedChannel"));}catch(RuntimeException invalid){throw new Review("LEASE_INVALID");}}
    private static String token(Document work,Channel c){Object v=PaymentReceiptPayloads.doc(PaymentReceiptPayloads.doc(work.get("deliveries")).get(c.name().toLowerCase(Locale.ROOT))).get("token");if(!(v instanceof String s)||s.isBlank())throw new Review("LEASE_INVALID");return s;}
    private static String path(Channel c){return "deliveries."+c.name().toLowerCase(Locale.ROOT);}
    private static Document base(){return new Document("owner","java").append("policy",POLICY);}
    private static Object recipientValue(String s){return s==null||s.isEmpty()?new Document("$in",Arrays.asList(null,"")):s;}
    private static Document select(Document source,List<String> fields){Document d=new Document();for(String f:fields)if(source.containsKey(f))d.put(f,source.get(f));return PaymentReceiptPlan.copy(d);}
    private static String sourceHash(Document work){return hash(select(work,SOURCE_FIELDS));}
    private static String deliveryHash(Document work){return hash(new Document("sourceHash",work.get("sourceHash")).append("counterGeneration",work.get("counterGeneration")).append("serial",work.get("serial")).append("payload",work.get("payload")));}
    private static String hash(Document d){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(d.toJson(PaymentReceiptPlan.JSON).getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw PaymentReceiptPayloads.failure("DIGEST_UNAVAILABLE");}}
    private static ObjectId oid(Object v){if(v instanceof ObjectId id)return id;throw new Review("IDENTIFIER_INVALID");}
    private static void require(boolean v,String code){if(!v)throw new Review(code);}
    private static FindOneAndUpdateOptions after(){return new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER);}
    public static final class Retry extends IllegalStateException {public Retry(){super("PAYMENT_RECEIPT_RETRY");}}
    public static final class Review extends IllegalStateException {public Review(String code){super("PAYMENT_RECEIPT_"+code);}}
}
