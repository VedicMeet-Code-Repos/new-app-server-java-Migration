package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallTerminalScheduledContinuationTest {
    MongoCallTerminalStore store;CallIntegrationOutboxService outbox;MongoTemplate mongo;StringRedisTemplate redis;ValueOperations<String,String> values;
    ObjectProvider<CallQueueService> queues;ObjectProvider<CallLifecycleService> calls;CallQueueService queue;CallLifecycleService lifecycle;
    CallTerminalScheduledContinuation service;Document intent,row,next,consultant;String cached;
    CallIntegrationOutboxService.ClaimedJob job;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        store=mock(MongoCallTerminalStore.class);outbox=mock(CallIntegrationOutboxService.class);mongo=mock(MongoTemplate.class);redis=mock(StringRedisTemplate.class);values=mock(ValueOperations.class);
        queues=mock(ObjectProvider.class);calls=mock(ObjectProvider.class);queue=mock(CallQueueService.class);lifecycle=mock(CallLifecycleService.class);
        when(queues.getIfAvailable()).thenReturn(queue);when(calls.getIfAvailable()).thenReturn(lifecycle);when(redis.opsForValue()).thenReturn(values);when(values.get(anyString())).thenAnswer(i->cached);
        service=new CallTerminalScheduledContinuation(store,outbox,mongo,redis,new ObjectMapper(),queues,calls);
        intent=MongoCallTerminalStoreTest.toIntent(ScheduledTerminalSettlementTest.request());intent.put("state","COMMITTED");intent.put("sessionRuntimeEffectsCompleted",true);intent.put("result",new Document("sessionSettlement",true));
        row=new Document("status","completed").append("user_id","U").append("consultant_id","C").append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("terminalIntentId",intent.get("_id")));
        when(store.find(anyString())).thenAnswer(i->intent);when(store.waitlist("R")).thenAnswer(i->row);
        next=new Document("_id","N").append("user_id","NU").append("consultant_id","C");consultant=new Document("_id","C").append("sessionsStatus",new Document("isChatLive",true));
        when(mongo.getCollection(anyString())).thenAnswer(i->{MongoCollection<Document> collection=mock(MongoCollection.class);FindIterable<Document> found=mock(FindIterable.class);
            when(collection.find(any(Bson.class))).thenReturn(found);when(found.first()).thenAnswer(call->Collections.CONSULTANTS.equals(i.getArgument(0))?consultant:next);return collection;});
        var selection=new CallQueueService.NextCaller();selection.callBy="cons";selection.userId="NU";selection.consultantId="C";selection.roomId="N";selection.callMode="chat";
        when(queue.sendCallNotificationToNextUser(any())).thenReturn(selection);
        job=job(new Document());
    }
    CallIntegrationOutboxService.ClaimedJob job(Document work){return new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_SESSION_NEXT",new Document("intentId",intent.get("_id")),1,List.of(),new Document("claimToken","T").append("work",work));}
    @Test void sourceNextCallerUsesSystemAndPenaltyOnlyAfterNextCallAttempt(){
        service.process(job);var order=inOrder(outbox,lifecycle,store);
        order.verify(outbox).updateWork(job,"selection",new Document("roomId","N").append("userId","NU").append("consultantId","C").append("callMode","chat"));
        order.verify(lifecycle).initiateCallAs("system","NU","C","N","chat");order.verify(store).finishScheduledEffects(intent.getString("_id"),job);
        verify(redis,never()).delete(anyString());
    }
    @Test void pendingScheduledCacheTakesPrecedenceAndIsRemovedOnlyIfStillObservedValue(){
        cached="\"N\"";service.process(job);verifyNoInteractions(queue);verify(lifecycle).initiateCallAs("system","NU","C","N","session");
        verify(redis).execute(any(DefaultRedisScript.class),eq(List.of("ncache:sessions:C")),eq("\"N\""));verify(redis,never()).delete(anyString());
    }
    @Test void newerCacheValueDoesNotChangeSavedCallerOrGetBlindlyDeleted(){
        job=job(new Document("selection",new Document("cacheValue","OLD").append("roomId","N").append("userId","NU").append("consultantId","C").append("callMode","session")));
        cached="NEW";service.process(job);verifyNoInteractions(queue);verify(values,never()).get(anyString());
        verify(redis).execute(any(DefaultRedisScript.class),eq(List.of("ncache:sessions:C")),eq("OLD"));verify(lifecycle).initiateCallAs("system","NU","C","N","session");
    }
    @Test void missingCachedWaitlistDoesNotFallbackToPrivateQueue(){cached="N";next=null;service.process(job);verifyNoInteractions(queue,lifecycle);verify(store).finishScheduledEffects(intent.getString("_id"),job);}
    @Test void noEligibleNextCallerStillFinishesSourcePenaltyStage(){when(queue.sendCallNotificationToNextUser(any())).thenReturn(null);service.process(job);
        verify(outbox).updateWork(job,"selection",new Document());verifyNoInteractions(lifecycle);verify(store).finishScheduledEffects(intent.getString("_id"),job);}
    @Test void replayKeepsSavedSelectionAndDoesNotSelectAnotherCaller(){job=job(new Document("selection",new Document("roomId","SAVED").append("userId","SU").append("consultantId","C").append("callMode","audio")));
        service.process(job);verifyNoInteractions(queue);verify(lifecycle).initiateCallAs("system","SU","C","SAVED","audio");verify(values,never()).get(any());}
    @Test void acknowledgedNextCallIsNotRepeatedWhileRecoveringPenalty(){when(outbox.stepCompleted(job,"next-call")).thenReturn(true);service.process(job);verifyNoInteractions(lifecycle);verify(store).finishScheduledEffects(intent.getString("_id"),job);}
    @Test void transientInitiationFailureKeepsCheckpointAndDoesNotApplyPenaltyPrematurely(){doThrow(new IllegalStateException("transient provider failure")).when(lifecycle).initiateCallAs(any(),any(),any(),any(),any());
        assertThrows(IllegalStateException.class,()->service.process(job));verify(outbox).updateWork(eq(job),eq("selection"),any());verify(store,never()).finishScheduledEffects(any(),any());verify(outbox,never()).markStep(job,"next-call");}
    @ParameterizedTest @ValueSource(strings={"owner","attempt","participant","status","intent"}) void wrongBindingCannotStartAnyNextCall(String mutation){
        switch(mutation){case "owner"->row.get("session_info",Document.class).put("callOwner","node");case "attempt"->row.get("session_info",Document.class).put("callAttemptId","B");case "participant"->row.put("user_id","X");case "status"->row.put("status","progress");case "intent"->row.get("session_info",Document.class).put("terminalIntentId","X");}
        assertThrows(IllegalStateException.class,()->service.process(job));verifyNoInteractions(queue,lifecycle,redis);verify(store,never()).finishScheduledEffects(any(),any());
    }
    @Test void missingRuntimeStageCannotAdvanceToPenalty(){intent.put("sessionRuntimeEffectsCompleted",false);assertThrows(IllegalStateException.class,()->service.process(job));verifyNoInteractions(queue,lifecycle,redis);}
    @Test void completedReceiptCannotCallOrPenalizeAgain(){intent.put("effectsCompleted",true);service.process(job);verifyNoInteractions(queue,lifecycle,redis);verify(store,never()).finishScheduledEffects(any(),any());}
    @Test void foreignOwnedPendingSessionIsNotDeletedOrInitiatedByJava(){cached="N";next.put("session_info",new Document("callOwner","node"));assertThrows(IllegalStateException.class,()->service.process(job));
        verify(redis,never()).execute(any(DefaultRedisScript.class),anyList(),anyString());verifyNoInteractions(lifecycle);}
    @Test void corruptPendingCacheCannotBecomeAnArbitraryPersistedPayload(){cached="{\"token\":\"fake-secret\"}";assertThrows(IllegalStateException.class,()->service.process(job));verify(outbox,never()).updateWork(any(CallIntegrationOutboxService.ClaimedJob.class),any(),any());verifyNoInteractions(lifecycle);}
}
