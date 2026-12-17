package com.vedicmeet.appserver.telephony;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ExotelWebhookControllerTest {
    private final String token = "test-only-webhook-secret-0123456789012345";
    private final ExotelDirectWebhookService service = mock(ExotelDirectWebhookService.class);
    private MockMvc mvc(boolean enabled, boolean writes) {
        return MockMvcBuilders.standaloneSetup(new ExotelWebhookController(service, new ObjectMapper(), enabled, token))
                .addInterceptors(new MigrationWriteInterceptor(writes, new ObjectMapper())).build();
    }
    @Test void defaultOffCallbackDoesNotTouchTheDatabase() throws Exception {
        mvc(false, true).perform(post("/v2/webhook/exotel/call-status")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));
        verifyNoInteractions(service);
    }
    @Test void globalWriteGateStillAppliesToCallbacks() throws Exception {
        mvc(true, false).perform(post("/v2/webhook/exotel/call-status").param("token", token))
                .andExpect(header().string("X-VedicMeet-Migration-Write", "disabled")); verifyNoInteractions(service);
    }
    @Test void forgedOrMissingTokenFailsBeforeProcessingPayload() throws Exception {
        mvc(true, true).perform(post("/v2/webhook/exotel/call-status").param("token", "wrong"))
                .andExpect(status().isUnauthorized()); verifyNoInteractions(service);
    }
    @Test void formCallbacksUseFlattenedNodeLegKeysAndStripTheToken() throws Exception {
        when(service.handle(anyMap())).thenReturn(Map.of("success", true, "status", "completed"));
        mvc(true, true).perform(post("/v2/webhook/exotel/call-status").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("token", token).param("Legs[0][Status]", "completed").param("ConversationDuration", "12"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("completed"));
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class); verify(service).handle(payload.capture());
        assertEquals("completed", payload.getValue().get("Legs[0][Status]")); assertFalse(payload.getValue().containsKey("token"));
    }
    @Test void jsonBodyOverridesQueryAsInNodeAndHeaderCanAuthenticate() throws Exception {
        when(service.handle(anyMap())).thenReturn(Map.of("success", true));
        mvc(true, true).perform(post("/v2/webhook/exotel/call-status").header("x-vedicmeet-exotel-token", token)
                        .param("Status", "query").contentType(MediaType.APPLICATION_JSON).content("{\"Status\":\"completed\"}"))
                .andExpect(status().isOk());
        verify(service).handle(argThat(payload -> "completed".equals(payload.get("Status"))));
    }
    @Test void databaseFailureReturnsProviderCompatibleFailureWithoutStackTrace() throws Exception {
        when(service.handle(anyMap())).thenThrow(new IllegalStateException("private connection details"));
        mvc(true, true).perform(get("/v2/webhook/exotel/call-status").param("token", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("error in exotel webhook"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private"))));
    }
}
