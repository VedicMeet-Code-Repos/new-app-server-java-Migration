package com.vedicmeet.appserver.payment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentReconciliationWorkerTest {
    PaymentReconciliationService service=mock(PaymentReconciliationService.class);PaymentReconciliationSafetyGuard guard=mock(PaymentReconciliationSafetyGuard.class);
    PaymentReconciliationLeaseTest.Fake redis=new PaymentReconciliationLeaseTest.Fake();ThreadPoolTaskScheduler work=mock(ThreadPoolTaskScheduler.class);
    ScheduledExecutorService heartbeat=mock(ScheduledExecutorService.class);ScheduledFuture<?> tick=mock(ScheduledFuture.class),beat=mock(ScheduledFuture.class);
    PaymentReconciliationWorker worker;
    @BeforeEach @SuppressWarnings({"rawtypes","unchecked"}) void setup()throws Exception{
        when(work.schedule(any(Runnable.class),any(org.springframework.scheduling.Trigger.class))).thenReturn((ScheduledFuture)tick);
        when(heartbeat.scheduleWithFixedDelay(any(),anyLong(),anyLong(),any())).thenReturn((ScheduledFuture)beat);when(heartbeat.awaitTermination(anyLong(),any())).thenReturn(true);
        worker=new PaymentReconciliationWorker(service,redis,guard,"0 */5 * * * *",3600,work,heartbeat);
    }
    @Test void startsOnlyAfterGuardOnOwnedCronAndClosesBothExecutors(){worker.start();worker.start();var callback=org.mockito.ArgumentCaptor.forClass(Runnable.class);var trigger=org.mockito.ArgumentCaptor.forClass(org.springframework.scheduling.Trigger.class);verify(guard).verify();verify(work).schedule(callback.capture(),trigger.capture());assertInstanceOf(CronTrigger.class,trigger.getValue());assertEquals("0 */5 * * * *",((CronTrigger)trigger.getValue()).getExpression());callback.getValue().run();assertEquals(3600,redis.ttl);verify(service).runReconciliation(any(ReconciliationExecution.class));assertNull(redis.held);worker.close();verify(tick).cancel(false);verify(work).shutdown();verify(heartbeat).shutdown();}
    @Test void losingSourceLockDoesNotPollOrDeleteNodeOwner(){worker.start();redis.held="NODE";worker.runOnce();verifyNoInteractions(service);assertEquals("NODE",redis.held);assertEquals(0,redis.releases);}
    @Test void oneFailedSweepDoesNotSuppressNextCron(){worker.start();var run=org.mockito.ArgumentCaptor.forClass(Runnable.class);verify(work).schedule(run.capture(),any(org.springframework.scheduling.Trigger.class));when(service.runReconciliation(any())).thenThrow(new IllegalStateException("test-sensitive")).thenReturn(0);assertDoesNotThrow(()->run.getValue().run());assertDoesNotThrow(()->run.getValue().run());verify(service,times(2)).runReconciliation(any());assertNull(redis.held);}
    @Test void reentrantTickSkipsInsteadOfEnqueuing(){worker.start();when(service.runReconciliation(any())).thenAnswer(c->{worker.runOnce();return 0;});worker.runOnce();verify(service,times(1)).runReconciliation(any());assertEquals(1,redis.acquires);}
    @Test void startupGuardRunsBeforeSchedulingOrRedis(){doThrow(new IllegalStateException("not-owned")).when(guard).verify();assertThrows(IllegalStateException.class,worker::start);verifyNoInteractions(work,heartbeat,service);assertEquals(0,redis.acquires);}
    @Test void invalidCronOrLeaseCannotStartExecutors(){assertThrows(IllegalArgumentException.class,()->new PaymentReconciliationWorker(service,redis,guard,"bad",3600,work,heartbeat).start());assertThrows(IllegalStateException.class,()->new PaymentReconciliationWorker(service,redis,guard,"0 */5 * * * *",0,work,heartbeat).start());verifyNoInteractions(work,heartbeat,service);}
    @Test void schedulingRejectionClosesCreatedResources(){when(work.schedule(any(Runnable.class),any(org.springframework.scheduling.Trigger.class))).thenThrow(new RejectedExecutionException("test-private"));assertThrows(IllegalStateException.class,worker::start);verify(work).shutdown();verify(heartbeat).shutdown();assertEquals(0,redis.acquires);}
    @Test void shutdownClosesAdmissionEvenIfProviderTaskHasNotReturned(){worker.start();when(service.runReconciliation(any())).thenAnswer(c->{worker.close();assertThrows(ReconciliationExecution.Stopped.class,()->((ReconciliationExecution)c.getArgument(0)).check());return 0;});worker.runOnce();worker.runOnce();verify(service,times(1)).runReconciliation(any());assertNull(redis.held);}
    @Test void workerDeclaresOwnershipGuardsButNoSharedScheduledMethods(){assertArrayEquals(new String[]{"ownershipGuard","paymentReconciliationSafetyGuard"},PaymentReconciliationWorker.class.getAnnotation(org.springframework.context.annotation.DependsOn.class).value());for(var m:PaymentReconciliationWorker.class.getDeclaredMethods())assertNull(m.getAnnotation(org.springframework.scheduling.annotation.Scheduled.class));}

    @Test void actualOwnedSchedulerCanBlockInSyntheticProviderWhileIndependentHeartbeatRenews()throws Exception{
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),finished=new CountDownLatch(1);
        var backgroundFailure=new java.util.concurrent.atomic.AtomicReference<Throwable>();var workerThread=new java.util.concurrent.atomic.AtomicReference<String>();
        when(service.runReconciliation(any())).thenAnswer(c->{try{workerThread.set(Thread.currentThread().getName());ReconciliationExecution execution=c.getArgument(0);execution.check();entered.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("synthetic provider not released");execution.check();return 0;}catch(Throwable failed){backgroundFailure.set(failed);throw failed;}finally{finished.countDown();}});
        // Null scheduler exercises production creation/initialization of its OWN task scheduler.
        var actual=new PaymentReconciliationWorker(service,redis,guard,"* * * * * *",30,null,heartbeat);
        try{
            actual.start();assertTrue(entered.await(4,TimeUnit.SECONDS),"owned cron fired");
            var beatRun=org.mockito.ArgumentCaptor.forClass(Runnable.class);verify(heartbeat).scheduleWithFixedDelay(beatRun.capture(),eq(10L),eq(10L),eq(TimeUnit.SECONDS));
            int before=redis.renewals;assertTimeoutPreemptively(java.time.Duration.ofSeconds(1),()->beatRun.getValue().run());assertTrue(redis.renewals>before,"heartbeat can renew while provider waits on another thread");
            release.countDown();assertTrue(finished.await(2,TimeUnit.SECONDS));assertNull(backgroundFailure.get(),"background assertion/errors must fail the test, not just get logged");assertTrue(workerThread.get().startsWith("vm-payment-reconciliation-"));
        }finally{release.countDown();actual.close();}
    }
}
