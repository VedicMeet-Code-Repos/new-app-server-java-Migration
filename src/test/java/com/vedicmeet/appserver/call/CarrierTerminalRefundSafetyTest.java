package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Command/fault proof only; real transactional races are covered by datastore-it. */
class CarrierTerminalRefundSafetyTest {
    final MongoTemplate mongo=mock(MongoTemplate.class);
    @SuppressWarnings("unchecked") final MongoCollection<Document> rows=mock(MongoCollection.class),receipts=mock(MongoCollection.class);
    @SuppressWarnings("unchecked") final FindIterable<Document> cursor=mock(FindIterable.class);
    final String intentId=MongoCallTerminalStore.intentId(new MongoCallTerminalStore.Request(
            CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"session",false,null,null));
    final CallCompletionStore.ExotelCompletion proof=new CallCompletionStore.ExotelCompletion("SID",120,null,"A");
    final CallCompletionStore.Amounts amounts=new CallCompletionStore.Amounts(150,60,90,0,0,0,"SESSION",120);
    final CallCompletionStore.CompletionPolicy policy=new CallCompletionStore.CompletionPolicy(false,false,null);
    Document row,receipt;MongoRedisCallCompletionStore store;
    @BeforeEach void setup(){
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);
        when(mongo.getCollection(Collections.JAVA_CALL_TERMINALS)).thenReturn(receipts);
        when(receipts.find(any(Bson.class))).thenReturn(cursor);when(cursor.first()).thenAnswer(i->receipt);
        store=new MongoRedisCallCompletionStore(mongo,null,null,null,null,null);
        row=new Document("_id","R").append("user_id","U").append("consultant_id","C").append("status","canceled")
                .append("used_for","session").append("session_info",new Document("callOwner","java").append("callAttemptId","A")
                        .append("exotelSubmissionAttempt","A").append("callModeCourier","exotel").append("exotelCallSid","SID")
                        .append("terminalIntentId",intentId).append("terminalEffectsPending",false));
        receipt=new Document("_id",intentId).append("owner","java").append("state","COMMITTED").append("roomId","R")
                .append("userId","U").append("consultantId","C").append("attemptId","A").append("effectsCompleted",true)
                .append("result",new Document("status","canceled").append("refund",150.0));
    }
    CallCompletionStore.ApplyResult execute(){return store.claimExotelAndApply("R","U","C","ended","system",amounts,row,
            new Document("wallet",250),new Document(),policy,proof);}
    void noMoneyClaim(){verify(rows,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        verify(mongo,never()).getCollection(Collections.USERS);verify(mongo,never()).getCollection(Collections.CONSULTANTS);
        verify(mongo,never()).getCollection(Collections.WALLET_TRANSACTIONS);verify(mongo,never()).getCollection(Collections.JAVA_INTEGRATION_OUTBOX);}
    @Test void aPreviouslyApprovedRefundCannotBeSilentlyReversedOrIgnoredByACarrierCallback(){
        var result=execute();assertFalse(result.claimed());assertEquals("REFUND_REVIEW_REQUIRED",result.rejection());noMoneyClaim();
        verify(receipts,never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void aTerminalWithUnfinishedEffectsCannotRaceTheCarrierMoneyClaim(){
        row.get("session_info",Document.class).put("terminalEffectsPending",true);
        assertEquals("TERMINAL_RESERVED",execute().rejection());noMoneyClaim();
    }
    @Test void aMissingReceiptDoesNotProveThatNoRefundHappened(){receipt=null;
        assertEquals("REFUND_REVIEW_REQUIRED",execute().rejection());noMoneyClaim();}
    @ParameterizedTest @ValueSource(strings={"owner","state","roomId","userId","consultantId","attemptId","_id"})
    void foreignOrUncommittedRefundEvidenceCannotAuthorizeMoney(String field){receipt.put(field,"different");
        assertEquals("REFUND_REVIEW_REQUIRED",execute().rejection());noMoneyClaim();}
    @ParameterizedTest @ValueSource(strings={"missing","nan","infinity","negative","text","null"})
    void malformedRefundEvidenceIsNotTreatedAsZero(String kind){Document result=receipt.get("result",Document.class);
        switch(kind){case "missing"->result.remove("refund");case "nan"->result.put("refund",Double.NaN);case "infinity"->result.put("refund",Double.POSITIVE_INFINITY);
            case "negative"->result.put("refund",-1);case "text"->result.put("refund","150");case "null"->result.put("refund",null);}
        assertEquals("REFUND_REVIEW_REQUIRED",execute().rejection());noMoneyClaim();}
    @Test void aReceiptCannotDescribeADifferentWaitlistStatus(){receipt.get("result",Document.class).append("refund",0).append("status","missed");
        assertEquals("REFUND_REVIEW_REQUIRED",execute().rejection());noMoneyClaim();}
    @Test void unfinishedDurableEffectsRemainRetryableEvenIfTheRowPendingFlagIsFalse(){receipt.put("effectsCompleted",false);receipt.get("result",Document.class).put("refund",0);
        assertEquals("TERMINAL_RESERVED",execute().rejection());noMoneyClaim();}
    @ParameterizedTest @ValueSource(strings={"initiated","progress"})
    void sameAttemptHealedMissWithNoRefundCanStillSettle(String phase){
        receipt.put("kind","MISS");receipt.get("result",Document.class).append("refund",0).append("status","missed");
        row.put("status",phase);row.get("session_info",Document.class).put("exotelHealAttemptId","A");
        assertNull(execute().rejection());verify(rows).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @ParameterizedTest @ValueSource(strings={"wrong-attempt","cancel-kind","cancel-status","unproved-heal","invalid-phase"})
    void inconsistentHealEvidenceCannotBypassReceiptValidation(String kind){
        receipt.put("kind","MISS");receipt.get("result",Document.class).append("refund",0).append("status","missed");
        row.put("status","progress");Document info=row.get("session_info",Document.class);info.put("exotelHealAttemptId","A");
        switch(kind){case "wrong-attempt"->info.put("exotelHealAttemptId","B");case "cancel-kind"->receipt.put("kind","CANCEL");
            case "cancel-status"->receipt.get("result",Document.class).put("status","canceled");case "unproved-heal"->info.remove("exotelHealAttemptId");
            case "invalid-phase"->row.put("status","waiting");}
        assertEquals("REFUND_REVIEW_REQUIRED",execute().rejection());noMoneyClaim();
    }
    @Test void healMarkerDoesNotAuthorizeReversingAnyActualRefund(){receipt.put("kind","MISS");receipt.get("result",Document.class).put("status","missed");
        row.put("status","progress");row.get("session_info",Document.class).put("exotelHealAttemptId","A");
        assertEquals("REFUND_REVIEW_REQUIRED",execute().rejection());noMoneyClaim();}
    @Test void zeroRefundRecoveryBindsThePriorIntentAndPendingStateInTheAtomicClaim(){receipt.get("result",Document.class).put("refund",0);execute();
        var filter=ArgumentCaptor.forClass(Bson.class);verify(rows).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document query=(Document)filter.getValue();assertEquals(intentId,query.get("session_info.terminalIntentId"));
        assertEquals(new Document("$ne",true),query.get("session_info.terminalEffectsPending"));
        verify(receipts).find(new Document("_id",intentId).append("owner","java").append("state","COMMITTED").append("roomId","R")
                .append("userId","U").append("consultantId","C").append("attemptId","A"));
    }
    @Test void noPriorIntentStillRequiresNullOrAbsentIntentInTheAtomicClaim(){row.get("session_info",Document.class).remove("terminalIntentId");execute();
        var filter=ArgumentCaptor.forClass(Bson.class);verify(rows).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document query=(Document)filter.getValue();assertTrue(query.containsKey("session_info.terminalIntentId"));assertNull(query.get("session_info.terminalIntentId"));
        assertEquals(new Document("$ne",true),query.get("session_info.terminalEffectsPending"));verifyNoInteractions(receipts);
    }
    @Test void newlyCommittedRefundBetweenReadAndClaimCannotBeChargedFromAStaleSnapshot(){row.get("session_info",Document.class).remove("terminalIntentId");
        // Model Mongo matching a competing cancellation's NEW marker, not the stale snapshot.
        when(rows.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{
            Document query=i.getArgument(0);assertTrue(query.containsKey("session_info.terminalIntentId"));assertNull(query.get("session_info.terminalIntentId"));return null;});
        assertFalse(execute().claimed());verify(mongo,never()).getCollection(Collections.WALLET_TRANSACTIONS);
    }
    @ParameterizedTest @ValueSource(strings={"REFUND_REVIEW_REQUIRED","TERMINAL_RESERVED"})
    void financialRejectionReachesTheCallbackInsteadOfBeingReportedAsADuplicate(String reason){
        CallCompletionStore boundary=mock(CallCompletionStore.class);when(boundary.getCallHash("R")).thenReturn(Map.of());
        when(boundary.findWaitlist("R")).thenReturn(row);when(boundary.findUser("U")).thenReturn(new Document("_id","U").append("wallet",250));
        when(boundary.findConsultant("C")).thenReturn(new Document("_id","C").append("price",new Document("default",10).append("platformShare",60)));
        when(boundary.evaluateCompletionPolicy(any(),any(),any())).thenReturn(policy);
        when(boundary.claimExotelAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any()))
                .thenReturn(new CallCompletionStore.ApplyResult(false,0,null,reason));
        assertEquals(reason,new CallCompletionService(boundary,new CallTimeoutSettlementService()).completeFromExotel("R",proof).outcome().name());
        verify(boundary,never()).clearRuntime(any(),any());verify(boundary,never()).callNextWaitingUser(any(),any(),any());
    }
}
