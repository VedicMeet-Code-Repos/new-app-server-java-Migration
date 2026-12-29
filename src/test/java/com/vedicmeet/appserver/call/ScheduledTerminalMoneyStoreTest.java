package com.vedicmeet.appserver.call;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ScheduledTerminalMoneyStoreTest {
    MongoTemplate mongo;StringRedisTemplate redis;MongoRedisCallCompletionStore store;Map<String,MongoCollection<Document>> collections;
    Document row,user,cons;CallCompletionStore.TerminalCompletion proof;
    CallCompletionStore.Amounts amounts=new CallCompletionStore.Amounts(20,8,12,130,0,0,"SESSION",120);
    CallCompletionStore.CompletionPolicy policy=new CallCompletionStore.CompletionPolicy(false,false,null);
    @BeforeEach void setup(){mongo=mock(MongoTemplate.class);redis=mock(StringRedisTemplate.class);collections=new HashMap<>();
        when(mongo.getCollection(anyString())).thenAnswer(i->collection(i.getArgument(0)));store=new MongoRedisCallCompletionStore(mongo,redis,null,null,null,null);
        row=new Document("_id","R").append("used_for","session").append("user_id","U").append("consultant_id","C").append("status","completed")
                .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("mode","chat"));
        user=new Document("_id","U").append("wallet",20);cons=new Document("_id","C").append("accountName","Consultant");
        proof=new CallCompletionStore.TerminalCompletion(MongoCallTerminalStore.intentId(ScheduledTerminalSettlementTest.request()),"A",new Date(12345));
        when(collection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("state","COMMITTING"));
        when(collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->row);
        when(collection(Collections.USERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(collection(Collections.CONSULTANTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
    }
    @SuppressWarnings("unchecked") MongoCollection<Document> collection(String key){return collections.computeIfAbsent(key,k->mock(MongoCollection.class));}
    CallCompletionStore.ApplyResult execute(){return store.claimTerminalAndApply("R","U","C",amounts,row,user,cons,policy,proof);}
    @Test void staleIntentCannotTouchWaitlistWalletLedgerOrRedis(){
        when(collection(Collections.JAVA_CALL_TERMINALS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertEquals("STALE_TERMINAL_INTENT",execute().rejection());verifyNoInteractions(collection(Collections.WAITLISTS),collection(Collections.USERS),collection(Collections.CONSULTANTS),collection(Collections.WALLET_TRANSACTIONS),redis);
    }
    @Test void intentWriteFenceIncludesAllAuthorityFieldsBeforeMoney(){execute();var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.JAVA_CALL_TERMINALS)).findOneAndUpdate(filter.capture(),update.capture(),any(FindOneAndUpdateOptions.class));Document f=(Document)filter.getValue();
        assertEquals(proof.intentId(),f.get("_id"));assertEquals("java",f.get("owner"));assertEquals("COMMITTING",f.get("state"));assertEquals("MISS",f.get("kind"));
        assertEquals("session",f.get("callType"));assertEquals("A",f.get("attemptId"));assertEquals("R",f.get("roomId"));assertEquals("U",f.get("userId"));assertEquals("C",f.get("consultantId"));
        assertEquals(1L,((Document)update.getValue()).get("$inc",Document.class).get("settlementExecutionVersion"));
    }
    @Test void completionClaimRepeatsAttemptParticipantsAndPendingGuardAndRecordsTerminalProof(){
        assertTrue(execute().claimed());var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.WAITLISTS)).findOneAndUpdate(filter.capture(),update.capture(),any(FindOneAndUpdateOptions.class));Document f=(Document)filter.getValue(),set=((Document)update.getValue()).get("$set",Document.class);
        assertEquals("progress",f.get("status"));assertEquals("java",f.get("session_info.callOwner"));assertEquals("A",f.get("session_info.callAttemptId"));assertEquals("session",f.get("used_for"));
        assertEquals("U",f.get("user_id"));assertEquals("C",f.get("consultant_id"));assertEquals(new Document("$ne",true),f.get("session_info.terminalEffectsPending"));
        assertEquals("completed",set.get("status"));assertEquals(proof.endedAt(),set.get("timeLap.endTime"));assertEquals(proof.intentId(),set.get("session_info.terminalSettlementIntentId"));assertEquals(true,set.get("session_info.terminalEffectsPending"));
        verifyNoInteractions(redis);
    }
    @Test void losingWaitlistClaimCannotCreditRefundOrFlag(){when(collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertFalse(execute().claimed());verifyNoInteractions(collection(Collections.USERS),collection(Collections.CONSULTANTS),collection(Collections.WALLET_TRANSACTIONS),collection(Collections.JAVA_INTEGRATION_OUTBOX));}
    @Test void existingPrepaymentIsNotDebitedAgainAndUnusedTimeGetsConsultLedger(){
        execute();verify(collection(Collections.USERS)).updateOne(new Document("_id","U"),new Document("$inc",new Document("wallet",130.0)));
        verify(collection(Collections.CONSULTANTS)).updateOne(new Document("_id","C"),new Document("$inc",new Document("wallet",12.0)));
        var ledger=ArgumentCaptor.forClass(Document.class);verify(collection(Collections.WALLET_TRANSACTIONS),times(2)).insertOne(ledger.capture());
        Document userLedger=ledger.getAllValues().get(0);assertEquals("consult",userLedger.get("transactionFor"));assertEquals(130.0,userLedger.get("coins"));assertEquals(0,userLedger.get("transactionType"));
        Document consultantLedger=ledger.getAllValues().get(1);
        assertEquals(12.0,consultantLedger.get("coins"));assertEquals("cons",consultantLedger.get("userType"));
        assertEquals("C",consultantLedger.get("consultantId"));assertNull(consultantLedger.get("userId"));
        verify(collection(Collections.USERS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @Test void overtimeRemainsASignedUserDeltaNotACappedPrivateCallDebit(){amounts=new CallCompletionStore.Amounts(170,68,102,-20,0,0,"SESSION",960);execute();
        verify(collection(Collections.USERS)).updateOne(new Document("_id","U"),new Document("$inc",new Document("wallet",-20.0)));
        var ledger=ArgumentCaptor.forClass(Document.class);verify(collection(Collections.WALLET_TRANSACTIONS),times(2)).insertOne(ledger.capture());assertEquals(1,ledger.getAllValues().get(0).get("transactionType"));assertEquals(-20.0,ledger.getAllValues().get(0).get("coins"));}
    @Test void requiredPostCallRecordIsInsertedBeforeTheMoneyTransactionCanComplete(){execute();var inserted=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.JAVA_INTEGRATION_OUTBOX)).updateOne(argThat((Bson f)->String.valueOf(((Document)f).get("_id")).matches("CALL_POST:[a-f0-9]{64}")),inserted.capture(),any(com.mongodb.client.model.UpdateOptions.class));
        Document job=((Document)inserted.getValue()).get("$setOnInsert",Document.class),p=job.get("payload",Document.class);
        assertEquals("CALL_POST_PROCESSING",job.get("type"));assertEquals("TERMINAL",p.get("receiptKind"));assertEquals(proof.intentId(),p.get("receiptId"));assertEquals("A",p.get("attemptId"));}
    @Test void ledgerFailurePropagatesInsteadOfReturningCompleted(){doThrow(new IllegalStateException("injected ledger failure")).when(collection(Collections.WALLET_TRANSACTIONS)).insertOne(any(Document.class));
        assertThrows(IllegalStateException.class,this::execute);verifyNoInteractions(collection(Collections.JAVA_INTEGRATION_OUTBOX));}
    @ParameterizedTest @ValueSource(strings={"user","cons"}) void missingWalletDocumentCannotLeaveAPhantomMoneyReceipt(String role){
        when(collection("user".equals(role)?Collections.USERS:Collections.CONSULTANTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(IllegalStateException.class,this::execute);verifyNoInteractions(collection(Collections.JAVA_INTEGRATION_OUTBOX));}
    @Test void helperCannotStartAnIndependentTransaction()throws Exception{
        var method=MongoRedisCallCompletionStore.class.getMethod("claimTerminalAndApply",String.class,String.class,String.class,CallCompletionStore.Amounts.class,Document.class,Document.class,Document.class,CallCompletionStore.CompletionPolicy.class,CallCompletionStore.TerminalCompletion.class);
        assertEquals(Propagation.MANDATORY,method.getAnnotation(Transactional.class).propagation());}
    @ParameterizedTest @EnumSource(value=CallTerminalPolicy.Kind.class,names={"SESSION_CANCEL","SESSION_END"})
    void explicitScheduledTerminalFencesItsKindAndPreservesSourceLogAndOriginalStart(CallTerminalPolicy.Kind kind){
        proof=new CallCompletionStore.TerminalCompletion(proof.intentId(),"A",proof.endedAt(),kind);execute();
        var fence=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TERMINALS)).findOneAndUpdate(fence.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        assertEquals(kind.name(),((Document)fence.getValue()).get("kind"));
        var update=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.WAITLISTS)).findOneAndUpdate(any(Bson.class),update.capture(),any(FindOneAndUpdateOptions.class));
        Document change=(Document)update.getValue();assertFalse(change.get("$set",Document.class).containsKey("timeLap.startTime"));
        var logs=(java.util.List<?>)change.get("$push",Document.class).get("logs",Document.class).get("$each");Document log=(Document)logs.get(logs.size()-1);
        assertEquals(kind.completionStatus(),log.get("callStatus"));assertEquals(kind.endedBy(),log.get("callEndedBy"));
        verify(collection(Collections.WALLET_TRANSACTIONS),times(2)).insertOne(any(Document.class));verifyNoInteractions(redis);
    }
    @ParameterizedTest @ValueSource(strings={"user","cons","system"}) void currentNodeCommentedFirstPurchaseRulesStayOffEvenWithLegacySettings(String endedBy){
        assertEquals(policy,store.evaluateCompletionPolicy("C",endedBy,new Document("coupon",new Document("type","first_purchase")).append("deviceUsedToken","fake-device-id")));verifyNoInteractions(mongo,redis);
    }
}
