package com.vedicmeet.appserver.payment;

import com.vedicmeet.appserver.cron.RedisLock;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.DependsOn;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;
import java.time.ZoneId;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Dedicated sweep and heartbeat resources. Never submit payment HTTP to shared call-timer scheduling. */
@Component
@DependsOn({"ownershipGuard","paymentReconciliationSafetyGuard"})
@ConditionalOnProperty(prefix="vedicmeet.cron",name="payment-reconcile-enabled",havingValue="true")
public class PaymentReconciliationWorker {
    private final PaymentReconciliationService service;
    private final RedisLock redis;
    private final PaymentReconciliationSafetyGuard guard;
    private final String cron;
    private final long ttl;
    private final AtomicBoolean stopping=new AtomicBoolean(),running=new AtomicBoolean();
    private ThreadPoolTaskScheduler scheduler;
    private ScheduledExecutorService heartbeat;
    private ScheduledFuture<?> tick;
    @Autowired public PaymentReconciliationWorker(PaymentReconciliationService service,RedisLock redis,PaymentReconciliationSafetyGuard guard,
            @Value("${vedicmeet.cron.payment-reconcile:0 */5 * * * *}") String cron,
            @Value("${vedicmeet.payment.reconciliation.lease-seconds:3600}") long ttl){this(service,redis,guard,cron,ttl,null,null);}
    PaymentReconciliationWorker(PaymentReconciliationService service,RedisLock redis,PaymentReconciliationSafetyGuard guard,String cron,long ttl,ThreadPoolTaskScheduler scheduler,ScheduledExecutorService heartbeat){
        this.service=service;this.redis=redis;this.guard=guard;this.cron=cron;this.ttl=ttl;this.scheduler=scheduler;this.heartbeat=heartbeat;
    }
    @PostConstruct synchronized void start(){
        if(tick!=null)return;guard.verify();PaymentReconciliationLease.validateTtl(ttl);
        if(stopping.get())throw new IllegalStateException("PAYMENT_RECONCILIATION_WORKER_CLOSED");
        CronTrigger trigger=new CronTrigger(cron,ZoneId.of("Asia/Kolkata"));
        try{
            if(scheduler==null){scheduler=new ThreadPoolTaskScheduler();scheduler.setPoolSize(1);scheduler.setThreadNamePrefix("vm-payment-reconciliation-");scheduler.setDaemon(true);
                scheduler.setRemoveOnCancelPolicy(true);scheduler.setWaitForTasksToCompleteOnShutdown(true);scheduler.setAwaitTerminationSeconds(20);scheduler.initialize();}
            if(heartbeat==null)heartbeat=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"vm-payment-reconciliation-lease");t.setDaemon(true);return t;});
            tick=scheduler.schedule(this::runSafely,trigger);if(tick==null)throw new IllegalStateException("PAYMENT_RECONCILIATION_SCHEDULE_REJECTED");
        }catch(RuntimeException rejected){close();throw new IllegalStateException("PAYMENT_RECONCILIATION_START_FAILED");}
    }
    private void runSafely(){try{runOnce();}catch(RuntimeException unavailable){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Payment reconciliation sweep stopped; review in-flight outcomes before ownership handoff");}}
    public void runOnce(){
        if(stopping.get()||!running.compareAndSet(false,true))return;
        try{
            guard.verify();
            try(var lease=PaymentReconciliationLease.acquire(redis,heartbeat,ttl,stopping::get)){
                if(lease!=null)service.runReconciliation(lease);
            }
        }finally{running.set(false);}
    }
    @PreDestroy synchronized void close(){
        stopping.set(true);if(tick!=null)tick.cancel(false);
        try{if(scheduler!=null)scheduler.shutdown();}
        finally{if(heartbeat!=null){heartbeat.shutdown();try{if(!heartbeat.awaitTermination(3,TimeUnit.SECONDS))heartbeat.shutdownNow();}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();heartbeat.shutdownNow();}}}
        if(running.get())org.slf4j.LoggerFactory.getLogger(getClass()).warn("Payment reconciliation is not drained; do not transfer ownership until in-flight outcomes are reconciled");
    }
}
