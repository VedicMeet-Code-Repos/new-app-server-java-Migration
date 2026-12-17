package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** In-process HTTP contracts only: no provider, Mongo or production request. */
class InternalPaymentControllerTest {
    private static final String KEY = "test-only-internal-key-not-a-real-secret";
    private InternalPaymentService service;
    private MockMvc mvc;

    @BeforeEach void setup() {
        service = mock(InternalPaymentService.class);
        mvc = app(true, true, KEY);
    }
    private MockMvc app(boolean writes, boolean enabled, String key) {
        return MockMvcBuilders.standaloneSetup(new InternalPaymentController(service, enabled, key))
                .addInterceptors(new MigrationWriteInterceptor(writes, new ObjectMapper())).build();
    }

    @ParameterizedTest @ValueSource(strings = {"/v2/payment/internal", "/v2/api/wallet"})
    void bothAliasesPreserveAllThreeRouteContracts(String base) throws Exception {
        when(service.phonePeStatus("P1")).thenReturn(Map.of("success", false, "message", "Failed to check payment status",
                "data", Map.of("state", "PENDING")));
        mvc.perform(post(base + "/check-phonepe-status").header("x-internal-api-key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"merchantOrderId\":\"P1\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data.state").value("PENDING")).andExpect(jsonPath("$.code").doesNotExist());
        when(service.paytmStatus("T1")).thenReturn(Map.of("success", true, "data", Map.of("resultInfo", Map.of("resultStatus", "PENDING"))));
        mvc.perform(post(base + "/check-paytm-status").header("internal-api-key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":\"T1\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.resultInfo.resultStatus").value("PENDING"));
        when(service.confirm("T1", "U1", null)).thenReturn(new GatewayStore.ConfirmResult(true, "Payment confirmed successfully"));
        mvc.perform(post(base + "/confirm-payment").header("x-internal-api-key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":\"T1\",\"userId\":\"U1\",\"eventQueuedFired\":true,\"coins\":99999}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Payment confirmed successfully"))
                .andExpect(jsonPath("$.data.success").value(true)).andExpect(jsonPath("$.code").doesNotExist());
        verify(service).confirm("T1", "U1", null);
    }

    @ParameterizedTest @ValueSource(strings = {"check-phonepe-status", "check-paytm-status", "confirm-payment"})
    void localGateAndMissingConfigurationRejectBeforeAnyService(String route) throws Exception {
        for (MockMvc blocked : new MockMvc[]{app(true, false, KEY), app(true, true, ""), app(true, true, " ")}) {
            blocked.perform(post("/v2/payment/internal/" + route).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.success").value(false));
        }
        verifyNoInteractions(service);
    }

    @Test void globalGatePreservesExistingSoftErrorEvenWithLocalGateOn() throws Exception {
        app(false, true, KEY).perform(post("/v2/payment/internal/confirm-payment")
                        .header("x-internal-api-key", KEY).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"))
                .andExpect(jsonPath("$.success").value(false));
        verifyNoInteractions(service);
    }

    @ParameterizedTest @ValueSource(strings = {"", "wrong", "Bearer " + KEY})
    void invalidKeyCannotUseStatusOrConfirmation(String key) throws Exception {
        mvc.perform(post("/v2/payment/internal/confirm-payment").header("x-internal-api-key", key)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":\"O\",\"userId\":\"U\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Unauthorized"));
        verifyNoInteractions(service);
    }
    @Test void missingAndConflictingHeadersFailClosed() throws Exception {
        mvc.perform(post("/v2/payment/internal/check-paytm-status").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/v2/payment/internal/check-paytm-status").header("x-internal-api-key", KEY)
                        .header("internal-api-key", "other").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
    @Test void matchingHeaderAliasesAreAccepted() throws Exception {
        mvc.perform(post("/v2/payment/internal/check-paytm-status").header("x-internal-api-key", KEY)
                        .header("internal-api-key", KEY).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("orderId is required"));
    }
    @ParameterizedTest @ValueSource(strings = {"{}", "{\"orderId\":null}", "{\"orderId\":\"\"}", "{\"orderId\":false}", "{\"orderId\":0}"})
    void missingOrderRetainsNode400(String body) throws Exception {
        mvc.perform(post("/v2/payment/internal/check-paytm-status").header("x-internal-api-key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("orderId is required"));
        verifyNoInteractions(service);
    }
    @Test void missingPhoneAndConfirmFieldsHaveExactMessages() throws Exception {
        mvc.perform(post("/v2/api/wallet/check-phonepe-status").header("x-internal-api-key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("merchantOrderId is required"));
        mvc.perform(post("/v2/api/wallet/confirm-payment").header("x-internal-api-key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":\"O\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("orderId and userId are required"));
    }
    @ParameterizedTest @ValueSource(strings = {"[]", "null", "{", "{\"orderId\":{\"$ne\":null}}", "{\"orderId\":[\"O\"]}", "{\"orderId\":17}", "{\"orderId\":\"  \"}"})
    void malformedOrWrongTypedInputNeverReachesService(String body) throws Exception {
        mvc.perform(post("/v2/payment/internal/check-paytm-status").header("x-internal-api-key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false));
        verifyNoInteractions(service);
    }
    @Test void oversizedAndWrongTypedConfirmationIdentifiersAreRejected() throws Exception {
        for (String body : new String[]{"{\"orderId\":\"O\",\"userId\":{},\"paymentId\":\"P\"}",
                "{\"orderId\":\"O\",\"userId\":\"U\",\"paymentId\":42}",
                "{\"orderId\":\"" + "A".repeat(257) + "\",\"userId\":\"U\"}"}) {
            mvc.perform(post("/v2/payment/internal/confirm-payment").header("x-internal-api-key", KEY)
                            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }
    @Test void unexpectedExceptionsDoNotLeakProviderOrDatabaseDetails() throws Exception {
        when(service.confirm(anyString(), anyString(), any())).thenThrow(new IllegalStateException("synthetic-sensitive-internal-details"));
        mvc.perform(post("/v2/payment/internal/confirm-payment").header("x-internal-api-key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":\"O\",\"userId\":\"U\"}"))
                .andExpect(status().isInternalServerError()).andExpect(content().json("{\"success\":false,\"message\":\"Internal server error\"}", true));
    }
}
