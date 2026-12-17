package com.vedicmeet.appserver.ecommerce;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
/** Explicit store recovery; never silently delegates to recharge webhook/credit logic. */
@Component @ConditionalOnProperty(name="vedicmeet.ecommerce.online-worker-enabled",havingValue="true")
public class EcommerceOnlineWorker {
    private final EcommerceOnlineService service;
    public EcommerceOnlineWorker(EcommerceOnlineService service){this.service=service;}
    @PostConstruct public void validateActivation(){service.requireProvider();}
    @Scheduled(fixedDelayString="${vedicmeet.ecommerce.online-poll-ms:1000}") public void tick(){try{service.reconcileOne();}catch(RuntimeException unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Store payment reconciliation deferred; review backlog and worker health");}}
}
