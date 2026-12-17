package com.vedicmeet.appserver.session;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Config is a local admission control,not proof that all Node/Java writers were drained. */
@Component
public class SessionBookingSafetyGuard {
    private final MongoSessionBookingStore store;private final boolean enabled,approved,writes,deliveryEnabled;private final String owner;
    public SessionBookingSafetyGuard(MongoSessionBookingStore store,@Value("${vedicmeet.session.booking-enabled:false}")boolean enabled,
            @Value("${vedicmeet.session.booking-review-approved:false}")boolean approved,@Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,
            @Value("${vedicmeet.ownership.call:}")String owner,@Value("${vedicmeet.session.chat-form-delivery-enabled:false}")boolean deliveryEnabled){this.store=store;this.enabled=enabled;this.approved=approved;this.writes=writes;this.owner=owner;this.deliveryEnabled=deliveryEnabled;}
    public void requireEnabled(){if(!enabled||!approved||!writes||!deliveryEnabled||!"java".equals(owner))throw new IllegalStateException("Java booking ownership/review is not ready");}
    @PostConstruct public void activation(){if(enabled){requireEnabled();store.verifySafety();}}
}
