package com.vedicmeet.appserver.ecommerce;

import com.mongodb.*;
import jakarta.annotation.PostConstruct;
import org.bson.BsonDocument;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import java.util.function.IntPredicate;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@Service
public class EcommerceCodService {
    private final EcommerceCodStore store;private final EcommerceCartService carts;private final boolean enabled,writes,approved;private final String owner;private final Clock clock;private final IntSupplier next;private final IntPredicate retryPause;
    @Autowired public EcommerceCodService(EcommerceCodStore store,EcommerceCartService carts,@Value("${vedicmeet.ecommerce.checkout-enabled:false}")boolean enabled,@Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,@Value("${vedicmeet.ecommerce.checkout-review-approved:false}")boolean approved,@Value("${vedicmeet.ownership.ecommerce-checkout:}")String owner){this(store,carts,enabled,writes,approved,owner,Clock.systemUTC(),()->ThreadLocalRandom.current().nextInt(1_000_000));}
    public EcommerceCodService(EcommerceCodStore store,EcommerceCartService carts,boolean enabled,boolean writes,boolean approved,String owner,Clock clock,IntSupplier next){this(store,carts,enabled,writes,approved,owner,clock,next,EcommerceCodService::pauseAfterAbort);}
    EcommerceCodService(EcommerceCodStore store,EcommerceCartService carts,boolean enabled,boolean writes,boolean approved,String owner,Clock clock,IntSupplier next,IntPredicate retryPause){this.store=store;this.carts=carts;this.enabled=enabled;this.writes=writes;this.approved=approved;this.owner=owner;this.clock=clock;this.next=next;this.retryPause=retryPause;}
    @PostConstruct public void validateActivation(){if(enabled){requireOwnership();store.verifyUniqueOrderIndex();}}
    public void requireOwnership(){if(!enabled||!writes||!approved||!"java".equals(owner))throw new Rejected("Java e-commerce checkout is disabled");carts.requireOwnership();}
    public Map<String,Object> create(Map<String,Object> input,EcommerceCartEngine.Actor actor){requireOwnership();if(!"COD".equals(input.get("paymentMethod")))throw new Rejected("ONLINE_PAYMENT_REQUIRED");if(actor==null||actor.id()==null)throw new Rejected("USER_NOT_FOUND");Set<String> indexes=store.verifyUniqueOrderIndex();Date now=new Date(clock.millis());for(int attempt=0;;attempt++){String no="VED-"+String.format(Locale.ROOT,"%06d",attempt==0?Math.floorMod(now.getTime(),1_000_000):Math.floorMod(next.getAsInt(),1_000_000));try{return store.commit(input,actor,now,no,new ObjectId());}catch(RuntimeException error){boolean transientAbort=false,orderCollision=false,otherDuplicate=false,unknown=false;for(Throwable c=error; c!=null;c=c.getCause())if(c instanceof MongoException mongo){unknown|=mongo.hasErrorLabel("UnknownTransactionCommitResult");transientAbort|=mongo.hasErrorLabel("TransientTransactionError");if(mongo.getCode()==11000){boolean orderKey=mongo instanceof MongoWriteException write&&orderNumberCollision(write,indexes);orderCollision|=orderKey;otherDuplicate|=!orderKey;}}
            if(unknown)throw new Rejected("CHECKOUT_COMMIT_OUTCOME_UNKNOWN");if(attempt>=4||otherDuplicate||!transientAbort&&!orderCollision)throw error;
            // commit() has already left its transactional proxy and rolled back. Yield to the
            // winning writer instead of consuming every retry against the same active fence.
            if(transientAbort&&!retryPause.test(attempt))throw error;}}
    }
    static boolean pauseAfterAbort(int attempt){
        if(Thread.currentThread().isInterrupted())return false;
        long base=75L<<Math.min(attempt,3);
        try{Thread.sleep(ThreadLocalRandom.current().nextLong(base,base*2+1));return true;}
        catch(InterruptedException stopped){Thread.currentThread().interrupt();return false;}
    }
    /** Driver5.0.1 keeps errInfo,not necessarily top-level keyPattern. Match a verified physical index name only. */
    static boolean orderNumberCollision(MongoWriteException error,Set<String> names){BsonDocument details=error.getError().getDetails();if(details!=null&&details.containsKey("keyPattern")){var value=details.get("keyPattern");if(!value.isDocument())return false;var key=value.asDocument();return key.size()==1&&key.containsKey("orderNo")&&key.get("orderNo").isNumber()&&key.getNumber("orderNo").intValue()==1;}String message=error.getError().getMessage();return message!=null&&names!=null&&names.stream().anyMatch(name->message.contains(" index: "+name+" dup key:"));}
}
