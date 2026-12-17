package com.vedicmeet.appserver.telephony;

import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExotelConsultationDialTest {
    private final ExotelConsultationStore store=mock(ExotelConsultationStore.class);
    private final ExotelGateway gateway=mock(ExotelGateway.class);
    private final StringRedisTemplate redis=mock(StringRedisTemplate.class);
    private final SocketEventPublisher events=mock(SocketEventPublisher.class);
    private final Document user=new Document("details",new Document("phone","9000000001").append("phonePrefix","91"));
    private final Document consultant=new Document("details",new Document("phone","9000000002"));
    private ExotelConsultationDialService service(boolean enabled){return new ExotelConsultationDialService(store,gateway,redis,events,enabled);}
    private void reserve(){when(store.reserve("R","U","C","A")).thenReturn(new ExotelConsultationStore.Reservation(true,"SUBMITTING",null,120));}

    @Test void disabledDoesNotReadOrDial(){
        assertThrows(IllegalStateException.class,()->service(false).dial("R","U","C","A",user,consultant));
        verifyNoInteractions(store,gateway,redis,events);
    }
    @Test void invalidPhoneCannotReserveOrDial(){
        assertThrows(ExotelGateway.SubmissionFailure.class,()->service(true).dial("R","U","C","A",new Document(),consultant));
        verifyNoInteractions(store,gateway);
    }
    @Test @SuppressWarnings("unchecked") void correctPartiesAndSecondsAreSentAndSidIsDurableBeforeCacheAndEvents(){
        reserve(); when(gateway.connect(any())).thenReturn(new ExotelGateway.Submitted("SID-test"));
        ValueOperations<String,String> values=mock(ValueOperations.class); when(redis.opsForValue()).thenReturn(values);
        assertEquals("SID-test",service(true).dial("R","U","C","A",user,consultant));
        var input=ArgumentCaptor.forClass(ExotelGateway.Connect.class); verify(gateway).connect(input.capture());
        assertEquals("09000000002",input.getValue().from()); assertEquals("09000000001",input.getValue().to());
        assertEquals(120,input.getValue().timeLimitSeconds()); assertEquals("R",input.getValue().customField());
        var order=inOrder(store,gateway,values,events);
        order.verify(store).reserve("R","U","C","A"); order.verify(gateway).connect(any());
        order.verify(store).submitted("R","A","SID-test"); order.verify(values).set(eq("exotel:SID-test"),eq("R"),any(java.time.Duration.class));
        order.verify(events).emitToRoom(eq("U"),eq("call_status_update"),any());
        verify(events).emitToRoom(eq("C"),eq("call_status_update"),any());
    }
    @ParameterizedTest @ValueSource(strings={"SUBMITTED","TERMINAL"})
    void durableDuplicateReturnsExistingSidWithoutAnotherPost(String state){
        when(store.reserve("R","U","C","A")).thenReturn(new ExotelConsultationStore.Reservation(false,state,"SID-test",120));
        assertEquals("SID-test",service(true).dial("R","U","C","A",user,consultant)); verifyNoInteractions(gateway,redis,events);
    }
    @ParameterizedTest @ValueSource(strings={"SUBMITTING","UNKNOWN","REJECTED","bad-state"})
    void uncertainOrRejectedReservationNeverAutomaticallyRedials(String state){
        when(store.reserve("R","U","C","A")).thenReturn(new ExotelConsultationStore.Reservation(false,state,null,120));
        assertTrue(assertThrows(ExotelGateway.SubmissionFailure.class,()->service(true).dial("R","U","C","A",user,consultant)).outcomeUnknown());
        verifyNoInteractions(gateway,redis,events);
    }
    @Test void definiteRejectionIsNotMarkedUnknown(){
        reserve(); when(gateway.connect(any())).thenThrow(new ExotelGateway.SubmissionFailure("private provider response",false));
        var failure=assertThrows(ExotelGateway.SubmissionFailure.class,()->service(true).dial("R","U","C","A",user,consultant));
        assertFalse(failure.outcomeUnknown()); assertEquals("EXOTEL_ISSUE",failure.getMessage());
        verify(store).submissionFailed("R","A",false,null); verify(store,never()).submitted(anyString(),anyString(),anyString());
    }
    @Test void timeoutIsUnknownAndDoesNotRetryTheProvider(){
        reserve(); when(gateway.connect(any())).thenThrow(new ExotelGateway.SubmissionFailure("timeout",true));
        assertTrue(assertThrows(ExotelGateway.SubmissionFailure.class,()->service(true).dial("R","U","C","A",user,consultant)).outcomeUnknown());
        verify(store).submissionFailed("R","A",true,null); verify(gateway,times(1)).connect(any());
    }
    @Test void noSidFromSuccessfulPostIsUnknownNotSafeToRedial(){
        reserve(); when(gateway.connect(any())).thenReturn(new ExotelGateway.Submitted(null));
        assertTrue(assertThrows(ExotelGateway.SubmissionFailure.class,()->service(true).dial("R","U","C","A",user,consultant)).outcomeUnknown());
        verify(store).submissionFailed("R","A",true,null);
    }
    @Test void mongoFailureAfterPostPreservesObservedSidForReviewAndNeverCallsAgain(){
        reserve(); when(gateway.connect(any())).thenReturn(new ExotelGateway.Submitted("SID-test"));
        doThrow(new IllegalStateException("injected lost commit")).when(store).submitted("R","A","SID-test");
        assertTrue(assertThrows(ExotelGateway.SubmissionFailure.class,()->service(true).dial("R","U","C","A",user,consultant)).outcomeUnknown());
        verify(store).submissionFailed("R","A",true,"SID-test"); verify(gateway,times(1)).connect(any());
    }
    @Test void cacheAndSocketOutagesCannotConvertDurableSuccessIntoAnotherDial(){
        reserve(); when(gateway.connect(any())).thenReturn(new ExotelGateway.Submitted("SID-test"));
        when(redis.opsForValue()).thenThrow(new IllegalStateException("injected cache outage"));
        doThrow(new IllegalStateException("socket outage")).when(events).emitToRoom(anyString(),anyString(),any());
        assertEquals("SID-test",service(true).dial("R","U","C","A",user,consultant));
        verify(store,never()).submissionFailed(anyString(),anyString(),anyBoolean(),any());
    }
}
