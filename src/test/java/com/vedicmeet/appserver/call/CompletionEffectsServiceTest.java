package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.Date;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CompletionEffectsServiceTest {
    CallCompletionDeliveryStore store;CallCompletionRuntimeRepository runtime;JavaCallTimerService timers;CallIntegrationOutboxService outbox;SocketEventPublisher events;PushNotificationService push;
    StringRedisTemplate redis;ValueOperations<String,String> values;ObjectProvider<CallQueueService> queues;ObjectProvider<CallLifecycleService> calls;CallQueueService queue;CallLifecycleService lifecycle;
    Document row,user,cons,next;CallIntegrationOutboxService.ClaimedJob job;CallCompletionEffectsService service;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){store=mock(CallCompletionDeliveryStore.class);runtime=mock(CallCompletionRuntimeRepository.class);timers=mock(JavaCallTimerService.class);outbox=mock(CallIntegrationOutboxService.class);
        events=mock(SocketEventPublisher.class);push=mock(PushNotificationService.class);redis=mock(StringRedisTemplate.class);values=mock(ValueOperations.class);queues=mock(ObjectProvider.class);calls=mock(ObjectProvider.class);queue=mock(CallQueueService.class);lifecycle=mock(CallLifecycleService.class);
        when(redis.opsForValue()).thenReturn(values);when(queues.getIfAvailable()).thenReturn(queue);when(calls.getIfAvailable()).thenReturn(lifecycle);
        service=new CallCompletionEffectsService(store,runtime,timers,outbox,events,push,redis,new ObjectMapper(),queues,calls);
        row=new Document("_id","R").append("user_id","U").append("consultant_id","C").append("status","completed").append("used_for","private_call").append("threadId","THREAD")
                .append("timeLap",new Document("startTime",new Date(1_800_000_000_000L)).append("endTime",new Date(1_800_000_120_000L)))
                .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("mode","audio").append("completionEffectsPending",true));
        var proof=CallCompletionEvidence.from(row,new Date(1_800_000_120_000L));row.get("session_info",Document.class).put("completionId",proof.id());
        job=new CallIntegrationOutboxService.ClaimedJob(proof.id(),"CALL_COMPLETION_EFFECTS",proof.binding().append("callEndedBy","user").append("showFirstConsultationAgain",true),1,List.of(),new Document("claimToken","T"));
        when(store.committed(job)).thenAnswer(i->row);user=new Document("name","Caller").append("device",new Document("fcmToken",List.of("fake-user-device")));cons=new Document("_id","C").append("accountName","Consultant").append("device",new Document("fcmToken",List.of("fake-cons-device")));
        when(store.find(Collections.USERS,"U")).thenReturn(user);when(store.find(Collections.CONSULTANTS,"C")).thenReturn(cons);
        when(push.send(any(),any(),any(),any(),any(),any(),anyBoolean(),any())).thenReturn(true);next=new Document("_id","N").append("user_id","NU").append("consultant_id","C");when(store.find(Collections.WAITLISTS,"N")).thenAnswer(i->next);
    }
    @Test void committedCompletionDeliversThreadScopedLeavesBothPushesAndExactPendingCleanup(){service.process(job);
        verify(runtime).clean(argThat(p->"A".equals(p.attemptId())&&"R".equals(p.roomId())));verify(timers).cancelTerminalTimers("R","A");verify(store).deletePending(job);
        Map<String,Object> payload=Map.of("roomId","THREAD","waitlistId","R","callEndedBy","user","isNeedToShowAgainFirstConsultation",true);
        verify(events).emitTerminalToRoom("U","leave_call_room",payload);verify(events).emitTerminalToRoom("C","leave_call_room",payload);
        verify(push).send(eq("cons"),eq("fake-cons-device"),eq("Call Ended"),eq("Caller ended the call"),argThat(d->"session_ended".equals(d.get("type"))&&"R".equals(d.get("sessionId"))),isNull(),eq(false),eq(Map.of()));
        verify(push).send(eq("user"),eq("fake-user-device"),eq("Call Ended"),eq("Consultant ended the call"),any(),isNull(),eq(false),eq(Map.of()));verify(store).finish(job);
    }
    private void noResponseRow(){
        row.put("coupon",new Document("code","OFFER"));
        row.get("session_info",Document.class).put("mode","chat");
        row.put("onCompletion",new Document("endReason","consultant_no_response_35s").append("noResponseCreditAmount",5.83));
    }
    @Test void consultantNoResponseEndCarriesRefundFieldsPersistsTheNoticeAndPushesIt(){noResponseRow();service.process(job);
        Map<String,Object> payload=new java.util.LinkedHashMap<>();payload.put("roomId","THREAD");payload.put("waitlistId","R");payload.put("callEndedBy","user");
        payload.put("isNeedToShowAgainFirstConsultation",true);payload.put("consultantId","C");payload.put("endReason","consultant_no_response_35s");payload.put("refundCoins",5.83);
        payload.put("sameOfferApplies",true);payload.put("consultantName","Consultant");
        verify(events).emitTerminalToRoom("U","leave_call_room",payload);verify(events).emitTerminalToRoom("C","leave_call_room",payload);
        verify(store).saveNoResponseNotice(any(),eq("Consultant Unavailable"),contains("5.83 coins that were deducted have been credited back"),
                argThat(d->"consultant_no_response".equals(d.get("type"))&&"consultant_now".equals(d.get("notificationActions"))&&"ConsultantDetailPage".equals(d.get("screen"))
                        &&"consultant_no_response_R".equals(d.get("notificationId"))&&"5.83".equals(d.get("refundCoins"))&&"true".equals(d.get("sameOfferApplies"))&&"C".equals(d.get("consultantId"))));
        verify(push).send(eq("user"),eq("fake-user-device"),eq("Consultant Unavailable"),contains("same offer will still apply"),
                argThat(d->"consultant_no_response".equals(d.get("type"))),isNull(),eq(false),eq(Map.of()));
        verify(push,never()).send(eq("user"),any(),eq("Call Ended"),any(),any(),any(),anyBoolean(),any());
    }
    @Test void noResponseEndKeepsTheConsultantCallEndedPushOnAudio(){noResponseRow();row.get("session_info",Document.class).put("mode","audio");service.process(job);
        verify(push).send(eq("cons"),eq("fake-cons-device"),eq("Call Ended"),eq("Caller ended the call"),any(),isNull(),eq(false),eq(Map.of()));
        verify(push,never()).send(eq("user"),any(),eq("Call Ended"),any(),any(),any(),anyBoolean(),any());}
    @Test void wholeCoinRefundIsFormattedWithoutDecimalsAndNoticeStepIsNotRepeated(){noResponseRow();row.get("onCompletion",Document.class).put("noResponseCreditAmount",10.0);
        when(outbox.stepCompleted(eq(job),eq("no-response-notice"))).thenReturn(true);service.process(job);
        verify(store,never()).saveNoResponseNotice(any(),any(),any(),any());
        verify(push).send(eq("user"),any(),eq("Consultant Unavailable"),contains("the 10 coins that were deducted"),any(),isNull(),eq(false),eq(Map.of()));}
    @Test void ordinaryCompletionNeverWritesTheNoResponseNotice(){service.process(job);verify(store,never()).saveNoResponseNotice(any(),any(),any(),any());
        verify(push,never()).send(any(),any(),eq("Consultant Unavailable"),any(),any(),any(),anyBoolean(),any());}
    @Test void runtimeFailureCannotCheckpointClocksOrPushAsDone(){doThrow(new IllegalStateException("runtime owner changed")).when(runtime).clean(any());assertThrows(IllegalStateException.class,()->service.process(job));verifyNoInteractions(timers,events,push);verify(store,never()).finish(any());}
    @Test void failedPushIsRetriedWithoutRerunningMoneyOrPretendingDeliverySucceeded(){when(push.send(eq("cons"),any(),any(),any(),any(),any(),anyBoolean(),any())).thenReturn(false);
        assertThrows(IllegalStateException.class,()->service.process(job));verify(outbox,never()).markStep(eq(job),startsWith("push-cons-"));verify(store,never()).finish(any());}
    @Test void recordedRuntimeAndLeaveStepsAreNotRepeatedOnNotificationRetry(){when(outbox.stepCompleted(eq(job),argThat(s->List.of("runtime","clocks","pending-record","user-leave","cons-leave").contains(s)))).thenReturn(true);
        service.process(job);verifyNoInteractions(runtime,timers,events);verify(store,never()).deletePending(any());verify(push,times(2)).send(any(),any(),any(),any(),any(),any(),anyBoolean(),any());}
    @Test void newAuthorityIsRetiredWithoutDeletingAnyHashOrNotifyingWrongSession(){when(store.committed(job)).thenThrow(new CallCompletionDeliveryStore.Superseded());service.process(job);verifyNoInteractions(runtime,timers,events,push);verify(outbox).updateWork(job,"retiredReason","ORIGINAL_COMPLETION_SUPERSEDED");}
    @Test void systemGraceUsesOriginalCompletionTimeNotRetryTime(){job.payload().put("callEndedBy","system");service.process(job);verify(store).scheduleGrace(job,new Date(1_800_000_150_000L));verifyNoInteractions(queue,lifecycle);}
    @Test void savedSelectionIsNotReplacedByANewerQueueCandidate(){job.raw().put("work",new Document("selection",new Document("kind","CALL").append("roomId","N").append("userId","NU").append("callMode","audio")));
        service.process(job);verifyNoInteractions(queue);verify(values,never()).get(anyString());verify(lifecycle).initiateCallAs("system","NU","C","N","audio");}
    @Test void pendingSessionPrecedesQueueAndOnlyObservedCacheValueCanBeRemoved(){when(values.get("ncache:sessions:C")).thenReturn("\"N\"");service.process(job);verifyNoInteractions(queue);
        verify(redis).execute(any(DefaultRedisScript.class),eq(List.of("ncache:sessions:C")),eq("\"N\""));verify(redis,never()).delete(anyString());verify(lifecycle).initiateCallAs("system","NU","C","N","session");}
    @Test void foreignPendingSessionIsNotDeletedOrInitiated(){when(values.get(anyString())).thenReturn("N");next.put("session_info",new Document("callOwner","node"));assertThrows(IllegalStateException.class,()->service.process(job));verify(redis,never()).execute(any(DefaultRedisScript.class),anyList(),anyString());verifyNoInteractions(lifecycle);}
    @Test void ordinaryNextCallerIsAlwaysSystemDespiteSelectorRole(){var n=new CallQueueService.NextCaller();n.userId="NU";n.consultantId="C";n.roomId="N";n.callMode="chat";n.callBy="cons";when(queue.sendCallNotificationToNextUser(cons)).thenReturn(n);
        service.process(job);verify(lifecycle).initiateCallAs("system","NU","C","N","chat");}
    @Test void liveEventCompletionUsesItsNamespaceAndNeverEntersPrivateQueue(){row.put("used_for","live_event");service.process(job);verify(events).emitTerminalToRoom(eq("live_event"),eq("U"),eq("session_ended_leave_chat"),any());verify(events).emitTerminalToRoom(eq("live_event"),eq("C"),eq("session_ended_leave_chat"),any());verifyNoInteractions(queue,lifecycle);}
    @Test void alreadyFinishedReceiptDoesNotRepeatAnyDelivery(){row.get("session_info",Document.class).put("completionEffectsPending",false);service.process(job);verifyNoInteractions(runtime,timers,events,push,redis);verify(store,never()).finish(any());}
    @Test void ordinaryCompletionCannotFinishWithoutItsDurableBusyAccounting(){service.process(job);var order=inOrder(store);order.verify(store).recordBusy(job);order.verify(store).finish(job);}
    @Test void reportingFailureRetainsDeliveryForRetryWithoutRepeatingMoney(){doThrow(new IllegalStateException("injected daily metrics failure")).when(store).recordBusy(job);
        assertThrows(IllegalStateException.class,()->service.process(job));verify(store,never()).finish(any());verify(outbox,never()).markStep(job,"busy-accounting");
        verify(events).emitTerminalToRoom(eq("U"),eq("leave_call_room"),any());verify(events).emitTerminalToRoom(eq("C"),eq("leave_call_room"),any());}
    @Test void internalCompletionReceiptsDoNotLeakIntoTheLiveEventPayload(){
        row.put("used_for","live_event");row.get("session_info",Document.class).append("completionBusyId",job.id()).append("completionEffectsRevision",4L).append("postCallId","internal-post").append("postCallPending",true).append("postCallRevision",2L);service.process(job);
        verify(events).emitTerminalToRoom(eq("live_event"),eq("U"),eq("session_ended_leave_chat"),argThat(payload->{
            if(!(payload instanceof Map<?,?> fields))return false;
            Document exposed=((Document)fields.get("waitlist")).get("session_info",Document.class);
            return List.of("completionId","completionBusyId","completionEffectsPending","completionEffectsRevision","postCallId","postCallPending","postCallRevision").stream().noneMatch(exposed::containsKey);
        }));assertTrue(row.get("session_info",Document.class).containsKey("completionBusyId"),"Payload filtering must not erase the server receipt");
    }
}
