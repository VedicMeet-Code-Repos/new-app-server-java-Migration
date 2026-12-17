package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.InteraktClient;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallTerminalEffectsServiceTest {
    MongoCallTerminalStore store;AtomicCallTerminalRepository redis;JavaCallTimerService timers;CallIntegrationOutboxService outbox;
    SocketEventPublisher events;PushNotificationService push;InteraktClient interakt;MongoTemplate mongo;
    ObjectProvider<CallQueueService> queue;ObjectProvider<CallLifecycleService> lifecycle;CallTerminalEffectsService service;
    Document intent,row,actor;CallIntegrationOutboxService.ClaimedJob job;
    @ParameterizedTest @EnumSource(value=CallTerminalPolicy.Kind.class,names={"SESSION_CANCEL","SESSION_END"})
    void scheduledTerminalKeepsSourceEndedByAndUsesTheChatThreadInBothLeaveEvents(CallTerminalPolicy.Kind kind){
        var request=new MongoCallTerminalStore.Request(kind,"R","U","C","A",null,"C","session",false,null,null);
        intent=MongoCallTerminalStoreTest.toIntent(request).append("state","COMMITTED").append("result",new Document("status","completed").append("redisStatus","completed")
                .append("outcome","SESSION_ENDED").append("sessionSettlement",true));
        row.put("status","completed");row.put("threadId","THREAD");row.get("session_info",Document.class).put("terminalIntentId",intent.get("_id"));
        job=job("CALL_TERMINAL_EFFECTS",new Document("intentId",intent.get("_id")),List.of(),new Document());
        service.effects(job);Map<String,Object> expected=Map.of("roomId","THREAD","waitlistId","R","callEndedBy",kind.endedBy(),"isNeedToShowAgainFirstConsultation",false);
        verify(events).emitTerminalToRoom("U","leave_call_room",expected);verify(events).emitTerminalToRoom("C","leave_call_room",expected);
        verify(events,times(2)).emitTerminalToRoom(any(),any(),any());verifyNoInteractions(push,interakt);
        verify(store).deleteScheduledInitiation(intent.getString("_id"),job);
    }
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        store=mock(MongoCallTerminalStore.class);redis=mock(AtomicCallTerminalRepository.class);timers=mock(JavaCallTimerService.class);
        outbox=mock(CallIntegrationOutboxService.class);events=mock(SocketEventPublisher.class);push=mock(PushNotificationService.class);interakt=mock(InteraktClient.class);
        mongo=mock(MongoTemplate.class);queue=mock(ObjectProvider.class);lifecycle=mock(ObjectProvider.class);
        service=new CallTerminalEffectsService(store,redis,timers,outbox,events,push,interakt,mongo,queue,lifecycle,mock(CallTerminalScheduledContinuation.class));
        var r=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A",null,"C","call",false,null,null);
        intent=MongoCallTerminalStoreTest.toIntent(r);intent.put("state","COMMITTED");intent.put("result",new Document("status","canceled").append("redisStatus","cancelled")
                .append("outcome","CANCELLED").append("cancelledBy","consultant").append("flagConsultant",true));
        row=CallTerminalPolicyTest.row("canceled");row.get("session_info",Document.class).put("terminalIntentId",intent.get("_id"));
        when(store.find(anyString())).thenAnswer(inv->intent);when(store.waitlist("R")).thenAnswer(inv->row);when(redis.finish(any(),any(),any(),any(),any())).thenReturn(true);
        when(redis.deleteSettledSession(any(),any(),any())).thenReturn(true);
        job=job("CALL_TERMINAL_EFFECTS",new Document("intentId",intent.get("_id")),List.of(),new Document());
        MongoCollection<Document> collection=mock(MongoCollection.class);FindIterable<Document> found=mock(FindIterable.class);
        when(mongo.getCollection(anyString())).thenReturn(collection);when(collection.find(any(Bson.class))).thenReturn(found);when(found.first()).thenAnswer(inv->actor);
        actor=new Document("device",new Document("fcmToken",List.of("fake-device-one","fake-device-two")))
                .append("details",new Document("phone","7000000001").append("consultant_id","source-consultant"));
    }
    CallIntegrationOutboxService.ClaimedJob job(String type,Document payload,List<String> completed,Document work){return new CallIntegrationOutboxService.ClaimedJob("J",type,payload,1,completed,new Document("claimToken","lease-A").append("work",work));}
    @Test void cleanupPrecedesSocketDeliveryAndUnblockUsesFencedTransaction(){
        service.effects(job);var order=inOrder(redis,timers,events,store);
        order.verify(store).find(intent.getString("_id"));order.verify(store).waitlist("R");order.verify(redis).finish(intent.getString("_id"),"R","A","C","cancelled");
        order.verify(timers).cancelTerminalTimers("R","A");order.verify(events).emitTerminalToRoom("C","app_action",Map.of("action","call_missed","data",Map.of()));
        order.verify(events).emitTerminalToRoom("U","call_canceled",Map.of("roomId","R","status","cancelled","cancelledBy","consultant","consultantId","C"));
        order.verify(events).emitTerminalToRoom("C","call_canceled",Map.of("roomId","R","status","cancelled","cancelledBy","consultant"));order.verify(store).finishEffects(intent.getString("_id"),job);
        verifyNoInteractions(push,interakt);verify(store,never()).commit(any(),any());
    }
    @Test void unsuccessfulRedisFinalizationCannotClearTimersOrEmitOrUnblock(){
        when(redis.finish(any(),any(),any(),any(),any())).thenReturn(false);assertThrows(IllegalStateException.class,()->service.effects(job));
        verifyNoInteractions(timers,events);verify(store,never()).finishEffects(anyString(),any());verify(outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());
    }
    @Test void transportFailureLeavesPendingAndSuccessfulEarlierStepsCheckpointed(){
        doThrow(new IllegalStateException("transport unavailable")).when(events).emitTerminalToRoom(eq("U"),eq("call_canceled"),any());
        assertThrows(IllegalStateException.class,()->service.effects(job));verify(outbox).markStep(job,"redis-terminal");verify(outbox).markStep(job,"timer-cleanup");verify(outbox).markStep(job,"cons-action");
        verify(outbox,never()).markStep(job,"user-canceled");verify(store,never()).finishEffects(anyString(),any());
    }
    @Test void replaySkipsAcknowledgedEffectsRatherThanReleasingAReplacementLease(){
        when(outbox.stepCompleted(job,"redis-terminal")).thenReturn(true);when(outbox.stepCompleted(job,"timer-cleanup")).thenReturn(true);
        when(outbox.stepCompleted(job,"cons-action")).thenReturn(true);service.effects(job);verifyNoInteractions(redis,timers);verify(events,never()).emitTerminalToRoom(eq("C"),eq("app_action"),any());
    }
    @ParameterizedTest @ValueSource(strings={"owner","attempt","intent","status"}) void changedBindingCannotReceiveOldTerminalSockets(String mutation){
        Document info=row.get("session_info",Document.class);switch(mutation){case "owner"->info.put("callOwner","node");case "attempt"->info.put("callAttemptId","B");case "intent"->info.put("terminalIntentId","OTHER");case "status"->row.put("status","progress");}
        assertThrows(IllegalStateException.class,()->service.effects(job));verifyNoInteractions(redis,timers,events);verify(store,never()).finishEffects(anyString(),any());
    }
    @Test void alreadyFinishedIntentDoesNotReemit(){intent.put("effectsCompleted",true);service.effects(job);verifyNoInteractions(redis,timers,events);}
    @Test void incompleteIntentCannotEmitOrNotify(){intent.put("state","PENDING");assertThrows(IllegalStateException.class,()->service.effects(job));assertThrows(IllegalStateException.class,()->service.notification(job));verifyNoInteractions(redis,timers,events,push);}
    @Test void lostOutboxClaimCannotBeginEffects(){doThrow(new IllegalStateException("claim lost")).when(outbox).requireClaim(job);assertThrows(IllegalStateException.class,()->service.effects(job));verifyNoInteractions(store,redis,timers,events);}
    @Test void missedBothKeepsRedisMissedEvenThoughMongoHelperUltimatelyCanceled(){
        intent.put("kind","MISS");intent.put("result",new Document("status","canceled").append("redisStatus","missed").append("outcome","MISSED_BOTH"));
        service.effects(job);verify(redis).finish(intent.getString("_id"),"R","A","C","missed");
        verify(events).emitTerminalToRoom("U","call_missed",Map.of("roomId","R","message","Call was not answered","consultantId","C"));
        verify(events).emitTerminalToRoom("C","call_missed",Map.of("roomId","R","message","Call was not answered"));
    }
    @Test void consultantMissEmitsOnlySourceUserEventAndConsultantAction(){
        row.put("status","missed");intent.put("kind","MISS");intent.put("result",new Document("status","missed").append("redisStatus","missed").append("outcome","CONSULTANT_MISSED"));
        service.effects(job);verify(events,times(2)).emitTerminalToRoom(any(),any(),any());verify(events).emitTerminalToRoom("U","call_missed",Map.of("roomId","R","message","Consultant missed the call","consultantId","C"));
    }
    @Test void notificationUsesFreshDeviceTokensAndFingerprintOnlyCheckpoints(){
        Document p=new Document("intentId",intent.get("_id")).append("actorId","U").append("role","user").append("title","Vedic Meet").append("body","test message")
                .append("data",new Document("screen","order-history")).append("pushType","user").append("style","fcm");job=job("CALL_TERMINAL_NOTIFICATION",p,List.of(),new Document());
        when(push.sendNotificationAndCons(any(),any(),any(),any(),any(),any())).thenReturn(true);service.notification(job);
        verify(push).sendNotificationAndCons("user","fake-device-one","test message",new Document("screen","order-history"),"Vedic Meet","user");
        verify(outbox,times(2)).markStep(eq(job),argThat(s->s.matches("device-[a-f0-9]{64}") && !s.contains("fake-device")));
        assertFalse(job.payload().toJson().contains("fake-device"));verifyNoInteractions(events,timers,redis);
    }
    @Test void falsePushResultRemainsRetryableAndNeverAcknowledged(){
        job=job("CALL_TERMINAL_NOTIFICATION",new Document("intentId",intent.get("_id")).append("actorId","U").append("role","user").append("style","direct").append("title","Vedic Meet").append("body","test"),List.of(),new Document());
        assertThrows(IllegalStateException.class,()->service.notification(job));verify(outbox,never()).markStep(eq(job),any());
        verify(push).send("user","fake-device-one","Vedic Meet","test",Map.of(),null,true,Map.of());
    }
    @Test void removedDeviceIsNotSentAnOldStoredToken(){actor=new Document();service.notification(job("CALL_TERMINAL_NOTIFICATION",new Document("intentId",intent.get("_id")).append("actorId","U").append("role","user"),List.of(),new Document()));verifyNoInteractions(push);}
    @Test void interaktUsesSourceEventNameAndFreshUserDetails(){job=job("CALL_TERMINAL_INTERAKT",new Document("intentId",intent.get("_id")).append("userId","U"),List.of(),new Document());service.interakt(job);
        verify(interakt).queueInteraktEvent("missed_consultation_by_user","U","7000000001",Map.of("consultant_id","source-consultant"),null);verify(outbox).markStep(job,"interakt");}
    @Test void interaktFailureIsNotCheckpointed(){job=job("CALL_TERMINAL_INTERAKT",new Document("intentId",intent.get("_id")).append("userId","U"),List.of(),new Document());
        doThrow(new IllegalStateException("not configured")).when(interakt).queueInteraktEvent(any(),any(),any(),any(),isNull());assertThrows(IllegalStateException.class,()->service.interakt(job));verify(outbox,never()).markStep(eq(job),any());}
    @Test void nextCallerReusesSavedSelectionAndOverridesCallByToSystem(){
        intent.put("effectsCompleted",true);intent.get("result",Document.class).put("nextUser",true);CallLifecycleService calls=mock(CallLifecycleService.class);when(lifecycle.getIfAvailable()).thenReturn(calls);
        job=job("CALL_TERMINAL_NEXT_USER",new Document("intentId",intent.get("_id")),List.of(),new Document("selection",new Document("roomId","N").append("userId","NU").append("consultantId","C").append("callMode","audio")));
        service.nextUser(job);verifyNoInteractions(queue);verify(calls).initiateCallAs("system","NU","C","N","audio");verify(outbox).markStep(job,"next-user");
    }
    @Test void missingQueueWiringFailsInsteadOfDroppingContinuation(){intent.put("effectsCompleted",true);intent.get("result",Document.class).put("nextUser",true);assertThrows(IllegalStateException.class,()->service.nextUser(job));verify(outbox,never()).markStep(eq(job),any());}
    @Test void noNextCallerIsCheckpointedWithoutInventingACall(){intent.put("effectsCompleted",true);intent.get("result",Document.class).put("nextUser",true);
        CallQueueService selector=mock(CallQueueService.class);when(queue.getIfAvailable()).thenReturn(selector);service.nextUser(job);verify(outbox).updateWork(job,"selection",new Document());verifyNoInteractions(lifecycle);verify(outbox).markStep(job,"next-user");}
    @Test void scheduledMissLeavesMobileChatThreadAndStagesNextCallerWithoutUserCancelOrMissEvents(){
        intent.put("kind","MISS");intent.get("result",Document.class).put("sessionSettlement",true);intent.get("result",Document.class).put("status","completed");
        intent.get("result",Document.class).put("redisStatus","completed");row.put("status","completed");row.put("threadId","CHAT-THREAD");
        service.effects(job);verify(events).emitTerminalToRoom("U","leave_call_room",Map.of("roomId","CHAT-THREAD","waitlistId","R","callEndedBy","cons","isNeedToShowAgainFirstConsultation",false));
        verify(events).emitTerminalToRoom(eq("C"),eq("leave_call_room"),any());verify(events,times(2)).emitTerminalToRoom(any(),any(),any());
        verify(store).deleteScheduledInitiation(intent.getString("_id"),job);verify(store).finishEffects(intent.getString("_id"),job);
    }
    @Test void scheduledEndedPushIsDataOnlyAndCarriesFreshSentAt(){
        job=job("CALL_TERMINAL_NOTIFICATION",new Document("intentId",intent.get("_id")).append("actorId","U").append("role","user").append("style","data-only")
                .append("title","Call Ended").append("body","Consultant ended the call").append("data",new Document("type","session_ended").append("sessionId","R")),List.of(),new Document());
        when(push.send(any(),any(),any(),any(),any(),isNull(),eq(false),any())).thenReturn(true);service.notification(job);
        verify(push).send(eq("user"),eq("fake-device-one"),eq("Call Ended"),eq("Consultant ended the call"),argThat(m->m.containsKey("sentAt") && "R".equals(m.get("sessionId"))),isNull(),eq(false),eq(Map.of()));
    }
}
