package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Captured command/fault tests, not a substitute for the separate transactional datastore profile. */
class MongoCallTerminalStoreTest {
    MongoTemplate mongo;CallIntegrationOutboxService outbox;MongoCallTerminalStore store;CallCompletionService completion;
    Map<String,MongoCollection<Document>> collections;Map<String,FindIterable<Document>> cursors;
    Document row,intent;MongoCallTerminalStore.Request request;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        mongo=mock(MongoTemplate.class);outbox=mock(CallIntegrationOutboxService.class);collections=new HashMap<>();cursors=new HashMap<>();
        when(mongo.getCollection(anyString())).thenAnswer(inv->collection(inv.getArgument(0)));
        row=CallTerminalPolicyTest.row("initiated");request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",false,null,null);
        intent=toIntent(request);completion=mock(CallCompletionService.class);
        store=new MongoCallTerminalStore(mongo,outbox,new CallTerminalAvailabilityStore(mongo),new CallTerminalNotificationStore(mongo,outbox),completion);
        when(cursor(Collections.WAITLISTS).first()).thenAnswer(inv->row);when(cursor(Collections.JAVA_CALL_TERMINALS).first()).thenAnswer(inv->intent);
        when(collection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(inv->intent);
        when(collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(inv->row);
        when(collection(Collections.USERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(collection(Collections.JAVA_CALL_TERMINALS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(collection(Collections.CONSULTANTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
    }
    @SuppressWarnings("unchecked") MongoCollection<Document> collection(String name){return collections.computeIfAbsent(name,key->{MongoCollection<Document> c=mock(MongoCollection.class);
        FindIterable<Document> f=mock(FindIterable.class);when(c.find(any(Bson.class))).thenReturn(f);cursors.put(key,f);return c;});}
    FindIterable<Document> cursor(String name){collection(name);return cursors.get(name);}
    static Document toIntent(MongoCallTerminalStore.Request r){return new Document("_id",MongoCallTerminalStore.intentId(r)).append("owner","java").append("state","PENDING")
            .append("kind",r.kind().name()).append("roomId",r.roomId()).append("userId",r.userId()).append("consultantId",r.consultantId()).append("attemptId",r.attemptId())
            .append("requestedUser",r.requestedUser()).append("requestedConsultant",r.requestedConsultant()).append("callType",r.callType())
            .append("beforeAcceptOnly",r.beforeAcceptOnly()).append("providerSid",r.providerSid()).append("timerProof",r.timerProof());}
    Map<String,String> reserved(String phase){Map<String,String> call=CallTerminalPolicyTest.call(phase);call.put("terminalIntentId",intent.getString("_id"));
        call.put("terminalState","RESERVED");call.put("terminalPreviousStatus",phase);return call;}

    @Test void preparePersistsRecoverableIntentAndProcessingJobBeforeRedisWork(){
        store.prepare(request);ArgumentCaptor<Bson> update=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.JAVA_CALL_TERMINALS)).findOneAndUpdate(any(Bson.class),update.capture(),any(FindOneAndUpdateOptions.class));
        Document inserted=((Document)update.getValue()).get("$setOnInsert",Document.class);
        assertEquals("PENDING",inserted.get("state"));assertEquals("A",inserted.get("attemptId"));assertEquals("java",inserted.get("owner"));
        verify(outbox).enqueue(intent.getString("_id")+":PROCESS","CALL_TERMINAL_PROCESS",new Document("intentId",intent.get("_id")));
        verifyNoInteractions(collection(Collections.WALLET_TRANSACTIONS));
    }
    @Test void foreignOwnerOrAttemptCannotCreateIntent(){
        row.get("session_info",Document.class).put("callOwner","node");assertNull(store.prepare(request));
        row.get("session_info",Document.class).put("callOwner","java");row.get("session_info",Document.class).put("callAttemptId","B");assertNull(store.prepare(request));
        verifyNoInteractions(outbox);verify(collection(Collections.JAVA_CALL_TERMINALS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @Test void intentInsertOrRequiredOutboxFailureMustPropagate(){
        doThrow(new IllegalStateException("required outbox unavailable")).when(outbox).enqueue(any(),any(),any());
        assertThrows(IllegalStateException.class,()->store.prepare(request));
    }
    @Test void refundAndLedgerOnlyHappenAfterBoundSingleWinnerStateClaim(){
        row.append("used_for","session").append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("price",10)
                .append("sessionMeta",new Document("sessionTimeInMinutes",15)));
        store.commit(intent.getString("_id"),reserved("initiated"));
        var filter=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.WAITLISTS)).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue();assertEquals("A",f.get("session_info.callAttemptId"));assertEquals("java",f.get("session_info.callOwner"));
        assertEquals("U",f.get("user_id"));assertEquals("C",f.get("consultant_id"));assertEquals("initiated",f.get("status"));assertTrue(f.containsKey("session_info.terminalEffectsPending"));
        var ledger=ArgumentCaptor.forClass(Document.class);verify(collection(Collections.WALLET_TRANSACTIONS)).insertOne(ledger.capture());
        assertEquals(150.0,ledger.getValue().get("coins"));assertInstanceOf(ObjectId.class,ledger.getValue().get("_id"));assertEquals(0,ledger.getValue().get("transactionType"));
        assertEquals("refund",ledger.getValue().get("transactionFor"));assertEquals("",ledger.getValue().get("invoiceURI"));assertEquals("R",ledger.getValue().get("meta",Document.class).get("sessionId"));
        verify(outbox).enqueue(eq(intent.getString("_id")+":EFFECTS"),eq("CALL_TERMINAL_EFFECTS"),any());
    }
    @Test void losingTerminalStateClaimCannotRefundFlagOrEnqueueDelivery(){
        when(collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertThrows(MongoCallTerminalStore.Superseded.class,()->store.commit(intent.getString("_id"),reserved("initiated")));
        verifyNoInteractions(collection(Collections.USERS),collection(Collections.CONSULTANTS),collection(Collections.FLAG_LOGS),collection(Collections.WALLET_TRANSACTIONS),outbox);
    }
    @Test void duplicateCommittedIntentCannotRepeatMoneyOrFlagWrites(){
        when(collection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        intent.put("state","COMMITTED");assertSame(intent,store.commit(intent.getString("_id"),reserved("initiated")));
        verify(collection(Collections.WAITLISTS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        verifyNoInteractions(collection(Collections.USERS),collection(Collections.CONSULTANTS),collection(Collections.WALLET_TRANSACTIONS),outbox);
    }
    @Test void staleTimerGenerationCannotReachWaitlistOrFinancialMutation(){
        request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,"R","U","C","A","U","C","call",false,null,new Document("id","CALL_MISSED:R").append("generation","G"));intent=toIntent(request);
        assertThrows(MongoCallTerminalStore.Superseded.class,()->store.commit(intent.getString("_id"),reserved("initiated")));
        var filter=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TIMERS)).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue();assertEquals("G",f.get("generation"));assertEquals("A",f.get("attemptId"));assertTrue(f.containsKey("dueAt"));
        verify(collection(Collections.WAITLISTS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        verifyNoInteractions(collection(Collections.USERS),collection(Collections.CONSULTANTS),outbox);
    }
    @Test void providerLateDeclineCannotCancelAnAcceptedCall(){
        request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",true,"SID",null);intent=toIntent(request);
        row.get("session_info",Document.class).append("callModeCourier","exotel").append("exotelCallSid","SID").append("exotelSubmissionAttempt","A");row.put("status","progress");
        Map<String,String> call=reserved("accepted");call.put("exotelCallSid","SID");
        assertThrows(MongoCallTerminalStore.Superseded.class,()->store.commit(intent.getString("_id"),call));
        verify(collection(Collections.WAITLISTS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @Test void providerDeclineAlsoCannotCancelMongoProgressEvenWithAnOlderPartialRedisSnapshot(){
        request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",true,"SID",null);intent=toIntent(request);
        row.get("session_info",Document.class).append("callModeCourier","exotel").append("exotelCallSid","SID").append("exotelSubmissionAttempt","A");row.put("status","progress");
        Map<String,String> call=reserved("partially_accepted");call.put("firstAcceptedBy","C");call.put("exotelCallSid","SID");
        assertThrows(MongoCallTerminalStore.Superseded.class,()->store.commit(intent.getString("_id"),call));verifyNoInteractions(collection(Collections.USERS),outbox);
    }
    @Test void missingCommitReceiptAcknowledgementAbortsInsteadOfLosingTheIdempotencyRecord(){
        when(collection(Collections.JAVA_CALL_TERMINALS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(IllegalStateException.class,()->store.commit(intent.getString("_id"),reserved("initiated")));
        verifyNoInteractions(outbox);
    }
    @Test void providerTerminalRepeatsSubmissionAttemptInTheAtomicMongoClaim(){request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",true,"SID",null);intent=toIntent(request);
        row.get("session_info",Document.class).append("callModeCourier","exotel").append("exotelCallSid","SID").append("exotelSubmissionAttempt","A");
        var call=reserved("initiated");call.put("exotelCallSid","SID");store.commit(intent.getString("_id"),call);
        var filter=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.WAITLISTS)).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue();assertEquals("A",f.get("session_info.exotelSubmissionAttempt"));assertEquals("SID",f.get("session_info.exotelCallSid"));assertEquals("A",f.get("session_info.callAttemptId"));}
    @Test void providerSubmissionChangedAfterPrepareCannotMoveStateOrMoney(){request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",true,"SID",null);intent=toIntent(request);
        row.get("session_info",Document.class).append("callModeCourier","exotel").append("exotelCallSid","SID").append("exotelSubmissionAttempt","B");var call=reserved("initiated");call.put("exotelCallSid","SID");
        assertThrows(MongoCallTerminalStore.Superseded.class,()->store.commit(intent.getString("_id"),call));verifyNoInteractions(collection(Collections.USERS),collection(Collections.WALLET_TRANSACTIONS),outbox);}
    @Test void nullPrepareResultCannotQueueAnUnboundIntent(){
        when(collection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertThrows(IllegalStateException.class,()->store.prepare(request));verifyNoInteractions(outbox);
    }
    @Test void neitherAcceptedPreservesOriginalFirstMissedTimeButUltimatelyCancels(){
        request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,"R","U","C","A","U","C","call",false,null,null);intent=toIntent(request);
        Date first=new Date(1000);row.get("session_info",Document.class).put("firstMissedAt",first);
        store.commit(intent.getString("_id"),reserved("initiated"));
        var update=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.WAITLISTS)).findOneAndUpdate(any(Bson.class),update.capture(),any(FindOneAndUpdateOptions.class));
        Document set=((Document)update.getValue()).get("$set",Document.class);assertEquals("canceled",set.get("status"));assertEquals(first,set.get("session_info.firstMissedAt"));
        assertEquals(new Date(first.getTime()+1_800_000),set.get("session_info.nextRetryAt"));assertEquals(true,set.get("session_info.terminalEffectsPending"));
        var flag=ArgumentCaptor.forClass(Document.class);verify(collection(Collections.FLAG_LOGS)).insertOne(flag.capture());assertInstanceOf(ObjectId.class,flag.getValue().get("_id"));
        assertFalse(flag.getValue().get("temporary_data",Document.class).containsKey("userId"),"Do not invent an ObjectId for Node's null userId");
    }
    @Test void secondActualUserMissPreservesEarlyCancelBranchForDelivery(){
        request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,"R","U","C","A","U","C","call",false,null,null);intent=toIntent(request);
        row.put("logs",List.of(new Document("actionBy","U").append("callStatus","missed")));
        Map<String,String> call=reserved("partially_accepted");call.put("firstAcceptedBy","C");store.commit(intent.getString("_id"),call);
        var update=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TERMINALS)).updateOne(any(Bson.class),update.capture());
        Document result=((Document)update.getValue()).get("$set",Document.class).get("result",Document.class);
        assertEquals(true,result.get("earlyUserMiss"));assertEquals("USER_MISSED",result.get("outcome"));assertEquals(true,result.get("nextUser"));
    }
    @Test void wrongReservationOrActorCannotGetARefund(){
        Map<String,String> call=reserved("initiated");call.put("attemptId","B");
        assertThrows(IllegalStateException.class,()->store.commit(intent.getString("_id"),call));verifyNoInteractions(collection(Collections.USERS),outbox);
    }
    @Test void requiredDeliveryInsertFailureIsNotConvertedToSuccess(){
        doThrow(new IllegalStateException("injected required delivery failure")).when(outbox).enqueue(any(),any(),any());
        assertThrows(IllegalStateException.class,()->store.commit(intent.getString("_id"),reserved("initiated")));
    }
    @Test void stageMethodsHaveRealMongoTransactionBoundaries() throws Exception{
        for(String name:List.of("prepare","commit","reject")){
            var method=java.util.Arrays.stream(MongoCallTerminalStore.class.getMethods()).filter(m->m.getName().equals(name)).findFirst().orElseThrow();
            assertEquals("mongoTransactionManager",method.getAnnotation(Transactional.class).transactionManager());
        }
    }
    @Test void timerProofIsWhitelistedAndIdentityStableAcrossWorkerLeaseReclaim(){
        var one=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,"R","U","C","A","U","C","call",false,null,
                new Document("id","CALL_MISSED:R").append("generation","G").append("claimToken","old").append("token","must-not-persist"));
        var two=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,"R","U","C","A","U","C","call",false,null,
                new Document("id","CALL_MISSED:R").append("generation","G").append("claimToken","new"));
        assertEquals(MongoCallTerminalStore.intentId(one),MongoCallTerminalStore.intentId(two));assertEquals(2,one.timerProof().size());
        one.timerProof().put("token","mutated-copy");assertEquals(2,one.timerProof().size());
        assertEquals("TerminalRequest[redacted]",one.toString());
    }
    @Test void unboundActorCannotSeedAnotherCallsDurableIntent(){
        assertThrows(IllegalArgumentException.class,()->new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","stranger",null,"call",false,null,null));
        assertThrows(IllegalArgumentException.class,()->new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A",null,null,"call",false,null,null));
        assertThrows(IllegalArgumentException.class,()->new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,"R\nA","U","C","A","U","C","call",false,null,null));
    }
    @Test void rejectedLateProviderDeclineCannotPoisonLaterLegitimateClientCancellation(){
        var provider=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",true,"SID",null);
        assertNotEquals(MongoCallTerminalStore.intentId(provider),MongoCallTerminalStore.intentId(request));
        var otherLease=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",true,"OTHER-SID",null);
        assertNotEquals(MongoCallTerminalStore.intentId(provider),MongoCallTerminalStore.intentId(otherLease));
    }
    @Test void completingRuntimeEffectsMustWriteFenceTheOutboxLeaseBeforeUnblocking(){
        intent.put("state","COMMITTED");intent.put("result",new Document("status","canceled").append("nextUser",true));
        when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_EFFECTS",new Document("intentId",intent.get("_id")),1,List.of(),new Document("claimToken","T"));
        store.finishEffects(intent.getString("_id"),job);var order=inOrder(outbox,collection(Collections.JAVA_CALL_TERMINALS),collection(Collections.WAITLISTS));
        order.verify(outbox).fenceClaim(job);order.verify(collection(Collections.JAVA_CALL_TERMINALS)).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        order.verify(collection(Collections.WAITLISTS)).updateOne(any(Bson.class),any(Bson.class));
        order.verify(outbox).enqueue(eq(intent.getString("_id")+":NEXT_USER"),eq("CALL_TERMINAL_NEXT_USER"),any());
    }
    @Test void failedOutboxFenceCannotMarkEffectsDoneOrUnblockTheCall(){
        var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_EFFECTS",new Document(),1,List.of(),new Document("claimToken","T"));
        doThrow(new IllegalStateException("claim lost")).when(outbox).fenceClaim(job);
        assertThrows(IllegalStateException.class,()->store.finishEffects(intent.getString("_id"),job));
        verify(collection(Collections.JAVA_CALL_TERMINALS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @Test void effectsCannotUnblockADifferentAttemptOrTerminalStatus(){
        intent.put("result",new Document("status","missed"));when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(IllegalStateException.class,()->store.finishEffects(intent.getString("_id")));
        var filter=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.WAITLISTS)).updateOne(filter.capture(),any(Bson.class));Document f=(Document)filter.getValue();
        assertEquals("A",f.get("session_info.callAttemptId"));assertEquals("java",f.get("session_info.callOwner"));assertEquals(intent.get("_id"),f.get("session_info.terminalIntentId"));assertEquals("missed",f.get("status"));verifyNoInteractions(outbox);
    }
    @Test void duplicateEffectsReceiptCannotQueueAnotherContinuation(){
        when(collection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        store.finishEffects(intent.getString("_id"));verifyNoInteractions(collection(Collections.WAITLISTS),outbox);
    }
    void scheduledRequest(){
        request=ScheduledTerminalSettlementTest.request();intent=toIntent(request);row.put("status","progress");row.put("used_for","session");
        row.get("session_info",Document.class).append("price",10).append("sessionMeta",new Document("sessionTimeInMinutes",15));
    }
    Map<String,String> scheduledReservation(){var held=reserved("partially_accepted");held.put("firstAcceptedBy","U");return held;}
    @Test void scheduledMissReusesSharedFinancialTransactionWithoutFakeStatusOrFullRefund(){
        scheduledRequest();var a=new CallCompletionStore.Amounts(20,8,12,130,0,0,"SESSION",120);
        when(completion.settleScheduledTerminal(eq(intent.getString("_id")),eq(request),same(row),any(Date.class))).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.COMPLETED,a,0));
        store.commit(intent.getString("_id"),scheduledReservation());
        verify(completion).settleScheduledTerminal(eq(intent.getString("_id")),eq(request),same(row),any(Date.class));
        verify(collection(Collections.WAITLISTS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        verifyNoInteractions(collection(Collections.WALLET_TRANSACTIONS),collection(Collections.FLAG_LOGS));
        verify(collection(Collections.CONSULTANTS),never()).updateOne(any(Bson.class),any(Bson.class));
        var update=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TERMINALS)).updateOne(any(Bson.class),update.capture());
        Document result=((Document)update.getValue()).get("$set",Document.class).get("result",Document.class);
        assertEquals("completed",result.get("redisStatus"));assertEquals(true,result.get("sessionSettlement"));assertEquals(130.0,result.get("refund"));
        assertEquals(20.0,result.get("settlement",Document.class).get("baseAmount"));assertEquals(130.0,result.get("settlement",Document.class).get("userAmount"));
    }
    @Test void lostScheduledMoneyClaimAbortsBeforePenaltyNotificationAndCommitReceipt(){
        scheduledRequest();when(completion.settleScheduledTerminal(any(),any(),any(),any())).thenReturn(new CallCompletionService.Result(CallCompletionService.Outcome.DUPLICATE,null,0));
        assertThrows(MongoCallTerminalStore.Superseded.class,()->store.commit(intent.getString("_id"),scheduledReservation()));
        verifyNoInteractions(outbox,collection(Collections.FLAG_LOGS),collection(Collections.NOTIFICATIONS));verify(collection(Collections.JAVA_CALL_TERMINALS),never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void scheduledRuntimeStageQueuesContinuationBeforeAnyPenaltyAndDoesNotUnblock(){
        scheduledRequest();intent.put("state","COMMITTED");intent.put("result",new Document("sessionSettlement",true).append("status","completed"));
        store.finishEffects(intent.getString("_id"));verify(outbox).enqueue(intent.getString("_id")+":SESSION_NEXT","CALL_TERMINAL_SESSION_NEXT",new Document("intentId",intent.get("_id")));
        verifyNoInteractions(collection(Collections.FLAG_LOGS));verify(collection(Collections.WAITLISTS),never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void deferredPenaltyUnblockIsFencedAndCannotRunForAnotherAttempt(){
        scheduledRequest();intent.put("state","COMMITTED");row.get("session_info",Document.class).put("callAttemptId","B");
        var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_SESSION_NEXT",new Document(),1,List.of(),new Document("claimToken","T"));
        assertThrows(MongoCallTerminalStore.Superseded.class,()->store.finishScheduledEffects(intent.getString("_id"),job));verify(outbox).fenceClaim(job);verifyNoInteractions(collection(Collections.FLAG_LOGS),collection(Collections.NOTIFICATIONS));
    }
    @Test void deferredPenaltyReceiptGuardsEnsureItOccursOnceAfterRuntimeStage(){
        scheduledRequest();intent.put("state","COMMITTED");row.put("status","completed");row.get("session_info",Document.class).put("terminalIntentId",intent.get("_id"));
        when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_SESSION_NEXT",new Document(),1,List.of(),new Document("claimToken","T"));
        store.finishScheduledEffects(intent.getString("_id"),job);verify(collection(Collections.FLAG_LOGS)).insertOne(any(Document.class));verify(outbox).fenceClaim(job);
        var filter=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TERMINALS)).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue();assertEquals(true,f.get("sessionRuntimeEffectsCompleted"));assertEquals(true,f.get("result.sessionSettlement"));assertEquals(new Document("$ne",true),f.get("effectsCompleted"));
        verifyNoInteractions(collection(Collections.WALLET_TRANSACTIONS),completion);
    }
    @ParameterizedTest @EnumSource(value=CallTerminalPolicy.Kind.class,names={"SESSION_CANCEL","SESSION_END"})
    void explicitScheduledTerminalNeverQueuesTheMissedHelperOrFlag(CallTerminalPolicy.Kind kind){
        scheduledRequest();request=new MongoCallTerminalStore.Request(kind,"R","U","C","A",null,"C","session",false,null,null);intent=toIntent(request);
        intent.put("state","COMMITTED");row.put("status","completed");row.get("session_info",Document.class).put("terminalIntentId",intent.get("_id"));
        when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_SESSION_NEXT",new Document(),1,List.of(),new Document("claimToken","T"));
        store.finishScheduledEffects(intent.getString("_id"),job);verify(outbox).fenceClaim(job);
        verifyNoInteractions(collection(Collections.FLAG_LOGS),collection(Collections.NOTIFICATIONS),collection(Collections.CONSULTANTS),completion);
        verify(outbox,never()).enqueue(anyString(),eq("CALL_TERMINAL_NOTIFICATION"),any());
        var update=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.WAITLISTS)).updateOne(any(Bson.class),update.capture());
        assertEquals(false,((Document)update.getValue()).get("$set",Document.class).get("session_info.terminalEffectsPending"));
    }
    @Test void scheduledPendingCleanupMatchesInternalBindingEvenWithNullUserPayload(){
        scheduledRequest();intent.append("state","COMMITTED").append("result",new Document("sessionSettlement",true));row.put("status","completed");row.get("session_info",Document.class).put("terminalIntentId",intent.get("_id"));
        var job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_EFFECTS",new Document(),1,List.of(),new Document("claimToken","T"));
        store.deleteScheduledInitiation(intent.getString("_id"),job);verify(outbox).fenceClaim(job);
        verify(collection(Collections.CALL_INITIATED)).deleteMany(new Document("userId","U").append("consultantId","C").append("owner","java").append("attemptId","A").append("roomId","R"));
    }
}
