package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import com.vedicmeet.appserver.telephony.ExotelGateway;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real orchestration with fake stores/transports. Datastore atomicity is a separate gate. */
class CallOpeningDeliveryServiceTest {
    CallOpeningAdmissionStore admissions;CallOpeningRingStore rings;AtomicCallOpeningRepository runtime;
    CallOpeningClockRepository clocks;CallIntegrationOutboxService outbox;PushNotificationService push;
    ExotelConsultationDialService pstn;CallAcceptService acceptance;CallOpeningDeliveryService service;
    CallOpeningAdmissionEvidence proof;CallIntegrationOutboxService.ClaimedJob job;Document plan,work,user,cons;
    CallOpeningRingStore.Clock clock;boolean alive;
    @BeforeEach void setup(){
        admissions=mock(CallOpeningAdmissionStore.class);rings=mock(CallOpeningRingStore.class);runtime=mock(AtomicCallOpeningRepository.class);
        clocks=mock(CallOpeningClockRepository.class);outbox=mock(CallIntegrationOutboxService.class);push=mock(PushNotificationService.class);
        pstn=mock(ExotelConsultationDialService.class);acceptance=mock(CallAcceptService.class);
        proof=new CallOpeningAdmissionEvidence(CallOpeningPreparationStore.TYPE+":"+CallOpeningPreparationStoreTest.R+":A","OPEN_ADMISSION:test",
                CallOpeningPreparationStoreTest.R,CallOpeningPreparationStoreTest.U,CallOpeningPreparationStoreTest.C,"A","a".repeat(64),new Date(),"user");
        user=new Document("name","User").append("device",new Document("fcmToken",List.of("test-user")).append("voipToken","test-u-voip"));
        cons=new Document("accountName","Consultant").append("device",new Document("fcmToken",List.of("test-cons")).append("voipToken","test-c-voip"));
        plan=new Document("courier","app").append("needLatency",false)
                .append("userPayload",CallOpeningPayloads.user(proof.roomId(),"user","chat",false,cons,1))
                .append("consultantPayload",CallOpeningPayloads.consultant(proof.roomId(),"user","chat",false,user,1))
                .append("userAudience",CallOpeningPayloads.audience(user,"user")).append("consultantAudience",CallOpeningPayloads.audience(cons,"cons"));
        work=new Document("completedSteps",new ArrayList<String>());
        job=new CallIntegrationOutboxService.ClaimedJob(proof.operationId(),CallOpeningPreparationStore.TYPE,new Document(),1,List.of(),new Document("claimToken","test"));
        clock=new CallOpeningRingStore.Clock(new Document("dueAt",new Date(System.currentTimeMillis()+60000)).append("consultantNotBefore",new Date(1)),new Document(),false);
        alive=true;
        when(admissions.begin(job)).thenReturn(proof);
        when(admissions.current(job,proof)).thenAnswer(i->alive?new CallOpeningAdmissionStore.Current(plan,new Document(),work,new Document()):null);
        when(runtime.admit(proof)).thenReturn(new AtomicCallOpeningRepository.Admission(AtomicCallOpeningRepository.Kind.CREATED,Map.of()));
        when(rings.pending(job,proof)).thenReturn(true);when(rings.schedule(job,proof)).thenReturn(clock);
        when(rings.actor("user",proof.userId())).thenAnswer(i->user);when(rings.actor("cons",proof.consultantId())).thenAnswer(i->cons);
        when(clocks.arm(eq(proof),any())).thenReturn(CallOpeningClockRepository.Result.ARMED);
        when(push.sendCallOpening(any(),any(),any(),any(),any(),anyLong(),anyBoolean())).thenReturn(true);
        when(push.sendVoip(any(),any(),any())).thenReturn(true);
        doAnswer(i->{work.getList("completedSteps",String.class).add(i.getArgument(1));return null;}).when(outbox).markStep(eq(job),anyString());
        service=new CallOpeningDeliveryService(admissions,rings,runtime,clocks,outbox,push,pstn,acceptance);
    }
    @Test void ordinarySourceOrderPendingUserVoipConsultantVoipThenTimer(){
        assertNull(service.process(job));
        var order=inOrder(rings,push,clocks);
        order.verify(rings).pending(job,proof);
        order.verify(push).sendCallOpening(eq("user"),eq("test-user"),eq("Incoming Call"),eq("Consultant is calling you"),any(),anyLong(),eq(false));
        order.verify(push).sendVoip(eq("test-u-voip"),eq("user"),any());
        order.verify(push).sendCallOpening(eq("cons"),eq("test-cons"),eq("Incoming Call"),eq("User is calling you"),any(),anyLong(),eq(false));
        order.verify(push).sendVoip(eq("test-c-voip"),eq("cons"),any());
        order.verify(rings).schedule(job,proof);order.verify(clocks).arm(proof,clock);
        assertEquals(4,work.getList("completedSteps",String.class).size());verifyNoInteractions(pstn);
    }
    @Test void successfulDevicesAreNotRepeatedButFirstAdmissionSentAtIsPreserved(){
        service.process(job);when(rings.read(job,proof)).thenReturn(clock);
        service.process(job);
        verify(push,times(2)).sendCallOpening(any(),any(),any(),any(),argThat(d->d.get("sentAt").equals(proof.startedAt().getTime())),anyLong(),eq(false));
        verify(push,times(2)).sendVoip(any(),any(),any());verify(rings).schedule(job,proof);
    }
    @Test void failedTransportIsRetriedNotMarkedSentButSourceTimerStillScheduled(){
        when(push.sendCallOpening(eq("user"),any(),any(),any(),any(),anyLong(),anyBoolean())).thenReturn(false,true);
        assertEquals("CALL_OPEN_NOTIFICATION_RETRY",assertThrows(IllegalStateException.class,()->service.process(job)).getMessage());
        verify(rings).schedule(job,proof);assertEquals(3,work.getList("completedSteps",String.class).size());
        when(rings.read(job,proof)).thenReturn(clock);assertNull(service.process(job));
        verify(push,times(2)).sendCallOpening(eq("user"),any(),any(),any(),any(),anyLong(),anyBoolean());
        verify(push).sendCallOpening(eq("cons"),any(),any(),any(),any(),anyLong(),anyBoolean());
    }
    @Test void providerExceptionCannotLeakTokenAndStillArmsSourceClock(){
        when(push.sendVoip(eq("test-u-voip"),any(),any())).thenThrow(new IllegalStateException("do-not-persist-provider-detail"));
        var failure=assertThrows(IllegalStateException.class,()->service.process(job));
        assertEquals("CALL_OPEN_NOTIFICATION_RETRY",failure.getMessage());verify(clocks).arm(proof,clock);
    }
    @Test void failedCheckpointIsNotSwallowedAsAPushFailure(){
        doThrow(new IllegalStateException("CALL_OUTBOX_CLAIM_LOST")).when(outbox).markStep(eq(job),anyString());
        assertEquals("CALL_OUTBOX_CLAIM_LOST",assertThrows(IllegalStateException.class,()->service.process(job)).getMessage());
        verify(push,never()).sendVoip(any(),any(),any());verify(rings,never()).schedule(job,proof);
    }
    @Test void latencyDefersConsultantWithoutSleepingAndReusesOriginalDeadline(){
        plan.put("needLatency",true);clock.intent().put("consultantNotBefore",new Date(System.currentTimeMillis()+7000));
        assertEquals(clock.consultantAt(),service.process(job));
        verify(push,never()).sendCallOpening(eq("cons"),any(),any(),any(),any(),anyLong(),anyBoolean());
        when(rings.read(job,proof)).thenReturn(clock);clock.intent().put("consultantNotBefore",new Date(1));
        assertNull(service.process(job));verify(rings).schedule(job,proof);
        verify(push).sendCallOpening(eq("cons"),any(),any(),any(),any(),anyLong(),anyBoolean());
        verify(push).sendCallOpening(eq("user"),any(),any(),any(),any(),anyLong(),anyBoolean());
    }
    @Test void expiredOriginalClockNeverRingsAgainOrSchedulesAnotherMinute(){
        clock.intent().put("dueAt",new Date(1));when(rings.read(job,proof)).thenReturn(clock);
        assertNull(service.process(job));verifyNoInteractions(push,clocks);verify(rings,never()).schedule(job,proof);
    }
    @Test void revokedAndNewlyAddedDevicesDoNotReceiveOriginalAttempt(){
        user.put("device",new Document("fcmToken",List.of("new-device")).append("voipToken","new-voip"));
        service.process(job);verify(push,never()).sendCallOpening(eq("user"),any(),any(),any(),any(),anyLong(),anyBoolean());
        verify(push,never()).sendVoip(any(),eq("user"),any());
        assertEquals(2,work.getList("completedSteps",String.class).stream().filter(s->s.endsWith(":REVOKED")).count());
    }
    @Test void consultantWithoutFcmStillReceivesVoipBecauseVoipIsAlwaysSent(){
        // Node 599ff96: VoIP no longer requires FCM tokens.
        cons.get("device",Document.class).put("fcmToken",List.of());
        plan.get("consultantAudience",Document.class).put("fcm",List.of());
        service.process(job);verify(push).sendVoip(any(),eq("cons"),any());verify(push).sendVoip(any(),eq("user"),any());
        verify(push,never()).sendCallOpening(eq("cons"),any(),any(),any(),any(),anyLong(),anyBoolean());
    }
    @Test void consultantVoipIsSentEvenWhenTheOriginalAdmissionHadNoFcmAndALaterOneAppeared(){
        plan.get("consultantAudience",Document.class).put("fcm",List.of());
        cons.get("device",Document.class).put("fcmToken",List.of("later-device"));
        service.process(job);verify(push).sendVoip(any(),eq("cons"),any());
        // the later device is not part of the admitted audience, so no FCM goes to it
        verify(push,never()).sendCallOpening(eq("cons"),any(),any(),any(),any(),anyLong(),anyBoolean());
        verify(push).sendVoip(any(),eq("user"),any());
    }
    @Test void consultantRingingMarkerIsSetForTheConsultantOnly(){
        var marker=mock(ConsultantRingingMarker.class);service.setRingingMarker(marker);
        service.process(job);
        verify(marker).mark(proof.consultantId(),proof.roomId());verifyNoMoreInteractions(marker);
    }
    @Test void terminalParentStopsAllFurtherEffects(){
        when(push.sendCallOpening(eq("user"),any(),any(),any(),any(),anyLong(),anyBoolean())).thenAnswer(i->{alive=false;return true;});
        assertNull(service.process(job));verify(push,never()).sendVoip(any(),any(),any());verify(rings,never()).schedule(job,proof);
    }
    @Test void expiredLeasePreventsAnyNotification(){
        doThrow(new IllegalStateException("CALL_OUTBOX_CLAIM_LOST")).when(outbox).requireClaim(job);
        assertThrows(IllegalStateException.class,()->service.process(job));verifyNoInteractions(runtime,push,clocks);
    }
    @ParameterizedTest @EnumSource(value=AtomicCallOpeningRepository.Kind.class,names={"BUSY","CONFLICT","RETIRED","EXPIRED","INVALID"})
    void unownedRuntimeCannotCreatePendingOrNotify(AtomicCallOpeningRepository.Kind kind){
        when(runtime.admit(proof)).thenReturn(new AtomicCallOpeningRepository.Admission(kind,Map.of()));
        assertThrows(IllegalStateException.class,()->service.process(job));verify(rings,never()).pending(any(),any());verifyNoInteractions(push,clocks);
    }
    @Test void acceptedRedisResumesOriginalSecondActorInsteadOfReringing(){
        when(runtime.admit(proof)).thenReturn(new AtomicCallOpeningRepository.Admission(AtomicCallOpeningRepository.Kind.ACCEPTED,Map.of("secondAcceptedBy",proof.consultantId())));
        when(acceptance.acceptCall(proof.roomId(),null,proof.consultantId(),null)).thenAnswer(i->{alive=false;return CallAcceptService.AcceptOutcome.PROGRESS_STARTED;});
        assertNull(service.process(job));verify(acceptance).acceptCall(proof.roomId(),null,proof.consultantId(),null);verifyNoInteractions(push,clocks);
    }
    @Test void acceptedWithoutOriginalSecondActorIsReviewNotSuccess(){
        when(runtime.admit(proof)).thenReturn(new AtomicCallOpeningRepository.Admission(AtomicCallOpeningRepository.Kind.ACCEPTED,Map.of()));
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->service.process(job));verifyNoInteractions(acceptance,push);
    }
    @Test void lostClockKeyGetsNewRevisionWithoutNewDeadline(){
        when(rings.read(job,proof)).thenReturn(clock);
        var next=new CallOpeningRingStore.Clock(clock.intent(),new Document("revision",2),false);
        when(clocks.arm(proof,clock)).thenReturn(CallOpeningClockRepository.Result.NEEDS_REVISION);
        when(rings.revise(job,proof,clock)).thenReturn(next);
        assertNull(service.process(job));verify(clocks).arm(proof,next);verify(rings,never()).schedule(job,proof);
        assertEquals(clock.dueAt(),next.dueAt());
    }
    @Test void knownCarrierSidIsRepairedAlertedWithoutConsultantAppRing(){
        plan.put("courier","exotel");
        when(pstn.dial(any(),any(),any(),any(),any(),any())).thenReturn("test-sid");
        when(pstn.ensureBinding(proof.roomId(),proof.userId(),proof.consultantId(),"A","test-sid")).thenReturn(true);
        service.process(job);verify(pstn).ensureBinding(proof.roomId(),proof.userId(),proof.consultantId(),"A","test-sid");
        verify(push).sendCallOpening(eq("user"),any(),eq("Good News!"),any(),argThat(d->"exotel_call_alert".equals(d.get("type"))&&!d.containsKey("sentAt")&&!d.containsKey("autoAccept")),anyLong(),eq(true));
        verify(push,never()).sendCallOpening(eq("cons"),any(),any(),any(),any(),anyLong(),anyBoolean());verify(push,never()).sendVoip(any(),any(),any());
    }
    @Test void unknownCarrierOutcomeDoesNotNotifyOrScheduleNormalClock(){
        plan.put("courier","exotel");when(pstn.dial(any(),any(),any(),any(),any(),any())).thenThrow(new ExotelGateway.SubmissionFailure("EXOTEL_OUTCOME_UNKNOWN",true));
        assertEquals("CALL_OPEN_CARRIER_OUTCOME_REQUIRES_RECONCILIATION",assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->service.process(job)).getMessage());
        verifyNoInteractions(push,clocks);verify(rings,never()).schedule(job,proof);
    }
    @Test void provenMissedPredecessorIsClearedBeforeNewAdmissionOnly(){
        var prior=new Document("attemptId","old").append("terminalId","TERM:old");plan.put("predecessor",prior);
        when(runtime.clearPredecessor(proof,prior)).thenReturn(true);
        service.process(job);var order=inOrder(runtime);order.verify(runtime).clearPredecessor(proof,prior);order.verify(runtime).admit(proof);
    }
    @Test void callbackAdvancedCarrierDeadlineControlsAlertExpiryWithoutRearmingOldClock(){
        plan.put("courier","exotel");
        Date activeDue=new Date(System.currentTimeMillis()+60000);
        var advanced=new CallOpeningRingStore.Clock(new Document("dueAt",new Date(1)),new Document("dueAt",activeDue),true);
        when(rings.read(job,proof)).thenReturn(advanced);
        when(pstn.dial(any(),any(),any(),any(),any(),any())).thenReturn("test-sid");
        when(pstn.ensureBinding(proof.roomId(),proof.userId(),proof.consultantId(),"A","test-sid")).thenReturn(true);
        long before=System.currentTimeMillis();assertNull(service.process(job));
        verify(push).sendCallOpening(eq("user"),any(),any(),any(),any(),longThat(expiry->expiry>before&&expiry<=activeDue.getTime()),eq(true));
        verifyNoInteractions(clocks);verify(rings,never()).schedule(job,proof);assertEquals(new Date(1),advanced.intent().getDate("dueAt"));
    }
    @Test void unreconciledPredecessorCannotDeleteOrRingNewAttempt(){
        plan.put("predecessor",new Document("attemptId","old"));
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->service.process(job));verify(runtime,never()).admit(any());verifyNoInteractions(push);
    }
}

