package com.vedicmeet.appserver.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** CALL_EXECUTION_ENABLED start-up check: FCM always, APNs only while CALL_APNS_REQUIRED is true. */
class CallTransportReadyTest {

    private PushNotificationService service(boolean fcmReady, boolean apnsReady, boolean apnsRequired) {
        FcmPushClient fcm = mock(FcmPushClient.class);
        ApnsVoipPushClient apns = mock(ApnsVoipPushClient.class);
        when(fcm.isReady()).thenReturn(fcmReady);
        when(apns.isReady()).thenReturn(apnsReady);
        PushNotificationService service = new PushNotificationService(new ObjectMapper(), fcm, apns);
        service.setApnsRequired(apnsRequired);
        return service;
    }

    @Test
    void defaultStillNeedsBothTransports() {
        assertFalse(service(true, false, true).callTransportReady());
        assertTrue(service(true, true, true).callTransportReady());
    }

    @Test
    void androidOnlyTestNeedsFcmAlone() {
        assertTrue(service(true, false, false).callTransportReady());
    }

    @Test
    void fcmIsNeverOptional() {
        assertFalse(service(false, true, false).callTransportReady());
        assertFalse(service(false, false, false).callTransportReady());
    }

    @Test
    void missingClientsAreNotReady() {
        PushNotificationService none = new PushNotificationService(new ObjectMapper());
        none.setApnsRequired(false);
        assertFalse(none.callTransportReady());
    }
}
