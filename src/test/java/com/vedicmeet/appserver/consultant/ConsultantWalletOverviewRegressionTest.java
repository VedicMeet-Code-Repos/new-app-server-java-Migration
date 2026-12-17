package com.vedicmeet.appserver.consultant;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class ConsultantWalletOverviewRegressionTest {
    final MongoTemplate mongo=mock(MongoTemplate.class);
    final MongoCollection<Document> ledger=mock(MongoCollection.class),masters=mock(MongoCollection.class);
    final AggregateIterable<Document> sums=mock(AggregateIterable.class),ranking=mock(AggregateIterable.class);
    final FindIterable<Document> master=mock(FindIterable.class);
    final Document actor=new Document("_id",new ObjectId());
    final Clock clock=Clock.fixed(Instant.parse("2026-11-17T12:34:56.789Z"),ZoneOffset.UTC);
    final ConsultantWalletReadService service=new ConsultantWalletReadService(mongo,clock);
    @BeforeEach void setup(){
        when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(ledger);
        when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
        when(masters.find()).thenReturn(master);
        when(master.first()).thenReturn(new Document("payment",new Document("PG",2.5).append("TDS",10)));
        Document row=new Document("credits",42.675).append("debits",0)
                .append("totalCredits",42.675).append("totalDebits",0);
        when(sums.first()).thenReturn(row);
        when(sums.into(any())).thenAnswer(call->{Collection<Document> rows=call.getArgument(0);rows.add(row);return rows;});
        when(ranking.into(any())).thenAnswer(call->call.getArgument(0));
        when(ledger.aggregate(anyList())).thenAnswer(call->{List<Document> pipeline=call.getArgument(0);
            return pipeline.stream().anyMatch(stage->stage.containsKey("$lookup"))?ranking:sums;});
    }
    @Test void availableBalanceKeepsTheExactSourcePrecision(){
        assertEquals(42.675,((Number)service.wallet(actor,"today","cons").get("availableBalance")).doubleValue());
    }
    @Test void positiveButUnrankedConsultantRetainsNullNotZeroRank(){
        Map<String,Object> result=service.wallet(actor,"today","cons");
        assertTrue(result.containsKey("myRanking"));assertNull(result.get("myRanking"));
    }
    @Test void overviewRetainsTheSourceFallbackAggregateRatherThanAssumingZeroRank(){
        service.wallet(actor,"today","cons");verify(ledger,times(6)).aggregate(anyList());
    }
    @Test void numericZeroRatesUseSourceTruthyDefaults(){
        when(master.first()).thenReturn(new Document("payment",new Document("PG",0).append("TDS",0)));
        var result=service.wallet(actor,"today","cons");
        assertEquals("1.07",result.get("paymentGatewayCharge"));assertEquals("4.16",result.get("tdsCharge"));
    }
    @Test void missingFilterIsRejectedAtTheHttpValidationBoundary()throws Exception{
        var users=mock(com.vedicmeet.appserver.security.AuthUserService.class);
        when(users.load(any())).thenReturn(actor);when(users.loadForHttp(any())).thenReturn(actor);
        var controller=new ConsultantMobileController(users,mock(ConsultantMobileReadService.class),
                mock(ConsultantWalletReadService.class),mock(ConsultantMobileWriteService.class));
        var http=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new com.vedicmeet.appserver.security.CurrentUserArgumentResolver())
                .setControllerAdvice(new com.vedicmeet.appserver.web.GlobalExceptionHandler()).build();
        var principal=new com.vedicmeet.appserver.security.AuthPrincipal(Map.of("role","consultant"));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/v2/v1/cons/wallet")
                        .requestAttr(com.vedicmeet.appserver.security.JwtAuthFilter.PRINCIPAL_ATTR,principal))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.error").value(false))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value("\"filterBy\" is required"));
    }
}
