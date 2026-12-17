package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ConsultantSessionExtrasHttpTest {
    private final AuthPrincipal principal = new AuthPrincipal(Map.of("role", Role.CONSULTANT));
    private final AuthUserService users = mock(AuthUserService.class);
    private final ConsultantDirectCallService direct = mock(ConsultantDirectCallService.class);
    private final ConsultantStoreCouponService coupon = mock(ConsultantStoreCouponService.class);
    private MockMvc mvc(boolean writes, boolean session, boolean call, boolean coupons) {
        Document actor = new Document("_id", new ObjectId());
        when(users.load(argThat(resolved -> resolved != null
                && Role.CONSULTANT.equals(resolved.getRole())
                && resolved.getClaims() == principal.getClaims()
                && actor.getObjectId("_id").toHexString().equals(resolved.getId())))).thenReturn(actor);
        when(users.loadForHttp(principal)).thenReturn(actor);
        return MockMvcBuilders.standaloneSetup(new ConsultantSessionExtrasController(users, direct, coupon, session, call, coupons))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .addInterceptors(new RoleInterceptor(users), new MigrationWriteInterceptor(writes, new ObjectMapper())).build();
    }
    @Test void globalWriteGatePreventsProviderAndDatabaseServices() throws Exception {
        mvc(false, true, true, true).perform(post("/v2/cons/session/call_user_now")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal).contentType(MediaType.APPLICATION_JSON).content("{\"waitlistId\":\"W\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"));
        verifyNoInteractions(direct, coupon);
    }
    @Test void independentDirectCallGateIsOffByDefault() throws Exception {
        mvc(true, true, false, true).perform(post("/v2/cons/session/call_user_now").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Java consultant direct call execution is disabled"));
        verifyNoInteractions(direct);
    }
    @Test void ordinaryUserCannotDialConsultantFollowUp() throws Exception {
        mvc(true, true, true, true).perform(post("/v2/cons/session/call_user_now")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, new AuthPrincipal(Map.of("role", Role.USER))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));
        verifyNoInteractions(direct);
    }
    @Test void missingTokenUsesExistingMobileEnvelope() throws Exception {
        mvc(true, true, true, true).perform(post("/v2/cons/session/generate_and_share_ecommerce_coupon"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        verifyNoInteractions(coupon);
    }
    @Test void directCallSuccessMatchesCurrentNodeMessageAndData() throws Exception {
        when(direct.call(any(), eq("W"))).thenReturn(Map.of("callId", "attempt-test", "sid", "sid-test"));
        mvc(true, true, true, true).perform(post("/v2/cons/session/call_user_now")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal).contentType(MediaType.APPLICATION_JSON).content("{\"waitlistId\":\"W\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Call initiated. You will receive an incoming call shortly."))
                .andExpect(jsonPath("$.data.callId").value("attempt-test"));
    }
    @Test void nodeNextErrorRouteKeepsHttp500InsteadOfGenericHttp200() throws Exception {
        when(direct.call(any(), anyString())).thenThrow(new IllegalArgumentException("waitlistId is required"));
        mvc(true, true, true, true).perform(post("/v2/cons/session/call_user_now").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.message").value("waitlistId is required"));
    }
    @Test void couponGateIsSeparateFromCallAndGlobalSessionExecution() throws Exception {
        mvc(true, true, true, false).perform(post("/v2/cons/session/generate_and_share_ecommerce_coupon").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false)); verifyNoInteractions(coupon);
    }
    @Test void couponSuccessKeepsLegacyEnvelopeAndCode() throws Exception {
        when(coupon.generate(any(), any())).thenReturn(Map.of("coupon", Map.of("code", "RA1211260"), "code", "RA1211260"));
        mvc(true, true, false, true).perform(post("/v2/cons/session/generate_and_share_ecommerce_coupon")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Coupon generated and shared in chat successfully!"))
                .andExpect(jsonPath("$.data.code").value("RA1211260"));
    }

    @Test void unexpectedInfrastructureFailureCannotLeakConnectionDetails() throws Exception {
        when(direct.call(any(), anyString())).thenThrow(new IllegalStateException("private database endpoint or credentials"));
        mvc(true, true, true, true).perform(post("/v2/cons/session/call_user_now").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.message").value("Internal server error"));
    }
}
