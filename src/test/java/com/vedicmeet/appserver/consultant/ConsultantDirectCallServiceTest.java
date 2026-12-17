package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.telephony.ExotelGateway;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConsultantDirectCallServiceTest {
    private final ObjectId consultantId = new ObjectId(), userId = new ObjectId(), waitlistId = new ObjectId(), attemptId = new ObjectId();
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-12T23:59:00Z"), ZoneOffset.UTC);
    private ConsultantDirectCallStore store;
    private ExotelGateway gateway;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private ConsultantDirectCallService service;
    private Document actor, user, waitlist;
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        store = mock(ConsultantDirectCallStore.class); gateway = mock(ExotelGateway.class); redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class); when(redis.opsForValue()).thenReturn(values);
        service = new ConsultantDirectCallService(store, gateway, redis, clock);
        actor = new Document("_id", consultantId).append("details", new Document("phone", "9000000001"));
        user = new Document("_id", userId).append("details", new Document("phone", "9000000002"));
        waitlist = new Document("_id", waitlistId).append("user_id", userId.toHexString()).append("status", "completed");
        when(store.waitlist(waitlistId.toHexString(), consultantId.toHexString())).thenReturn(waitlist);
        when(store.user(userId.toHexString())).thenReturn(user);
        when(store.reserve(any(), any(), any(), anyString(), anyDouble(), anyDouble(), any())).thenReturn(new Document("_id", attemptId));
        when(gateway.connect(any())).thenReturn(new ExotelGateway.Submitted("fake-sid"));
    }
    @Test void happyPathUsesUtcDayNodeDefaultsAndOneHourSidCorrelation() {
        assertEquals(attemptId.toHexString(), service.call(actor, waitlistId.toHexString()).get("callId"));
        verify(store).reserve(eq(consultantId), eq(userId), eq(waitlistId), eq("2026-11-12"), eq(5.0), eq(1.0), any());
        verify(gateway).connect(new ExotelGateway.Connect("09000000001", "09000000002", 120, "direct_call:" + attemptId));
        verify(values).set("exotel_direct:fake-sid", attemptId.toHexString(), Duration.ofHours(1));
    }
    @ParameterizedTest @CsvSource({"0,120", "-1,30", "300,14400", "1.5,90", "bad,120"})
    void timeLimitUsesNodeDefaultAndBounds(String configured, double expected) {
        when(store.settings()).thenReturn(new Document("consultantDailyCallProps", new Document("audioCallLimitInMins", configured)));
        service.call(actor, waitlistId.toHexString());
        verify(gateway).connect(argThat(input -> input.timeLimitSeconds() == expected));
    }
    @Test void missingPhoneFallsBackToIntakeForm() {
        user.put("details", new Document()); waitlist.put("request_form", new Document("phoneNumber", "+919000000002"));
        service.call(actor, waitlistId.toHexString());
        verify(gateway).connect(argThat(input -> "09000000002".equals(input.to())));
    }
    @Test void missingWaitlistInputIsRejectedBeforeAnyDependency() {
        assertEquals("waitlistId is required", assertThrows(IllegalArgumentException.class, () -> service.call(actor, "")).getMessage());
        verifyNoInteractions(store, gateway, redis);
    }
    @Test void anotherConsultantsRecordCannotBeDialed() {
        when(store.waitlist(anyString(), anyString())).thenReturn(null);
        assertEquals("Consultation record not found", assertThrows(IllegalArgumentException.class,
                () -> service.call(actor, waitlistId.toHexString())).getMessage());
        verifyNoInteractions(gateway);
    }
    @Test void activeBillableCallCannotBeUsedAsDirectFollowUp() {
        waitlist.put("status", "progress");
        assertThrows(IllegalArgumentException.class, () -> service.call(actor, waitlistId.toHexString()));
        verify(store, never()).reserve(any(), any(), any(), anyString(), anyDouble(), anyDouble(), any()); verifyNoInteractions(gateway);
    }
    @Test void deletedUserCannotBeDialed() {
        user.put("isDeleted", true);
        assertThrows(IllegalArgumentException.class, () -> service.call(actor, waitlistId.toHexString())); verifyNoInteractions(gateway);
    }
    @Test void failedAtomicReservationDoesNotPlaceACall() {
        when(store.reserve(any(), any(), any(), anyString(), anyDouble(), anyDouble(), any())).thenThrow(new IllegalStateException("write conflict"));
        assertThrows(IllegalStateException.class, () -> service.call(actor, waitlistId.toHexString())); verifyNoInteractions(gateway);
    }
    @Test void knownProviderRejectionMarksFailed() {
        when(gateway.connect(any())).thenThrow(new ExotelGateway.SubmissionFailure("Rejected", false));
        assertThrows(ExotelGateway.SubmissionFailure.class, () -> service.call(actor, waitlistId.toHexString()));
        verify(store).submissionFailure(attemptId, false); verify(gateway, times(1)).connect(any());
    }
    @Test void uncertainSubmissionIsRetainedForCallbackRatherThanReportedSafeToRedial() {
        when(gateway.connect(any())).thenThrow(new ExotelGateway.SubmissionFailure("Unknown", true));
        assertThrows(ExotelGateway.SubmissionFailure.class, () -> service.call(actor, waitlistId.toHexString()));
        verify(store).submissionFailure(attemptId, true); verify(gateway, times(1)).connect(any());
    }
    @Test void redisOutageAfterProviderAcceptanceDoesNotHideSuccessfulDial() {
        doThrow(new IllegalStateException("cache unavailable")).when(values).set(anyString(), anyString(), any(Duration.class));
        assertEquals("fake-sid", service.call(actor, waitlistId.toHexString()).get("sid"));
        verify(store).attachSid(attemptId, "fake-sid"); verify(store, never()).submissionFailure(any(), anyBoolean());
    }
    @Test void missingProviderSidIsOmittedJustAsNodeUndefinedIsOmitted() {
        when(gateway.connect(any())).thenReturn(new ExotelGateway.Submitted(null));
        assertFalse(service.call(actor, waitlistId.toHexString()).containsKey("sid"));
        verify(store, never()).attachSid(any(), anyString());
    }
}
