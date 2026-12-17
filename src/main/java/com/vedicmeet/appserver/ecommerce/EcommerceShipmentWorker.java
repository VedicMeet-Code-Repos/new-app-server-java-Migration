package com.vedicmeet.appserver.ecommerce;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component @ConditionalOnProperty(name="vedicmeet.ecommerce.shipping-worker-enabled",havingValue="true")
public class EcommerceShipmentWorker {
    private final EcommerceShipmentService service;
    public EcommerceShipmentWorker(EcommerceShipmentService service){this.service=service;}
    @PostConstruct public void activation(){service.requireOwnership();}
    @Scheduled(fixedDelayString="${vedicmeet.ecommerce.shipping-poll-ms:1000}")public void tick(){try{service.reconcileOne();}catch(RuntimeException unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Shipment recovery deferred; review private backlog");}}
}
