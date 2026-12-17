package com.vedicmeet.appserver.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.notification.NotificationRequestValidation;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.Map;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminNotificationHttpTest {
    private final AdminNotificationService service=mock(AdminNotificationService.class);
    private final CryptoService crypto=mock(CryptoService.class);
    private final AuthPrincipal admin=new AuthPrincipal(Map.of("role",Role.ADMIN));
    private MockMvc mvc(boolean writes) {
        AuthUserService users=mock(AuthUserService.class);when(users.loadForHttp(any())).thenReturn(new Document("_id","fake-admin"));
        return MockMvcBuilders.standaloneSetup(new AdminNotificationController(service,new NotificationRequestValidation(crypto)))
                .addInterceptors(new RoleInterceptor(users),new MigrationWriteInterceptor(writes,new ObjectMapper())).build();
    }

    @Test void missingOrWrongRoleNeverReachesCampaignCode() throws Exception {
        var mvc=mvc(true);
        mvc.perform(post("/v2/admin/notification/send")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));
        mvc.perform(post("/v2/admin/notification/send").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",Role.USER))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));
        verifyNoInteractions(service,crypto);
    }

    @Test void defaultWriteGateBlocksAllThreeTransportsBeforeValidation() throws Exception {
        var mvc=mvc(false);
        for(String path:new String[]{"send","schedule"})mvc.perform(post("/v2/admin/notification/"+path).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));
        mvc.perform(delete("/v2/admin/notification/scheduled/cancel").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));
        verifyNoInteractions(service,crypto);
    }

    @Test void validationFailureIsNode400IncludingErrorFlagAndArrayResult() throws Exception {
        mvc(true).perform(post("/v2/admin/notification/send").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"activeUserType\":\"all\",\"userType\":\"user\"}"))
                .andExpect(status().isBadRequest()).andExpect(content().json("{\"code\":400,\"success\":false,\"error\":false,\"message\":\"\\\"message\\\" is required\",\"result\":[]}",true));
        verifyNoInteractions(service);
    }

    @Test void activeSubAdminCanSendAndOriginalWhitespaceReachesService() throws Exception {
        when(service.send(anyMap())).thenReturn(Map.of("success",true,"queued",true));
        mvc(true).perform(post("/v2/admin/notification/send").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",Role.SUB_ADMIN)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"activeUserType\":\"all\",\"userType\":\"user\",\"message\":\"  Body  \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.queued").value(true));
        verify(service).send(Map.of("activeUserType","all","userType","user","message","  Body  "));
    }

    @Test void sourceQueryOverridesBodyForValidationButDoesNotReplaceHandlerBody() throws Exception {
        mvc(true).perform(post("/v2/admin/notification/send").param("userType","bad")
                .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"activeUserType\":\"all\",\"userType\":\"user\",\"message\":\"Body\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("\"userType\" must be one of [user, cons, all]"));
        verifyNoInteractions(service);
    }

    @Test void encryptedValidationFailureUsesNode500AndNoInternalException() throws Exception {
        when(crypto.dataDecryption("broken")).thenThrow(new IllegalArgumentException("fake private details"));
        mvc(true).perform(post("/v2/admin/notification/schedule").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reqData\":\"broken\"}"))
                .andExpect(status().isInternalServerError()).andExpect(content().json("{code:500,success:false,error:true,message:'Internal server error during validation',result:[]}",true));
        verifyNoInteractions(service);
    }

    @Test void cancellationUsesDeleteJsonDownstreamButRawQueryAsTheNodeHandlerInput() throws Exception {
        when(service.cancelScheduled(anyMap())).thenReturn(Map.of("success",false,"message","not found"));
        mvc(true).perform(delete("/v2/admin/notification/scheduled/cancel").param("notificationId","fake-id").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.result.success").value(false));
        verify(service).cancelScheduled(Map.of("notificationId","fake-id"));
    }

    @Test void sidecarRejectionRetainsHttp200BusinessFailureEnvelope() throws Exception {
        when(service.schedule(anyMap())).thenThrow(new IllegalStateException("Failed to add scheduled notification!"));
        mvc(true).perform(post("/v2/admin/notification/schedule").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"News\",\"message\":\"Body\",\"scheduledAt\":\"2026-11-14T09:00:00Z\",\"activeUserType\":\"active\",\"userType\":\"all\"}"))
                .andExpect(status().isOk()).andExpect(content().json("{code:500,success:false,message:'Failed to add scheduled notification!',result:{}}",true));
    }
}
