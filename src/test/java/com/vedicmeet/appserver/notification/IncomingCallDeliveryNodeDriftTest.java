package com.vedicmeet.appserver.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Node 599ff96 / 9711863 / d714ed5: consultant incoming-call push is data-only, dead tokens are pruned. */
class IncomingCallDeliveryNodeDriftTest {
    @SuppressWarnings("unchecked")
    private Map<String, Object> message(FcmPushClient fcm, String role) {
        ArgumentCaptor<Map> payload = ArgumentCaptor.forClass(Map.class);
        verify(fcm).sendDetailed(eq(role), payload.capture());
        return (Map<String, Object>) payload.getValue().get("message");
    }

    @Test @SuppressWarnings("unchecked") void consultantIncomingCallIsDataOnlyWithNoTopLevelNotification() {
        var fcm = mock(FcmPushClient.class);
        when(fcm.sendDetailed(any(), any())).thenReturn(new FcmPushClient.Result(true, null));
        var push = new PushNotificationService(new ObjectMapper(), fcm, null);
        assertTrue(push.sendCallOpening("cons", "cons-token", "Incoming Call", "User is calling you",
                Map.of("type", "incoming_call", "callId", "R"), System.currentTimeMillis() + 45000, false));
        Map<String, Object> message = message(fcm, "cons");
        assertNull(message.get("notification"), "Android must get a data-only message");
        assertEquals("R", ((Map<String, Object>) message.get("data")).get("callId"));
        // Node keeps aps.alert for iOS and the 45 s APNs expiration.
        Map<String, Object> apns = (Map<String, Object>) message.get("apns");
        Map<String, Object> aps = (Map<String, Object>) ((Map<String, Object>) apns.get("payload")).get("aps");
        assertNotNull(aps.get("alert"));
        assertEquals("alert", ((Map<String, Object>) apns.get("headers")).get("apns-push-type"));
        assertEquals("high", ((Map<String, Object>) message.get("android")).get("priority"));
    }

    @Test void userIncomingCallKeepsItsNotificationBlock() {
        var fcm = mock(FcmPushClient.class);
        when(fcm.sendDetailed(any(), any())).thenReturn(new FcmPushClient.Result(true, null));
        var push = new PushNotificationService(new ObjectMapper(), fcm, null);
        push.sendCallOpening("user", "u", "Incoming Call", "C is calling you", Map.of("type", "incoming_call"),
                System.currentTimeMillis() + 45000, false);
        assertNotNull(message(fcm, "user").get("notification"));
    }

    @Test void deadConsultantTokensArePrunedForBothFirebaseErrorCodes() {
        for (String code : new String[]{"messaging/registration-token-not-registered", "messaging/invalid-registration-token"}) {
            var fcm = mock(FcmPushClient.class);
            when(fcm.sendDetailed(any(), any())).thenReturn(new FcmPushClient.Result(false, code));
            var sink = mock(FcmDeadTokenSink.class);
            var push = new PushNotificationService(new ObjectMapper(), fcm, null);
            push.setDeadTokenSink(sink);
            assertFalse(push.sendCallOpening("cons", "dead", "T", "B", Map.of(), System.currentTimeMillis() + 45000, false));
            verify(sink).consultantTokenDead("dead");
        }
    }

    @Test void otherFailuresAndUserTokensAreNeverPruned() {
        var fcm = mock(FcmPushClient.class);
        var sink = mock(FcmDeadTokenSink.class);
        var push = new PushNotificationService(new ObjectMapper(), fcm, null);
        push.setDeadTokenSink(sink);
        when(fcm.sendDetailed(any(), any())).thenReturn(new FcmPushClient.Result(false, "messaging/server-unavailable"));
        push.sendCallOpening("cons", "t", "T", "B", Map.of(), System.currentTimeMillis() + 45000, false);
        when(fcm.sendDetailed(any(), any())).thenReturn(new FcmPushClient.Result(false, "messaging/registration-token-not-registered"));
        push.sendCallOpening("user", "t", "T", "B", Map.of(), System.currentTimeMillis() + 45000, false);
        verifyNoInteractions(sink);
    }

    @Test void pruneFailureNeverFailsTheCallDelivery() {
        var fcm = mock(FcmPushClient.class);
        when(fcm.sendDetailed(any(), any())).thenReturn(new FcmPushClient.Result(false, "messaging/invalid-registration-token"));
        var sink = mock(FcmDeadTokenSink.class);
        doThrow(new IllegalStateException("mongo down")).when(sink).consultantTokenDead(any());
        var push = new PushNotificationService(new ObjectMapper(), fcm, null);
        push.setDeadTokenSink(sink);
        assertFalse(push.sendCallOpening("cons", "t", "T", "B", Map.of(), System.currentTimeMillis() + 45000, false));
    }

    @Test void fcmHttpErrorsMapToFirebaseAdminCodes() {
        assertEquals("messaging/registration-token-not-registered", FcmPushClient.errorCode(new NotificationHttpTransport.Response(404,
                "{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\",\"details\":[{\"errorCode\":\"UNREGISTERED\"}]}}")));
        assertEquals("messaging/registration-token-not-registered", FcmPushClient.errorCode(new NotificationHttpTransport.Response(404, "")));
        assertEquals("messaging/invalid-registration-token", FcmPushClient.errorCode(new NotificationHttpTransport.Response(400,
                "{\"error\":{\"code\":400,\"status\":\"INVALID_ARGUMENT\",\"message\":\"The registration token is not a valid FCM registration token\"}}")));
        assertNull(FcmPushClient.errorCode(new NotificationHttpTransport.Response(400,
                "{\"error\":{\"code\":400,\"status\":\"INVALID_ARGUMENT\",\"message\":\"Invalid JSON payload\"}}")));
        assertNull(FcmPushClient.errorCode(new NotificationHttpTransport.Response(500, "not json")));
    }
}
