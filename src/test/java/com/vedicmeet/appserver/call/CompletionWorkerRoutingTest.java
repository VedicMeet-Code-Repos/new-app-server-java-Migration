package com.vedicmeet.appserver.call;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class CompletionWorkerRoutingTest {
    @Test void committedDeliveryIsDispatchedAndAcknowledgedOnlyWithItsOriginalLease(){
        var outbox=mock(CallIntegrationOutboxService.class);var effects=mock(CallCompletionEffectsService.class);var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_COMPLETION_EFFECTS",new Document(),1,List.of(),new Document("claimToken","T"));when(outbox.claimNextDue()).thenReturn(job,null);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,null,null,null,null,effects).poll();verify(effects).process(job);verify(outbox).markCompleted(job);verify(outbox,never()).markCompleted(anyString());}
    @Test void transportFailureCannotAbandonCommittedDeliveryAfterEightRetries(){
        var outbox=mock(CallIntegrationOutboxService.class);var effects=mock(CallCompletionEffectsService.class);var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_COMPLETION_EFFECTS",new Document(),9,List.of(),new Document("claimToken","T"));when(outbox.claimNextDue()).thenReturn(job,null);doThrow(new IllegalStateException("transport unavailable")).when(effects).process(job);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,null,null,null,null,effects).poll();verify(outbox).retryOrFail(eq(job),any(),eq(Integer.MAX_VALUE));verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));}
}
