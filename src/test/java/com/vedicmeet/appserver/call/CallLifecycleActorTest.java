package com.vedicmeet.appserver.call;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallLifecycleActorTest {
    @ParameterizedTest @ValueSource(strings={"user","cons","system"})
    void queuedActorIsNotSilentlyReplacedWithUser(String actor){
        CallGuardStore store=mock(CallGuardStore.class);when(store.loadUser("U")).thenReturn(new Document());
        when(store.loadConsultant("C")).thenReturn(new Document("sessionsStatus",new Document("isVoiceLive",true)));
        when(store.loadWaitlistStatus("R")).thenReturn("waiting");when(store.hasMinimumBalance(any(),any(),anyString(),anyString())).thenReturn(true);
        assertEquals(CallLifecycleService.InitiateOutcome.INITIATED,new CallLifecycleService(store).initiateCallAs(actor,"U","C","R","audio"));
        verify(store).openCallAs(actor,"R","U","C","audio");
    }
    @Test void concreteGuardPassesActorToThePhonePayloadBuilder(){
        CallOpenService opener=mock(CallOpenService.class);new MongoCallGuardStore(null,opener,null,null,null).openCallAs("cons","R","U","C","audio");
        verify(opener).openCall("cons","U","C","R","audio",true);
    }
}
