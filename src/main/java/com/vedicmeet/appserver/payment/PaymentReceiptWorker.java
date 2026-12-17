package com.vedicmeet.appserver.payment;

import org.bson.Document;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.DependsOn;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.util.concurrent.*;
import static com.vedicmeet.appserver.payment.PaymentReceiptPlan.Channel;

@Component
@DependsOn("paymentReceiptSafetyGuard")
@ConditionalOnProperty(prefix="vedicmeet.payment.receipts",name="worker-enabled",havingValue="true")
public class PaymentReceiptWorker {
    private final PaymentReceiptStore store;
    private final PaymentReceiptDelivery delivery;
    private final long pollMillis;
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> task;
    @Autowired public PaymentReceiptWorker(PaymentReceiptStore store,PaymentReceiptDelivery delivery,
            @Value("${vedicmeet.payment.receipts.poll-ms:1000}") long pollMillis){this(store,delivery,pollMillis,null);}
    public PaymentReceiptWorker(PaymentReceiptStore store,PaymentReceiptDelivery delivery){this(store,delivery,1000,null);}
    PaymentReceiptWorker(PaymentReceiptStore store,PaymentReceiptDelivery delivery,long pollMillis,ScheduledExecutorService scheduler){this.store=store;this.delivery=delivery;this.pollMillis=pollMillis;this.scheduler=scheduler;}
    /** Not Spring's shared scheduler: slow SMTP/analytics must not occupy call timer callbacks. */
    @PostConstruct synchronized void start(){
        if(task!=null)return;
        if(pollMillis<100||pollMillis>60_000)throw PaymentReceiptPayloads.failure("POLL_INTERVAL_INVALID");
        if(scheduler==null)scheduler=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"vm-payment-receipts");t.setDaemon(true);return t;});
        task=scheduler.scheduleWithFixedDelay(this::pollSafely,pollMillis,pollMillis,TimeUnit.MILLISECONDS);
    }
    private void pollSafely(){try{poll();}catch(RuntimeException unavailable){org.slf4j.LoggerFactory.getLogger(PaymentReceiptWorker.class).warn("Payment receipt poll needs recovery; private job state retained");}}
    @PreDestroy synchronized void close(){
        if(task!=null)task.cancel(false);
        if(scheduler!=null){scheduler.shutdown();try{if(!scheduler.awaitTermination(20,TimeUnit.SECONDS))scheduler.shutdownNow();}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();scheduler.shutdownNow();}}
    }
    public void poll(){
        try { pollReadyChannels(); }
        catch(RuntimeException unavailable){throw PaymentReceiptPayloads.failure("WORKER_STORAGE_UNAVAILABLE");}
    }
    private void pollReadyChannels(){
        for(Channel channel:Channel.values())if(delivery.ready(channel)){
            store.recoverAmbiguous(channel);
            for(int i=0;i<20;i++){Document lease=store.claim(channel);if(lease==null)break;process(lease);}
        }
    }
    public void process(Document lease){
        boolean dispatchReserved=false;
        try{
            PaymentReceiptPlan plan=store.prepare(lease);if(plan==null)throw new PaymentReceiptStore.Review("PLAN_MISSING");
            var ready=delivery.prepare(plan);if(ready==null)throw new PaymentReceiptStore.Review("TRANSPORT_PLAN_MISSING");
            store.begin(lease,plan);dispatchReserved=true;
            delivery.send(ready);store.accepted(lease,plan);
        }catch(RuntimeException failure){
            // A commit-response loss at begin may also mean SENDING won. This update is fenced
            // to RUNNING; recoverAmbiguous will review an actual committed SENDING reservation.
            try{
                if(dispatchReserved)store.ambiguous(lease);
                else store.failedBeforeDispatch(lease,failure instanceof PaymentReceiptStore.Review);
            }catch(RuntimeException unavailable){throw PaymentReceiptPayloads.failure("CHECKPOINT_UNAVAILABLE");}
        }
    }
}
