package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EcommerceEventHttpTest {
    final EcommerceEventService service=mock(EcommerceEventService.class);
    final AuthUserService users=mock(AuthUserService.class);
    final TokenRevocationService revoked=mock(TokenRevocationService.class);
    final ObjectId id=new ObjectId();
    final AuthPrincipal user=new AuthPrincipal(Map.of("role","user"));
    static final String PATH="/v2/v1/ecommerce/track";
    @BeforeEach void setup(){when(service.track(any(),any(),any(),any())).thenReturn(Map.of("eventType","event"));when(users.loadForHttp(any())).thenReturn(new Document("_id",id));}
    MockMvc app(boolean writes){return MockMvcBuilders.standaloneSetup(new EcommerceEventController(service,users,revoked)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).addInterceptors(new MigrationWriteInterceptor(writes,new ObjectMapper())).build();}
    @Test void guestSuccessKeepsExactSourceEnvelope()throws Exception{app(true).perform(post(PATH).contentType("application/json").content("{}")).andExpect(status().isOk()).andExpect(content().json("{\"code\":200,\"success\":true,\"message\":\"Event tracked\",\"result\":{\"eventType\":\"event\"}}",true));verify(service).track(Map.of(),null,null,null);verifyNoInteractions(users,revoked);}
    @Test void globalGateBlocksBeforeAnyServiceOrAuthenticationIo()throws Exception{app(false).perform(post(PATH).contentType("application/json").content("{}")).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));verifyNoInteractions(service,users,revoked);}
    @Test void eventGateBlocksBeforeOptionalAuthIo()throws Exception{doThrow(new EcommerceValues.Rejected("Java store event submission is disabled")).when(service).requireOwnership();app(true).perform(post(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType("application/json").content("{}")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(400)).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(users,revoked);verify(service,never()).track(any(),any(),any(),any());}
    @Test void validUserAndConsultantIdentityUseCurrentNativeId()throws Exception{for(String role:List.of("user","consultant"))app(true).perform(post(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",role))).header("x-device-id","qa").header("platform-type","android").contentType("application/json").content("{\"userId\":\"FORGED\"}")).andExpect(jsonPath("$.success").value(true));verify(service,times(2)).track(anyMap(),eq(id),eq("qa"),eq("android"));}
    @Test void invalidJwtAndAdminRemainGuests()throws Exception{app(true).perform(post(PATH).requestAttr(JwtAuthFilter.AUTH_ERROR_ATTR,"invalid").contentType("application/json").content("{}")).andExpect(status().isOk());app(true).perform(post(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role","admin"))).contentType("application/json").content("{}")).andExpect(status().isOk());verify(service,times(2)).track(anyMap(),isNull(),isNull(),isNull());verifyNoInteractions(users);}
    @Test void revokedBlockedAndWrongVersionBecomeGuestsNotForgedIdentities()throws Exception{when(revoked.isRevoked(user)).thenReturn(true);app(true).perform(post(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType("application/json").content("{}")).andExpect(status().isOk());when(revoked.isRevoked(user)).thenReturn(false);when(users.loadForHttp(user)).thenReturn(null);app(true).perform(post(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType("application/json").content("{}")).andExpect(status().isOk());AuthPrincipal versioned=new AuthPrincipal(Map.of("role","user","tokenVersion",2));when(users.tokenVersionValid(any(),any())).thenReturn(false);app(true).perform(post(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,versioned).contentType("application/json").content("{}")).andExpect(status().isOk());verify(service,times(3)).track(anyMap(),isNull(),isNull(),isNull());}
    @Test void unavailableOptionalAuthDoesNotTurnEventIntoHttp500()throws Exception{when(users.loadForHttp(user)).thenThrow(new IllegalStateException("synthetic private failure"));app(true).perform(post(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,user).contentType("application/json").content("{}")).andExpect(status().isOk());verify(service).track(anyMap(),isNull(),isNull(),isNull());}
    @Test void businessFailureKeepsHttp200Code400()throws Exception{when(service.track(any(),any(),any(),any())).thenThrow(new EcommerceValues.Rejected("STORE_EVENT_TOO_LARGE"));app(true).perform(post(PATH).contentType("application/json").content("{}")).andExpect(status().isOk()).andExpect(content().json("{\"code\":400,\"success\":false,\"message\":\"STORE_EVENT_TOO_LARGE\",\"result\":{}}",true));}
    @Test void unexpectedStorageExceptionDoesNotLeak()throws Exception{when(service.track(any(),any(),any(),any())).thenThrow(new IllegalStateException("synthetic private failure"));app(true).perform(post(PATH).contentType("application/json").content("{}")).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Unable to track store event"));}
    @Test void missingBodyUsesSourceDefaults()throws Exception{app(true).perform(post(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));verify(service).track(null,null,null,null);}
}
