package com.vedicmeet.appserver.payment;

import com.vedicmeet.appserver.cron.RedisLock;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** A bounded single-Redis admission lease; financial CAS and exclusive owner review remain required. */
public final class PaymentReconciliationLease implements ReconciliationExecution,AutoCloseable {
    public static final String KEY="cron:lock:pending-meta-purchase-worker";
    private final RedisLock redis;
    private final String token;
    private final long ttlSeconds,validNanos;
    private final LongSupplier nanos;
    private final BooleanSupplier stopping;
    private long grantedAt;
    private boolean lost,closed;
    private ScheduledFuture<?> heartbeat;
    private PaymentReconciliationLease(RedisLock redis,long ttl,LongSupplier nanos,BooleanSupplier stopping,String token){
        validateTtl(ttl);this.redis=redis;this.ttlSeconds=ttl;this.nanos=nanos;this.stopping=stopping;this.token=token;
        long duration=TimeUnit.SECONDS.toNanos(ttl);validNanos=duration-Math.min(TimeUnit.SECONDS.toNanos(1),duration/10);
    }
    static void validateTtl(long ttl){if(ttl<30||ttl>3600)throw new IllegalStateException("PAYMENT_RECONCILIATION_LEASE_CONFIG_INVALID");}
    public static PaymentReconciliationLease acquire(RedisLock redis,ScheduledExecutorService executor,long ttl,BooleanSupplier stopping){
        return acquire(redis,executor,ttl,stopping,System::nanoTime,UUID.randomUUID().toString());
    }
    static PaymentReconciliationLease acquire(RedisLock redis,ScheduledExecutorService executor,long ttl,BooleanSupplier stopping,LongSupplier nanos,String token){
        var lease=new PaymentReconciliationLease(redis,ttl,nanos,stopping,token);
        if(stopping.getAsBoolean()||Thread.currentThread().isInterrupted())return null;
        lease.grantedAt=nanos.getAsLong();
        try{
            if(!redis.setNxEx(KEY,token,ttl))return null;
            lease.localCheck();
            lease.heartbeat=executor.scheduleWithFixedDelay(lease::beat,ttl/3,ttl/3,TimeUnit.SECONDS);
            if(lease.heartbeat==null)throw new ReconciliationExecution.Stopped();
            return lease;
        }catch(RuntimeException unavailable){lease.close();return null;}
    }
    private void localCheck(){
        long elapsed=nanos.getAsLong()-grantedAt;
        if(lost||closed||stopping.getAsBoolean()||Thread.currentThread().isInterrupted()||elapsed<0||elapsed>=validNanos){lost=true;throw new ReconciliationExecution.Stopped();}
    }
    @Override public synchronized void check(){
        localCheck();long began=nanos.getAsLong();
        try{
            if(!redis.renewIfMatches(KEY,token,ttlSeconds))throw new ReconciliationExecution.Stopped();
            long elapsed=nanos.getAsLong()-began;
            if(elapsed<0||elapsed>=validNanos)throw new ReconciliationExecution.Stopped();
            grantedAt=began;localCheck();
        }catch(RuntimeException unavailable){lost=true;throw new ReconciliationExecution.Stopped();}
    }
    private void beat(){try{check();}catch(ReconciliationExecution.Stopped lost){synchronized(this){if(heartbeat!=null)heartbeat.cancel(false);}}}
    @Override public synchronized void close(){
        if(closed)return;closed=true;
        if(heartbeat!=null)heartbeat.cancel(false);
        try{redis.delIfMatches(KEY,token);}catch(RuntimeException unavailable){/* TTL retains unknown release; never delete another owner. */}
    }
    @Override public String toString(){return "PaymentReconciliationLease[redacted]";}
}
