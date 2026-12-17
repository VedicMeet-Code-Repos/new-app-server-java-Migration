package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ConsultantOnlineTimeHttpTest {
    static final String PATH="/v2/cons/availability/online-time";
    ConsultantOnlineTimeService service=mock(ConsultantOnlineTimeService.class);AuthUserService users=mock(AuthUserService.class);AuthPrincipal cons=new AuthPrincipal(Map.of("role","consultant"));Document actor=new Document("_id",new ObjectId());MockMvc app;
    MockMvc app(boolean writes){return MockMvcBuilders.standaloneSetup(new ConsultantOnlineTimeController(service,users)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).addInterceptors(new RoleInterceptor(users),new MigrationWriteInterceptor(writes,new ObjectMapper())).build();}
    @BeforeEach void setup(){when(users.loadForHttp(any())).thenReturn(actor);when(service.dashboard(any(),any())).thenReturn(Map.of("goalMinutes",480));app=app(true);}
    @Test void successHasExactUnencryptedSourceEnvelope()throws Exception{app.perform(get(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,cons)).andExpect(status().isOk()).andExpect(content().json("{\"success\":true,\"data\":{\"goalMinutes\":480},\"message\":\"Online time fetched successfully\"}",true));verify(service).dashboard(actor,null);}
    @Test void globalWritesOffBlocksTheMutatingGet()throws Exception{app(false).perform(get(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,cons)).andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled")).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void featureDisabledIsNotAZeroFilledSuccess()throws Exception{when(service.dashboard(any(),any())).thenThrow(new ConsultantOnlineTimeService.Disabled());app.perform(get(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,cons)).andExpect(status().isOk()).andExpect(content().json("{\"success\":false,\"message\":\"Java online-time tracking is disabled\"}",true));}
    @Test void missingTokenDoesNotReachTracking()throws Exception{app.perform(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void invalidJwtIs401()throws Exception{app.perform(get(PATH).requestAttr(JwtAuthFilter.AUTH_ERROR_ATTR,"invalid")).andExpect(status().isUnauthorized());verifyNoInteractions(service);}
    @Test void userCannotChooseAConsultantViaQuery()throws Exception{app.perform(get(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role","user"))).param("consultantId",actor.getObjectId("_id").toHexString())).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void unavailableCurrentConsultantIsRejected()throws Exception{when(users.loadForHttp(cons)).thenReturn(null);app.perform(get(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,cons)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));verifyNoInteractions(service);}
    @Test void unknownQueryKeysDoNotOverrideOwnerOrTriggerJoi()throws Exception{app.perform(get(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,cons).param("range","1m").param("userId","other")).andExpect(status().isOk());verify(service).dashboard(actor,"1m");}
    @Test void repeatedRangeRemainsAnArrayBeforeSourceCoercion()throws Exception{app.perform(get(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,cons).param("range","today","7d")).andExpect(status().isOk());verify(service).dashboard(actor,List.of("today","7d"));}
    @Test void storageDetailsAreRedactedWithoutChangingSoftErrorStatus()throws Exception{when(service.dashboard(any(),any())).thenThrow(new IllegalStateException("private storage topology"));app.perform(get(PATH).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,cons)).andExpect(status().isOk()).andExpect(content().json("{\"success\":false,\"message\":\"Unable to fetch online time\"}",true));}
    @Test void noUnverifiedV1AliasIsAdded()throws Exception{app.perform(get("/v2/v1/cons/availability/online-time").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,cons)).andExpect(status().isNotFound());verifyNoInteractions(service);}
}
