package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.web.NodeBodyParserFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PaymentCallbackOwnershipTest {
    private final GatewayService gateways=mock(GatewayService.class);
    private final PaymentInitiateService initiates=mock(PaymentInitiateService.class);
    private final PaymentWebhookService money=mock(PaymentWebhookService.class);
    private final GatewayCallbackVerificationService checks=mock(GatewayCallbackVerificationService.class);
    private final ObjectMapper mapper=new ObjectMapper();
    private MockMvc app(boolean writes,String disabled) {
        return MockMvcBuilders.standaloneSetup(new PaymentGatewayController(gateways,initiates,money,
                new RazorpaySignatureVerifier(),checks,mapper,"test-only-webhook-secret",disabled))
                .addFilters(new NodeBodyParserFilter()).addInterceptors(new MigrationWriteInterceptor(writes,mapper)).build();
    }
    static Stream<JsonNode> cachedCases() throws Exception {
        JsonNode root=new ObjectMapper().readTree(PaymentCallbackOwnershipTest.class.getResourceAsStream("/webhook-node-735a12d.json"));
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());
        return java.util.stream.StreamSupport.stream(root.path("callbackCases").spliterator(),false);
    }
    @ParameterizedTest @MethodSource("cachedCases")
    void callbackOwnershipAndPaytmGetMatchActualCachedHandler(JsonNode c) throws Exception {
        String path="/v2/v1/payment"+c.path("route").asText();
        var request="GET".equals(c.path("method").asText())?get(path):post(path).contentType(MediaType.APPLICATION_JSON).content("{}");
        var result=app(true,c.path("disabledSetting").asText()).perform(request).andExpect(status().isOk()).andReturn();
        assertEquals(c.path("expected").path("body"),mapper.readTree(result.getResponse().getContentAsString()));
        verifyNoInteractions(gateways,initiates,money,checks);
    }
    @ParameterizedTest @ValueSource(strings={"TRUE","True","1","yes","false",""})
    void onlyExactLowercaseTrueActivatesTheSourceOwnershipSwitch(String setting) throws Exception {
        when(checks.verifyPhonePe(any())).thenReturn(GatewayCallbackVerificationService.Verification.rejected("not verified"));
        app(true,setting).perform(post("/v2/v1/payment/phonepe-callback").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value(500));
        verify(checks).verifyPhonePe(Map.of());verifyNoInteractions(gateways,money);
    }
    @Test void disabledPaytmFormCannotVerifyOrMoveMoney() throws Exception {
        app(true,"true").perform(post("/v2/v1/payment/paytm-callback").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("ORDERID=order_TEST&STATUS=TXN_SUCCESS"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Legacy payment webhook disabled; handled by payment-service"))
                .andExpect(jsonPath("$.code").doesNotExist()).andExpect(jsonPath("$.result").doesNotExist());
        verifyNoInteractions(gateways,initiates,money,checks);
    }
    @Test void globalMigrationGateStillBlocksWritesBeforeOwnershipAcknowledgment() throws Exception {
        app(false,"true").perform(post("/v2/v1/payment/confirm/webhook").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));
        verifyNoInteractions(gateways,initiates,money,checks);
    }
    @Test void readOnlyPaytmGetDoesNotRequireMigrationWriteActivation() throws Exception {
        app(false,"false").perform(get("/v2/v1/payment/paytm-callback"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.result").isMap());
        verifyNoInteractions(gateways,initiates,money,checks);
    }
}
