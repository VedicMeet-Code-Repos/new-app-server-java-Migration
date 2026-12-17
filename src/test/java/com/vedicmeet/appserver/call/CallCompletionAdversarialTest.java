package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallCompletionAdversarialTest {
    @Test
    void nodeOwnedCallCannotBeSettledByJava() {
        CallCompletionStore store = mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of("owner", "node", "status", "accepted"));
        assertEquals(CallCompletionService.Outcome.NOT_JAVA_OWNED,
                service(store).complete("R", "U", "C", "completed", "user").outcome());
        verify(store).getCallHash("R");
        verifyNoMoreInteractions(store);
    }

    @Test
    void legacyHashWithoutOwnerCannotBeSettledByJava() {
        CallCompletionStore store = mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of("status", "accepted"));
        assertEquals(CallCompletionService.Outcome.NOT_JAVA_OWNED,
                service(store).complete("R", "U", "C", "completed", "user").outcome());
        verify(store).getCallHash("R");
        verifyNoMoreInteractions(store);
    }

    @Test
    void callerCannotRedirectSettlementToAnotherUsersWallet() {
        CallCompletionStore store = ready();
        assertEquals(CallCompletionService.Outcome.PARTICIPANT_MISMATCH,
                service(store).complete("R", "another-user", "C", "completed", "user").outcome());
        verify(store, never()).findUser(anyString());
        verify(store, never()).claimAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any());
    }

    @Test
    void redisParticipantMismatchCannotRedirectConsultantPayout() {
        CallCompletionStore store = ready();
        when(store.getCallHash("R")).thenReturn(Map.of("owner", "java", "status", "accepted",
                "userId", "U", "consultantId", "another-consultant","attemptId","A"));
        assertEquals(CallCompletionService.Outcome.PARTICIPANT_MISMATCH,
                service(store).complete("R", null, null, "completed", "system").outcome());
        verify(store, never()).findConsultant(anyString());
        verify(store, never()).claimAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any());
    }

    @Test
    void cancelledCallCannotBeSettledOrResurrected() {
        CallCompletionStore store = ready();
        when(store.findWaitlist("R")).thenReturn(waitlist().append("status", "canceled"));
        assertEquals(CallCompletionService.Outcome.DUPLICATE, service(store).complete("R", null, null, "completed", "user").outcome());
        verify(store, never()).claimAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any());
    }

    @Test
    void databaseFailureBeforeCommitDoesNotClearBillingClockOrAdvanceQueue() {
        CallCompletionStore store = ready();
        when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(),any())).thenThrow(new IllegalStateException("transaction aborted"));
        assertThrows(IllegalStateException.class, () -> service(store).complete("R", null, null, "completed", "user"));
        verify(store, never()).clearRuntime(anyString(), anyString());
        verify(store, never()).callNextWaitingUser(any(), anyString(), any());
    }

    @Test
    void committedMoneyDoesNotAttemptInlineBestEffortDelivery() {
        CallCompletionStore store = ready();
        when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(),any())).thenReturn(new CallCompletionStore.ApplyResult(true, 20, waitlist()));
        doThrow(new IllegalStateException("simulated provider timeout")).when(store)
                .notifyCallEnded(anyString(), anyString(), any(), any(), any(), any(), anyDouble());
        assertEquals(CallCompletionService.Outcome.COMPLETED,
                service(store).complete("R", null, null, "completed", "user").outcome());
        verify(store,never()).deleteCallInitiated(any(),any(),any());
        verify(store,never()).notifyCallEnded(any(),any(),any(),any(),any(),any(),anyDouble());
        verify(store,never()).callNextWaitingUser(any(),any(),any());
    }

    @Test
    void v2CouponWindowIsPassedToCalculatorWithoutVariantId() {
        CallCompletionStore store = ready();
        Document waitlist = waitlist().append("coupon", new Document("couponId", "coupon-test")
                .append("pricingType", "PERCENT").append("discountWindowSeconds", 300).append("discountPercent", 25));
        when(store.findWaitlist("R")).thenReturn(waitlist);
        CallTimeoutSettlementService calculator = mock(CallTimeoutSettlementService.class);
        when(calculator.compute(any())).thenReturn(new CallTimeoutSettlementService.CallTimeoutSettlement());
        when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(),any())).thenReturn(new CallCompletionStore.ApplyResult(false, 0, null));
        new CallCompletionService(store, calculator).complete("R", null, null, "completed", "cons");
        ArgumentCaptor<CallTimeoutSettlementService.Input> captured = ArgumentCaptor.forClass(CallTimeoutSettlementService.Input.class);
        verify(calculator).compute(captured.capture());
        assertTrue(captured.getValue().hasVariant);
        assertEquals(300, captured.getValue().offerDuration);
        assertEquals(25, captured.getValue().offerPrice);
        assertEquals("PERCENT", captured.getValue().couponType);
        assertEquals("cons", captured.getValue().callEndedBy);
    }

    @Test
    void invalidRedisAcceptanceHasNoMongoOrTimerSideEffects() {
        CallAcceptStore store = mock(CallAcceptStore.class);
        when(store.claimAcceptance(eq("R"), eq("intruder"), eq(false), anyLong()))
                .thenReturn(new CallAcceptStore.AcceptanceClaim(CallAcceptStore.ClaimType.INVALID_STATE, Map.of()));
        new CallAcceptService(store).acceptCall("R", "intruder", null, null);
        verify(store, never()).markAccepted(any(),any(),any(),any());
        verify(store, never()).startDurationTimer(anyString(), anyLong());
        verify(store, never()).progressWaitlist(anyString());
    }

    private CallCompletionService service(CallCompletionStore store) {
        return new CallCompletionService(store, new CallTimeoutSettlementService());
    }
    private CallCompletionStore ready() {
        CallCompletionStore store = mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of("owner", "java", "status", "accepted", "userId", "U", "consultantId", "C","attemptId","A"));
        when(store.findWaitlist("R")).thenReturn(waitlist());
        when(store.findUser("U")).thenReturn(new Document("_id", "U").append("wallet", 100));
        when(store.findConsultant("C")).thenReturn(new Document("_id", "C").append("price", new Document("default", 20).append("platformShare", 60)));
        when(store.evaluateCompletionPolicy(anyString(), anyString(), any()))
                .thenReturn(new CallCompletionStore.CompletionPolicy(false, false, null));
        return store;
    }
    private Document waitlist() {
        return new Document("_id", "R").append("status", "progress").append("user_id", "U").append("consultant_id", "C")
                .append("used_for", "private_call").append("session_info", new Document("price", 10).append("basePrice", 20).append("callOwner","java").append("callAttemptId","A"))
                .append("timeLap", new Document("startTime", new Date(System.currentTimeMillis() - 120_000)));
    }
}
