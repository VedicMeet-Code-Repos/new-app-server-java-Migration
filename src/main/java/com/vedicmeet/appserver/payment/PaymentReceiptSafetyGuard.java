package com.vedicmeet.appserver.payment;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Delivery permission is independent from wallet permission. No implicit Node owner takeover. */
@Component
public class PaymentReceiptSafetyGuard {
    private final boolean worker,writes,review;
    private final String owner,generation;
    private final PaymentReceiptDelivery delivery;
    public PaymentReceiptSafetyGuard(PaymentReceiptDelivery delivery,
            @Value("${vedicmeet.payment.receipts.worker-enabled:false}") boolean worker,
            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writes,
            @Value("${vedicmeet.payment.receipts.review-approved:false}") boolean review,
            @Value("${vedicmeet.payment.receipts.owner:}") String owner,
            @Value("${vedicmeet.payment.receipts.counter-generation:}") String generation){
        this.delivery=delivery;this.worker=worker;this.writes=writes;this.review=review;this.owner=owner;this.generation=generation;
    }
    @PostConstruct public void verify(){
        boolean channel=delivery.enabled(PaymentReceiptPlan.Channel.EMAIL)||delivery.enabled(PaymentReceiptPlan.Channel.CLEVERTAP);
        if(!worker&&!channel)return;
        if(!worker||!channel||!writes||!review||!"java".equals(owner)||generation==null||!generation.matches("[A-Za-z0-9_-]{1,64}"))throw PaymentReceiptPayloads.failure("REVIEWED_OWNERSHIP_REQUIRED");
        for(var c:PaymentReceiptPlan.Channel.values())if(delivery.enabled(c)&&!delivery.ready(c))throw PaymentReceiptPayloads.failure("TRANSPORT_NOT_CONFIGURED");
    }
}
