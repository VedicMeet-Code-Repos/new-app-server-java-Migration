package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EcommerceShipmentHttpTest {
    static final String BASE="/v2/admin/ecommerce/shiprocket";
    final EcommerceShipmentService service=mock(EcommerceShipmentService.class);final AuthUserService users=mock(AuthUserService.class);final TokenRevocationService revoked=mock(TokenRevocationService.class);
    final AuthPrincipal admin=new AuthPrincipal(Map.of("role","admin"));
    @BeforeEach void setup(){when(users.loadForHttp(any())).thenReturn(new Document("_id",ShipmentFixture.ADMIN));when(service.execute(any(),any(),any(),any())).thenReturn(Map.of("orderNo","QA"));}
    MockMvc app(boolean writes){return MockMvcBuilders.standaloneSetup(new EcommerceShipmentController(service,users,revoked)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).addInterceptors(new MigrationWriteInterceptor(writes,new ObjectMapper()),new RoleInterceptor(users)).build();}
    @Test void allFourJsonEndpointsKeepTheirSourceSuccessMessages()throws Exception{Map<String,String> messages=Map.of("create","Shiprocket shipment created successfully","assign-awb","Shiprocket AWB assigned successfully","pickup","Shiprocket pickup requested successfully","sync","Shiprocket tracking synced successfully");for(var e:messages.entrySet())app(true).perform(post(BASE+"/"+e.getKey()).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin).header("Idempotency-Key","qa-key").contentType("application/json").content("{\"id\":\"test\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.message").value(e.getValue()));verify(service,times(4)).execute(any(),anyMap(),eq("qa-key"),argThat(a->ShipmentFixture.ADMIN.equals(a.id())));}
    @Test void globalGatePreventsAuthenticationDatabaseOrProviderWork()throws Exception{app(false).perform(post(BASE+"/create").contentType("application/json").content("{}")).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));verifyNoInteractions(service,users,revoked);}
    @Test void guestUserAndConsultantCannotReachTheAdminService()throws Exception{app(true).perform(post(BASE+"/sync").contentType("application/json").content("{}")).andExpect(jsonPath("$.success").value(false));for(String role:List.of("user","consultant"))app(true).perform(post(BASE+"/sync").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",role))).contentType("application/json").content("{}")).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void subAdminIsAllowedButRevokedOrVersionMismatchedAdminIsNot()throws Exception{app(true).perform(post(BASE+"/pickup").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role","sub-admin"))).contentType("application/json").content("{}")).andExpect(jsonPath("$.success").value(true));clearInvocations(service);when(revoked.isRevoked(argThat(value -> value != null && value.getClaims() == admin.getClaims() && Role.ADMIN.equals(value.getRole())))).thenReturn(true);app(true).perform(post(BASE+"/pickup").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin).contentType("application/json").content("{}")).andExpect(jsonPath("$.success").value(false));AuthPrincipal versioned=new AuthPrincipal(Map.of("role","admin","tokenVersion",5));when(users.tokenVersionValid(any(),any())).thenReturn(false);app(true).perform(post(BASE+"/pickup").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,versioned).contentType("application/json").content("{}")).andExpect(jsonPath("$.success").value(false));verify(service,never()).execute(any(),any(),any(),any());}
    @Test void sourceBusinessFailureKeepsHttp200AndCode500()throws Exception{when(service.execute(any(),any(),any(),any())).thenThrow(new EcommerceValues.Rejected("SHIPMENT_PENDING"));app(true).perform(post(BASE+"/sync").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin).contentType("application/json").content("{}")).andExpect(status().isOk()).andExpect(content().json("{\"code\":500,\"success\":false,\"message\":\"SHIPMENT_PENDING\",\"result\":{}}",true));}
    @Test void rawInfrastructureFailuresAreNotExposed()throws Exception{when(service.execute(any(),any(),any(),any())).thenThrow(new IllegalStateException("synthetic private provider detail"));app(true).perform(post(BASE+"/sync").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin).contentType("application/json").content("{}")).andExpect(jsonPath("$.message").value("Unable to manage store shipment"));}
    @Test void sourceUrlEncodedBodyIsNotMistakenForJson()throws Exception{app(true).perform(post(BASE+"/create").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin).contentType("application/x-www-form-urlencoded").param("id","test").param("force","false")).andExpect(jsonPath("$.success").value(true));verify(service).execute(eq(EcommerceShipmentCommand.Operation.CREATE),argThat(b->"false".equals(b.get("force"))),isNull(),any());}
    @Test void malformedJsonDoesNotReachTheShippingService()throws Exception{app(true).perform(post(BASE+"/create").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin).contentType("application/json").content("{broken")).andExpect(status().isBadRequest());verify(service,never()).execute(any(),any(),any(),any());}
}
