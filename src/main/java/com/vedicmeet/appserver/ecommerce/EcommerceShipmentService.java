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
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;

@Service
public class EcommerceShipmentService {
    private final EcommerceShipmentStore store;private final EcommerceShipmentGateway gateway;
    private final EcommerceOrderModels models;private final EcommerceHistoryService orderOwner;
    private final boolean enabled,approved,writes;private final String owner;private final RefundMode refundMode;private final Clock clock;private final EcommerceShipmentControl control;
    @Autowired public EcommerceShipmentService(EcommerceShipmentStore store,EcommerceShipmentGateway gateway,EcommerceOrderModels models,EcommerceHistoryService orderOwner,
            @Value("${vedicmeet.ecommerce.shipping-enabled:false}")boolean enabled,
            @Value("${vedicmeet.ecommerce.shipping-review-approved:false}")boolean approved,
            @Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,
            @Value("${vedicmeet.ownership.ecommerce-shipping:}")String owner,
            @Value("${vedicmeet.ecommerce.shipping-refund-mode:}")String mode,EcommerceShipmentControl control){this(store,gateway,models,orderOwner,enabled,approved,writes,owner,mode,Clock.systemUTC(),control);}
    public EcommerceShipmentService(EcommerceShipmentStore store,EcommerceShipmentGateway gateway,EcommerceOrderModels models,EcommerceHistoryService orderOwner,boolean enabled,boolean approved,boolean writes,String owner,String mode,Clock clock){this(store,gateway,models,orderOwner,enabled,approved,writes,owner,mode,clock,new EcommerceShipmentControl(true,true));}
    public EcommerceShipmentService(EcommerceShipmentStore store,EcommerceShipmentGateway gateway,EcommerceOrderModels models,EcommerceHistoryService orderOwner,boolean enabled,boolean approved,boolean writes,String owner,String mode,Clock clock,EcommerceShipmentControl control){this.store=store;this.gateway=gateway;this.models=models;this.orderOwner=orderOwner;this.enabled=enabled;this.approved=approved;this.writes=writes;this.owner=owner;this.clock=clock;this.control=control;RefundMode parsed=null;try{parsed=RefundMode.valueOf(mode);}catch(RuntimeException unreviewed){}this.refundMode=parsed;}
    public void requireOwnership(){if(!enabled||!approved||!writes||!"java".equals(owner))throw new Rejected("Java store shipping is disabled");if(refundMode==null)throw new Rejected("SHIPMENT_REFUND_POLICY_REVIEW_REQUIRED");orderOwner.requireOwnership();}
    @PostConstruct public void activation(){if(enabled){requireOwnership();gateway.requireReady();store.verifyNamespaces();store.verifyIndexes();}}
    private Date now(){return new Date(clock.millis());}
    public Map<String,Object> execute(Operation operation,Map<String,Object> body,String requestKey,EcommerceCancelPlan.Admin actor){
        requireOwnership();control.requireAdmission();if(actor==null)throw new Rejected("ADMIN_NOT_FOUND");actor.validate();if(body==null)body=Map.of();
        ObjectId id=id(first(body.get("id"),body.get("orderId")));if(id==null)throw new Rejected("ORDER_NOT_FOUND");
        Document input=input(operation,body);String commandId=commandId(id,requestKey);store.verifyNamespaces();
        var prepared=transaction(()->store.prepare(id,commandId,input,actor,now()));
        if(prepared.command()==null)return render(prepared.order(),operation);
        return render(advance(prepared,null),operation);
    }
    private Document advance(EcommerceShipmentStore.Work work,Document job){
        String id=work.command().getString("_id"),phase=work.command().getString("phase");
        if("COMPLETED".equals(phase))return work.order();if("REVIEW".equals(phase))throw new Rejected("SHIPMENT_REVIEW_REQUIRED");
        if("READY".equals(phase)){
            control.requireDispatch();
            gateway.requireReady();Document recipient=Operation.CREATE.name().equals(work.command().get("operation"))?store.user(work.order()):new Document();
            String token=transaction(()->store.dispatch(id,now(),job));if(token==null)throw new Rejected("SHIPMENT_PENDING");
            Document ack;
            try {ack=gateway.dispatch(work.command(),work.order(),recipient);}
            catch(EcommerceShipmentGateway.NotDispatched notSent){store.uncertain(id,token,now(),true);throw new Rejected("SHIPROCKET_UNAVAILABLE_BEFORE_DISPATCH");}
            catch(RuntimeException ambiguous){store.uncertain(id,token,now(),false);throw new Rejected("SHIPMENT_PENDING");}
            transaction(()->{store.acknowledge(id,token,ack,now(),job);return null;});work=store.load(id);phase=work.command().getString("phase");
        }
        if("DISPATCHING".equals(phase)&&work.command().get("dispatchAt") instanceof Date sent&&sent.after(new Date(clock.millis()-120000)))throw new Rejected("SHIPMENT_PENDING");
        if(!"VERIFIED".equals(phase)||!fresh(work.command())){
            gateway.requireReady();if(job!=null)store.renew(job,now());var proof=gateway.inspect(work.command(),work.order());
            transaction(()->{store.observe(id,proof,now(),job);return null;});
        }
        return transaction(()->store.complete(id,refundMode,now(),job));
    }
    private boolean fresh(Document command){Object at=EcommerceOrderModels.object(command.get("proof")).get("observedAt");return at instanceof Date d&&!d.before(new Date(clock.millis()-300000))&&!d.after(new Date(clock.millis()+10000));}
    Map<String,Object> render(Document order,Operation operation){Map<String,Object> result=models.json(order,now());if(operation==Operation.CREATE){Document user=store.user(order);result.put("userId",user.isEmpty()?null:EcommerceAdminModels.publicValue(user));}return result;}
    public void reconcileOne(){
        requireOwnership();Document job=store.claim(now(),control.dispatchAllowed());if(job==null)return;
        try{store.renew(job,now());if(((Number)job.get("attempts")).intValue()>48){store.defer(job,now(),"RECOVERY_ATTEMPTS_EXHAUSTED");return;}advance(store.load(job.getString("_id")),job);}
        catch(Rejected failed){if("SHIPMENT_LEASE_LOST".equals(failed.getMessage()))throw failed;store.defer(job,now(),Set.of("SHIPMENT_PENDING","SHIPROCKET_UNAVAILABLE_BEFORE_DISPATCH","SHIPMENT_COMMIT_OUTCOME_UNKNOWN").contains(failed.getMessage())?null:failed.getMessage());}
        catch(RuntimeException unavailable){store.defer(job,now(),null);}
    }
    private <T>T transaction(Supplier<T> work){for(int attempt=0;;attempt++){try{return work.get();}catch(RuntimeException error){boolean aborted=false,unknown=false;for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof MongoException m){aborted|=m.hasErrorLabel("TransientTransactionError");unknown|=m.hasErrorLabel("UnknownTransactionCommitResult");}if(unknown)throw new Rejected("SHIPMENT_COMMIT_OUTCOME_UNKNOWN");if(!aborted||attempt>=4)throw error;}}}
}
