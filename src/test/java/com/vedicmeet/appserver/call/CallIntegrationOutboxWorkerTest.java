package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.session.BookingIntegrationService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService.ClaimedJob;
import com.vedicmeet.appserver.realtime.AppSocketIntegrationService;
import com.vedicmeet.appserver.consultant.ConsultantIntegrationService;
import com.vedicmeet.appserver.cron.CronIntegrationService;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.mockito.Mockito.*;

class CallIntegrationOutboxWorkerTest {
    @Test void bookingFormUsesClaimFencedCompletionOnly(){var outbox=mock(CallIntegrationOutboxService.class);var booking=mock(BookingIntegrationService.class);var job=job("BOOKING_CHAT_FORM");when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);new CallIntegrationOutboxWorker(outbox,null,null,booking,null,null).poll();verify(booking).feedChatForm(job);verify(outbox).markCompleted(job);verify(outbox,never()).markCompleted(anyString());}
    @Test void pausedBookingFormIsDeferredWithoutConsumingRecoveryBudget(){var outbox=mock(CallIntegrationOutboxService.class);var booking=mock(BookingIntegrationService.class);var job=job("BOOKING_CHAT_FORM");when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);doThrow(new com.vedicmeet.appserver.session.BookingChatFormDeliveryService.Paused()).when(booking).feedChatForm(job);new CallIntegrationOutboxWorker(outbox,null,null,booking,null,null).poll();verify(outbox).deferBookingForm(job);verify(outbox,never()).retryOrFail(any(),any(),anyInt());verify(outbox,never()).markCompleted(any(ClaimedJob.class));}
    @Test void unknownFormAppendIsRetainedForReviewNotBlindlyRetried(){var outbox=mock(CallIntegrationOutboxService.class);var booking=mock(BookingIntegrationService.class);var job=job("BOOKING_CHAT_FORM");when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);doThrow(new com.vedicmeet.appserver.session.BookingChatFormDeliveryService.ReviewRequired("BOOKING_CHAT_DELIVERY_OUTCOME_UNKNOWN")).when(booking).feedChatForm(job);new CallIntegrationOutboxWorker(outbox,null,null,booking,null,null).poll();verify(outbox).retryOrFail(eq(job),argThat(e->"BOOKING_CHAT_REVIEW_REQUIRED".equals(e.getMessage())),eq(1));verify(outbox,never()).markCompleted(anyString());verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));}
    @Test void formWorkerDiagnosticsNeverPersistDownstreamPayloadOrStackMessage(){var outbox=mock(CallIntegrationOutboxService.class);var booking=mock(BookingIntegrationService.class);var job=job("BOOKING_CHAT_FORM");when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);doThrow(new IllegalStateException("synthetic personal form/provider body")).when(booking).feedChatForm(job);new CallIntegrationOutboxWorker(outbox,null,null,booking,null,null).poll();verify(outbox).retryOrFail(eq(job),argThat(e->"BOOKING_CHAT_RECOVERY_FAILED".equals(e.getMessage())&&e.getCause()==null),eq(8));}
    @ParameterizedTest @ValueSource(strings={"CALL_TERMINAL_PROCESS","CALL_TERMINAL_EFFECTS","CALL_TERMINAL_NOTIFICATION","CALL_TERMINAL_INTERAKT","CALL_TERMINAL_NEXT_USER","CALL_TERMINAL_SESSION_NEXT"})
    void terminalJobsHaveConsumersAndFencedAcknowledgements(String type){
        var outbox=mock(CallIntegrationOutboxService.class);var coordinator=mock(CallTerminalCoordinator.class);var effects=mock(CallTerminalEffectsService.class);
        var job=new CallIntegrationOutboxService.ClaimedJob("J",type,new Document("intentId","I"),1,List.of(),new Document("claimToken","T"));
        when(coordinator.process("I")).thenReturn(new Document("state","COMMITTED"));
        when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,null,coordinator,effects).poll();
        switch(type){case "CALL_TERMINAL_PROCESS"->verify(coordinator).process("I");case "CALL_TERMINAL_EFFECTS"->verify(effects).effects(job);
            case "CALL_TERMINAL_NOTIFICATION"->verify(effects).notification(job);case "CALL_TERMINAL_INTERAKT"->verify(effects).interakt(job);case "CALL_TERMINAL_NEXT_USER"->verify(effects).nextUser(job);case "CALL_TERMINAL_SESSION_NEXT"->verify(effects).nextSession(job);}
        verify(outbox).markCompleted(job);verify(outbox,never()).markCompleted(anyString());verify(outbox,never()).retryOrFail(any(),any(),anyInt());
    }
    @Test void terminalEffectsFailureCannotBeAcknowledged(){
        var outbox=mock(CallIntegrationOutboxService.class);var effects=mock(CallTerminalEffectsService.class);var job=job("CALL_TERMINAL_EFFECTS");
        when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);doThrow(new IllegalStateException("transport unavailable")).when(effects).effects(job);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,null,mock(CallTerminalCoordinator.class),effects).poll();
        verify(outbox).retryOrFail(eq(job),any(IllegalStateException.class),eq(8));verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));
    }

    @Test
    void postCallJob_isDispatchedAndCompleted() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        CallPostProcessingService post = mock(CallPostProcessingService.class);
        FreeConsultationContinuationService free = mock(FreeConsultationContinuationService.class);
        BookingIntegrationService booking = mock(BookingIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CALL_POST_PROCESSING");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, post, free, booking,
                mock(AppSocketIntegrationService.class), mock(ConsultantIntegrationService.class)).poll();

        verify(post).process(job);
        verify(free, never()).process(any());
        verify(outbox).markCompleted(job);
        verify(outbox,never()).markCompleted(anyString());
        verify(outbox, never()).retryOrFail(any(), any(), anyInt());
    }

    @Test
    void freeContinuationFailure_isRetriedAndNotMarkedCompleted() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        CallPostProcessingService post = mock(CallPostProcessingService.class);
        FreeConsultationContinuationService free = mock(FreeConsultationContinuationService.class);
        BookingIntegrationService booking = mock(BookingIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("NEXT_FREE_CONSULTANT");
        RuntimeException failure = new RuntimeException("chat unavailable");
        when(outbox.claimNextDue()).thenReturn(job, null);
        doThrow(failure).when(free).process(job);

        new CallIntegrationOutboxWorker(outbox, post, free, booking,
                mock(AppSocketIntegrationService.class), mock(ConsultantIntegrationService.class)).poll();

        verify(outbox).retryOrFail(job, failure, 8);
        verify(outbox, never()).markCompleted(anyString());
    }

    @Test
    void unknownJobType_isFailedRatherThanSilentlyDiscarded() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("UNKNOWN");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                mock(AppSocketIntegrationService.class), mock(ConsultantIntegrationService.class)).poll();

        verify(outbox).retryOrFail(eq(job), any(IllegalStateException.class), eq(8));
        verify(outbox, never()).markCompleted(anyString());
    }

    @Test
    void bookingInitiation_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        BookingIntegrationService booking = mock(BookingIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CALL_INITIATE");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), booking,
                mock(AppSocketIntegrationService.class), mock(ConsultantIntegrationService.class)).poll();

        verify(booking).initiate(job);
        verify(outbox).markCompleted(job);
        verify(outbox,never()).markCompleted(anyString());
    }

    @Test
    void socketPush_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        AppSocketIntegrationService sockets = mock(AppSocketIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("APP_PUSH_NOTIFICATION");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                sockets, mock(ConsultantIntegrationService.class)).poll();

        verify(sockets).push(job);
        verify(outbox).markCompleted("J");
    }

    @Test
    void consultantAvailability_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        ConsultantIntegrationService consultants = mock(ConsultantIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CONSULTANT_AVAILABILITY_CHANGED");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                mock(AppSocketIntegrationService.class), consultants).poll();

        verify(consultants).availabilityChanged(job);
        verify(outbox).markCompleted("J");
    }

    @Test
    void consultantOffer_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        ConsultantIntegrationService consultants = mock(ConsultantIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CONSULTANT_OFFER_ACTIVATED");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                mock(AppSocketIntegrationService.class), consultants).poll();

        verify(consultants).offerActivated(job);
        verify(outbox).markCompleted("J");
    }

    @Test
    void consultantEventNotification_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        ConsultantIntegrationService consultants = mock(ConsultantIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CONSULTANT_EVENT_CREATED");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                mock(AppSocketIntegrationService.class), consultants).poll();

        verify(consultants).eventCreated(job);
        verify(outbox).markCompleted("J");
    }

    @Test
    void consultantExploreNotification_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        ConsultantIntegrationService consultants = mock(ConsultantIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CONSULTANT_EXPLORE_CREATED");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                mock(AppSocketIntegrationService.class), consultants).poll();

        verify(consultants).exploreCreated(job);
        verify(outbox).markCompleted("J");
    }

    @Test
    void consultantQueryAccepted_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        ConsultantIntegrationService consultants = mock(ConsultantIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CONSULTANT_QUERY_ACCEPTED");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                mock(AppSocketIntegrationService.class), consultants).poll();

        verify(consultants).queryAccepted(job);
        verify(outbox).markCompleted("J");
    }

    @Test
    void consultantRefundNotification_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        ConsultantIntegrationService consultants = mock(ConsultantIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CONSULTANT_REFUND_NOTIFY");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                mock(AppSocketIntegrationService.class), consultants).poll();

        verify(consultants).refundNotified(job);
        verify(outbox).markCompleted("J");
    }

    @Test
    void cronProviderJob_isDurablyDispatched() {
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        CronIntegrationService cron = mock(CronIntegrationService.class);
        CallIntegrationOutboxService.ClaimedJob job = job("CRON_PABBLY_EVENT");
        when(outbox.claimNextDue()).thenReturn(job, null);

        new CallIntegrationOutboxWorker(outbox, mock(CallPostProcessingService.class),
                mock(FreeConsultationContinuationService.class), mock(BookingIntegrationService.class),
                mock(AppSocketIntegrationService.class), mock(ConsultantIntegrationService.class),
                null, cron).poll();

        verify(cron).pabbly(job);
        verify(outbox).markCompleted("J");
    }

    @Test
    void acceptanceRecoveryIsDurablyDispatchedAndOnlyCompletedAfterSuccess() {
        CallIntegrationOutboxService outbox=mock(CallIntegrationOutboxService.class);CallAcceptanceRecoveryService recovery=mock(CallAcceptanceRecoveryService.class);
        var job=job("CALL_ACCEPT_RECOVERY");when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,recovery).poll();
        verify(recovery).process(job);verify(outbox).markCompleted(job);verify(outbox,never()).retryOrFail(any(),any(),anyInt());
    }

    @Test
    void acceptanceRecoveryFailureRemainsRetryableAndIsNotAcknowledged() {
        CallIntegrationOutboxService outbox=mock(CallIntegrationOutboxService.class);CallAcceptanceRecoveryService recovery=mock(CallAcceptanceRecoveryService.class);
        var job=job("CALL_ACCEPT_RECOVERY");when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);
        RuntimeException failure=new IllegalStateException("simulated clock unavailable");doThrow(failure).when(recovery).process(job);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,recovery).poll();
        verify(outbox).retryOrFail(job,failure,Integer.MAX_VALUE);verify(outbox,never()).markCompleted(anyString());
    }

    @Test
    void missingAcceptanceRecoveryWiringCannotSilentlyDropAJob() {
        CallIntegrationOutboxService outbox=mock(CallIntegrationOutboxService.class);var job=job("CALL_ACCEPT_RECOVERY");
        when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,null).poll();
        verify(outbox).retryOrFail(eq(job),any(IllegalStateException.class),eq(Integer.MAX_VALUE));verify(outbox,never()).markCompleted(anyString());
    }

    @Test void acceptanceRecoveryWithInvalidEvidenceStopsForReviewInsteadOfRetryingForever(){
        var outbox=mock(CallIntegrationOutboxService.class);var recovery=mock(CallAcceptanceRecoveryService.class);var job=job("CALL_ACCEPT_RECOVERY");
        when(outbox.claimNextDue()).thenReturn(job).thenReturn(null);
        var failure=new CallAcceptanceEvidence.ReviewRequired("CALL_ACCEPT_ORIGINAL_RECEIPT_MISMATCH");
        doThrow(failure).when(recovery).process(job);
        new CallIntegrationOutboxWorker(outbox,null,null,null,null,null,null,null,null,recovery).poll();
        verify(outbox).retryOrFail(job,failure,1);verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));
        verify(outbox,never()).markCompleted(anyString());
    }
    private CallIntegrationOutboxService.ClaimedJob job(String type) {
        return new CallIntegrationOutboxService.ClaimedJob("J", type, new Document(), 1,
                List.of(), new Document("_id", "J"));
    }
}
