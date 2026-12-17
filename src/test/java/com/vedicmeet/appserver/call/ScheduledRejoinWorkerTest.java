package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ScheduledRejoinWorkerTest {
    CallIntegrationOutboxService outbox;ScheduledSessionRejoinService rejoins;CallIntegrationOutboxWorker worker;CallIntegrationOutboxService.ClaimedJob job;
    @BeforeEach void setup(){outbox=mock(CallIntegrationOutboxService.class);rejoins=mock(ScheduledSessionRejoinService.class);worker=new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,null,null,null,rejoins);
        job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_SESSION_REJOIN",new Document(),3,List.of(),new Document("claimToken","T"));when(outbox.claimNextDue()).thenReturn(job,null);}
    @Test void aVerifiedWaitDefersTheExactLeaseWithoutClaimingCompletion(){when(rejoins.process(job)).thenReturn(false);worker.poll();verify(outbox).deferRejoin(job);verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));verify(outbox,never()).markCompleted(anyString());verify(outbox,never()).retryOrFail(any(),any(),anyInt());}
    @Test void resolvedRejoinCompletesOnlyTheOriginalFencedClaim(){when(rejoins.process(job)).thenReturn(true);worker.poll();verify(outbox).markCompleted(job);verify(outbox,never()).markCompleted(anyString());verify(outbox,never()).deferRejoin(any());}
    @Test void aTransientFailureCannotAbandonTheOnlyClockRecoveryJobAfterEightAttempts(){when(rejoins.process(job)).thenThrow(new IllegalStateException("injected runtime outage"));worker.poll();verify(outbox).retryOrFail(eq(job),any(IllegalStateException.class),eq(Integer.MAX_VALUE));verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));}
}
