package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import com.vedicmeet.appserver.telephony.ExotelGateway;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallOpenPstnTest {
    private final ExotelConsultationDialService dial=mock(ExotelConsultationDialService.class);
    static class Fake extends CallOpenServiceTest.Fake {
        long seconds; int releases; Map<String,Object> alert; boolean failAlert; String state="initiated";
        Fake(){user=new Document("name","User").append("details",new Document("phone","9000000001"))
                .append("device",new Document("fcmToken",List.of("test-user-token")).append("voipToken","test-user-voip"));
            consultant=new Document("accountName","Consultant").append("details",new Document("phone","9000000002"))
                    .append("device",new Document("fcmToken",List.of("test-cons-token")).append("voipToken","test-cons-voip"));}
        @Override public void sendPstnAlert(String t,String title,String body,Map<String,Object> data){alert=data;if(failAlert)throw new IllegalStateException("injected FCM outage");}
        @Override public void registerMissedTimer(String room,long seconds){this.seconds=seconds;missedTimerRegistered=true;}
        @Override public void releaseConsultantCall(String c,String r){releases++;}
        @Override public Map<String,String> readCallHash(String r){return Map.of("status",state,"attemptId",String.valueOf(writtenHash.get("attemptId")));}
    }
    @Test void pstnCallsConsultantFirstWithoutVoipOrOrdinaryAppIncomingCalls(){
        Fake f=new Fake();new LegacyCallOpenReference(f,dial,"exotel").openCall("user","U","C","R","audio",true);
        verify(dial).requireEnabled();verify(dial).dial(eq("R"),eq("U"),eq("C"),eq(String.valueOf(f.writtenHash.get("attemptId"))),eq(f.user),eq(f.consultant));
        assertEquals(30,f.seconds);assertEquals(0,f.voipCount);assertTrue(f.fcm.isEmpty());
        assertEquals("exotel_call_alert",f.alert.get("type"));assertEquals("chat",f.alert.get("callMode"));
        assertEquals("9000000001",f.alert.get("userPhoneNumber"));assertEquals("initiated",f.alert.get("callState"));
        assertFalse(f.alert.containsKey("autoAccept"));assertEquals(0,f.releases);
        assertNotNull(f.writtenHash.get("attemptId"));
    }
    @Test void disabledPstnDoesNotFallBackToLiveKitOrTouchAnyStore(){
        var store=mock(CallOpenStore.class);doThrow(new IllegalStateException("disabled")).when(dial).requireEnabled();
        assertThrows(IllegalStateException.class,()->new LegacyCallOpenReference(store,dial,"exotel").openCall("user","U","C","R","audio"));
        verifyNoInteractions(store);
    }
    @Test void invalidPhoneIsRejectedBeforeRedisHashOrMongoInitiation(){
        Fake f=new Fake();f.user.remove("details");
        assertThrows(IllegalArgumentException.class,()->new LegacyCallOpenReference(f,dial,"exotel").openCall("user","U","C","R","audio"));
        assertFalse(f.hashWritten);assertFalse(f.callInitiatedCreated);assertEquals(1,f.releases);
        verify(dial,never()).dial(anyString(),anyString(),anyString(),anyString(),any(),any());
    }
    @Test void unknownProviderOutcomeHoldsOwnershipAndDoesNotSendSuccessAlert(){
        Fake f=new Fake();when(dial.dial(anyString(),anyString(),anyString(),anyString(),any(),any()))
                .thenThrow(new ExotelGateway.SubmissionFailure("EXOTEL_OUTCOME_UNKNOWN",true));
        assertThrows(ExotelGateway.SubmissionFailure.class,()->new LegacyCallOpenReference(f,dial,"exotel").openCall("user","U","C","R","audio"));
        assertEquals(0,f.releases);assertNull(f.alert);assertFalse(f.missedTimerRegistered);
    }
    @Test void definiteRejectionReleasesOwnershipAfterTheDialAdapterCanceledItsRow(){
        Fake f=new Fake();when(dial.dial(anyString(),anyString(),anyString(),anyString(),any(),any()))
                .thenThrow(new ExotelGateway.SubmissionFailure("EXOTEL_ISSUE",false));
        assertThrows(ExotelGateway.SubmissionFailure.class,()->new LegacyCallOpenReference(f,dial,"exotel").openCall("user","U","C","R","audio"));
        assertEquals(1,f.releases);assertNull(f.alert);
    }
    @Test void confirmedDialWithFailedAlertKeepsItsClockAndOwnership(){
        Fake f=new Fake();f.failAlert=true;
        assertThrows(IllegalStateException.class,()->new LegacyCallOpenReference(f,dial,"exotel").openCall("user","U","C","R","audio"));
        assertEquals(30,f.seconds);assertEquals(0,f.releases);
    }
    @Test void callbackBeatingPostResponseDoesNotHaveItsLegTwoOrBillingClockReset(){
        Fake f=new Fake();f.state="accepted";
        new LegacyCallOpenReference(f,dial,"exotel").openCall("user","U","C","R","audio");
        assertFalse(f.missedTimerRegistered);
    }
}
