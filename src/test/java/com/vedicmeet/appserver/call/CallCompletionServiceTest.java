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

    private static final java.time.Clock CLOCK = java.time.Clock.fixed(
            java.time.Instant.ofEpochMilli(1_800_000_060_000L), java.time.ZoneOffset.UTC);

    private CallCompletionService fixedClockService(CallCompletionStore store) {
        return new CallCompletionService(store, new CallTimeoutSettlementService(), CLOCK);
    }

    private Document minuteLongWaitlist() {
        Document row = waitlist();
        row.put("timeLap", new Document("startTime", new java.util.Date(1_800_000_000_000L)));
        return row;
    }

    private CallCompletionStore.Amounts settleNoResponse(CallCompletionStore store, Document row,
                                                          CallCompletionService.NoResponseRequest request) {
        when(store.findWaitlist("R")).thenReturn(row);
        when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), any()))
                .thenReturn(new CallCompletionStore.ApplyResult(true, 4.17, row));
        assertEquals(CallCompletionService.Outcome.COMPLETED,
                fixedClockService(store).completeFromSnapshot(row, "ended", "consultant", request).outcome());
        ArgumentCaptor<CallCompletionStore.Amounts> amounts = ArgumentCaptor.forClass(CallCompletionStore.Amounts.class);
        verify(store).claimBoundAndApply(eq("R"), eq("U"), eq("C"), eq("ended"), eq("consultant"),
                amounts.capture(), any(), any(), any(), any(), any());
        return amounts.getValue();
    }

    @Test void consultantNoResponseEndChargesOnlyTheServedSecondsAndReportsTheCredit() {
        CallCompletionStore store = readyStore();
        var amounts = settleNoResponse(store, minuteLongWaitlist(),
                new CallCompletionService.NoResponseRequest(ConsultantChatControl.END_REASON, 35));
        // 60 s call at 10/min: full base 10; 35 s unserved => 25 s billed = 4.17; credit = 10 - 4.17.
        assertEquals(4.17, amounts.baseAmount(), 0.0001);
        assertEquals(1.67, amounts.platformAmount(), 0.0001);
        assertEquals(2.5, amounts.consultantAmount(), 0.0001);
        assertEquals(60, amounts.callDurationSeconds(), 0.0001, "onCompletion keeps the real call duration");
        assertNotNull(amounts.noResponse());
        assertEquals(35, amounts.noResponse().noResponseSeconds(), 0.0001);
        assertEquals(5.83, amounts.noResponse().creditCoins(), 0.0001);
        assertEquals(25, amounts.noResponse().effectiveDurationSeconds(), 0.0001);
    }

    @Test void noResponseSecondsDefaultToMasterMaximumPlusGrace() {
        CallCompletionStore store = readyStore();
        when(store.findMaster()).thenReturn(new Document("consultantOnGoingSessionControlChatProps",
                new Document("maximumTime", 20).append("graceSeconds", 10)));
        var amounts = settleNoResponse(store, minuteLongWaitlist(),
                new CallCompletionService.NoResponseRequest(ConsultantChatControl.END_REASON, 0));
        assertEquals(30, amounts.noResponse().noResponseSeconds(), 0.0001);
        assertEquals(30, amounts.noResponse().effectiveDurationSeconds(), 0.0001);
        assertEquals(5, amounts.baseAmount(), 0.0001);
    }

    @Test void callShorterThanTheNoResponseWindowIsFreeAndRefundsTheWholeBase() {
        CallCompletionStore store = readyStore();
        Document row = minuteLongWaitlist();
        row.put("timeLap", new Document("startTime", new java.util.Date(1_800_000_040_000L))); // 20 s call
        var amounts = settleNoResponse(store, row,
                new CallCompletionService.NoResponseRequest(ConsultantChatControl.END_REASON, 35));
        assertEquals(0, amounts.baseAmount(), 0.0001);
        assertEquals(0, amounts.consultantAmount(), 0.0001);
        assertEquals(0, amounts.noResponse().effectiveDurationSeconds(), 0.0001);
        assertEquals(3.33, amounts.noResponse().creditCoins(), 0.0001);
        assertEquals(20, amounts.callDurationSeconds(), 0.0001);
    }

    @Test void noResponseReasonIsIgnoredForAnythingButAPrivateCall() {
        CallCompletionStore store = readyStore();
        Document row = minuteLongWaitlist();
        row.put("used_for", "session");
        var amounts = settleNoResponse(store, row,
                new CallCompletionService.NoResponseRequest(ConsultantChatControl.END_REASON, 35));
        assertNull(amounts.noResponse());
    }

    @Test void unknownEndReasonSettlesOrdinarily() {
        CallCompletionStore store = readyStore();
        var amounts = settleNoResponse(store, minuteLongWaitlist(),
                new CallCompletionService.NoResponseRequest("something_else", 35));
        assertNull(amounts.noResponse());
        assertEquals(10, amounts.baseAmount(), 0.0001);
    }

    @Test void explicitZeroConsultantShareOnAConsultantCouponIsHonouredAsFullPlatformFee() {
        CallCompletionStore store = readyStore();
        Document row = minuteLongWaitlist();
        row.put("coupon", new Document("couponId", "V2").append("code", "CONS"));
        when(store.findV2Coupon("V2")).thenReturn(new Document("type", "CONSULTANT").append("appliesOn", "CONSULTATION")
                .append("consultantId", "C").append("consultantShare", 0));
        when(store.findWaitlist("R")).thenReturn(row);
        when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), any()))
                .thenReturn(new CallCompletionStore.ApplyResult(true, 10, row));
        fixedClockService(store).completeFromSnapshot(row, "ended", "user");
        ArgumentCaptor<CallCompletionStore.Amounts> amounts = ArgumentCaptor.forClass(CallCompletionStore.Amounts.class);
        verify(store).claimBoundAndApply(eq("R"), eq("U"), eq("C"), eq("ended"), eq("user"),
                amounts.capture(), any(), any(), any(), any(), any());
        assertEquals(10, amounts.getValue().platformAmount(), 0.0001, "100 - consultantShare(0) = 100% platform");
        assertEquals(0, amounts.getValue().consultantAmount(), 0.0001);
    }

    @Test void consultantCouponWithoutAShareKeepsTheConsultantPlatformShare() {
        CallCompletionStore store = readyStore();
        Document row = minuteLongWaitlist();
        row.put("coupon", new Document("couponId", "V2").append("code", "CONS"));
        when(store.findV2Coupon("V2")).thenReturn(new Document("type", "CONSULTANT").append("appliesOn", "CONSULTATION")
                .append("consultantId", "C"));
        when(store.findWaitlist("R")).thenReturn(row);
        when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), any()))
                .thenReturn(new CallCompletionStore.ApplyResult(true, 10, row));
        fixedClockService(store).completeFromSnapshot(row, "ended", "user");
        ArgumentCaptor<CallCompletionStore.Amounts> amounts = ArgumentCaptor.forClass(CallCompletionStore.Amounts.class);
        verify(store).claimBoundAndApply(eq("R"), eq("U"), eq("C"), eq("ended"), eq("user"),
                amounts.capture(), any(), any(), any(), any(), any());
        assertEquals(4, amounts.getValue().platformAmount(), 0.0001, "platformShare 60 => 40% platform fee");
    }

    @Test void refundPreviewReportsTheCreditWithoutTouchingAnyStoreWrite() {
        CallCompletionStore store = readyStore();
        double credit = fixedClockService(store).previewNoResponseCredit(minuteLongWaitlist(),
                new Document("_id", "C").append("price", new Document("platformShare", 60)), "C", 60, 35);
        assertEquals(5.83, credit, 0.0001);
        verify(store, never()).claimBoundAndApply(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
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
