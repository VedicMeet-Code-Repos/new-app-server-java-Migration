package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Dedicated durable handoff: never claim this is atomic across Mongo and Redis. */
@Component
@EnableScheduling
@ConditionalOnExpression("'${vedicmeet.payment.recharge-extension.enabled:false}' == 'true' and "
        + "'${vedicmeet.migration.writes-enabled:false}' == 'true' and '${vedicmeet.call.execution-enabled:false}' == 'true'")
public class RechargeExtensionWorker {
    private final RechargeExtensionStore store;
    private final RechargeClockRepository clocks;
    public RechargeExtensionWorker(RechargeExtensionStore store,RechargeClockRepository clocks){this.store=store;this.clocks=clocks;}
    @Scheduled(fixedDelayString="${vedicmeet.payment.recharge-extension.poll-ms:500}")
    public void poll() {
        for(int i=0;i<20;i++) {
            Document lease=store.claim();if(lease==null)return;
            process(lease);
        }
    }
    public void process(Document lease) {
        try {
            RechargeClockPlan plan=store.prepare(lease);if(plan==null)return;
            switch(clocks.apply(plan)) {
                case APPLIED,REUSED -> store.applied(lease,plan,false);
                case EXPIRED -> store.applied(lease,plan,true);
                case SUPERSEDED -> store.superseded(lease);
                case AHEAD -> store.retry(lease,false);
                case CONFLICT -> store.retry(lease,true);
            }
        } catch(RuntimeException error) {
            boolean review=!(error instanceof RechargeExtensionStore.RetryLater)&&error.getMessage()!=null
                    &&error.getMessage().startsWith("RECHARGE_");
            store.retry(lease,review); // bounded codes only; never persist provider/token/driver exception text
        }
    }
}
