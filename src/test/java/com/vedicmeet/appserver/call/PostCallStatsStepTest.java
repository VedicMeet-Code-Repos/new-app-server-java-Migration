package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.CleverTapClient;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.session.UserConsultantStatsService;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Node call.js:2892 -> userConsultantStatsOperationHandler, run as a checkpointed post-call step. */
class PostCallStatsStepTest {
    CallPostCallStore store;
    CallIntegrationOutboxService outbox;
    CallPostCallMoneyService money;
    UserConsultantStatsService stats;
    Document p;
    CallIntegrationOutboxService.ClaimedJob job;
    PushNotificationService push;
    CleverTapClient clever;
    ChatServerClient chat;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        store = mock(CallPostCallStore.class);
        outbox = mock(CallIntegrationOutboxService.class);
        money = mock(CallPostCallMoneyService.class);
        push = mock(PushNotificationService.class);
        clever = mock(CleverTapClient.class);
        chat = mock(ChatServerClient.class);
        stats = mock(UserConsultantStatsService.class);
        p = PostCallTestFixtures.payload();
        job = PostCallTestFixtures.job(p);
        Document row = PostCallTestFixtures.waitlist(p);
        when(store.validate(job)).thenAnswer(i -> new CallPostCallStore.Snapshot(p, row, job.raw()));
        when(store.actor(Collections.USERS, "U")).thenReturn(new Document("_id", "U")
                .append("details", new Document("phone", "p")).append("device", new Document()));
        when(store.actor(Collections.CONSULTANTS, "C")).thenReturn(new Document("_id", "C").append("device", new Document()));
        when(clever.isReady()).thenReturn(true);
        when(chat.createSummary(anyMap())).thenReturn(Map.of("success", true));
        when(outbox.stepCompleted(eq(job), anyString())).thenAnswer(i -> job.completedSteps().contains(i.getArgument(1)));
        doAnswer(i -> {
            ((List<String>) job.raw().get("completedSteps")).add(i.getArgument(1));
            return null;
        }).when(outbox).markStep(eq(job), anyString());
        when(stats.recordConsultation(any(), any(), any(), anyDouble(), anyDouble(), any()))
                .thenReturn(new UserConsultantStatsService.Result(true, null));
    }

    private CallPostProcessingService service(boolean enabled) {
        return new CallPostProcessingService(store, outbox, money, push, clever, chat, stats, enabled);
    }

    @Test
    void recordsTheConsultationOnceWithNodesDurationAndDeduction() {
        service(true).process(job);

        verify(stats).recordConsultation(eq("R"), eq("U"), eq("C"), eq(2.98), eq(20.0),
                eq(new Date(1_800_000_179_000L))); // 179 s = 2.98 min, rounded to 2 dp like Node
        assertTrue(job.completedSteps().contains("user-consultant-stats"));

        service(true).process(job); // retry: the checkpoint prevents a second call
        verify(stats, times(1)).recordConsultation(any(), any(), any(), anyDouble(), anyDouble(), any());
    }

    @Test
    void sessionBookingsRecordZeroSpendBecauseNodeDeductionIsZeroForThem() {
        p.put("usedFor", "session");
        service(true).process(job);
        verify(stats).recordConsultation(eq("R"), eq("U"), eq("C"), anyDouble(), eq(0.0), any());
    }

    @Test
    void switchOffAndMissingServiceLeaveTheStatsAlone() {
        service(false).process(job);
        new CallPostProcessingService(store, outbox, money, push, clever, chat).process(job);
        verifyNoInteractions(stats);
    }

    @Test
    void aMongoFailureKeepsTheJobRetryingInsteadOfDroppingTheStats() {
        when(stats.recordConsultation(any(), any(), any(), anyDouble(), anyDouble(), any()))
                .thenThrow(new IllegalStateException("mongo down"));
        assertThrows(IllegalStateException.class, () -> service(true).process(job));
        assertFalse(job.completedSteps().contains("user-consultant-stats"));
        verify(store, never()).finish(job);
    }
}
