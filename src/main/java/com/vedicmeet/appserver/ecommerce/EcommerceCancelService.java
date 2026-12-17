package com.vedicmeet.appserver.ecommerce;
import com.mongodb.MongoException;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;
import java.util.function.Supplier;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.*;

@Service
public class EcommerceCancelService {
    private final EcommerceCancelStore store;private final EcommerceShippingGateway shipping;private final EcommerceOrderModels models;private final EcommerceHistoryService owner;private final boolean enabled,approved;private final Clock clock;
    @Autowired public EcommerceCancelService(EcommerceCancelStore store,EcommerceShippingGateway shipping,EcommerceOrderModels models,EcommerceHistoryService owner,@Value("${vedicmeet.ecommerce.cancel-enabled:false}")boolean enabled,@Value("${vedicmeet.ecommerce.cancel-review-approved:false}")boolean approved){this(store,shipping,models,owner,enabled,approved,Clock.systemUTC());}
    public EcommerceCancelService(EcommerceCancelStore store,EcommerceShippingGateway shipping,EcommerceOrderModels models,EcommerceHistoryService owner,boolean enabled,boolean approved,Clock clock){this.store=store;this.shipping=shipping;this.models=models;this.owner=owner;this.enabled=enabled;this.approved=approved;this.clock=clock;}
    public void requireOwnership(){if(!enabled||!approved)throw new Rejected("Java store cancellation is disabled");owner.requireOwnership();}
    @PostConstruct public void validateActivation(){if(enabled){requireOwnership();store.verifyNamespaces();}}
    private Date now(){return new Date(clock.millis());}
    public Map<String,Object> cancel(Map<String,Object> input,Admin admin){requireOwnership();if(admin==null)throw new Rejected("ADMIN_NOT_FOUND");admin.validate();ObjectId id=id(first(input.get("id"),input.get("orderId")));if(id==null)throw new Rejected("ORDER_NOT_FOUND");String reason=reason(input.get("reason"));store.verifyNamespaces();var p=transaction(()->store.prepare(id,reason,admin,now()));if(p.command()==null||"COMPLETED".equals(p.command().get("phase")))return models.json(p.order(),now());return advance(p,null);}
    private Map<String,Object> advance(EcommerceCancelStore.Request p,Document job){String phase=p.command().getString("phase");ObjectId id=p.order().getObjectId("_id");if("REVIEW".equals(phase))throw new Rejected("CANCELLATION_REVIEW_REQUIRED");if("READY".equals(phase)){shipping.requireReady();String token=store.dispatch(p,now(),job);if(token==null)throw new Rejected("CANCELLATION_PENDING");try{var proof=shipping.cancel(p.order());store.observe(p,proof,now(),token,job);}catch(EcommerceShippingGateway.NotDispatched notSent){store.uncertain(id,token,now(),true);throw new Rejected("SHIPROCKET_UNAVAILABLE_BEFORE_DISPATCH");}catch(RuntimeException ambiguous){store.uncertain(id,token,now(),false);throw new Rejected("CANCELLATION_PENDING");}p=store.load(id);phase=p.command().getString("phase");}
        if("REVIEW".equals(phase))throw new Rejected("CANCELLATION_REVIEW_REQUIRED");if("DISPATCHING".equals(phase)&&p.command().get("dispatchAt") instanceof Date sent&&sent.after(new Date(clock.millis()-120_000)))throw new Rejected("CANCELLATION_PENDING");
        if(!Boolean.TRUE.equals(p.command().get("local"))&&(!"CONFIRMED".equals(phase)||!fresh(p.command()))){shipping.requireReady();if(job!=null)store.renew(job,now());var proof=shipping.inspect(p.order());store.observe(p,proof,now(),null,job);p=store.load(id);}
        var outcome=transaction(()->store.complete(id,now(),job));if(outcome.error()!=null)throw new Rejected(outcome.error());return models.json(outcome.order(),now());
    }
    private boolean fresh(Document command){Map<String,Object> proof=EcommerceCartEngine.object(command.get("confirmedProof"));return proof.get("observedAt") instanceof Date at&&!at.before(new Date(clock.millis()-300_000))&&!at.after(new Date(clock.millis()+10_000));}
    public void reconcileOne(){requireOwnership();Document job=store.claim(now());if(job==null)return;try{store.renew(job,now());if(((Number)job.get("attempts")).intValue()>48){store.defer(job,now(),"RECOVERY_ATTEMPTS_EXHAUSTED");return;}advance(store.load(job.getObjectId("_id")),job);}catch(Rejected error){if("CANCELLATION_LEASE_LOST".equals(error.getMessage()))throw error;store.defer(job,now(),Set.of("CANCELLATION_PENDING","SHIPROCKET_UNAVAILABLE_BEFORE_DISPATCH","CANCELLATION_COMMIT_OUTCOME_UNKNOWN").contains(error.getMessage())?null:error.getMessage());}catch(RuntimeException unavailable){store.defer(job,now(),null);}}
    private <T>T transaction(Supplier<T> operation){for(int attempt=0;;attempt++){try{return operation.get();}catch(RuntimeException error){boolean abort=false,unknown=false;for(Throwable c=error;c!=null;c=c.getCause())if(c instanceof MongoException m){abort|=m.hasErrorLabel("TransientTransactionError");unknown|=m.hasErrorLabel("UnknownTransactionCommitResult");}if(unknown)throw new Rejected("CANCELLATION_COMMIT_OUTCOME_UNKNOWN");if(!abort||attempt>=4)throw error;}}}
}
