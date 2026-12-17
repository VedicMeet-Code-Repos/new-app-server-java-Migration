package com.vedicmeet.appserver.payment;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** A declaration/review gate does not stop Node or prove a provider credential works. */
@Component
public class PaymentReconciliationSafetyGuard {
    private final PhonePeGatewayClient phone;
    private final PaytmGatewayClient paytm;
    private final boolean enabled,cron,writes,review;
    private final String cronOwner,owner;
    public PaymentReconciliationSafetyGuard(PhonePeGatewayClient phone,PaytmGatewayClient paytm,
            @Value("${vedicmeet.cron.payment-reconcile-enabled:false}") boolean enabled,
            @Value("${vedicmeet.cron.enabled:false}") boolean cron,
            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writes,
            @Value("${vedicmeet.payment.reconciliation.review-approved:false}") boolean review,
            @Value("${vedicmeet.ownership.cron:}") String cronOwner,
            @Value("${vedicmeet.payment.reconciliation.owner:}") String owner){
        this.phone=phone;this.paytm=paytm;this.enabled=enabled;this.cron=cron;this.writes=writes;this.review=review;this.cronOwner=cronOwner;this.owner=owner;
    }
    @PostConstruct public void verify(){
        if(!enabled)return;
        if(!cron||!writes||!review||!"java".equals(cronOwner)||!"java".equals(owner))throw new IllegalStateException("PAYMENT_RECONCILIATION_REVIEWED_OWNERSHIP_REQUIRED");
        if(!phone.isStatusReady()||!paytm.isStatusReady())throw new IllegalStateException("PAYMENT_RECONCILIATION_STATUS_NOT_CONFIGURED");
    }
}
