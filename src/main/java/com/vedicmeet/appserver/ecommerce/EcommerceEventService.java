package com.vedicmeet.appserver.ecommerce;

import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@Service
public class EcommerceEventService {
    private final EcommerceEventStore store;
    private final EcommerceAdminModels models;
    private final boolean enabled, approved;
    private final String owner;
    private final Clock clock;
    @Autowired public EcommerceEventService(EcommerceEventStore store, EcommerceAdminModels models,
            @Value("${vedicmeet.ecommerce.events-enabled:false}") boolean enabled,
            @Value("${vedicmeet.ecommerce.events-review-approved:false}") boolean approved,
            @Value("${vedicmeet.ownership.ecommerce-events:}") String owner) {
        this(store,models,enabled,approved,owner,Clock.systemUTC());
    }
    public EcommerceEventService(EcommerceEventStore store, EcommerceAdminModels models,
                                boolean enabled, boolean approved, String owner, Clock clock) {
        this.store=store; this.models=models; this.enabled=enabled; this.approved=approved; this.owner=owner; this.clock=clock;
    }
    public void requireOwnership() {
        if (!enabled || !approved || !"java".equals(owner)) throw new Rejected("Java store event submission is disabled");
    }
    @PostConstruct public void activation() {
        if (enabled) { requireOwnership(); store.verifyNamespace(); store.verifyIndexes(); }
    }
    public Map<String,Object> track(Map<String,Object> input, ObjectId actor, String device, String platform) {
        requireOwnership();
        Date now = new Date(clock.millis());
        Document row = models.create("event",EcommerceEventPlan.payload(input,actor,device,platform),new ObjectId(),now);
        EcommerceEventPlan.minimize(row);
        store.verifyNamespace();
        // Do not replay an ambiguous insert acknowledgement. Separate HTTP events remain separate events.
        store.insert(row);
        return EcommerceOrderModels.object(EcommerceAdminModels.publicValue(row));
    }
}
