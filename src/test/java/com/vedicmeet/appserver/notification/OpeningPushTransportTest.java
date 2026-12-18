package com.vedicmeet.appserver.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class OpeningPushTransportTest {
    @Test @SuppressWarnings("unchecked") void incomingFcmHasBoundedAndroidAndApnsExpiryAndOriginalCallData(){
        var fcm=mock(FcmPushClient.class);when(fcm.sendDetailed(any(),any())).thenReturn(new FcmPushClient.Result(true,null));
        var push=new PushNotificationService(new ObjectMapper(),fcm,null);long until=System.currentTimeMillis()+45000;
        assertTrue(push.sendCallOpening("user","test-device","Incoming Call","Test is calling you",Map.of("sentAt",123,"type","incoming_call"),until,false));
        ArgumentCaptor<Map> payload=ArgumentCaptor.forClass(Map.class);verify(fcm).sendDetailed(eq("user"),payload.capture());
        Map message=(Map)payload.getValue().get("message"),android=(Map)message.get("android"),apns=(Map)message.get("apns");
        String ttl=String.valueOf(android.get("ttl"));assertTrue(ttl.endsWith("s"));assertFalse(ttl.endsWith("ms"));
        double seconds=Double.parseDouble(ttl.substring(0,ttl.length()-1));assertTrue(seconds>0&&seconds<=45);
        assertEquals(String.valueOf(until/1000),((Map)apns.get("headers")).get("apns-expiration"));
        assertEquals("123",((Map)message.get("data")).get("sentAt"));assertNotNull(message.get("notification"));
    }
    @Test void expiredDeliveryAndFalseProviderResultAreNotSuccess(){
        var fcm=mock(FcmPushClient.class);var push=new PushNotificationService(new ObjectMapper(),fcm,null);
        assertFalse(push.sendCallOpening("cons","test","T","B",Map.of(),1,false));verifyNoInteractions(fcm);
        assertFalse(push.sendCallOpening("cons","test","T","B",Map.of(),System.currentTimeMillis()+10000,false));
    }
}
