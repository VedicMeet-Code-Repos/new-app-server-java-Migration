package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.util.Map;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PhonePeRouteTrackingNodeParityTest {
    private static final ObjectMapper MAPPER=RechargePersistenceNodeBoundaryTest.MAPPER;
    static Stream<JsonNode> cases() throws Exception {
        return StreamSupport.stream(RechargePersistenceNodeBoundaryTest.fixtures().path("trackingCases").spliterator(),false);
    }
    @ParameterizedTest @MethodSource("cases")
    @SuppressWarnings("unchecked")
    void actualPinnedRouteEnvelopeAndBestEffortHandoff(JsonNode c) throws Exception {
        MongoTemplate mongo=mock(MongoTemplate.class);PaymentHttpTransport http=mock(PaymentHttpTransport.class);
        MongoCollection<Document> transactions=mock(MongoCollection.class);FindIterable<Document> rows=mock(FindIterable.class);
        when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(transactions);
        when(transactions.find(any(Bson.class))).thenReturn(rows);
        Document tx=new Document("_id",new ObjectId("000000000000000000000031"))
                .append("userId",new ObjectId("000000000000000000000011")).append("paidAmount",118.49).append("coins",138.49);
        when(rows.first()).thenReturn(tx);
        if("lookup-fails".equals(c.path("name").asText()))when(rows.first()).thenThrow(new IllegalStateException("synthetic lookup failure"));
        when(http.exchange(anyString(),anyString(),anyMap(),anyString(),anyString(),any(Duration.class)))
                .thenReturn(new PaymentHttpTransport.Response(200,"{}"));
        if("tracking-fails".equals(c.path("name").asText()))
            when(http.exchange(anyString(),anyString(),anyMap(),anyString(),anyString(),any(Duration.class)))
                    .thenThrow(new IllegalStateException("synthetic sidecar failure"));
        PaymentInitiateService initiate=mock(PaymentInitiateService.class);
        if(c.path("expected").path("body").path("success").asBoolean())
            when(initiate.phonePeInitiatePayment(anyMap())).thenReturn(RechargePersistenceNodeBoundaryTest.input(c.path("result")));
        else when(initiate.phonePeInitiatePayment(anyMap())).thenThrow(new IllegalStateException(c.path("expected").path("body").path("message").asText()));
        var tracker=new PhonePePaymentTrackingService(mongo,http,MAPPER,true,true,true,"https://sidecar.test.invalid/");
        var controller=new PaymentGatewayController(mock(GatewayService.class),initiate,mock(PaymentWebhookService.class),
                mock(RazorpaySignatureVerifier.class),mock(GatewayCallbackVerificationService.class),MAPPER,"test-only-webhook-secret","false",tracker);
        var app=MockMvcBuilders.standaloneSetup(controller).addInterceptors(new MigrationWriteInterceptor(true,MAPPER)).build();
        var response=app.perform(post("/v2/v1/payment/phonepe-initiate").contentType(MediaType.APPLICATION_JSON).content(c.path("input").toString()))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertEquals(c.path("expected").path("body"),MAPPER.readTree(response.getContentAsString()));
        if(c.path("queries").isEmpty())verifyNoInteractions(transactions);
        else {var query=ArgumentCaptor.forClass(Bson.class);verify(transactions).find(query.capture());assertEquals(c.path("queries").get(0),MAPPER.valueToTree(query.getValue()));}
        if(c.path("posts").isEmpty())verifyNoInteractions(http);
        else {
            var payload=ArgumentCaptor.forClass(String.class);JsonNode expected=c.path("posts").get(0);
            verify(http).exchange(eq("POST"),eq(expected.path("url").asText()),eq(Map.of()),eq("application/json"),payload.capture(),eq(Duration.ofMillis(expected.path("timeout").asLong())));
            assertEquals(expected.path("payload"),MAPPER.readTree(payload.getValue()));
        }
    }
    @Test
    void eachExistingExecutionGatePreventsDatastoreAndHttpUse() {
        for(int mask=0;mask<7;mask++) {
            MongoTemplate mongo=mock(MongoTemplate.class);PaymentHttpTransport http=mock(PaymentHttpTransport.class);
            new PhonePePaymentTrackingService(mongo,http,MAPPER,(mask&1)!=0,(mask&2)!=0,(mask&4)!=0,"https://sidecar.test.invalid")
                    .track(Map.of("merchantOrderId","M"),Map.of("success",true,"data",Map.of("orderId","P")));
            verifyNoInteractions(mongo,http);
        }
    }
    @ParameterizedTest @ValueSource(strings={"","http://sidecar.test.invalid","https://fake:fake@sidecar.test.invalid","https://sidecar.test.invalid?key=fake","https://sidecar.test.invalid#fake","not a uri"})
    void unsafeOrAbsentSidecarConfigurationNeverConnects(String endpoint) {
        MongoTemplate mongo=mock(MongoTemplate.class);PaymentHttpTransport http=mock(PaymentHttpTransport.class);
        assertDoesNotThrow(()->new PhonePePaymentTrackingService(mongo,http,MAPPER,true,true,true,endpoint)
                .track(Map.of("merchantOrderId","M"),Map.of("success",true,"data",Map.of("orderId","P"))));
        verifyNoInteractions(mongo,http);
    }
    @Test
    void nonSuccessHttpIsNonFatalAndNeverRetried() {
        MongoTemplate mongo=mock(MongoTemplate.class);PaymentHttpTransport http=mock(PaymentHttpTransport.class);
        when(http.exchange(anyString(),anyString(),anyMap(),anyString(),anyString(),any(Duration.class)))
                .thenReturn(new PaymentHttpTransport.Response(503,"untrusted synthetic response"));
        assertDoesNotThrow(()->new PhonePePaymentTrackingService(mongo,http,MAPPER,true,true,true,"https://sidecar.test.invalid")
                .track(Map.of("merchantOrderId","M","userId","U","orderId","T","amount",100,"coins",120),
                        Map.of("success",true,"data",Map.of("orderId","P"))));
        verify(http).exchange(anyString(),anyString(),anyMap(),anyString(),anyString(),eq(Duration.ofSeconds(10)));
        verifyNoMoreInteractions(http);verifyNoInteractions(mongo);
    }
    @Test
    void migrationWriteInterceptorStillPreventsTheWholeRoute() throws Exception {
        var tracker=mock(PhonePePaymentTrackingService.class);var initiate=mock(PaymentInitiateService.class);
        var controller=new PaymentGatewayController(mock(GatewayService.class),initiate,mock(PaymentWebhookService.class),
                mock(RazorpaySignatureVerifier.class),mock(GatewayCallbackVerificationService.class),MAPPER,"test-only-webhook-secret","false",tracker);
        MockMvcBuilders.standaloneSetup(controller).addInterceptors(new MigrationWriteInterceptor(false,MAPPER)).build()
                .perform(post("/v2/v1/payment/phonepe-initiate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        verifyNoInteractions(tracker,initiate);
    }
}
