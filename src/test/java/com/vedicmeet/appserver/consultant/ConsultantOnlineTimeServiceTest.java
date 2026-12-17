package com.vedicmeet.appserver.consultant;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ConsultantOnlineTimeServiceTest {
    static Stream<Arguments> gates(){List<Arguments> cases=new ArrayList<>();for(boolean enabled:List.of(false,true))for(boolean writes:List.of(false,true))for(boolean review:List.of(false,true))for(String owner:List.of("","node","java","JAVA"))cases.add(Arguments.of(enabled,writes,review,owner));return cases.stream();}
    @ParameterizedTest @MethodSource("gates") void everyActivationGateRequiredBeforeMongo(boolean enabled,boolean writes,boolean review,String owner){var store=mock(ConsultantOnlineTimeStore.class);var service=new ConsultantOnlineTimeService(store,enabled,writes,review,owner);var actor=new Document("_id",new ObjectId());boolean ready=enabled&&writes&&review&&owner.equals("java");
        if(ready){when(store.dashboard(eq(actor.getObjectId("_id")),eq("today"),any())).thenReturn(Map.of("days",1));assertEquals(Map.of("days",1),service.dashboard(actor,"bad"));assertDoesNotThrow(service::validateActivation);}else{assertThrows(ConsultantOnlineTimeService.Disabled.class,()->service.dashboard(actor,"today"));verifyNoInteractions(store);if(enabled)assertThrows(IllegalStateException.class,service::validateActivation);else assertDoesNotThrow(service::validateActivation);}}
    @Test void invalidActorCannotReachStore(){var store=mock(ConsultantOnlineTimeStore.class);var s=new ConsultantOnlineTimeService(store,true,true,true,"java");assertThrows(IllegalArgumentException.class,()->s.dashboard(null,"today"));assertThrows(IllegalArgumentException.class,()->s.dashboard(new Document("_id","not-an-object-id"),"today"));verifyNoInteractions(store);}
    @Test void queryRangeIsNormalizedButActorCannotBeOverridden(){var store=mock(ConsultantOnlineTimeStore.class);var actor=new Document("_id",new ObjectId());var s=new ConsultantOnlineTimeService(store,true,true,true,"java");s.dashboard(actor,List.of("7d"));verify(store).dashboard(eq(actor.getObjectId("_id")),eq("7d"),any(Date.class));}
    @Test void storeFailureIsNotSilentlyTurnedIntoAnEmptySuccess(){var store=mock(ConsultantOnlineTimeStore.class);when(store.dashboard(any(),anyString(),any())).thenThrow(new IllegalStateException("storage failed"));var s=new ConsultantOnlineTimeService(store,true,true,true,"java");assertThrows(IllegalStateException.class,()->s.dashboard(new Document("_id",new ObjectId()),"today"));}
    @Test void availabilityReconciliationRequiresItsOwnDefaultOffGate(){
        var store=mock(ConsultantOnlineTimeStore.class);var actor=new ObjectId();var status=new Document("isChatLive",true);
        var disabled=new ConsultantOnlineTimeService(store,true,true,true,false,"java");
        disabled.handleAvailabilityToggle(actor.toHexString(),"isChatLive",true,status);
        verifyNoInteractions(store);

        var enabled=new ConsultantOnlineTimeService(store,true,true,true,true,"java");
        enabled.handleAvailabilityToggle(actor.toHexString(),"isChatLive",true,status);
        verify(store).reconcileAvailability(eq(actor),eq(status),any(Date.class));
    }
    @Test void dailyFlushIsAlsoBehindTheDefaultOffReconciliationGate(){
        var store=mock(ConsultantOnlineTimeStore.class);
        var disabled=new ConsultantOnlineTimeService(store,true,true,true,false,"java");
        assertEquals(0,disabled.flushOpenSessions());
        verifyNoInteractions(store);

        when(store.flushOpenSessions(any())).thenReturn(3);
        var enabled=new ConsultantOnlineTimeService(store,true,true,true,true,"java");
        assertEquals(3,enabled.flushOpenSessions());
        verify(store).flushOpenSessions(any(Date.class));
    }
}
