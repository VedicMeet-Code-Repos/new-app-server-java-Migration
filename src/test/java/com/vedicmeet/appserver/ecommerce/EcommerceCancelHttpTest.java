package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;

class EcommerceCancelHttpTest {
    final EcommerceCancelService service=mock(EcommerceCancelService.class);final AuthUserService auth=mock(AuthUserService.class);final TokenRevocationService revoked=mock(TokenRevocationService.class);
    final String path="/v2/admin/ecommerce/order/cancel";final AuthPrincipal admin=new AuthPrincipal(Map.of("role","admin"));
    @BeforeEach void setup(){when(auth.loadForHttp(any())).thenReturn(new Document("_id",CancelFixture.ADMIN));when(service.cancel(anyMap(),any())).thenReturn(Map.of("orderStatus","CANCELLED"));}
    MockMvc app(boolean enabled){return MockMvcBuilders.standaloneSetup(new EcommerceCancelController(service,auth,revoked)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).addInterceptors(new MigrationWriteInterceptor(enabled,new ObjectMapper()),new RoleInterceptor(auth)).build();}
    @Test void writesOffPrecedesAllAuthenticationAndServiceIo()throws Exception{app(false).perform(post(path).contentType("application/json").content("{}" )).andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));verifyNoInteractions(auth,service,revoked);}
    @Test void bothAdminRolesKeepSourceHttp200AndResultEnvelope()throws Exception{for(String role:List.of("admin","sub-admin"))app(true).perform(post(path).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",role))).contentType("application/json").content("{\"id\":\""+ORDER+"\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.message").value("Order cancelled successfully"));}
    @Test void guestsUsersAndConsultantsCannotCancelUsingForgedBodyIdentity()throws Exception{app(true).perform(post(path).contentType("application/json").content("{}" )).andExpect(jsonPath("$.success").value(false));for(String role:List.of("user","consultant"))app(true).perform(post(path).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",role))).contentType("application/json").content("{\"adminId\":\""+CancelFixture.ADMIN+"\"}")).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void revokedOrMissingNativeAdminCannotReachMoney()throws Exception{when(revoked.isRevoked(argThat(value -> value != null && value.getClaims() == admin.getClaims() && Role.ADMIN.equals(value.getRole())))).thenReturn(true);request("{}").andExpect(jsonPath("$.success").value(false));when(revoked.isRevoked(argThat(value -> value != null && value.getClaims() == admin.getClaims() && Role.ADMIN.equals(value.getRole())))).thenReturn(false);when(auth.loadForHttp(any())).thenReturn(null);request("{}").andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void suppliedBodyOwnerAndAdminNeverOverrideTheAuthenticatedAdmin()throws Exception{request("{\"id\":\""+ORDER+"\",\"reason\":\"reason\",\"userId\":\"OTHER\",\"adminId\":\"OTHER\"}").andExpect(jsonPath("$.success").value(true));verify(service).cancel(argThat(input->input.size()==2&&!input.containsKey("adminId")&&!input.containsKey("userId")),argThat(a->CancelFixture.ADMIN.equals(a.id())&&"admin".equals(a.role())));}
    @Test void businessErrorsKeepSourceHttp200Code500()throws Exception{when(service.cancel(anyMap(),any())).thenThrow(new EcommerceValues.Rejected("ORDER_CANNOT_BE_CANCELLED"));request("{}").andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.message").value("ORDER_CANNOT_BE_CANCELLED"));}
    @Test void arbitraryDatabaseErrorsCannotLeakPrivateDetails()throws Exception{when(service.cancel(anyMap(),any())).thenThrow(new IllegalStateException("synthetic private datastore detail"));request("{}").andExpect(content().json("{\"success\":false,\"code\":500,\"message\":\"Unable to cancel store order\",\"result\":{}}",true));}
    @Test void malformedJsonCannotReachTheService()throws Exception{request("{").andExpect(status().isBadRequest());verifyNoInteractions(service);}
    @Test void changedTokenVersionCannotReachTheService()throws Exception{var versioned=new AuthPrincipal(Map.of("role","admin","tokenVersion",4));when(auth.tokenVersionValid(any(),any())).thenReturn(false);app(true).perform(post(path).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,versioned).contentType("application/json").content("{}" )).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    org.springframework.test.web.servlet.ResultActions request(String body)throws Exception{return app(true).perform(post(path).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,admin).contentType("application/json").content(body));}
}
