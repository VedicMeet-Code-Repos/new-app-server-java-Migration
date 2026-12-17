package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallCompletionServiceTest {

    @Test
    void redisCallMustBeAccepted_beforeAnyMongoSettlementRead() {
        CallCompletionStore store = mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of("status", "initiated"));

        CallCompletionService.Result result = service(store).complete("R", "U", "C",
                "completed", "user");

        assertEquals(CallCompletionService.Outcome.REDIS_NOT_ACCEPTED, result.outcome());
        verify(store).getCallHash("R");
        verifyNoMoreInteractions(store);
    }

    @Test
    void firstPurchasePolicy_canBlockPayout_andPropagatesReplayAndActualDeduction() {
        CallCompletionStore store = readyStore();
        Document completed = waitlist();
        CallCompletionStore.CompletionPolicy policy =
                new CallCompletionStore.CompletionPolicy(true, true, "device_previous_taken");
        when(store.evaluateCompletionPolicy(eq("C"), eq("user"), any())).thenReturn(policy);
        when(store.claimBoundAndApply(eq("R"), eq("U"), eq("C"), eq("completed"), eq("user"),
                any(), any(), any(), any(), eq(policy),any()))
                .thenReturn(new CallCompletionStore.ApplyResult(true, 9.5, completed));

        CallCompletionService.Result result = service(store).complete("R", null, null,
                "completed", "user");

        assertEquals(CallCompletionService.Outcome.COMPLETED, result.outcome());
        assertEquals(9.5, result.actualUserDeduction());
        ArgumentCaptor<CallCompletionStore.Amounts> amounts =
                ArgumentCaptor.forClass(CallCompletionStore.Amounts.class);
        verify(store).claimBoundAndApply(eq("R"), eq("U"), eq("C"), eq("completed"), eq("user"),
                amounts.capture(), any(), any(), any(), eq(policy),any());
        assertEquals(0, amounts.getValue().consultantAmount(), 0.001,
                "conversion policy must suppress the consultant credit");
        // Concrete transaction/delivery tests cover required outbox and emitted payloads.
        verify(store,never()).emitLeaveRooms(any(),any(),any(),any(),anyBoolean());
        verify(store,never()).clearRuntime(any(),any());verify(store,never()).deleteCallInitiated(any(),any(),any());
        verify(store,never()).callNextWaitingUser(any(),any(),any());
    }

    @Test
    void failedAtomicClaim_isDuplicate_andRunsNoSideEffects() {
        CallCompletionStore store = readyStore();
        CallCompletionStore.CompletionPolicy policy =
                new CallCompletionStore.CompletionPolicy(false, false, null);
        when(store.evaluateCompletionPolicy(eq("C"), eq("user"), any())).thenReturn(policy);
        when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(),any()))
                .thenReturn(new CallCompletionStore.ApplyResult(false, 0, null));

        CallCompletionService.Result result = service(store).complete("R", null, null,
                "completed", "user");

        assertEquals(CallCompletionService.Outcome.DUPLICATE, result.outcome());
        verify(store, never()).clearRuntime(anyString(), anyString());
        verify(store, never()).enqueuePostCallWork(anyString(), anyString(), any(), any(), anyDouble(), any());
        verify(store, never()).callNextWaitingUser(any(), anyString(), any());
    }

    private CallCompletionService service(CallCompletionStore store) {
        return new CallCompletionService(store, new CallTimeoutSettlementService());
    }

    private CallCompletionStore readyStore() {
        CallCompletionStore store = mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of(
                "owner", "java", "status", "accepted", "userId", "U", "consultantId", "C","attemptId","A"));
        when(store.findWaitlist("R")).thenReturn(waitlist());
        when(store.findUser("U")).thenReturn(new Document("_id", "U").append("wallet", 100));
        when(store.findConsultant("C")).thenReturn(new Document("_id", "C")
                .append("price", new Document("platformShare", 60)));
        when(store.evaluateCompletionPolicy(anyString(),anyString(),any()))
                .thenReturn(new CallCompletionStore.CompletionPolicy(false,false,null));
        return store;
    }

    @Test void rechargeRaceRetriesFreshFinancialSnapshotButKeepsOriginalEndInstant(){
        CallCompletionStore store=readyStore();Document first=waitlist(),fresh=Document.parse(first.toJson());first.put("requested_time",300);fresh.put("requested_time",600);
        when(store.findWaitlist("R")).thenReturn(first,fresh);
        when(store.claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any()))
                .thenThrow(new CallCompletionStore.StaleQuote()).thenReturn(new CallCompletionStore.ApplyResult(true,10,fresh));
        assertEquals(CallCompletionService.Outcome.COMPLETED,service(store).complete("R","U","C","ended","user").outcome());
        var rows=ArgumentCaptor.forClass(Document.class);var proof=ArgumentCaptor.forClass(CallCompletionEvidence.class);
        verify(store,times(2)).claimBoundAndApply(eq("R"),eq("U"),eq("C"),eq("ended"),eq("user"),any(),rows.capture(),any(),any(),any(),proof.capture());
        assertEquals(300,rows.getAllValues().get(0).get("requested_time"));assertEquals(600,rows.getAllValues().get(1).get("requested_time"));
        assertEquals(proof.getAllValues().get(0).endedAt(),proof.getAllValues().get(1).endedAt());
    }
    @Test void retryCannotCompleteAReplacementAttempt(){
        CallCompletionStore store=readyStore();Document first=waitlist(),fresh=Document.parse(first.toJson());fresh.get("session_info",Document.class).put("callAttemptId","B");when(store.findWaitlist("R")).thenReturn(first,fresh);
        when(store.claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any())).thenThrow(new CallCompletionStore.StaleQuote());
        assertEquals(CallCompletionService.Outcome.ATTEMPT_SUPERSEDED,service(store).complete("R","U","C","ended","user").outcome());
        verify(store,times(1)).claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any());
    }
    @Test void repeatedQuoteContentionIsBoundedAndNeverReportedAsDuplicate(){
        CallCompletionStore store=readyStore();when(store.claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any())).thenThrow(new CallCompletionStore.StaleQuote());
        assertThrows(CallCompletionStore.StaleQuote.class,()->service(store).complete("R","U","C","ended","user"));
        verify(store,times(3)).claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any());
    }
    @Test void nonQuoteDatabaseFailureIsNotBlindlyRetried(){
        CallCompletionStore store=readyStore();when(store.claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any())).thenThrow(new IllegalStateException("injected database failure"));
        assertThrows(IllegalStateException.class,()->service(store).complete("R","U","C","ended","user"));
        verify(store,times(1)).claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any());
    }
    @Test void inheritedTransactionMustRollbackAtItsOwnerRatherThanRetryInsideFailedTransaction(){
        CallCompletionStore store=readyStore();when(store.claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any())).thenThrow(new CallCompletionStore.StaleQuote());
        boolean before=org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive();
        org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(true);
        try{assertThrows(CallCompletionStore.StaleQuote.class,()->service(store).complete("R","U","C","ended","user"));}
        finally{org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(before);}
        verify(store,times(1)).claimBoundAndApply(anyString(),anyString(),anyString(),anyString(),anyString(),any(),any(),any(),any(),any(),any());
    }

    private Document waitlist() {
        return new Document("_id", "R").append("status", "progress")
                .append("user_id", "U").append("consultant_id", "C")
                .append("used_for", "private_call")
                .append("session_info", new Document("mode", "chat").append("callOwner","java").append("callAttemptId","A")
                        .append("price", 10).append("basePrice", 10))
                .append("coupon", new Document())
                .append("timeLap", new Document("startTime",
                        new java.util.Date(System.currentTimeMillis() - 60_000)));
    }
}
