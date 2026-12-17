package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PostCallWorkerSafetyTest {
    @Test void transientPostCallDeliveryFailureIsNotAbandonedAfterEightAttempts(){var outbox=mock(CallIntegrationOutboxService.class);var post=mock(CallPostProcessingService.class);var original=PostCallTestFixtures.job(PostCallTestFixtures.payload());
        var job=new CallIntegrationOutboxService.ClaimedJob(original.id(),original.type(),original.payload(),9,List.of(),original.raw());when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);doThrow(new IllegalStateException("temporary provider failure")).when(post).process(job);
        new CallIntegrationOutboxWorker(outbox,post,null,null,null,null).poll();verify(outbox).retryOrFail(eq(job),any(IllegalStateException.class),eq(Integer.MAX_VALUE));verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));}
    @Test void unboundOrChangedMoneyAuthorityGoesToReviewNotAutomaticRecredit(){var outbox=mock(CallIntegrationOutboxService.class);var post=mock(CallPostProcessingService.class);var job=PostCallTestFixtures.job(PostCallTestFixtures.payload());
        when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);doThrow(new PostCallEvidence.ReviewRequired("POST_CALL_RECEIPT_MISSING")).when(post).process(job);
        new CallIntegrationOutboxWorker(outbox,post,null,null,null,null).poll();verify(outbox).retryOrFail(eq(job),any(PostCallEvidence.ReviewRequired.class),eq(1));verify(outbox,never()).markCompleted(anyString());}
}
