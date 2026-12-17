package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.JacksonConfig;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ConsultantWalletHistoryHttpTest {
    final ConsultantWalletHistoryNodeParityTest.Bench db=new ConsultantWalletHistoryNodeParityTest.Bench();
    final AuthUserService users=mock(AuthUserService.class);
    final AuthPrincipal principal=new AuthPrincipal(Map.of("role",Role.CONSULTANT));
    final String wallet="/v2/v1/cons/wallet-history",payout="/v2/v1/cons/payout-history";
    MockMvc http;
    @BeforeEach void setup(){
        var builder=Jackson2ObjectMapperBuilder.json();new JacksonConfig().mongoJsonCustomizer().customize(builder);ObjectMapper mapper=builder.build();
        when(users.load(any())).thenReturn(ConsultantWalletHistoryNodeParityTest.actor());when(users.loadForHttp(any())).thenReturn(ConsultantWalletHistoryNodeParityTest.actor());
        var service=new ConsultantWalletReadService(db.mongo,Clock.fixed(Instant.parse("2026-11-17T12:34:56Z"),ZoneOffset.UTC));
        var controller=new ConsultantMobileController(users,mock(ConsultantMobileReadService.class),service,mock(ConsultantMobileWriteService.class),new ConsultantWalletInput(null));
        http=MockMvcBuilders.standaloneSetup(controller).setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver()).addInterceptors(new RoleInterceptor(users),new MigrationWriteInterceptor(false,mapper)).build();
        db.rows.add(new Document("createdAt",Date.from(Instant.parse("2026-11-10T10:00:00Z"))).append("coins",2.675)
                .append("transactionType",0).append("transactionFor","consult").append("meta",new Document("mode","chat").append("orderId","A")));
    }
    MockHttpServletRequestBuilder request(String path){return get(path).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,principal);}
    @Test void normalMonthKeepsHistoryNumbersAndSourceEnvelope()throws Exception{
        http.perform(request(wallet).param("month","2026-11")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.message").value("Wallet history fetched successfully"))
                .andExpect(jsonPath("$.result.monthlyData[0].chatEarning").value(2.67)).andExpect(jsonPath("$.result.dayWiseData[0].date").value("2026-11-10"));
    }
    @Test void repeatedMonthQueryKeepsArrayErrorAndEmptyObjectResult()throws Exception{
        http.perform(request(wallet).param("month","2026-11","2026-10")).andExpect(status().isOk()).andExpect(content().json(
                "{\"code\":500,\"success\":false,\"message\":\"month.split is not a function or its return value is not iterable\",\"result\":{}}",true));
    }
    @Test void bracketMonthQueryKeepsObjectErrorInsteadOfScalarCoercion()throws Exception{
        http.perform(request(wallet).param("month[x]","2026-11")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("month.split is not a function or its return value is not iterable"));
    }
    @Test void unknownQueryCannotChangeActorOrLedgerRole()throws Exception{
        http.perform(request(wallet).param("month","2026-11").param("consultantId","injected").param("userType","user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        Document filter=(Document)db.queries.get(1).get("filter");assertEquals(ConsultantWalletHistoryNodeParityTest.actor().get("_id"),filter.get("consultantId"));assertEquals("cons",filter.get("userType"));
    }
    @Test void bodyOnlyMonthDoesNotReplaceOriginalQuery()throws Exception{
        http.perform(request(wallet).contentType("application/json").content("{\"month\":\"2026-11\"}"))
                .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("\"dayWiseData\":null")));
    }
    @Test void noValidatorIsInventedForEncryptedBodyOrUnknownReqData()throws Exception{
        http.perform(request(wallet).contentType("application/json").content("{\"reqData\":\"not-an-envelope\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
    }
    @Test void malformedScalarMonthStillSucceedsWithEmptyDayList()throws Exception{
        http.perform(request(wallet).param("month","bad")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.result.dayWiseData").isEmpty());
    }
    @Test void emptyMonthKeepsExplicitNullDayList()throws Exception{
        http.perform(request(wallet).param("month","")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("\"dayWiseData\":null")));
    }
    @Test void sourceUnicodeWhitespaceMonthIsNotSilentlyDropped()throws Exception{
        http.perform(request(wallet).param("month","\u20032026-11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.dayWiseData[0].date").value("2026-11-10"));
    }
    @Test void historyFailureKeepsHttp200Code500AndObjectRatherThanNull()throws Exception{
        when(db.masterRows.first()).thenThrow(new IllegalArgumentException("synthetic-history-failure"));
        http.perform(request(wallet)).andExpect(status().isOk()).andExpect(content().json("{\"code\":500,\"success\":false,\"message\":\"synthetic-history-failure\",\"result\":{}}",true));
    }
    @Test void payoutFailureHasTheSameObjectContract()throws Exception{
        doThrow(new IllegalArgumentException("synthetic-payout-failure")).when(db.payoutRows).into(any());
        http.perform(request(payout)).andExpect(status().isOk()).andExpect(content().json("{\"code\":500,\"success\":false,\"message\":\"synthetic-payout-failure\",\"result\":{}}",true));
    }
    @Test void missingAuthCannotReachEitherHistoryRead()throws Exception{
        for(String path:List.of(wallet,payout))http.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        assertTrue(db.queries.isEmpty());
    }
    @Test void wrongRoleCannotReachEitherHistoryRead()throws Exception{
        for(String path:List.of(wallet,payout))http.perform(get(path).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,new AuthPrincipal(Map.of("role",Role.USER))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));assertTrue(db.queries.isEmpty());
    }
    @Test void globalWriteGateDoesNotDisableSourceReadRoutes()throws Exception{
        http.perform(request(wallet)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(header().doesNotExist("X-VedicMeet-Migration-Write"));
    }
    @Test void payoutOriginalDatesAndIdsUseProductionJacksonConfiguration()throws Exception{
        db.rows.clear();db.rows.add(new Document("_id",ConsultantWalletHistoryNodeParityTest.actor().get("_id"))
                .append("payOutDate",Date.from(Instant.parse("2026-11-17T01:02:03.123Z"))).append("amount",12.675));
        http.perform(request(payout)).andExpect(status().isOk()).andExpect(jsonPath("$.result.list[0]._id").value("000000000000000000000001"))
                .andExpect(jsonPath("$.result.list[0].payOutDate").value("2026-11-17T01:02:03.123Z")).andExpect(jsonPath("$.result.list[0].amount").value(12.675));
    }
}
