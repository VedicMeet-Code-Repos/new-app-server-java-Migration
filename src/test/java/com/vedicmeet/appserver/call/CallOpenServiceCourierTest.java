package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AudioCourierResolver;
import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Node 4820311: CallManager.initiateCall reads the courier from the master document per call. */
class CallOpenServiceCourierTest {
    @Test void courierIsResolvedForEachCallNotFrozenAtStartup() {
        var store = mock(CallOpeningPreparationStore.class);
        var request = CallOpeningPreparationStoreTest.request();
        when(store.prepareReady(any())).thenReturn(new Document("roomId", request.roomId()).append("userId", request.userId())
                .append("consultantId", request.consultantId()).append("attemptId", "A"));
        var resolver = mock(AudioCourierResolver.class);
        when(resolver.current()).thenReturn("livekit", "exotel");
        var pstn = mock(ExotelConsultationDialService.class);
        var service = new CallOpenService(store, pstn, resolver);

        service.openCall("user", request.userId(), request.consultantId(), request.roomId(), "audio");
        service.openCall("user", request.userId(), request.consultantId(), request.roomId(), "audio");

        ArgumentCaptor<CallOpeningPreparationStore.Request> sent = ArgumentCaptor.forClass(CallOpeningPreparationStore.Request.class);
        verify(store, times(2)).prepareReady(sent.capture());
        assertEquals("app", sent.getAllValues().get(0).courier());
        assertEquals("exotel", sent.getAllValues().get(1).courier());
        verify(pstn, times(1)).requireEnabled();
    }

    @Test void nonAudioModesNeverUseTheCarrierWhateverTheMasterSays() {
        var store = mock(CallOpeningPreparationStore.class);
        var request = CallOpeningPreparationStoreTest.request();
        when(store.prepareReady(any())).thenReturn(new Document("roomId", request.roomId()).append("userId", request.userId())
                .append("consultantId", request.consultantId()).append("attemptId", "A"));
        var service = new CallOpenService(store, mock(ExotelConsultationDialService.class), AudioCourierResolver.fixed("exotel"));
        service.openCall("user", request.userId(), request.consultantId(), request.roomId(), "video");
        ArgumentCaptor<CallOpeningPreparationStore.Request> sent = ArgumentCaptor.forClass(CallOpeningPreparationStore.Request.class);
        verify(store).prepareReady(sent.capture());
        assertEquals("app", sent.getValue().courier());
    }
}
