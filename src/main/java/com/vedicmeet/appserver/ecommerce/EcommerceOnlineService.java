package com.vedicmeet.appserver.ecommerce;

import com.mongodb.*;
import com.vedicmeet.appserver.payment.GatewayService;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.function.IntPredicate;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceOnlineStore.*;

@Service
public class EcommerceOnlineService {
    private final EcommerceOnlineStore store;private final EcommerceWalletService owner;private final EcommerceOnlineGateway provider;private final GatewayService gateways;private final boolean enabled,approved;private final Clock clock;private final IntSupplier next;private final Supplier<ObjectId> ids;private final IntPredicate retryPause;
    @Autowired public EcommerceOnlineService(EcommerceOnlineStore store,EcommerceWalletService owner,EcommerceOnlineGateway provider,GatewayService gateways,@Value("${vedicmeet.ecommerce.online-enabled:false}")boolean enabled,@Value("${vedicmeet.ecommerce.online-review-approved:false}")boolean approved){this(store,owner,provider,gateways,enabled,approved,Clock.systemUTC(),()->ThreadLocalRandom.current().nextInt(1_000_000));}
    public EcommerceOnlineService(EcommerceOnlineStore store,EcommerceWalletService owner,EcommerceOnlineGateway provider,GatewayService gateways,boolean enabled,boolean approved,Clock clock,IntSupplier next){this(store,owner,provider,gateways,enabled,approved,clock,next,ObjectId::new);}
    EcommerceOnlineService(EcommerceOnlineStore store,EcommerceWalletService owner,EcommerceOnlineGateway provider,GatewayService gateways,boolean enabled,boolean approved,Clock clock,IntSupplier next,Supplier<ObjectId> ids){this(store,owner,provider,gateways,enabled,approved,clock,next,ids,EcommerceCodService::pauseAfterAbort);}
    EcommerceOnlineService(EcommerceOnlineStore store,EcommerceWalletService owner,EcommerceOnlineGateway provider,GatewayService gateways,boolean enabled,boolean approved,Clock clock,IntSupplier next,Supplier<ObjectId> ids,IntPredicate retryPause){this.store=store;this.owner=owner;this.provider=provider;this.gateways=gateways;this.enabled=enabled;this.approved=approved;this.clock=clock;this.next=next;this.ids=ids;this.retryPause=retryPause;}
    public void requireOwnership(){if(!enabled||!approved)throw new Rejected("Java e-commerce online checkout is disabled");owner.requireOwnership();}
    public void requireProvider(){requireOwnership();provider.requireReady();}
    @PostConstruct public void validateActivation(){if(enabled){requireProvider();store.verifyIndexes();}}
    private Date now(){return new Date(clock.millis());}
    private void actor(Actor actor){if(actor==null||actor.id()==null||!"user".equals(actor.role()))throw new Rejected("USER_NOT_FOUND");}
    public Map<String,Object> initiate(Map<String,Object> input,Actor actor){requireProvider();actor(actor);store.verifyIndexes();expire();Date now=now();ObjectId id=ids.get();for(int attempt=0;;attempt++){String merchant="ECOM-"+(now.getTime()+attempt)+"-"+actor.id().toHexString().substring(18);Payment prepared;try{prepared=transaction(()->store.prepare(input,actor,now,id,merchant,gateways.getActivePaymentGateways()));}catch(Rejected rejected){if(attempt<4&&"PAYMENT_MERCHANT_COLLISION".equals(rejected.getMessage()))continue;throw rejected;}return sdk(dispatch(prepared,null));}}
    private Payment dispatch(Payment p,Document lease){String state=p.command().getString("createState");if(List.of("ATTACHED","KNOWN_NO_SDK").contains(state))return p;if(!"READY".equals(state))throw new Rejected("PAYMENT_INIT_PENDING");Document ticket=store.claimCreate(p,now(),lease);if(ticket==null)throw new Rejected("PAYMENT_ALREADY_PROCESSING");String token=ticket.getString("createToken");
        try{Map<String,Object> result=provider.create((Document)ticket.get("createRequest"));store.observeCreate(p,token,result,now());return transaction(()->store.attach(p,result,now(),token,lease));}
        catch(RuntimeException uncertain){store.unknownCreate(p,token,now());throw new Rejected("PAYMENT_INIT_PENDING");}}
    private Map<String,Object> sdk(Payment p){if(!pending(p.intent()))throw new Rejected(reason(p.intent()));if(expired(p.intent(),now()))throw new Rejected("PAYMENT_EXPIRED");if(!"ATTACHED".equals(p.command().get("createState")))throw new Rejected("PAYMENT_INIT_PENDING");return object(p.command().get("createResponse"));}
    public Map<String,Object> fail(Map<String,Object> input,Actor actor){requireOwnership();actor(actor);ObjectId id=intentId(input);Outcome out=transaction(()->store.fail(id,actor,bounded(first(input.get("reason"),input.get("message"),"Payment failed or cancelled"),240),bounded(first(input.get("screen"),"checkout"),128),now(),false,null));return result(out);}
    public Map<String,Object> confirm(Map<String,Object> input,Actor actor){requireProvider();actor(actor);Set<String> indexes=store.verifyIndexes();Payment p=transaction(()->store.load(intentId(input),actor));Map<String,Object> existing=store.existingOrder(p);if(existing!=null)return existing;if(!pending(p.intent()))throw new Rejected(reason(p.intent()));if(expired(p.intent(),now())){transaction(()->store.fail(p.intent().getObjectId("_id"),actor,"PAYMENT_EXPIRED","checkout",now(),true,null));throw new Rejected("PAYMENT_EXPIRED");}
        if(!List.of("ATTACHED","KNOWN_NO_SDK").contains(p.command().get("createState")))throw new Rejected("PAYMENT_ALREADY_PROCESSING");String payment=null;
        if("RAZORPAY".equals(p.intent().get("gateway"))){String supplied=string(first(input.get("razorpay_order_id"),input.get("razorpayOrderId"),p.intent().get("gatewayOrderId")));if(!Objects.equals(supplied,p.intent().get("gatewayOrderId")))throw new Rejected("PAYMENT_PROOF_MISMATCH");payment=string(first(input.get("razorpay_payment_id"),input.get("razorpayPaymentId"),input.get("paymentId")));String signature=string(first(input.get("razorpay_signature"),input.get("razorpaySignature"),input.get("signature")));
            if(!provider.signature(supplied,payment,signature)){transaction(()->store.fail(p.intent().getObjectId("_id"),actor,"RAZORPAY_SIGNATURE_INVALID",null,now(),false,null));throw new Rejected("PAYMENT_FAILED");}}
        EcommerceOnlineGateway.Proof proof=provider.status(p.intent(),payment);if("RAZORPAY".equals(p.intent().get("gateway"))&&proof.paid()&&!Objects.equals(payment,proof.paymentId()))throw new Rejected("PAYMENT_PROOF_MISMATCH");return apply(p,proof,indexes,null);
    }
    private Map<String,Object> apply(Payment p,EcommerceOnlineGateway.Proof proof,Set<String> indexes,Document lease){if("REVIEW".equals(proof.state()))throw new Rejected("PAYMENT_PROVIDER_REVIEW_REQUIRED");if("UNAVAILABLE".equals(proof.state()))throw new Rejected("PAYMENT_PENDING");store.recordProof(p,proof,now(),lease);
        if("FAILED".equals(proof.state())){transaction(()->store.fail(p.intent().getObjectId("_id"),new Actor(p.intent().getObjectId("userId"),"user"),"FAILED",null,now(),false,lease));throw new Rejected("PAYMENT_FAILED");}if(!proof.paid())throw new Rejected("PAYMENT_PENDING");
        Date now=now();for(int attempt=0;;attempt++){String no="VED-"+String.format(Locale.ROOT,"%06d",attempt==0?Math.floorMod(now.getTime(),1_000_000):Math.floorMod(next.getAsInt(),1_000_000));try{return result(transaction(()->store.complete(p,proof,now,no,ids.get(),lease)));}catch(RuntimeException error){boolean unknown=false,collision=false,other=false;for(Throwable c=error;c!=null;c=c.getCause())if(c instanceof MongoException m){unknown|=m.hasErrorLabel("UnknownTransactionCommitResult");if(m.getCode()==11000){boolean match=m instanceof MongoWriteException w&&EcommerceCodService.orderNumberCollision(w,indexes);collision|=match;other|=!match;}}if(unknown||attempt>=4||!collision||other)throw error;}}
    }
    public void reconcileOne(){requireProvider();Document job=store.claimReconcile(now());if(job==null)return;try{store.renew(job,now());Payment p=store.forWorker(job.getObjectId("_id"));Map<String,Object> existing=store.existingOrder(p);if(existing!=null){store.done(job,now());return;}
            // Expire/release before a possibly unavailable provider lookup. Paid evidence is retained.
            if(pending(p.intent())&&expired(p.intent(),now())){Payment expire=p;transaction(()->store.fail(expire.intent().getObjectId("_id"),new Actor(expire.intent().getObjectId("userId"),"user"),"PAYMENT_EXPIRED","checkout",now(),true,job));p=store.forWorker(job.getObjectId("_id"));}
            if(((Number)job.get("attempts")).intValue()>48){store.defer(job,now(),"RECOVERY_ATTEMPTS_EXHAUSTED");return;}
            if(!pending(p.intent())&&"PAID".equals(object(p.command().get("proof")).get("state"))){store.defer(job,now(),"PAID_AFTER_TERMINAL_OR_EXPIRY");return;}
            String create=p.command().getString("createState");if("READY".equals(create)&&!pending(p.intent())){store.done(job,now());return;}if("READY".equals(create)){p=dispatch(p,job);create=p.command().getString("createState");}
            if(List.of("DISPATCHING","UNKNOWN").contains(create)){if("DISPATCHING".equals(create)&&p.command().get("dispatchAt") instanceof Date sent&&sent.after(new Date(clock.millis()-120_000))){store.defer(job,now(),null);return;}
                Map<String,Object> recovered=object(p.command().get("createObservation"));if(recovered.isEmpty()){store.renew(job,now());recovered=provider.recoverCreate(p.intent());}
                if(recovered.isEmpty()){if(expired(p.intent(),now())){Payment terminal=p;transaction(()->store.fail(terminal.intent().getObjectId("_id"),new Actor(terminal.intent().getObjectId("userId"),"user"),"PAYMENT_EXPIRED","checkout",now(),true,job));store.defer(job,now(),"CREATE_OUTCOME_UNKNOWN");}else store.defer(job,now(),null);return;}
                Payment attachTo=p;Map<String,Object> evidence=recovered;p=transaction(()->store.attach(attachTo,evidence,now(),null,job));}
            store.renew(job,now());p=store.forWorker(job.getObjectId("_id"));EcommerceOnlineGateway.Proof proof=provider.status(p.intent(),null);
            if("REVIEW".equals(proof.state())){store.defer(job,now(),"PAYMENT_PROVIDER_REVIEW_REQUIRED");return;}if(!"UNAVAILABLE".equals(proof.state()))store.recordProof(p,proof,now(),job);
            if(proof.paid()&&(!pending(p.intent())||expired(p.intent(),now()))){if(pending(p.intent())&&expired(p.intent(),now())){Payment terminal=p;transaction(()->store.fail(terminal.intent().getObjectId("_id"),new Actor(terminal.intent().getObjectId("userId"),"user"),"PAYMENT_EXPIRED","checkout",now(),true,job));}store.defer(job,now(),"PAID_AFTER_TERMINAL_OR_EXPIRY");return;}
            if(proof.paid()){apply(p,proof,store.verifyIndexes(),job);return;}
            if(pending(p.intent())&&("FAILED".equals(proof.state())||expired(p.intent(),now()))){Payment terminal=p;transaction(()->store.fail(terminal.intent().getObjectId("_id"),new Actor(terminal.intent().getObjectId("userId"),"user"),"FAILED".equals(proof.state())?"FAILED":"PAYMENT_EXPIRED","checkout",now(),!"FAILED".equals(proof.state()),job));}
            store.defer(job,now(),null);
        }catch(Rejected rejection){String message=rejection.getMessage();if("PAYMENT_RECONCILIATION_CLAIM_LOST".equals(message))throw rejection;store.defer(job,now(),Set.of("PAYMENT_PENDING","PAYMENT_ALREADY_PROCESSING","PAYMENT_INIT_PENDING","CHECKOUT_COMMIT_OUTCOME_UNKNOWN").contains(message)?null:message);}
        catch(RuntimeException unavailable){store.defer(job,now(),null);}}
    private void expire(){for(ObjectId id:store.expiredDue(now())){
        try{Payment p=store.forWorker(id);transaction(()->store.fail(id,new Actor(p.intent().getObjectId("userId"),"user"),"PAYMENT_EXPIRED","checkout",now(),true,null));}
        catch(RuntimeException unavailable){
            // Cleanup of someone else's record cannot deny this buyer's checkout.
            // Retain the original state/proof for the bounded reconciler and review.
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Store expiry deferred; review command={}",id);
        }
    }}
    private static ObjectId intentId(Map<String,Object> input){ObjectId id=EcommerceValues.id(input.get("paymentIntentId"));if(id==null)throw new Rejected("PAYMENT_INTENT_NOT_FOUND");return id;}
    private static String reason(Document intent){return intent.get("failureReason") instanceof String reason&&!reason.isBlank()?reason:"PAYMENT_FAILED";}
    private static String bounded(Object value,int max){String text=value instanceof String||value instanceof Number||value instanceof Boolean?string(value):"";if(text.length()>max)throw new Rejected("PAYMENT_INPUT_TOO_LONG");return text;}
    private static Map<String,Object> result(Outcome out){if(out.error()!=null)throw new Rejected(out.error());return out.result();}
    private <T>T transaction(Supplier<T> work){for(int attempt=0;;attempt++){try{return work.get();}catch(RuntimeException error){boolean abort=false,unknown=false;for(Throwable c=error;c!=null;c=c.getCause())if(c instanceof MongoException m){unknown|=m.hasErrorLabel("UnknownTransactionCommitResult");abort|=m.hasErrorLabel("TransientTransactionError");}if(unknown)throw new Rejected("CHECKOUT_COMMIT_OUTCOME_UNKNOWN");if(!abort||attempt>=4)throw error;if(!retryPause.test(attempt))throw error;}}}
}
