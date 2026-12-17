package com.vedicmeet.appserver.payment;

import com.vedicmeet.appserver.cron.RedisLock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentReconciliationLeaseTest {
    ScheduledExecutorService scheduler=mock(ScheduledExecutorService.class);
    ScheduledFuture<?> future=mock(ScheduledFuture.class);
    AtomicLong nanos=new AtomicLong();AtomicBoolean stopping=new AtomicBoolean();Fake redis=new Fake();
    @SuppressWarnings({"rawtypes","unchecked"}) PaymentReconciliationLease open(){when(scheduler.scheduleWithFixedDelay(any(Runnable.class),anyLong(),anyLong(),any())).thenReturn((ScheduledFuture)future);return PaymentReconciliationLease.acquire(redis,scheduler,30,stopping::get,nanos::get,"TEST-LEASE");}
    @Test void exactSourceKeyTokenRenewalAndSafeClose(){var lease=open();assertNotNull(lease);assertEquals("cron:lock:pending-meta-purchase-worker",redis.key);assertEquals("TEST-LEASE",redis.token);assertEquals(30,redis.ttl);lease.check();assertEquals(1,redis.renewals);lease.close();lease.close();assertEquals(1,redis.releases);assertNull(redis.held);verify(future).cancel(false);assertFalse(lease.toString().contains("TEST-LEASE"));}
    @Test void heldKeySkipsWithoutStartingHeartbeatOrReleasingOtherOwner(){redis.held="NODE";assertNull(open());verifyNoInteractions(scheduler);assertEquals(0,redis.releases);assertEquals("NODE",redis.held);}
    @Test void unknownAcquireOutcomeOnlyCompareReleasesItsOwnToken(){redis.afterSet=()->{throw new IllegalStateException("private-redis-error");};assertNull(open());assertNull(redis.held);verifyNoInteractions(scheduler);}
    @Test void slowAcquirePastValidityCannotStartWork(){redis.afterSet=()->nanos.set(TimeUnit.SECONDS.toNanos(30));assertNull(open());assertNull(redis.held);verifyNoInteractions(scheduler);}
    @Test void expiredLocalValidityNeverResurrectsEvenIfRedisStillHasToken(){try(var lease=open()){nanos.set(TimeUnit.SECONDS.toNanos(29));assertThrows(ReconciliationExecution.Stopped.class,lease::check);assertEquals(0,redis.renewals);nanos.set(0);assertThrows(ReconciliationExecution.Stopped.class,lease::check);}}
    @Test void replacementAndThenRestoredTokenCannotResurrectLostSweep(){var lease=open();redis.held="SUCCESSOR";assertThrows(ReconciliationExecution.Stopped.class,lease::check);redis.held="TEST-LEASE";assertThrows(ReconciliationExecution.Stopped.class,lease::check);redis.held="SUCCESSOR";lease.close();assertEquals("SUCCESSOR",redis.held);}
    @Test void missingOrPersistentKeyCannotBeRenewed(){for(boolean persistent:new boolean[]{false,true}){try(var lease=open()){if(persistent)redis.expiring=false;else redis.held=null;assertThrows(ReconciliationExecution.Stopped.class,lease::check);assertEquals(1,redis.acquires);}redis=new Fake();}}
    @Test void slowRenewalAckCannotExtendLocalAuthority(){try(var lease=open()){redis.afterRenew=()->nanos.addAndGet(TimeUnit.SECONDS.toNanos(30));assertThrows(ReconciliationExecution.Stopped.class,lease::check);assertThrows(ReconciliationExecution.Stopped.class,lease::check);assertEquals(1,redis.renewals);}}
    @Test void redisRenewalErrorsAreBoundedAndIrrevocable(){try(var lease=open()){redis.afterRenew=()->{throw new IllegalStateException("sensitive-redis-details");};var error=assertThrows(ReconciliationExecution.Stopped.class,lease::check);assertNull(error.getCause());assertFalse(error.getMessage().contains("sensitive"));redis.afterRenew=()->{};assertThrows(ReconciliationExecution.Stopped.class,lease::check);}}
    @Test void rejectedHeartbeatCannotLeaveAUsableLease(){when(scheduler.scheduleWithFixedDelay(any(),anyLong(),anyLong(),any())).thenThrow(new RejectedExecutionException());assertNull(PaymentReconciliationLease.acquire(redis,scheduler,30,stopping::get,nanos::get,"TEST-LEASE"));assertNull(redis.held);}
    @Test void independentHeartbeatRenewsWhileSweepThreadDoesNotRun(){try(var lease=open()){var task=org.mockito.ArgumentCaptor.forClass(Runnable.class);verify(scheduler).scheduleWithFixedDelay(task.capture(),eq(10L),eq(10L),eq(TimeUnit.SECONDS));nanos.set(TimeUnit.SECONDS.toNanos(20));task.getValue().run();nanos.set(TimeUnit.SECONDS.toNanos(40));assertDoesNotThrow(lease::check);assertEquals(2,redis.renewals);}}
    @Test void heartbeatLossStopsSchedulingAndLaterWork(){try(var lease=open()){var task=org.mockito.ArgumentCaptor.forClass(Runnable.class);verify(scheduler).scheduleWithFixedDelay(task.capture(),anyLong(),anyLong(),any());redis.held=null;assertDoesNotThrow(()->task.getValue().run());verify(future).cancel(false);assertThrows(ReconciliationExecution.Stopped.class,lease::check);}}
    @Test void stoppingAndInterruptionPreventAnyNewRenewal(){try(var lease=open()){stopping.set(true);assertThrows(ReconciliationExecution.Stopped.class,lease::check);assertEquals(0,redis.renewals);}stopping.set(false);try(var lease=open()){Thread.currentThread().interrupt();try{assertThrows(ReconciliationExecution.Stopped.class,lease::check);}finally{Thread.interrupted();}}}
    @ParameterizedTest @ValueSource(longs={0,29,3601,Long.MAX_VALUE}) void invalidTtlFailsBeforeRedisOrExecutor(long ttl){assertThrows(IllegalStateException.class,()->PaymentReconciliationLease.acquire(redis,scheduler,ttl,stopping::get,nanos::get,"TEST"));assertEquals(0,redis.acquires);verifyNoInteractions(scheduler);}
    @Test void monotonicCounterWrapDoesNotInventAnExpiredLease(){nanos.set(Long.MAX_VALUE-50);try(var lease=open()){nanos.set(Long.MIN_VALUE+100);assertDoesNotThrow(lease::check);}}
    static class Fake implements RedisLock {
        String held,key,token;long ttl;int acquires,renewals,releases;boolean expiring=true;Runnable afterSet=()->{},afterRenew=()->{};
        public boolean setNxEx(String k,String t,long seconds){acquires++;key=k;token=t;ttl=seconds;if(held!=null)return false;held=t;afterSet.run();return true;}
        public boolean renewIfMatches(String k,String t,long seconds){renewals++;if(!t.equals(held)||!expiring)return false;afterRenew.run();return true;}
        public boolean delIfMatches(String k,String t){releases++;if(t.equals(held)){held=null;return true;}return false;}
    }
}
