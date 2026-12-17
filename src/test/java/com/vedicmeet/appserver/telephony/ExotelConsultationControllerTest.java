package com.vedicmeet.appserver.telephony;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.Map;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ExotelConsultationControllerTest {
    final ExotelDirectWebhookService direct=mock(ExotelDirectWebhookService.class);
    final ExotelConsultationWebhookService ordinary=mock(ExotelConsultationWebhookService.class);
    static final String TOKEN="test-callback-token-with-length-over-32-chars";
    MockMvc mvc(boolean directEnabled,boolean ordinaryEnabled,boolean writes){return MockMvcBuilders.standaloneSetup(
            new ExotelWebhookController(direct,new ObjectMapper(),directEnabled,TOKEN,ordinary,ordinaryEnabled))
            .addInterceptors(new MigrationWriteInterceptor(writes,new ObjectMapper())).build();}
    @Test void ordinaryCallbacksAreAuthenticatedAndPreserveUndefinedDataContract()throws Exception{
        when(ordinary.receive(anyMap())).thenReturn(Map.of("success",true));
        mvc(false,true,true).perform(post("/v2/webhook/exotel/call-status").param("token",TOKEN)
                .param("CustomField",ExotelConsultationIngressTest.ROOM).param("CallSid","sid-test"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.data").doesNotExist());
        verify(ordinary).receive(argThat(p->!p.containsKey("token")));verifyNoInteractions(direct);
    }
    @Test void missingTokenDoesNotEnqueue()throws Exception{
        mvc(false,true,true).perform(post("/v2/webhook/exotel/call-status")).andExpect(status().isUnauthorized());verifyNoInteractions(ordinary,direct);
    }
    @Test void ordinaryFlagDoesNotEnableDirectFollowupWrites()throws Exception{
        mvc(false,true,true).perform(get("/v2/webhook/exotel/call-status").param("token",TOKEN).param("CustomField","direct_call:some-id"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(direct,ordinary);
    }
    @Test void ambiguousSidFirstResolvesDirectButFallsBackOnlyWhenNotResolved()throws Exception{
        when(direct.handle(anyMap())).thenReturn(Map.of("success",false,"reason","EXOTEL_DIRECT_CALL_NOT_RESOLVED"));
        when(ordinary.receive(anyMap())).thenReturn(Map.of("success",true));
        mvc(true,true,true).perform(get("/v2/webhook/exotel/call-status").param("token",TOKEN).param("CallSid","sid-test"))
                .andExpect(status().isOk());verify(ordinary).receive(anyMap());
    }
    @Test void explicitlyOrdinaryRoomCannotMutateADirectRecordWithSameSid()throws Exception{
        when(ordinary.receive(anyMap())).thenReturn(Map.of("success",true));
        mvc(true,true,true).perform(get("/v2/webhook/exotel/call-status").param("token",TOKEN).param("CustomField",ExotelConsultationIngressTest.ROOM))
                .andExpect(status().isOk());verifyNoInteractions(direct);
    }
    @Test void globalWriteGateStillProtectsOrdinaryCallbacks()throws Exception{
        mvc(false,true,false).perform(post("/v2/webhook/exotel/call-status").param("token",TOKEN))
                .andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));verifyNoInteractions(ordinary,direct);
    }
    @Test void databaseReceiptFailureReturnsLegacyFailureShapeWithoutDetails()throws Exception{
        when(ordinary.receive(anyMap())).thenThrow(new IllegalStateException("private database endpoint"));
        mvc(false,true,true).perform(post("/v2/webhook/exotel/call-status").param("token",TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("error in exotel webhook"));
    }
    @Test void bodyQueryPrecedenceAndHeaderAuthMatchNodeIngressWithoutExposingToken()throws Exception{
        when(ordinary.receive(anyMap())).thenReturn(Map.of("success",true));
        mvc(false,true,true).perform(post("/v2/webhook/exotel/call-status").header("x-vedicmeet-exotel-token",TOKEN)
                .param("Status","query").contentType(MediaType.APPLICATION_JSON).content("{\"Status\":\"completed\",\"token\":\"not-for-storage\"}"))
                .andExpect(status().isOk());verify(ordinary).receive(argThat(p->"completed".equals(p.get("Status"))&&!p.containsKey("token")));
    }
}
