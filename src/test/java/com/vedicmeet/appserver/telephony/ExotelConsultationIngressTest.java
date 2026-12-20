package com.vedicmeet.appserver.telephony;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import java.util.Map;
import java.util.LinkedHashMap;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExotelConsultationIngressTest {
    static final String ROOM="000000000000000000000003", ATTEMPT="attempt-test", SID="sid-test";
    private final ExotelConsultationStore store=mock(ExotelConsultationStore.class);
    private ExotelConsultationWebhookService service(){return new ExotelConsultationWebhookService(store,true);}
    static Document row(){return new Document("status","initiated").append("user_id","U").append("consultant_id","C")
            .append("session_info",new Document("callOwner","java").append("callModeCourier","exotel")
                    .append("callAttemptId",ATTEMPT).append("exotelSubmissionAttempt",ATTEMPT).append("exotelCallSid",SID));}
    private Map<String,Object> input(){return new LinkedHashMap<>(Map.of("CallSid",SID,"CustomField",ROOM,"ConversationDuration",12));}
    @Test void disabledDoesNotQuery(){assertEquals(false,new ExotelConsultationWebhookService(store,false).receive(input()).get("success"));verifyNoInteractions(store);}
    @Test void receiptSanitizesAndClassifiesInsteadOfTrustingPayloadCallStatus(){
        when(store.waitlist(ROOM)).thenReturn(row()); var payload=input(); payload.put("callStatus","user_declined");
        payload.put("From","do-not-store-phone");payload.put("token","do-not-store-token");payload.put("Authorization","do-not-store-auth");
        assertEquals(Map.of("success",true),service().receive(payload));
        var event=ArgumentCaptor.forClass(Document.class);verify(store).enqueueCallback(eq(ROOM),eq(ATTEMPT),eq(SID),anyString(),event.capture());
        assertEquals("call_completed",event.getValue().getString("callStatus"));
        assertEquals(12,event.getValue().getDouble("conversationSeconds"));
        assertFalse(event.getValue().toJson().contains("do-not-store"));
        assertNotNull(event.getValue().getDate("receivedAt"));
    }
    @Test void jsonLegsAreClassifiedWithoutStoringTheLegObjects(){
        // Node 9711863: Exotel may post Legs as JSON; consultant_answered also covers a ringing user leg.
        when(store.waitlist(ROOM)).thenReturn(row());var payload=input();payload.remove("ConversationDuration");
        payload.put("EventType","answered");payload.put("Legs",java.util.List.of(Map.of("Status","in-progress","From","do-not-store-phone"),Map.of("Status","ringing")));
        assertEquals(Map.of("success",true),service().receive(payload));
        var event=ArgumentCaptor.forClass(Document.class);verify(store).enqueueCallback(eq(ROOM),eq(ATTEMPT),eq(SID),anyString(),event.capture());
        assertEquals("consultant_answered",event.getValue().getString("callStatus"));
        assertFalse(event.getValue().toJson().contains("do-not-store"));
    }
    @Test void repeatedIdenticalCallbackUsesSameDurableJobId(){
        when(store.waitlist(ROOM)).thenReturn(row());service().receive(input());service().receive(input());
        var ids=ArgumentCaptor.forClass(String.class);verify(store,times(2)).enqueueCallback(eq(ROOM),eq(ATTEMPT),eq(SID),ids.capture(),any());
        assertEquals(ids.getAllValues().get(0),ids.getAllValues().get(1));
    }
    @Test void noRoomPreservesExplicitNullAndSidFallbackUsesMongo(){
        var data=service().receive(Map.of("CallSid",SID));assertTrue(data.containsKey("data"));assertNull(data.get("data"));
        when(store.resolveBySid(SID)).thenReturn(ROOM);when(store.waitlist(ROOM)).thenReturn(row());
        assertEquals(Map.of("success",true),service().receive(Map.of("CallSid",SID)));
    }
    @ParameterizedTest @ValueSource(strings={"node","wrong-sid","wrong-attempt","missing-attempt","livekit"})
    void staleOrForeignRecordDoesNotEnqueue(String mismatch){
        var r=row(); var session=r.get("session_info",Document.class);
        switch(mismatch){case "node"->session.put("callOwner","node");case "wrong-sid"->session.put("exotelCallSid","stale");
            case "wrong-attempt"->session.put("exotelSubmissionAttempt","older");case "missing-attempt"->session.remove("callAttemptId");
            default->session.put("callModeCourier","livekit");}
        when(store.waitlist(ROOM)).thenReturn(r);assertTrue(service().receive(input()).containsKey("data"));
        verify(store,never()).enqueueCallback(anyString(),anyString(),anyString(),anyString(),any());
    }
    @Test void callbackBeatingPostResponseCanQueueButCannotAdoptUnboundSid(){
        var r=row();r.get("session_info",Document.class).put("exotelCallSid",null);when(store.waitlist(ROOM)).thenReturn(r);
        service().receive(input());verify(store).enqueueCallback(eq(ROOM),eq(ATTEMPT),eq(SID),anyString(),any());
        verify(store,never()).submitted(anyString(),anyString(),anyString());
    }
    @ParameterizedTest @ValueSource(strings={"-1","NaN","Infinity","14401","not-a-number"})
    void malformedDurationIsRejectedBeforeDurableJob(String value){
        when(store.waitlist(ROOM)).thenReturn(row());var payload=input();payload.put("ConversationDuration",value);
        assertThrows(IllegalArgumentException.class,()->service().receive(payload));
        verify(store,never()).enqueueCallback(anyString(),anyString(),anyString(),anyString(),any());
    }
    @Test void malformedRecordingCannotLeakInExceptionOrBeEnqueued(){
        when(store.waitlist(ROOM)).thenReturn(row());var payload=input();payload.put("RecordingUrl","file:///private-url");
        var e=assertThrows(IllegalArgumentException.class,()->service().receive(payload));assertFalse(e.getMessage().contains("private-url"));
        verify(store,never()).enqueueCallback(anyString(),anyString(),anyString(),anyString(),any());
    }
}
