package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExotelCompletionSafetyTest {
    private static final String SID = "provider-SID-test";
    private final CallCompletionStore.ExotelCompletion proof =
            new CallCompletionStore.ExotelCompletion(SID, 61.25, "https://recordings.example.test/test.mp3?token=fake-test");

    @Test
    void positiveCarrierDurationSettlesWithoutRedisAndWithoutAppStartTime() {
        CallCompletionStore store = ready("missed");
        when(store.getCallHash("R")).thenReturn(Map.of());
        when(store.claimExotelAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), eq(proof)))
                .thenReturn(new CallCompletionStore.ApplyResult(true, 10.21, row("completed")));
        var result = service(store).completeFromExotel("R", proof);
        assertEquals(CallCompletionService.Outcome.COMPLETED, result.outcome());
        assertEquals(61.25, result.amounts().callDurationSeconds());
        assertEquals(10.21, result.actualUserDeduction());
        verify(store, never()).claimAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any());
        verify(store,never()).clearRuntime(any(),any());
        verify(store,never()).callNextWaitingUser(any(),any(),any());
    }

    @Test
    void positiveDurationCanRecoverRedisOutageButZeroCannot() {
        CallCompletionStore store = ready("progress");
        when(store.getCallHash("R")).thenThrow(new IllegalStateException("injected Redis outage"));
        assertEquals(CallCompletionService.Outcome.DUPLICATE, service(store).completeFromExotel("R", proof).outcome());
        verify(store).claimExotelAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), eq(proof));
        clearInvocations(store);
        assertThrows(IllegalStateException.class, () -> service(store).completeFromExotel("R", zero()));
        verify(store, never()).findWaitlist(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"node", "", "another-runtime"})
    void durableOwnerIsRequiredEvenWhenRedisIsMissing(String owner) {
        CallCompletionStore store = ready("progress");
        when(store.getCallHash("R")).thenReturn(Map.of());
        Document row = row("progress");
        row.get("session_info", Document.class).put("callOwner", owner);
        when(store.findWaitlist("R")).thenReturn(row);
        assertEquals(CallCompletionService.Outcome.NOT_JAVA_OWNED, service(store).completeFromExotel("R", proof).outcome());
        verify(store, never()).findUser(anyString());
    }

    @Test
    void nodeRedisOwnerIsNotOverriddenByMongoJavaMarker() {
        CallCompletionStore store = ready("progress");
        when(store.getCallHash("R")).thenReturn(Map.of("status", "accepted", "owner", "node"));
        assertEquals(CallCompletionService.Outcome.NOT_JAVA_OWNED, service(store).completeFromExotel("R", proof).outcome());
        verify(store, never()).findWaitlist(anyString());
    }

    @Test
    void normalAppCompletionCannotIgnoreAnExplicitDurableNodeOwner() {
        CallCompletionStore store = ready("progress");
        Document row = row("progress");
        row.get("session_info", Document.class).put("callOwner", "node");
        when(store.findWaitlist("R")).thenReturn(row);
        assertEquals(CallCompletionService.Outcome.NOT_JAVA_OWNED,
                service(store).complete("R", null, null, "ended", "user").outcome());
        verify(store, never()).findUser(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"wrong-sid", "wrong-courier", "unbound-sid", "redis-sid", "redis-room"})
    void staleOrUnboundProviderEvidenceCannotMoveMoney(String mismatch) {
        CallCompletionStore store = ready("progress");
        Document row = row("progress"), session = row.get("session_info", Document.class);
        switch (mismatch) {
            case "wrong-sid" -> session.put("exotelCallSid", "old-SID");
            case "unbound-sid" -> session.remove("exotelCallSid");
            case "wrong-courier" -> session.put("callModeCourier", "livekit");
            case "redis-sid" -> when(store.getCallHash("R")).thenReturn(Map.of("owner", "java", "exotelCallSid", "old-SID"));
            case "redis-room" -> when(store.getCallHash("R")).thenReturn(Map.of("owner", "java", "roomId", "another-room"));
        }
        when(store.findWaitlist("R")).thenReturn(row);
        assertEquals(CallCompletionService.Outcome.PROVIDER_MISMATCH, service(store).completeFromExotel("R", proof).outcome());
        verify(store, never()).findUser(anyString());
    }

    @Test
    void redisActorCannotRedirectProviderPayout() {
        CallCompletionStore store = ready("progress");
        when(store.getCallHash("R")).thenReturn(Map.of("owner", "java", "consultantId", "attacker"));
        assertEquals(CallCompletionService.Outcome.PARTICIPANT_MISMATCH, service(store).completeFromExotel("R", proof).outcome());
        verify(store, never()).findConsultant(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"initiated", "missed", "canceled", "waiting"})
    void zeroDurationCannotBypassProgressGuard(String status) {
        CallCompletionStore store = ready(status);
        assertEquals(CallCompletionService.Outcome.DUPLICATE, service(store).completeFromExotel("R", zero()).outcome());
        verify(store, never()).claimExotelAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), any());
    }

    @Test
    void zeroDurationNeedsAcceptedRedisAndUsesOrdinaryElapsedTimeIfAccepted() {
        CallCompletionStore store = ready("progress");
        when(store.getCallHash("R")).thenReturn(Map.of());
        assertEquals(CallCompletionService.Outcome.REDIS_NOT_ACCEPTED, service(store).completeFromExotel("R", zero()).outcome());
        verify(store, never()).findWaitlist(anyString());
        when(store.getCallHash("R")).thenReturn(Map.of("owner", "java", "status", "accepted","attemptId","A"));
        Document row = row("progress").append("timeLap", new Document("startTime", new Date(System.currentTimeMillis() - 60_000)));
        when(store.findWaitlist("R")).thenReturn(row);
        service(store).completeFromExotel("R", zero());
        var amounts = ArgumentCaptor.forClass(CallCompletionStore.Amounts.class);
        verify(store).claimExotelAndApply(eq("R"), eq("U"), eq("C"), eq("ended"), eq("system"),
                amounts.capture(), any(), any(), any(), any(), any());
        assertTrue(amounts.getValue().callDurationSeconds() >= 60 && amounts.getValue().callDurationSeconds() < 65);
    }

    @Test
    void completedRowsNeverSettleAgainEvenWithLongerCarrierDuration() {
        CallCompletionStore store = ready("completed");
        assertEquals(CallCompletionService.Outcome.DUPLICATE, service(store).completeFromExotel("R", proof).outcome());
        verify(store, never()).findUser(anyString());
    }

    @Test
    void missingRowAndMissingActorsCannotSettle() {
        CallCompletionStore store = ready("progress");
        when(store.findWaitlist("R")).thenReturn(null);
        assertEquals(CallCompletionService.Outcome.NOT_FOUND, service(store).completeFromExotel("R", proof).outcome());
        when(store.findWaitlist("R")).thenReturn(row("progress"));
        when(store.findUser("U")).thenReturn(null);
        assertEquals(CallCompletionService.Outcome.NOT_FOUND, service(store).completeFromExotel("R", proof).outcome());
    }

    @Test
    void failedProviderTransactionLeavesClocksAndQueueIntact() {
        CallCompletionStore store = ready("progress");
        when(store.claimExotelAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("injected rollback"));
        assertThrows(IllegalStateException.class, () -> service(store).completeFromExotel("R", proof));
        verify(store, never()).clearRuntime(anyString(), anyString());
        verify(store, never()).callNextWaitingUser(any(), anyString(), any());
    }

    @Test
    void oneHundredRacingProviderAndAppCompletionsHaveOneWinningEffectsPath() throws Exception {
        // The store models the atomic-claim contract. Real Mongo rollback/race is a separate Docker gate.
        CallCompletionStore store = ready("progress");
        AtomicBoolean winner = new AtomicBoolean();
        org.mockito.stubbing.Answer<CallCompletionStore.ApplyResult> claim = invocation ->
                new CallCompletionStore.ApplyResult(winner.compareAndSet(false, true), 10, row("completed"));
        when(store.claimBoundAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(),any())).thenAnswer(claim);
        when(store.claimExotelAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), any())).thenAnswer(claim);
        CallCompletionService service = service(store);
        ExecutorService threads = Executors.newFixedThreadPool(12);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<CallCompletionService.Result>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 100; i++) {
                boolean provider = i % 2 == 0;
                futures.add(threads.submit(() -> { go.await(); return provider ? service.completeFromExotel("R", proof)
                        : service.complete("R", null, null, "ended", "user"); }));
            }
            go.countDown();
            int completed = 0;
            for (var future : futures) if (future.get(15, TimeUnit.SECONDS).outcome() == CallCompletionService.Outcome.COMPLETED) completed++;
            assertEquals(1, completed);
            // Durable effects are inserted by the actual transaction, tested separately.
            verify(store,never()).clearRuntime(any(),any());
            verify(store,never()).notifyCallEnded(any(),any(),any(),any(),any(),any(),anyDouble());
        } finally { threads.shutdownNow(); }
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1, 14400.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void invalidDurationFailsBeforeAnyStoreEffects(double duration) {
        assertThrows(IllegalArgumentException.class, () -> new CallCompletionStore.ExotelCompletion(SID, duration, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "bad sid", "sid\nsecret", "sid?token=fake"})
    void invalidSidIsRejected(String sid) {
        assertThrows(IllegalArgumentException.class, () -> new CallCompletionStore.ExotelCompletion(sid, 1, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:///tmp/test", "https://user:fake@recordings.example.test/a", "javascript:alert(1)",
            "https://recordings.example.test/a#fake", "not a URL"})
    void unsafeRecordingMetadataIsRejectedWithoutEchoingIt(String url) {
        var failure = assertThrows(IllegalArgumentException.class, () -> new CallCompletionStore.ExotelCompletion(SID, 1, url));
        assertEquals("Invalid Exotel recording metadata", failure.getMessage());
    }

    @Test
    void validBoundaryEvidenceHasRedactedToStringAndNoUnsafeDefaultStoreFallback() {
        assertDoesNotThrow(() -> new CallCompletionStore.ExotelCompletion(SID, 14400, null));
        assertEquals("ExotelCompletion[redacted]", proof.toString());
        CallCompletionStore unsupported = mock(CallCompletionStore.class, CALLS_REAL_METHODS);
        assertThrows(UnsupportedOperationException.class, () -> unsupported.claimExotelAndApply("R", "U", "C",
                "ended", "system", null, null, null, null, null, proof));
    }

    private CallCompletionStore.ExotelCompletion zero() { return new CallCompletionStore.ExotelCompletion(SID, 0, null); }
    private CallCompletionService service(CallCompletionStore store) { return new CallCompletionService(store, new CallTimeoutSettlementService()); }
    private CallCompletionStore ready(String status) {
        CallCompletionStore store = mock(CallCompletionStore.class);
        when(store.getCallHash("R")).thenReturn(Map.of("owner", "java", "status", "accepted", "userId", "U", "consultantId", "C","attemptId","A"));
        when(store.findWaitlist("R")).thenReturn(row(status));
        when(store.findUser("U")).thenReturn(new Document("_id", "U").append("wallet", 100));
        when(store.findConsultant("C")).thenReturn(new Document("_id", "C").append("price", new Document("default", 20).append("platformShare", 60)));
        when(store.evaluateCompletionPolicy(anyString(), anyString(), any())).thenReturn(new CallCompletionStore.CompletionPolicy(false, false, null));
        when(store.claimExotelAndApply(anyString(), anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), any())).thenReturn(new CallCompletionStore.ApplyResult(false, 0, null));
        return store;
    }
    private Document row(String status) {
        return new Document("_id", "R").append("user_id", "U").append("consultant_id", "C").append("status", status)
                .append("used_for", "private_call").append("session_info", new Document("callOwner", "java")
                        .append("callModeCourier", "exotel").append("exotelCallSid", SID).append("price", 10).append("basePrice", 20).append("callAttemptId","A"));
    }
}
