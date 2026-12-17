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

/** Real JWT/filter/role/MVC/controller/repository plan; synthetic resource binding is NOT native TX proof. */
@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
class DiscountRemovalHttpTest {
    static final String PATH="/v2/v1/offers/remove";
    static Stream<JsonNode> cases(){return DiscountRemovalNodeParityTest.cases().filter(c->!"service".equals(c.path("op").asText()));}
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void sourceObjectBodyContractAndBothRemovalOutcomesThroughHttp(JsonNode spec)throws Exception{
        var rig=new Rig(spec,true);try(var ignored=rig.db.bind()){
            var response=rig.http.perform(post(PATH).header("Authorization","Bearer "+rig.token(Role.USER)).contentType("application/json")
                    .content(rig.json.writeValueAsBytes(rig.db.input()))).andExpect(status().is(spec.path("expected").path("status").asInt())).andReturn();
            assertEquals(spec.path("expected").path("body"),rig.json.readTree(response.getResponse().getContentAsByteArray()),spec.path("name").asText());
        }
    }
    @Test void disabledGateCannotRemoveEitherDiscountCollection()throws Exception{
        var rig=new Rig(DiscountRemovalNodeParityTest.named("counts-1-1"),false);
        rig.http.perform(post(PATH).header("vm-user-auth",rig.token(Role.CONSULTANT)).contentType("application/json").content(rig.json.writeValueAsBytes(rig.db.input())))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"))
                .andExpect(jsonPath("$.message").value("Migration write route is disabled"));assertTrue(rig.db.queries.isEmpty());
    }
    @Test void missingWrongRoleAndInvalidTokenCannotReachCancellationStorage()throws Exception{
        var rig=new Rig(DiscountRemovalNodeParityTest.named("counts-1-1"),true);var body=rig.json.writeValueAsBytes(rig.db.input());
        rig.http.perform(post(PATH).contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        rig.http.perform(post(PATH).header("Authorization","Bearer "+rig.token(Role.ADMIN)).contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));
        rig.http.perform(post(PATH).header("Authorization","Bearer synthetic-invalid").contentType("application/json").content(body)).andExpect(status().isUnauthorized());assertTrue(rig.db.queries.isEmpty());
    }
    @Test void consultantLegacyHeaderRetainsSourceRoleContract()throws Exception{
        var rig=new Rig(DiscountRemovalNodeParityTest.named("counts-0-1"),true);try(var ignored=rig.db.bind()){
            rig.http.perform(post(PATH).header("vm-user-auth",rig.token(Role.CONSULTANT)).contentType("application/json").content(rig.json.writeValueAsBytes(rig.db.input())))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.message").value("Active offer/coupon cancelled."));
        }
    }
    static final class Rig {
        final DiscountRemovalNodeParityTest.Fixture db;final ObjectMapper json=ActiveOfferNodeParityTest.WIRE;final MockMvc http;
        final JwtService jwt=new JwtService("synthetic-discount-remove-key-not-a-real-credential");
        Rig(JsonNode spec,boolean writes){
            db=new DiscountRemovalNodeParityTest.Fixture(spec);var accounts=mock(AuthUserService.class);var revoked=mock(TokenRevocationService.class);
            when(accounts.loadForHttp(any())).thenReturn(new Document("_id",new ObjectId(DiscountRemovalNodeParityTest.ROOT.path("actor").asText())).append("status",true).append("isDeleted",false).append("isAdminVerify",true));
            when(accounts.tokenVersionValid(any(),any())).thenReturn(true);var filter=new JwtAuthFilter(jwt);
            http=MockMvcBuilders.standaloneSetup(db.controller).addFilters(filter).addInterceptors(new RoleInterceptor(accounts,revoked,filter),new MigrationWriteInterceptor(writes,json))
                    .setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();
        }
        String token(String role){return jwt.sign(Map.of("phone","9000000001","phonePrefix","91","role",role));}
    }
}
