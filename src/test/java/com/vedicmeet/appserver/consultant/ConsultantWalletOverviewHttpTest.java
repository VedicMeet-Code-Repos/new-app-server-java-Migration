package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.crypto.CryptoUtil;
import com.vedicmeet.appserver.security.*;
import com.vedicmeet.appserver.web.GlobalExceptionHandler;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ConsultantWalletOverviewHttpTest {
    final ObjectMapper json=new ObjectMapper();
    final AuthUserService users=mock(AuthUserService.class);
    final ConsultantWalletReadService wallets=mock(ConsultantWalletReadService.class);
    final Document actor=new Document("_id",new ObjectId());
    final AuthPrincipal principal=new AuthPrincipal(Map.of("role","consultant"));
    final CryptoService crypto=new CryptoService(new CryptoUtil("test-only-wallet-key-not-a-real-secret"),json);
    MockMvc http;
    @BeforeEach void setup(){
        when(users.load(principal)).thenReturn(actor);when(users.loadForHttp(principal)).thenReturn(actor);
        when(wallets.wallet(eq(actor),anyMap())).thenReturn(new Document("availableBalance",42.675).append("myRanking",null));
        var controller=new ConsultantMobileController(users,mock(ConsultantMobileReadService.class),wallets,
                mock(ConsultantMobileWriteService.class),new ConsultantWalletInput(crypto));
        http=MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }
    MockHttpServletRequestBuilder request(){return get("/v2/v1/cons/wallet").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,principal);}
    void invalid(MockHttpServletRequestBuilder request,String message)throws Exception{
        http.perform(request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.error").value(false))
                .andExpect(jsonPath("$.result").isArray()).andExpect(jsonPath("$.result").isEmpty())
                .andExpect(jsonPath("$.message").value(message));verifyNoInteractions(wallets);
    }
    @Test void missingFilterUsesJoiStatusAndFullEnvelope()throws Exception{invalid(request(),"\"filterBy\" is required");}
    @Test void weeklyAliasIsNotSilentlyAccepted()throws Exception{
        invalid(request().param("filterBy","weekly"),"\"filterBy\" must be one of ["+String.join(", ",ConsultantWalletInput.FILTERS)+"]");}
    @Test void uppercaseFilterRemainsInvalid()throws Exception{
        invalid(request().param("filterBy","TODAY"),"\"filterBy\" must be one of ["+String.join(", ",ConsultantWalletInput.FILTERS)+"]");}
    @Test void monthTokenIsNotInventedAsAnAliasForNamedMonths()throws Exception{
        invalid(request().param("filterBy","month"),"\"filterBy\" must be one of ["+String.join(", ",ConsultantWalletInput.FILTERS)+"]");}
    @Test void duplicateQueryValuesRemainAnArrayAndFailEnum()throws Exception{
        invalid(request().param("filterBy","today","week"),"\"filterBy\" must be one of ["+String.join(", ",ConsultantWalletInput.FILTERS)+"]");}
    @Test void extraUserTypeIsRejectedByTheActualSchema()throws Exception{invalid(request().param("filterBy","today").param("userType","cons"),"\"userType\" is not allowed");}
    @Test void consultantIdCannotBeInjectedThroughUnknownQueryFields()throws Exception{invalid(request().param("filterBy","today").param("consultantId",new ObjectId().toHexString()),"\"consultantId\" is not allowed");}
    @Test void successfulContractKeepsFractionalBalanceAndExplicitNullRank()throws Exception{
        http.perform(request().param("filterBy","today")).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Wallet data fetched successfully"))
                .andExpect(jsonPath("$.result.availableBalance").value(42.675))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"myRanking\":null")));
        verify(wallets).wallet(actor,Map.of("filterBy","today"));
    }
    @Test void originalQueryOverridesBodyDuringValidation()throws Exception{
        http.perform(request().param("filterBy","week").contentType("application/json").content("{\"filterBy\":\"today\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(wallets).wallet(actor,Map.of("filterBy","week"));
    }
    @Test void bodyOnlyFilterValidatesButDoesNotReplaceTheHandlersQuery()throws Exception{
        http.perform(request().contentType("application/json").content("{\"filterBy\":\"week\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));verify(wallets).wallet(actor,Map.of());
    }
    @Test void actualCryptoEnvelopeValidatesWithoutRewritingOriginalQuery()throws Exception{
        String envelope=crypto.encrypt(Map.of("filterBy","today"));
        http.perform(request().param("filterBy","weekly").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("reqData",envelope))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(wallets).wallet(actor,Map.of("filterBy","weekly"));
    }
    @Test void encryptedScalarIsAJoiObjectErrorNotADecryptFailure()throws Exception{
        invalid(request().contentType("application/json").content(json.writeValueAsString(Map.of("reqData",crypto.encrypt(42)))),"\"value\" must be of type object");
    }
    @Test void invalidEnvelopeTypeKeepsTheSeparate500ValidationEnvelope()throws Exception{
        http.perform(request().contentType("application/json").content("{\"reqData\":true}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.error").value(true)).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Internal server error during validation"))
                .andExpect(jsonPath("$.result").isEmpty());verifyNoInteractions(wallets);
    }
    @Test void handlerFailureRetains200WithBodyCode500AndNullResult()throws Exception{
        when(wallets.wallet(eq(actor),anyMap())).thenThrow(new IllegalStateException("synthetic-read-failure"));
        http.perform(request().param("filterBy","today")).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("synthetic-read-failure"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"result\":null")));
    }
    @Test void routeRetainsConsultantOnlyAuthorization()throws Exception{
        var method=ConsultantMobileController.class.getMethod("walletHttp",AuthPrincipal.class,
                org.springframework.util.MultiValueMap.class,Object.class);
        assertArrayEquals(new String[]{Role.CONSULTANT},method.getAnnotation(RequireRole.class).value());
    }
}
