package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.admin.AdminSupportController;
import com.vedicmeet.appserver.admin.AdminSupportService;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LegacySupportRefundHttpTest {
    private static final String MOBILE="/v2/v1/support/refund/amount",ADMIN="/v2/admin/support/refund/amount";
    private final SupportService mobile=mock(SupportService.class);
    private final AdminSupportService admin=mock(AdminSupportService.class);
    private final CryptoService crypto=mock(CryptoService.class);
    private final ObjectMapper mapper=new ObjectMapper();
    private Map<String,Object> input(){return Map.of("requestFrom","consultant","consultantformrequestId","507f1f77bcf86cd799439013","refundReason","duplicate");}
    private AuthPrincipal caller(boolean admin){return new AuthPrincipal(Map.of("role",admin?Role.ADMIN:Role.CONSULTANT));}
    private MockMvc mvc(boolean writes,boolean refund) {
        var users=mock(AuthUserService.class);when(users.loadForHttp(any())).thenReturn(new Document("_id","fake-account"));
        return MockMvcBuilders.standaloneSetup(new SupportController(mobile,users,crypto,refund),new AdminSupportController(admin,users,crypto))
                .addInterceptors(new RoleInterceptor(users),new MigrationWriteInterceptor(writes,mapper)).build();
    }
    @Test void defaultMasterGateBlocksBothRoutesBeforeAnyOperation() throws Exception {
        for(boolean a:new boolean[]{false,true})mvc(false,true).perform(post(a?ADMIN:MOBILE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,caller(a)))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));
        verifyNoInteractions(mobile,admin,crypto);
    }
    @Test void mobileSpecificGateRemainsSoftDisabledEvenWithMasterEnabled() throws Exception {
        mvc(true,false).perform(post(MOBILE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,caller(false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(503))
                .andExpect(jsonPath("$.message").value("Refund execution disabled pending human review"));
        verifyNoInteractions(mobile,crypto);
    }
    @Test void unauthenticatedAndWrongAdminRoleNeverEnterRefundCode() throws Exception {
        var mvc=mvc(true,true);
        mvc.perform(post(MOBILE)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        mvc.perform(post(ADMIN).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,caller(false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));
        verifyNoInteractions(mobile,admin,crypto);
    }
    @Test void otherwiseValidInputsRetainSourceHttp200FailureForBothChannels() throws Exception {
        when(mobile.refundAmountToUser(anyMap())).thenThrow(new IllegalStateException("dataEncryption is not defined"));
        when(admin.refund(anyMap())).thenThrow(new IllegalStateException("dataEncryption is not defined"));
        for(boolean a:new boolean[]{false,true})mvc(true,true).perform(post(a?ADMIN:MOBILE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,caller(a))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(input())))
                .andExpect(status().isOk()).andExpect(content().json("{code:500,success:false,message:'dataEncryption is not defined',result:{}}",true));
    }
    @Test void sourceValidationFailureUses400ErrorFalseAndArrayResult() throws Exception {
        for(boolean a:new boolean[]{false,true})mvc(true,true).perform(post(a?ADMIN:MOBILE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,caller(a))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("\"requestFrom\" is required"))
                .andExpect(jsonPath("$.error").value(false)).andExpect(jsonPath("$.result").isArray());
        verifyNoInteractions(mobile,admin);
    }
    @Test void queryOverridesValidationButNeverReplacesTheRawHandlerBody() throws Exception {
        mvc(true,true).perform(post(MOBILE).param("requestFrom","user").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,caller(false))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(input())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("\"requestFrom\" must be one of [admin, consultant]"));
        verifyNoInteractions(mobile);
    }
    @Test void encryptedValidationPreservesSourceRawBodyInsteadOfInventingAWorkingDecodedRefund() throws Exception {
        when(crypto.dataDecryption("encrypted")).thenReturn(input());
        when(mobile.refundAmountToUser(anyMap())).thenThrow(new IllegalStateException("INVALID_ORDER_HISTORY_ID"));
        when(admin.refund(anyMap())).thenThrow(new IllegalStateException("INVALID_ORDER_HISTORY_ID"));
        for(boolean a:new boolean[]{false,true})mvc(true,true).perform(post(a?ADMIN:MOBILE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,caller(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reqData\":\"encrypted\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("INVALID_ORDER_HISTORY_ID"));
        verify(mobile).refundAmountToUser(Map.of("reqData","encrypted"));verify(admin).refund(Map.of("reqData","encrypted"));
    }
    @Test void decryptionExceptionRetainsGeneric500ValidationEnvelope() throws Exception {
        when(crypto.dataDecryption("broken")).thenThrow(new IllegalArgumentException("fake private details"));
        for(boolean a:new boolean[]{false,true})mvc(true,true).perform(post(a?ADMIN:MOBILE).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,caller(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reqData\":\"broken\"}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.error").value(true))
                .andExpect(jsonPath("$.message").value("Internal server error during validation"));
        verifyNoInteractions(mobile,admin);
    }
}
