package com.vedicmeet.appserver.ecommerce;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component @ConditionalOnProperty(name="vedicmeet.ecommerce.shipping-webhook-worker-enabled",havingValue="true")
public class EcommerceShippingNoticeWorker {
    private final EcommerceShippingNoticeService service;
    public EcommerceShippingNoticeWorker(EcommerceShippingNoticeService service){this.service=service;}
    @PostConstruct public void activation(){service.requireOwnership();}
    @Scheduled(fixedDelayString="${vedicmeet.ecommerce.shipping-webhook-poll-ms:1000}")public void tick(){try{service.reconcileOne();}catch(RuntimeException unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Shipping callback recovery deferred; review private inbox");}}
}
