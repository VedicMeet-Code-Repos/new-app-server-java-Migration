package com.vedicmeet.appserver.ecommerce;

import com.mongodb.MongoException;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;
import java.util.function.Supplier;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@Service
public class EcommerceShippingNoticeService {
    public static final class Unavailable extends RuntimeException {}
    private final EcommerceShippingNoticeStore store;private final EcommerceShipmentGateway provider;private final EcommerceHistoryService orderOwner;private final EcommerceOrderModels models;
    private final boolean enabled,approved,writes;private final String owner,shippingOwner,token,keyId;private final Clock clock;
    @Autowired public EcommerceShippingNoticeService(EcommerceShippingNoticeStore store,EcommerceShipmentGateway provider,EcommerceHistoryService orderOwner,EcommerceOrderModels models,
            @Value("${vedicmeet.ecommerce.shipping-webhook-enabled:false}")boolean enabled,@Value("${vedicmeet.ecommerce.shipping-webhook-review-approved:false}")boolean approved,
            @Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,@Value("${vedicmeet.ownership.ecommerce-shipping-webhook:}")String owner,
            @Value("${vedicmeet.ownership.ecommerce-shipping:}")String shippingOwner,@Value("${vedicmeet.ecommerce.shiprocket-webhook-token:}")String token,@Value("${vedicmeet.ecommerce.shiprocket-webhook-key-id:}")String keyId){this(store,provider,orderOwner,models,enabled,approved,writes,owner,shippingOwner,token,keyId,Clock.systemUTC());}
    public EcommerceShippingNoticeService(EcommerceShippingNoticeStore store,EcommerceShipmentGateway provider,EcommerceHistoryService orderOwner,EcommerceOrderModels models,boolean enabled,boolean approved,boolean writes,String owner,String shippingOwner,String token,String keyId,Clock clock){this.store=store;this.provider=provider;this.orderOwner=orderOwner;this.models=models;this.enabled=enabled;this.approved=approved;this.writes=writes;this.owner=owner;this.shippingOwner=shippingOwner;this.token=token;this.keyId=keyId;this.clock=clock;}
    public void requireOwnership(){if(!enabled||!approved||!writes||!"java".equals(owner)||!"java".equals(shippingOwner))throw new Unavailable();try{EcommerceShippingNoticePlan.configuration(token,keyId);orderOwner.requireOwnership();}catch(RuntimeException unreviewed){throw new Unavailable();}}
    @PostConstruct public void activation(){if(enabled){requireOwnership();provider.requireReady();store.verify();}}
    private Date now(){return new Date(clock.millis());}
    public Map<String,Object> receive(Map<String,Object> raw,Map<String,List<String>> credentials){
        try{requireOwnership();}catch(RuntimeException disabled){throw new Unavailable();}
        String kind=EcommerceShippingNoticePlan.authenticate(token,keyId,credentials);Document body=EcommerceShippingNoticePlan.clean(raw),ids=EcommerceShippingNoticePlan.identities(body),receipt;
        try{store.verify();receipt=store.accept(body,ids,kind,keyId,now());}catch(RuntimeException notDurable){throw new Unavailable();}
        if("COMPLETED".equals(receipt.get("phase")))return render(store.result(receipt));
        Document job;try{job=store.claim(receipt.getString("_id"),now());}catch(RuntimeException unavailable){throw new Unavailable();}
        if(job==null)return Map.of("success",false,"message","REVIEW".equals(receipt.get("phase"))?"SHIPPING_WEBHOOK_REVIEW_REQUIRED":"SHIPPING_WEBHOOK_PENDING");
        return advance(job);
    }
    private Map<String,Object> advance(Document job){
        try{
            if(((Number)job.get("attempts")).intValue()>48){store.defer(job,now(),"RECOVERY_ATTEMPTS_EXHAUSTED");return Map.of("success",false,"message","SHIPPING_WEBHOOK_REVIEW_REQUIRED");}
            var work=transaction(()->store.reserve(job,now()));provider.requireReady();
            var proof=provider.inspect(new Document("operation","SYNC").append("notice",true).append("force",false),work.providerOrder());
            if(proof==null||!"VERIFIED".equals(proof.state())){
                store.defer(job,now(),proof!=null&&"REVIEW".equals(proof.state())?"PROVIDER_PROOF_REQUIRES_REVIEW":null);return Map.of("success",false,"message",proof!=null&&"REVIEW".equals(proof.state())?"SHIPPING_WEBHOOK_REVIEW_REQUIRED":"SHIPPING_WEBHOOK_PENDING");
            }
            Document result=transaction(()->store.complete(job,proof,now()));return render(result);
        }catch(Rejected failed){
            if("SHIPPING_WEBHOOK_LEASE_LOST".equals(failed.getMessage())||"SHIPPING_WEBHOOK_COMMIT_OUTCOME_UNKNOWN".equals(failed.getMessage()))throw new Unavailable();
            String review=Set.of("SHIPPING_WEBHOOK_ORDER_PENDING","ECOMMERCE_ORDER_CHANGED_RETRY").contains(failed.getMessage())?null:failed.getMessage();
            try{store.defer(job,now(),review);}catch(RuntimeException unavailable){throw new Unavailable();}return Map.of("success",false,"message",review==null?"SHIPPING_WEBHOOK_PENDING":"SHIPPING_WEBHOOK_REVIEW_REQUIRED");
        }catch(RuntimeException unavailable){try{store.defer(job,now(),null);}catch(RuntimeException ignored){}throw new Unavailable();}
    }
    private Map<String,Object> render(Document order){return Map.of("success",true,"result",models.json(order,now()));}
    public void reconcileOne(){requireOwnership();Document job=store.claim(null,now());if(job!=null)advance(job);}
    private <T>T transaction(Supplier<T> work){for(int attempt=0;;attempt++)try{return work.get();}catch(RuntimeException error){boolean aborted=false,unknown=false;for(Throwable c=error;c!=null;c=c.getCause())if(c instanceof MongoException m){aborted|=m.hasErrorLabel("TransientTransactionError");unknown|=m.hasErrorLabel("UnknownTransactionCommitResult");}if(unknown)throw new Rejected("SHIPPING_WEBHOOK_COMMIT_OUTCOME_UNKNOWN");if(!aborted||attempt>=4)throw error;}}
}
