package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallOpeningWorkerTest {
    CallIntegrationOutboxWorker worker(CallIntegrationOutboxService outbox,CallOpeningDeliveryService delivery){
        return new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,null,null,null,null,null,delivery);
    }
    @Test void completeIsTokenFencedNotStringOnly(){
        var f=new CallOpeningDeliveryServiceTest();f.setup();when(f.outbox.claimNextDue()).thenReturn(f.job,null);
        var delivery=mock(CallOpeningDeliveryService.class);worker(f.outbox,delivery).poll();
        verify(delivery).process(f.job);verify(f.outbox).markCompleted(f.job);verify(f.outbox,never()).markCompleted(anyString());
    }
    @Test void expectedConsultantDelayDoesNotAcknowledgeWorkOrSpendFailureBudget(){
        var f=new CallOpeningDeliveryServiceTest();f.setup();when(f.outbox.claimNextDue()).thenReturn(f.job,null);
        var delivery=mock(CallOpeningDeliveryService.class);Date due=new Date();when(delivery.process(f.job)).thenReturn(due);
        worker(f.outbox,delivery).poll();verify(f.outbox).deferOpening(f.job,due);verify(f.outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));
        verify(f.outbox,never()).retryOrFail(any(),any(),anyInt());
    }
    @Test void retryableNotificationFailureRetainsRecoveryBeyondEightAttempts(){
        var f=new CallOpeningDeliveryServiceTest();f.setup();when(f.outbox.claimNextDue()).thenReturn(f.job,null);
        var delivery=mock(CallOpeningDeliveryService.class);var failure=new IllegalStateException("CALL_OPEN_NOTIFICATION_RETRY");when(delivery.process(f.job)).thenThrow(failure);
        worker(f.outbox,delivery).poll();verify(f.outbox).retryOrFail(f.job,failure,Integer.MAX_VALUE);
    }
    @Test void missingOriginalEvidenceRequiresReviewRatherThanIndefiniteGuessing(){
        var f=new CallOpeningDeliveryServiceTest();f.setup();when(f.outbox.claimNextDue()).thenReturn(f.job,null);
        var delivery=mock(CallOpeningDeliveryService.class);var failure=CallOpeningEvidence.review("CALL_OPEN_ORIGINAL_RECEIPT_INVALID");when(delivery.process(f.job)).thenThrow(failure);
        worker(f.outbox,delivery).poll();verify(f.outbox).retryOrFail(f.job,failure,1);
    }
}
