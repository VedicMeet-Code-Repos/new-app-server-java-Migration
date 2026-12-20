package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import org.junit.jupiter.api.Test;
import org.bson.Document;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallOpeningEntryTest {
    @Test void productionBeanUsesTransactionalPreparationNotLegacyRuntimeStore()throws Exception{
        var method=CallRuntimeConfiguration.class.getDeclaredMethod("callOpenService",CallOpeningPreparationStore.class,ExotelConsultationDialService.class,com.vedicmeet.appserver.config.AudioCourierResolver.class);
        assertNotNull(method.getAnnotation(org.springframework.context.annotation.Bean.class));
        var store=mock(CallOpeningPreparationStore.class);var request=CallOpeningPreparationStoreTest.request();
        when(store.prepareReady(any())).thenReturn(new Document("roomId",request.roomId()).append("userId",request.userId()).append("consultantId",request.consultantId()).append("attemptId","A"));
        var service=new CallRuntimeConfiguration().callOpenService(store,null,com.vedicmeet.appserver.config.AudioCourierResolver.fixed(""));
        var result=service.openCall("user",request.userId(),request.consultantId(),request.roomId(),"chat",true);
        verify(store).prepareReady(request);verify(store,never()).prepare(any());assertEquals("A",result.get("attemptId"));
    }
    @Test void disabledPstnFailsBeforeAnyParentOrWorkMutation(){
        var store=mock(CallOpeningPreparationStore.class);var carrier=mock(ExotelConsultationDialService.class);
        doThrow(new IllegalStateException("EXOTEL_CONSULTATION_DISABLED")).when(carrier).requireEnabled();
        assertThrows(IllegalStateException.class,()->new CallOpenService(store,carrier,"exotel").openCall("user","U","C","R","audio"));verifyNoInteractions(store);
    }
    @Test void readyReplayKeepsAttemptAndHeldDiagnosticWorkNeverPromotes(){
        var fixture=new CallOpeningPreparationStoreTest();fixture.setup();var request=fixture.request();
        var first=fixture.store.prepareReady(request);assertEquals("PENDING",fixture.work.get(first.get("id")).get("status"));
        assertEquals(first,fixture.store.prepareReady(request));assertEquals(1,fixture.work.size());
        fixture.work.get(first.get("id")).put("status","HELD");
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->fixture.store.prepareReady(request));
        assertEquals("HELD",fixture.work.get(first.get("id")).get("status"));
    }
}
