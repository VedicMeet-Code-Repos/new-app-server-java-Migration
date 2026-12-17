package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CompletionOwnershipRegressionTest {
    @Test void acceptedHashFromAttemptACannotSettleMongoAttemptB(){
        CallCompletionStore store=mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of("owner","java","status","accepted","userId","U","consultantId","C","attemptId","A"));
        when(store.findWaitlist("R")).thenReturn(new Document("_id","R").append("status","progress").append("user_id","U").append("consultant_id","C")
                .append("session_info",new Document("callOwner","java").append("callAttemptId","B")));
        assertEquals(CallCompletionService.Outcome.ATTEMPT_SUPERSEDED,new CallCompletionService(store,new CallTimeoutSettlementService()).complete("R","U","C","ended","user").outcome());
        verify(store,never()).findUser(any());verify(store,never()).findConsultant(any());
    }
    @Test void unownedMongoRowCannotBeAdoptedEvenWhenRedisSaysJava(){
        CallCompletionStore store=mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of("owner","java","status","accepted","userId","U","consultantId","C","attemptId","A"));
        when(store.findWaitlist("R")).thenReturn(new Document("_id","R").append("status","progress").append("user_id","U").append("consultant_id","C").append("session_info",new Document("callAttemptId","A")));
        assertEquals(CallCompletionService.Outcome.NOT_JAVA_OWNED,new CallCompletionService(store,new CallTimeoutSettlementService()).complete("R","U","C","ended","user").outcome());
        verify(store,never()).findUser(any());
    }
    @Test void authenticatedGuardSnapshotCannotBeRetargetedToAnAlreadyReplacedRedisAndMongoAttempt(){
        CallCompletionStore store=mock(CallCompletionStore.class);Document original=new Document("_id","R").append("status","progress").append("user_id","U").append("consultant_id","C").append("session_info",new Document("callOwner","java").append("callAttemptId","A"));
        Document replacement=new Document(original).append("session_info",new Document("callOwner","java").append("callAttemptId","B"));
        when(store.getCallHash("R")).thenReturn(Map.of("owner","java","status","accepted","userId","U","consultantId","C","attemptId","B"));when(store.findWaitlist("R")).thenReturn(replacement);
        assertEquals(CallCompletionService.Outcome.ATTEMPT_SUPERSEDED,new CallCompletionService(store,new CallTimeoutSettlementService()).completeFromSnapshot(original,"ended","user").outcome());verify(store,never()).findUser(any());
    }
    @Test void evidenceDatesAreImmutableAndIdentityDoesNotChangeAcrossDeliveryRetries(){
        var start=new java.util.Date(1000);var end=new java.util.Date(6000);var proof=new CallCompletionEvidence("R","U","C","A",start,end,null);start.setTime(0);end.setTime(0);proof.startedAt().setTime(0);proof.endedAt().setTime(0);
        assertEquals(5,proof.durationSeconds());assertEquals(proof.id(),new CallCompletionEvidence("R","U","C","A",null,new java.util.Date(99),null).id());assertEquals("CallCompletionEvidence[redacted]",proof.toString());
    }
}
