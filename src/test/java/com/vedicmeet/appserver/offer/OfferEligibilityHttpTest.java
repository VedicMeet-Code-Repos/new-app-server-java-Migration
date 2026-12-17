package com.vedicmeet.appserver.offer;

import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.config.JacksonConfig;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.converter.json.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.*;
import java.util.stream.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real JWT/filter/role/MVC/Jackson/controller/service, mocked account/Mongo I/O. No actual provider/datastore. */
class OfferEligibilityHttpTest {
    static final String PATH="/v2/v1/offers/eligible";
    static Stream<JsonNode> cases(){return OfferSegmentNodeParityTest.cases().filter(c->"eligibleHttp".equals(c.path("op").asText()));}
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void sourceControllerAndJoiContractSurvivesRealHttpSerialization(JsonNode c)throws Exception{
        var rig=new Rig(c);var result=rig.http.perform(post(PATH).header("Authorization","Bearer "+rig.token(Role.USER))
                        .contentType("application/json").content(c.path("input").toString()))
                .andExpect(status().is(c.path("expected").path("status").asInt())).andReturn();
        assertEquals(c.path("expected").path("body"),rig.json.readTree(result.getResponse().getContentAsString()),c.path("name").asText());
        assertEquals(OfferSegmentNodeParityTest.canonical(c.path("queries")),OfferSegmentNodeParityTest.canonical(rig.json.valueToTree(rig.db.queries)));
    }
    @Test void sourceReadRemainsAvailableWithGlobalWritesDisabledAndConsultantRole()throws Exception{
        var rig=new Rig(OfferSegmentRegressionTest.named("http-source-valid-options"));
        rig.http.perform(post(PATH).header("vm-user-auth",rig.token(Role.CONSULTANT)).contentType("application/json")
                .content(rig.spec.path("input").toString())).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(header().doesNotExist("X-VedicMeet-Migration-Write"));
        verifyNoInteractions(rig.consume);
    }
    @Test void missingAuthAndWrongRoleCannotReachOfferStorage()throws Exception{
        var rig=new Rig(OfferSegmentRegressionTest.named("http-source-valid-options"));String body=rig.spec.path("input").toString();
        rig.http.perform(post(PATH).contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        rig.http.perform(post(PATH).header("Authorization","Bearer "+rig.token(Role.ADMIN)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));assertTrue(rig.db.queries.isEmpty());
    }
    @Test void invalidSignatureAndUnavailableAccountCannotReachStorage()throws Exception{
        var rig=new Rig(OfferSegmentRegressionTest.named("http-source-valid-options"));String body=rig.spec.path("input").toString();
        rig.http.perform(post(PATH).header("Authorization","Bearer malformed-synthetic-token").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        when(rig.users.loadForHttp(any())).thenReturn(null);
        rig.http.perform(post(PATH).header("Authorization","Bearer "+rig.token(Role.USER)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("User not found"));assertTrue(rig.db.queries.isEmpty());
    }
    @Test void malformedAndArrayJsonCannotReachStorage()throws Exception{
        var rig=new Rig(OfferSegmentRegressionTest.named("http-source-valid-options"));
        for(String body:List.of("{","[]"))rig.http.perform(post(PATH).header("Authorization","Bearer "+rig.token(Role.USER)).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        assertTrue(rig.db.queries.isEmpty());
    }
    static final class Rig {
        final JsonNode spec;final OfferSegmentNodeParityTest.Fixture db;final ObjectMapper json;final MockMvc http;
        final AuthUserService users=mock(AuthUserService.class);final TokenRevocationService revoked=mock(TokenRevocationService.class);
        final OfferConsumeService consume=mock(OfferConsumeService.class);final JwtService jwt=new JwtService("synthetic-offer-http-test-key-not-a-real-credential");
        Rig(JsonNode spec){
            this.spec=spec;db=new OfferSegmentNodeParityTest.Fixture(spec);var b=Jackson2ObjectMapperBuilder.json();new JacksonConfig().mongoJsonCustomizer().customize(b);json=b.build();
            when(users.loadForHttp(any())).thenReturn(new Document("_id",new ObjectId(OfferSegmentNodeParityTest.ROOT.path("actor").asText())).append("status",true).append("isDeleted",false).append("isAdminVerify",true));
            when(users.tokenVersionValid(any(),any())).thenReturn(true);
            var filter=new JwtAuthFilter(jwt);var segments=new UserSegmentService(db.mongo,db.clock);
            var controller=new OfferController(mock(OfferAnalyticsService.class),new OfferEngineService(db.mongo,segments,db.clock),consume,mock(AdminCouponsV2Service.class));
            http=MockMvcBuilders.standaloneSetup(controller).addFilters(filter).addInterceptors(new RoleInterceptor(users,revoked,filter),new MigrationWriteInterceptor(false,json))
                    .setCustomArgumentResolvers(new CurrentUserArgumentResolver()).setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();
        }
        String token(String role){return jwt.sign(Map.of("phone","9000000001","phonePrefix","91","role",role));}
    }
}
