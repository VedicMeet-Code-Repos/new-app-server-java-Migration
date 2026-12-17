package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.realtime.JoinCallAckService;
import com.vedicmeet.appserver.realtime.JoinCallAckServiceTest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallJoinDeliveryServiceTest {
    static CallIntegrationOutboxService.ClaimedJob job(){return new CallIntegrationOutboxService.ClaimedJob("JOIN_ACK:test",CallJoinDeliveryStore.TYPE,new Document(),1,List.of(),new Document("claimToken","test-lease"));}
    @Test void jobDoesNotCompleteBeforeActualAckCycleFinishes(){
        var store=mock(CallJoinDeliveryStore.class);var ack=mock(JoinCallAckService.class);var outbox=mock(CallIntegrationOutboxService.class);var clock=new JoinCallAckServiceTest.Clock();
        var future=new CompletableFuture<JoinCallAckService.Outcome>();var delivery=JoinCallAckServiceTest.delivery();when(store.claim(job())).thenReturn(delivery);when(ack.begin(delivery)).thenReturn(future);
        var service=new CallJoinDeliveryService(store,ack,outbox,clock,true);service.start(job());verify(store,never()).finish(any(),any(),any());verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));
        future.complete(new JoinCallAckService.Outcome("ACKED",1,1,1,1));verify(store).finish(eq(job()),eq(delivery),argThat(r->"ACKED".equals(r.get("status"))));
    }
    @Test void boundedNonOkIsRecordedAsNonOkNotFabricatedAckOrInfiniteResend(){
        var store=mock(CallJoinDeliveryStore.class);var ack=mock(JoinCallAckService.class);var outbox=mock(CallIntegrationOutboxService.class);var delivery=JoinCallAckServiceTest.delivery();
        when(store.claim(job())).thenReturn(delivery);when(ack.begin(delivery)).thenReturn(CompletableFuture.completedFuture(new JoinCallAckService.Outcome("NON_OK",1,1,1,0)));
        new CallJoinDeliveryService(store,ack,outbox,new JoinCallAckServiceTest.Clock(),true).start(job());
        verify(store).finish(eq(job()),eq(delivery),argThat(r->"NON_OK".equals(r.get("status"))&&Integer.valueOf(0).equals(r.get("ok"))));verify(outbox,never()).retryOrFail(any(),any(),anyInt());
    }
    @Test void failedDurableCheckpointKeepsRecoveryAndRedactsProviderData(){
        var store=mock(CallJoinDeliveryStore.class);var ack=mock(JoinCallAckService.class);var outbox=mock(CallIntegrationOutboxService.class);var delivery=JoinCallAckServiceTest.delivery();
        when(store.claim(job())).thenReturn(delivery);when(ack.begin(delivery)).thenReturn(CompletableFuture.completedFuture(new JoinCallAckService.Outcome("ACKED",1,1,1,1)));
        doThrow(new IllegalStateException("must-not-copy-provider-details")).when(store).finish(any(),any(),any());
        new CallJoinDeliveryService(store,ack,outbox,new JoinCallAckServiceTest.Clock(),true).start(job());
        verify(outbox).retryOrFail(eq(job()),argThat(e->"JOIN_ACK_CHECKPOINT_FAILED".equals(e.getMessage())&&e.getCause()==null),eq(Integer.MAX_VALUE));
    }
    @Test void callbackExecutorRejectionLeavesRunningWorkForStaleRecovery(){
        var store=mock(CallJoinDeliveryStore.class);var ack=mock(JoinCallAckService.class);var outbox=mock(CallIntegrationOutboxService.class);var clock=new JoinCallAckServiceTest.Clock();clock.rejectWork=true;
        when(store.claim(job())).thenReturn(JoinCallAckServiceTest.delivery());when(ack.begin(any())).thenReturn(CompletableFuture.completedFuture(new JoinCallAckService.Outcome("ACKED",1,1,1,1)));
        new CallJoinDeliveryService(store,ack,outbox,clock,true).start(job());verify(store,never()).finish(any(),any(),any());verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));
    }
    @Test void workerDelegatesAsyncCompletionAndDoesNotAcknowledgeDispatch(){
        var outbox=mock(CallIntegrationOutboxService.class);var service=mock(CallJoinDeliveryService.class);var job=job();when(outbox.claimNextDue()).thenReturn(job,null);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,null,null,null,null,null,null,service).poll();
        verify(service).start(job);verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));verify(outbox,never()).markCompleted(anyString());
    }
    @Test void defaultOffOwnershipGateStopsEnqueueAndConsumption(){
        var store=mock(CallJoinDeliveryStore.class);var ack=mock(JoinCallAckService.class);
        var service=new CallJoinDeliveryService(store,ack,mock(CallIntegrationOutboxService.class),new JoinCallAckServiceTest.Clock());
        assertFalse(service.ownershipApproved());assertThrows(IllegalStateException.class,()->service.enqueue("U",java.util.Map.of()));
        assertThrows(IllegalStateException.class,()->service.start(job()));verifyNoInteractions(store,ack);
    }
    @Test void shutdownIsRetryableNotACompletedDelivery(){
        var store=mock(CallJoinDeliveryStore.class);var ack=mock(JoinCallAckService.class);var outbox=mock(CallIntegrationOutboxService.class);
        when(store.claim(job())).thenReturn(JoinCallAckServiceTest.delivery());
        when(ack.begin(any())).thenReturn(CompletableFuture.completedFuture(new JoinCallAckService.Outcome("SHUTDOWN",1,0,0,0)));
        new CallJoinDeliveryService(store,ack,outbox,new JoinCallAckServiceTest.Clock(),true).start(job());
        verify(store,never()).finish(any(),any(),any());verify(outbox).retryOrFail(eq(job()),any(),eq(Integer.MAX_VALUE));
    }
}
