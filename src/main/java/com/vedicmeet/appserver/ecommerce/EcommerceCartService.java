package com.vedicmeet.appserver.ecommerce;

import com.mongodb.MongoException;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@Service
public class EcommerceCartService {
    private final EcommerceCartStore store;private final boolean enabled,writes,approved;private final String owner;
    public EcommerceCartService(EcommerceCartStore store,@Value("${vedicmeet.ecommerce.cart-enabled:false}")boolean enabled,@Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,@Value("${vedicmeet.ecommerce.cart-review-approved:false}")boolean approved,@Value("${vedicmeet.ownership.ecommerce-cart:}")String owner){this.store=store;this.enabled=enabled;this.writes=writes;this.approved=approved;this.owner=owner;}
    @PostConstruct public void validateActivation(){if(enabled&&!ready())throw new IllegalStateException("ECOMMERCE_CART_OWNERSHIP_REVIEW_REQUIRED");}
    public void requireOwnership(){if(!ready())throw new Rejected("Java e-commerce cart is disabled");}
    public Map<String,Object> execute(String operation,Map<String,Object> input,EcommerceCartEngine.Actor actor){requireOwnership();Date now=new Date();for(int attempt=0;;attempt++){try{return store.execute(operation,input,actor,now);}catch(RuntimeException error){boolean transientAbort=false;for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof MongoException mongo){if(mongo.hasErrorLabel("UnknownTransactionCommitResult"))throw new Rejected("CART_COMMIT_OUTCOME_UNKNOWN");transientAbort|=mongo.hasErrorLabel("TransientTransactionError");}if(!transientAbort||attempt>=2)throw error;}}}
    private boolean ready(){return enabled&&writes&&approved&&"java".equals(owner);}
}
