package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ScheduledSessionRejoinServiceTest {
    ScheduledSessionRejoinStore store;ScheduledSessionRejoinRedis redis;CallIntegrationOutboxService outbox;PushNotificationService push;ScheduledSessionRejoinService service;
    Document row;CallIntegrationOutboxService.ClaimedJob job;ScheduledSessionRejoinRedis.Runtime ready;
    static Document row(){Document row=new Document("_id","R").append("used_for","session").append("status","progress").append("user_id","U").append("consultant_id","C").append("threadId","THREAD")
            .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("sessionMeta",new Document("mode","chat")));
        String id=ScheduledSessionRejoinStore.operationId(ScheduledSessionRejoinStore.binding(row));
        row.get("session_info",Document.class).put("scheduledRejoin",new Document("id",id).append("state","READY").append("payload",new Document("callerName","Caller")));return row;}
    @BeforeEach void setup(){store=mock(ScheduledSessionRejoinStore.class);redis=mock(ScheduledSessionRejoinRedis.class);outbox=mock(CallIntegrationOutboxService.class);push=mock(PushNotificationService.class);
        service=new ScheduledSessionRejoinService(store,redis,outbox,push);row=row();String id=ScheduledSessionRejoinStore.op(row).getString("id");
        job=new CallIntegrationOutboxService.ClaimedJob(id,"CALL_SESSION_REJOIN",ScheduledSessionRejoinStore.binding(row).append("operationId",id),1,List.of(),new Document("claimToken","T"));
        when(store.observe(job)).thenAnswer(i->row);when(store.actor("cons","C")).thenReturn(new Document("device",new Document("fcmToken",List.of("fake-device"))));
        ready=new ScheduledSessionRejoinRedis.Runtime("READY",new Date(System.currentTimeMillis()+120_000),new Date(System.currentTimeMillis()+61_000),"");
        when(redis.publish(any())).thenReturn(ready);when(push.send(any(),any(),any(),any(),any(),any(),anyBoolean(),any())).thenReturn(true);
    }
    @Test void originalEntryOnlyPreparesDurableWorkWithoutOrdinaryInitiation(){service.initiate(row,"C");verify(store).prepare(row,"C");verifyNoInteractions(redis,outbox,push);}
    @Test void readyRecoveryNeverAddsAnotherMinuteOrRecreatesAnyClock(){assertFalse(service.process(job));verify(redis,never()).begin(any());verify(store,never()).ready(any(),any());
        verify(push).send(eq("cons"),eq("fake-device"),eq("Incoming Call"),eq("Caller is calling you"),any(),isNull(),eq(true),eq(Map.of("ttl","45s")));verify(outbox).markStep(eq(job),anyString());}
    @Test void prepareRuntimeAndMongoArmMustPrecedePublishingAndPush(){ScheduledSessionRejoinStore.op(row).put("state","PENDING");var arming=new ScheduledSessionRejoinRedis.Runtime("ARMING",ready.durationDueAt(),ready.missedDueAt(),"");
        when(redis.begin(row)).thenReturn(arming);doAnswer(i->{ScheduledSessionRejoinStore.op(row).put("state","READY");return null;}).when(store).ready(job,arming);
        assertFalse(service.process(job));var order=inOrder(redis,store,push);order.verify(redis).begin(row);order.verify(store).ready(job,arming);order.verify(redis).publish(row);
        order.verify(store).actor("cons","C");order.verify(redis).publish(row);order.verify(push).send(any(),any(),any(),any(),any(),any(),anyBoolean(),any());}
    @Test void unknownRedisCommitCannotPublishOrNotify(){ScheduledSessionRejoinStore.op(row).put("state","PENDING");when(redis.begin(row)).thenThrow(new IllegalStateException("unknown Redis outcome"));
        assertThrows(IllegalStateException.class,()->service.process(job));verifyNoInteractions(push);verify(store,never()).ready(any(),any());verify(redis,never()).publish(any());}
    @Test void failedMongoArmingCannotRingAnUnreadySession(){ScheduledSessionRejoinStore.op(row).put("state","PENDING");var arming=new ScheduledSessionRejoinRedis.Runtime("ARMING",ready.durationDueAt(),ready.missedDueAt(),"");
        when(redis.begin(row)).thenReturn(arming);doThrow(new IllegalStateException("unknown Mongo commit")).when(store).ready(job,arming);assertThrows(IllegalStateException.class,()->service.process(job));verifyNoInteractions(push);verify(redis,never()).publish(any());}
    @Test void watchdogFinishesRedisAcceptanceEvenIfTheDeviceNeverRetries(){var accepted=new ScheduledSessionRejoinRedis.Runtime("ACCEPTED",ready.durationDueAt(),ready.missedDueAt(),"C");when(redis.publish(row)).thenReturn(accepted);
        assertTrue(service.process(job));verify(store).accepted(job,accepted);verifyNoInteractions(push);}
    @Test void failedPushCannotBeCheckpointedAsDelivered(){when(push.send(any(),any(),any(),any(),any(),any(),anyBoolean(),any())).thenReturn(false);assertThrows(IllegalStateException.class,()->service.process(job));verify(outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());}
    @Test void previouslyDeliveredDevicesAreNotRungAgainOnOrdinaryRecovery(){when(outbox.stepCompleted(eq(job),anyString())).thenReturn(true);assertFalse(service.process(job));verifyNoInteractions(push);verify(redis,never()).begin(any());}
    @Test void noDevicesStillWaitsForOriginalMissedTimerInsteadOfCompletingTheWatchdog(){when(store.actor("cons","C")).thenReturn(new Document());assertFalse(service.process(job));verifyNoInteractions(push);}
    @Test void knownCompletedOrSupersededCallRetiresOldWorkWithoutRuntimeEffects(){row=null;assertTrue(service.process(job));verifyNoInteractions(redis,push);}
    @Test void originalDeadlineIsNotRestartedAfterLateRecovery(){ready=new ScheduledSessionRejoinRedis.Runtime("READY",new Date(1),new Date(1),"");when(redis.publish(row)).thenReturn(ready);assertFalse(service.process(job));verifyNoInteractions(push);verify(redis,never()).begin(any());}
    @Test void expiredBillingClockIsNeverRecreatedAndOriginalExpiryWorkIsReleased(){ScheduledSessionRejoinStore.op(row).put("state","PENDING");when(redis.begin(row)).thenReturn(new ScheduledSessionRejoinRedis.Runtime("EXPIRED",null,null,null));
        assertTrue(service.process(job));verify(store).expired(job);verifyNoInteractions(push);verify(store,never()).ready(any(),any());}
    @TestFactory List<DynamicTest> payloadAndSourceDeliveryRemainPinned()throws Exception{
        var mapper=new ObjectMapper();com.fasterxml.jackson.databind.JsonNode fixtures;try(var stream=getClass().getResourceAsStream("/scheduled-rejoin-node-735a12d.json")){fixtures=mapper.readTree(stream);}
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",fixtures.path("sourceCommit").asText());List<DynamicTest> tests=new ArrayList<>();
        for(var f:fixtures.path("cases"))tests.add(DynamicTest.dynamicTest(f.path("mode").asText()+"/"+f.path("name").asText()+"/"+f.path("image").asText(),()->{
            var row=row();row.get("session_info",Document.class).get("sessionMeta",Document.class).put("mode",f.path("mode").asText());
            var user=new Document("name",f.path("name").asText()).append("profileImage",f.path("image").asText()).append("userId","PUBLIC-U");
            var payload=ScheduledSessionRejoinStore.payload(row,user,new Date(fixtures.path("now").asLong()));
            for(var effect:f.path("expected").path("effects")){
                if("pending".equals(effect.path("kind").asText())){assertEquals(effect.path("record").path("consultantPayload"),mapper.valueToTree(payload));assertTrue(effect.path("record").path("userPayload").isNull());assertTrue(effect.path("record").path("isAcceptedByUser").asBoolean());}
                if("push".equals(effect.path("kind").asText())){assertEquals("cons",effect.path("input").path("userType").asText());assertEquals(45,effect.path("input").path("ttl").asInt());}
                if("extend".equals(effect.path("kind").asText())){assertEquals("R:duration",effect.path("key").asText());assertEquals(60,effect.path("seconds").asInt());}
                if("timer".equals(effect.path("kind").asText()))assertEquals("session",effect.path("payload").path("args").path("callType").asText());
            }
        }));assertEquals(12,tests.size());return tests;
    }
}
