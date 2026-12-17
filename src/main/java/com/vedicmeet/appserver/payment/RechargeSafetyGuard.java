package com.vedicmeet.appserver.payment;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** A feature switch is not permission to touch Node-owned clocks. */
@Component
public class RechargeSafetyGuard {
    private final boolean enabled,writes,calls;
    private final String owner;
    public RechargeSafetyGuard(@Value("${vedicmeet.payment.recharge-extension.enabled:false}") boolean enabled,
            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writes,
            @Value("${vedicmeet.call.execution-enabled:false}") boolean calls,
            @Value("${vedicmeet.ownership.call:}") String owner){this.enabled=enabled;this.writes=writes;this.calls=calls;this.owner=owner;}
    @PostConstruct public void verify(){if(enabled&&(!writes||!calls||!"java".equals(owner)))throw RechargeClockPlan.review("JAVA_OWNERSHIP_REQUIRED");}
}
