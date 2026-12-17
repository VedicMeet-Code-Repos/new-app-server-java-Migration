package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class EcommerceCatalogHttpTest {
    static final String BASE="/v2/v1/ecommerce";EcommerceCatalogService service=mock(EcommerceCatalogService.class);AuthUserService users=mock(AuthUserService.class);TokenRevocationService revoked=mock(TokenRevocationService.class);MockMvc app;ObjectId id=new ObjectId();AuthPrincipal user=new AuthPrincipal(Map.of("role","user"));
    @BeforeEach void setup(){when(service.storefront(anyMap(),any())).thenReturn(Map.of("categories",List.of(),"banners",List.of(),"products",List.of()));when(service.productDetail(any(),anyMap(),any())).thenReturn(Map.of("title","Test"));when(users.loadForHttp(any())).thenReturn(new Document("_id",id));app=MockMvcBuilders.standaloneSetup(new EcommerceCatalogController(service,users,revoked)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).addInterceptors(new RoleInterceptor(users),new MigrationWriteInterceptor(false,new ObjectMapper())).build();}
    @Test void guestCatalogWorksWithGlobalWritesOff()throws Exception{app.perform(get(BASE+"/storefront")).andExpect(status().isOk()).andExpect(content().json("{\"code\":200,\"success\":true,\"message\":\"Storefront fetched successfully\",\"result\":{\"categories\":[],\"banners\":[],\"products\":[]}}",true));verify(service).storefront(Map.of("platform",""),null);verifyNoInteractions(users);}
    @Test void invalidOrExpiredJwtRemainsGuestNot401()throws Exception{app.perform(get(BASE+"/storefront").requestAttr(JwtAuthFilter.AUTH_ERROR_ATTR,"invalid")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));verify(service).storefront(anyMap(),isNull());verifyNoInteractions(users);}
    @Test void bothUserAndConsultantCurrentIdentitiesAreAllowed()throws Exception{for(String role:List.of("user","consultant"))app.perform(get(BASE+"/storefront").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",role)))).andExpect(status().isOk());verify(service,times(2)).storefront(anyMap(),eq(id));}
    @Test void unsupportedAdminBecomesGuest()throws Exception{app.perform(get(BASE+"/storefront").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role","admin")))).andExpect(status().isOk());verify(service).storefront(anyMap(),isNull());verifyNoInteractions(users);}
    @Test void revokedOrMissingCurrentAccountBecomesGuest()throws Exception{when(revoked.isRevoked(user)).thenReturn(true);app.perform(get(BASE+"/storefront").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(status().isOk());when(revoked.isRevoked(user)).thenReturn(false);when(users.loadForHttp(user)).thenReturn(null);app.perform(get(BASE+"/storefront").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user)).andExpect(status().isOk());verify(service,times(2)).storefront(anyMap(),isNull());}
    @Test void authDependencyFailureDoesNotAcceptSuppliedUserId()throws Exception{when(users.loadForHttp(user)).thenThrow(new IllegalStateException("private auth service"));app.perform(get(BASE+"/storefront").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).param("userId",id.toHexString())).andExpect(status().isOk());verify(service).storefront(Map.of("platform",""),null);}
    @Test void queryPlatformWinsBodyAndHeader()throws Exception{app.perform(get(BASE+"/storefront").param("platform","android").header("platform","ios").contentType(MediaType.APPLICATION_JSON).content("{\"platform\":\"web\"}")).andExpect(status().isOk());verify(service).storefront(Map.of("platform","android"),null);}
    @Test void queryIdOverridesDetailPathAsInNode()throws Exception{app.perform(get(BASE+"/product/first").param("id","second")).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Product fetched successfully"));verify(service).productDetail("second",Map.of("id","second","platform",""),null);}
    @Test void knownNotFoundKeepsSourceSoftErrorWrapper()throws Exception{when(service.productDetail(any(),anyMap(),any())).thenThrow(new EcommerceValues.Rejected("PRODUCT_NOT_FOUND"));app.perform(get(BASE+"/product/bad")).andExpect(status().isOk()).andExpect(content().json("{\"code\":500,\"success\":false,\"message\":\"PRODUCT_NOT_FOUND\",\"result\":{}}",true));}
    @Test void unexpectedStorageErrorsAreRedacted()throws Exception{when(service.storefront(anyMap(),any())).thenThrow(new IllegalStateException("private cluster"));app.perform(get(BASE+"/storefront")).andExpect(status().isOk()).andExpect(content().json("{\"code\":500,\"success\":false,\"message\":\"Unable to fetch storefront\",\"result\":{}}",true));}
    @Test void noCartCheckoutOrWrongAliasIsClaimed()throws Exception{app.perform(get("/v2/ecommerce/storefront")).andExpect(status().isNotFound());app.perform(post(BASE+"/payment/wallet").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());}
}
