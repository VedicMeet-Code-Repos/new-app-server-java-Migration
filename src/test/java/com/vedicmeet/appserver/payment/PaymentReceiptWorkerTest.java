package com.vedicmeet.appserver.payment;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.payment.PaymentReceiptPlan.Channel;

class PaymentReceiptWorkerTest {
    PaymentReceiptStore store=mock(PaymentReceiptStore.class);PaymentReceiptDelivery transport=mock(PaymentReceiptDelivery.class);PaymentReceiptWorker worker=new PaymentReceiptWorker(store,transport);
    Document lease=new Document("_id","job");PaymentReceiptPlan plan=PaymentReceiptDeliveryTest.plan(Channel.EMAIL);
    void ready(){when(store.prepare(lease)).thenReturn(plan);when(transport.prepare(plan)).thenReturn(new PaymentReceiptDelivery.Prepared(plan,"test-html"));}
    @Test void durableSendingReservationPrecedesIoAndAckFollowsIo(){ready();worker.process(lease);var order=inOrder(store,transport);order.verify(store).prepare(lease);order.verify(transport).prepare(plan);order.verify(store).begin(lease,plan);order.verify(transport).send(any());order.verify(store).accepted(lease,plan);verify(store,never()).ambiguous(any());}
    @Test void transportFailureCannotRecreditOrBlindlyRetry(){ready();doThrow(new IllegalStateException("test-sensitive")).when(transport).send(any());worker.process(lease);verify(store).ambiguous(lease);verify(store,never()).accepted(any(),any());verify(store,never()).failedBeforeDispatch(any(),anyBoolean());}
    @Test void acceptedTransportButFailedCheckpointIsAmbiguousNotAResend(){ready();doThrow(new IllegalStateException("lost-db-ack")).when(store).accepted(lease,plan);worker.process(lease);verify(transport,times(1)).send(any());verify(store).ambiguous(lease);}
    @Test void failedSendingCommitDoesNotCallProviderAndOnlyTouchesRunningLease(){ready();doThrow(new IllegalStateException("commit-outcome-unknown")).when(store).begin(lease,plan);worker.process(lease);verifyNoMoreInteractionsAfterPrepare();verify(store).failedBeforeDispatch(lease,false);}
    void verifyNoMoreInteractionsAfterPrepare(){verify(transport).prepare(plan);verify(transport,never()).send(any());}
    @Test void corruptBindingRequiresReviewBeforeIo(){when(store.prepare(lease)).thenThrow(new PaymentReceiptStore.Review("LEDGER_CHANGED"));worker.process(lease);verify(store).failedBeforeDispatch(lease,true);verifyNoInteractions(transport);}
    @Test void missingPlanCannotBecomeASentAcknowledgment(){worker.process(lease);verify(store).failedBeforeDispatch(lease,true);verify(store,never()).begin(any(),any());verifyNoInteractions(transport);}
    @Test void disabledChannelsHaveNoClaimsRecoveryOrTransportCalls(){worker.poll();verify(transport).ready(Channel.EMAIL);verify(transport).ready(Channel.CLEVERTAP);verifyNoInteractions(store);}
    @Test void channelsAreIndependentlyPolledAndSendingRecoveryDoesNotDispatch(){when(transport.ready(any())).thenReturn(true);worker.poll();verify(store).recoverAmbiguous(Channel.EMAIL);verify(store).recoverAmbiguous(Channel.CLEVERTAP);verify(store).claim(Channel.EMAIL);verify(store).claim(Channel.CLEVERTAP);verify(transport,never()).send(any());}
    @Test @SuppressWarnings({"rawtypes","unchecked"}) void pollingUsesAnOwnedExecutorAndSurvivesOneStorageFailure()throws Exception{
        var executor=mock(java.util.concurrent.ScheduledExecutorService.class);java.util.concurrent.ScheduledFuture future=mock(java.util.concurrent.ScheduledFuture.class);
        when(executor.scheduleWithFixedDelay(any(Runnable.class),anyLong(),anyLong(),any())).thenReturn(future);when(executor.awaitTermination(anyLong(),any())).thenReturn(true);
        var own=new PaymentReceiptWorker(store,transport,1000,executor);own.start();own.start();var callback=org.mockito.ArgumentCaptor.forClass(Runnable.class);
        verify(executor,times(1)).scheduleWithFixedDelay(callback.capture(),eq(1000L),eq(1000L),eq(java.util.concurrent.TimeUnit.MILLISECONDS));
        when(transport.ready(any())).thenThrow(new IllegalStateException("test-only-private-error"));assertDoesNotThrow(()->callback.getValue().run());assertDoesNotThrow(()->callback.getValue().run());
        own.close();verify(future).cancel(false);verify(executor).shutdown();verify(executor,never()).shutdownNow();
    }
    @Test void schedulerCannotStartBeforeExplicitOwnershipGuardAndRejectsBusyLoopInterval(){
        assertArrayEquals(new String[]{"paymentReceiptSafetyGuard"},PaymentReceiptWorker.class.getAnnotation(org.springframework.context.annotation.DependsOn.class).value());
        assertThrows(IllegalStateException.class,()->new PaymentReceiptWorker(store,transport,0,mock(java.util.concurrent.ScheduledExecutorService.class)).start());
    }
}
