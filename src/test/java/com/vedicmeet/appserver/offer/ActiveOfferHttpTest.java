package com.vedicmeet.appserver.offer;

import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import java.util.stream.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real filter/roles/MVC/controller/active service; synthetic account/storage/consume and explicit coordination stub. Not native TX proof. */
@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
class ActiveOfferHttpTest {
    static final String PATH="/v2/v1/offers/active";
    static Stream<JsonNode> cases(){return ActiveOfferNodeParityTest.cases().filter(c->"http".equals(c.path("op").asText()));}
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void sourceContractThroughRealJwtAndJsonSerialization(JsonNode spec)throws Exception{
        var rig=new Rig(spec,true);var response=rig.http.perform(post(PATH).header("Authorization","Bearer "+rig.token(Role.USER))
                .contentType("application/json").content(rig.json.writeValueAsBytes(rig.db.input())))
                .andExpect(status().is(spec.path("expected").path("status").asInt())).andReturn();
        assertEquals(spec.path("expected").path("body"),rig.json.readTree(response.getResponse().getContentAsByteArray()),spec.path("name").asText());
        assertEquals(ActiveOfferNodeParityTest.canonical(spec.path("queries")),ActiveOfferNodeParityTest.canonical(rig.json.valueToTree(rig.db.queries)));
    }
    @Test void defaultOffGateBlocksEvenValidConsultantHeaderBeforeStorageOrConsume()throws Exception{
        var rig=new Rig(ActiveOfferNodeParityTest.named("http-best-full-rule"),false);
        rig.http.perform(post(PATH).header("vm-user-auth",rig.token(Role.CONSULTANT)).contentType("application/json").content(rig.json.writeValueAsBytes(rig.db.input())))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("Migration write route is disabled"));
        assertTrue(rig.db.queries.isEmpty());verifyNoInteractions(rig.db.lock);
    }
    @Test void enabledInMemoryControllerAcceptsConsultantLegacyHeader()throws Exception{
        var rig=new Rig(ActiveOfferNodeParityTest.named("http-active-coupon"),true);
        rig.http.perform(post(PATH).header("vm-user-auth",rig.token(Role.CONSULTANT)).contentType("application/json").content(rig.json.writeValueAsBytes(rig.db.input())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.type").value("COUPON"));
    }
    @Test void missingWrongRoleAndMalformedTokensCannotReachOfferStorage()throws Exception{
        var rig=new Rig(ActiveOfferNodeParityTest.named("http-best-full-rule"),true);byte[] body=rig.json.writeValueAsBytes(rig.db.input());
        rig.http.perform(post(PATH).contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        rig.http.perform(post(PATH).header("Authorization","Bearer "+rig.token(Role.ADMIN)).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));
        rig.http.perform(post(PATH).header("Authorization","Bearer synthetic-invalid").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        assertTrue(rig.db.queries.isEmpty());verifyNoInteractions(rig.db.lock);
    }
    static final class Rig {
        final ActiveOfferNodeParityTest.Fixture db;final ObjectMapper json=ActiveOfferNodeParityTest.WIRE;final MockMvc http;
        final JwtService jwt=new JwtService("synthetic-active-offer-http-key-not-a-real-credential");
        Rig(JsonNode spec,boolean writes){
            db=new ActiveOfferNodeParityTest.Fixture(spec);var users=mock(AuthUserService.class);var revoked=mock(TokenRevocationService.class);
            when(users.loadForHttp(any())).thenReturn(new Document("_id",new ObjectId(ActiveOfferNodeParityTest.ROOT.path("actor").asText())).append("status",true).append("isDeleted",false).append("isAdminVerify",true));
            when(users.tokenVersionValid(any(),any())).thenReturn(true);var filter=new JwtAuthFilter(jwt);
            var controller=new OfferController(mock(OfferAnalyticsService.class),mock(OfferEngineService.class),db.service,mock(AdminCouponsV2Service.class));
            http=MockMvcBuilders.standaloneSetup(controller).addFilters(filter).addInterceptors(new RoleInterceptor(users,revoked,filter),new MigrationWriteInterceptor(writes,json))
                    .setCustomArgumentResolvers(new CurrentUserArgumentResolver()).setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();
        }
        String token(String role){return jwt.sign(Map.of("phone","9000000001","phonePrefix","91","role",role));}
    }
}
