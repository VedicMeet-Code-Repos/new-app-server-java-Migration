package com.vedicmeet.appserver.ecommerce;

import com.mongodb.*;
import jakarta.annotation.PostConstruct;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@Service
public class EcommerceWalletService {
    private final EcommerceWalletStore store;private final EcommerceCodStore checkout;private final EcommerceCodService admission;private final boolean enabled,approved;private final Clock clock;private final IntSupplier next;
    @Autowired public EcommerceWalletService(EcommerceWalletStore store,EcommerceCodStore checkout,EcommerceCodService admission,@Value("${vedicmeet.ecommerce.wallet-enabled:false}")boolean enabled,@Value("${vedicmeet.ecommerce.wallet-review-approved:false}")boolean approved){this(store,checkout,admission,enabled,approved,Clock.systemUTC(),()->ThreadLocalRandom.current().nextInt(1_000_000));}
    public EcommerceWalletService(EcommerceWalletStore store,EcommerceCodStore checkout,EcommerceCodService admission,boolean enabled,boolean approved,Clock clock,IntSupplier next){this.store=store;this.checkout=checkout;this.admission=admission;this.enabled=enabled;this.approved=approved;this.clock=clock;this.next=next;}
    public void requireOwnership(){if(!enabled||!approved)throw new Rejected("Java e-commerce wallet checkout is disabled");admission.requireOwnership();}
    @PostConstruct public void validateActivation(){if(enabled){requireOwnership();checkout.verifyUniqueOrderIndex();}}
    public Map<String,Object> pay(Map<String,Object> input,EcommerceCartEngine.Actor actor){requireOwnership();if(actor==null||actor.id()==null||!"user".equals(actor.role()))throw new Rejected("USER_NOT_FOUND");Set<String> indexes=checkout.verifyUniqueOrderIndex();Date now=new Date(clock.millis());
        for(int attempt=0;;attempt++){String no="VED-"+String.format(Locale.ROOT,"%06d",attempt==0?Math.floorMod(now.getTime(),1_000_000):Math.floorMod(next.getAsInt(),1_000_000));try{return store.commit(input,actor,now,no,new ObjectId(),new ObjectId());}catch(RuntimeException error){boolean abort=false,collision=false,otherDuplicate=false,unknown=false;for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof MongoException m){unknown|=m.hasErrorLabel("UnknownTransactionCommitResult");abort|=m.hasErrorLabel("TransientTransactionError");if(m.getCode()==11000){boolean same=m instanceof MongoWriteException w&&EcommerceCodService.orderNumberCollision(w,indexes);collision|=same;otherDuplicate|=!same;}}
            if(unknown)throw new Rejected("CHECKOUT_COMMIT_OUTCOME_UNKNOWN");if(attempt>=4||otherDuplicate||!abort&&!collision)throw error;}}
    }
}
