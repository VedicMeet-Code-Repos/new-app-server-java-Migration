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
class EcommerceHistoryHttpTest {
    EcommerceHistoryService service=mock(EcommerceHistoryService.class);AuthUserService auth=mock(AuthUserService.class);TokenRevocationService revoked=mock(TokenRevocationService.class);AuthPrincipal user=new AuthPrincipal(Map.of("role","user"));String base="/v2/v1/ecommerce/orders";
    @BeforeEach void setup(){when(auth.loadForHttp(any())).thenReturn(new Document("_id",USER));when(service.list(anyMap(),any())).thenReturn(Map.of("list",List.of(),"total",0));when(service.detail(any(),any())).thenReturn(Map.of("orderNo","TEST"));}
    MockMvc app(boolean writes){return MockMvcBuilders.standaloneSetup(new EcommerceHistoryController(service,auth,revoked)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).addInterceptors(new RoleInterceptor(auth),new MigrationWriteInterceptor(writes,new ObjectMapper())).build();}
    @Test void bothGetRoutesAreWriteGatedBeforeAuthOrServiceIo()throws Exception{for(String path:List.of(base,base+"/"+ORDER))app(false).perform(get(path)).andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));verifyNoInteractions(auth,service);}
    @Test void guestsAdminsAndConsultantsCannotUseQueryOwnerToReadAnotherOrder()throws Exception{for(String path:List.of(base,base+"/"+ORDER)){app(true).perform(get(path).param("userId",USER.toHexString())).andExpect(jsonPath("$.message").value("USER_NOT_FOUND"));for(String role:List.of("admin","consultant"))app(true).perform(get(path).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",role)))).andExpect(jsonPath("$.success").value(false));}verifyNoInteractions(service);}
    @Test void revokedDeletedAndChangedTokenVersionCannotReachService()throws Exception{when(revoked.isRevoked(user)).thenReturn(true);app(true).perform(get(base).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(jsonPath("$.success").value(false));when(revoked.isRevoked(user)).thenReturn(false);when(auth.loadForHttp(any())).thenReturn(null);app(true).perform(get(base).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(jsonPath("$.success").value(false));var versioned=new AuthPrincipal(Map.of("role","user","tokenVersion",2));when(auth.loadForHttp(any())).thenReturn(new Document("_id",USER));when(auth.tokenVersionValid(any(),any())).thenReturn(false);app(true).perform(get(base).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,versioned)).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void normalResponsesKeepSourceMessagesAndHttp200BusinessErrors()throws Exception{var http=app(true);http.perform(get(base).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Orders fetched successfully"));http.perform(get(base+"/"+ORDER).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(jsonPath("$.message").value("Order fetched successfully"));when(service.detail(any(),any())).thenThrow(new EcommerceValues.Rejected("ORDER_NOT_FOUND"));http.perform(get(base+"/"+ORDER).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(400)).andExpect(jsonPath("$.message").value("ORDER_NOT_FOUND"));}
    @Test void privateDatabaseErrorsAreNeverReflectedToTheCaller()throws Exception{when(service.list(anyMap(),any())).thenThrow(new IllegalStateException("synthetic private database address"));app(true).perform(get(base).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(content().json("{\"code\":400,\"success\":false,\"message\":\"Unable to fetch store orders\",\"result\":{}}",true));}
    @Test void bodyAndQuerySelectedOwnerNeverOverrideAuthenticatedActor()throws Exception{app(true).perform(get(base).param("userId","000000000000000000000099").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(jsonPath("$.success").value(true));verify(service).list(anyMap(),argThat(a->USER.equals(a.id())&&"user".equals(a.role())));}
}
