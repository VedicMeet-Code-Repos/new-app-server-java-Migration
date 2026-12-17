package com.vedicmeet.appserver.ecommerce;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component @ConditionalOnProperty(name="vedicmeet.ecommerce.cancel-worker-enabled",havingValue="true")
public class EcommerceCancelWorker {
    private final EcommerceCancelService service;
    public EcommerceCancelWorker(EcommerceCancelService service){this.service=service;}
    @PostConstruct public void validateActivation(){service.requireOwnership();}
    @Scheduled(fixedDelayString="${vedicmeet.ecommerce.cancel-poll-ms:1000}") public void tick(){try{service.reconcileOne();}catch(RuntimeException unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Store cancellation deferred; review recovery backlog");}}
}
