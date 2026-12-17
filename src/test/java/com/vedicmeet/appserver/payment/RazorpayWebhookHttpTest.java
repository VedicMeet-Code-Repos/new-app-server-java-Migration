package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.web.NodeBodyParserFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RazorpayWebhookHttpTest {
    private static final String SECRET="test-only-webhook-secret";
    private final RazorpaySignatureVerifier signatures = new RazorpaySignatureVerifier();
    private final ObjectMapper mapper = new ObjectMapper();
    private final PaymentWebhookService money = mock(PaymentWebhookService.class);

    static Stream<JsonNode> sourceCases() throws Exception {
        JsonNode fixture = new ObjectMapper().readTree(RazorpayWebhookHttpTest.class.getResourceAsStream("/webhook-node-735a12d.json"));
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", fixture.path("sourceCommit").asText());
        return java.util.stream.StreamSupport.stream(fixture.path("cases").spliterator(),false);
    }
    private MockMvc app(boolean writes,String secret) {
        return app(writes,secret,money);
    }
    private MockMvc app(boolean writes,String secret,PaymentWebhookService service) {
        var credit = new PaymentGatewayController(mock(GatewayService.class),mock(PaymentInitiateService.class),service,signatures,
                mock(GatewayCallbackVerificationService.class),mapper,secret);
        return MockMvcBuilders.standaloneSetup(credit,new LegacyPaymentWebhookController(signatures,secret))
                .addFilters(new NodeBodyParserFilter())
                .addInterceptors(new MigrationWriteInterceptor(writes,mapper)).build();
    }
    @ParameterizedTest @MethodSource("sourceCases")
    void verificationOnlyMatchesIsolatedCachedNodeHandlerWithoutCrediting(JsonNode sample) throws Exception {
        var result=app(false,SECRET).perform(post("/v2/webhook/razorpay/confirm").contentType(MediaType.APPLICATION_JSON)
                .header("x-razorpay-signature",sample.path("signature").asText()).content(sample.path("raw").asText()))
                .andExpect(status().is(sample.path("expected").path("status").asInt())).andReturn();
        assertEquals(sample.path("expected").path("body"),mapper.readTree(result.getResponse().getContentAsString()));
        verifyNoInteractions(money);
    }
    @ParameterizedTest @ValueSource(strings={"/v2/webhook/razorpay/confirm","/v2/v1/payment/confirm/webhook"})
    void untouchedWhitespaceAndUnicodeBytesAreTheSignedAuthority(String path) throws Exception {
        byte[] raw="{ \n  \"event\": \"payment.authorized\", \"note\": \"नमस्ते 🙂\" }".getBytes(StandardCharsets.UTF_8);
        app(true,SECRET).perform(post(path).contentType(MediaType.APPLICATION_JSON).content(raw)
                        .header("x-razorpay-signature",signatures.hmacSha256Bytes(SECRET,raw)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(true));
        if(path.contains("/payment/"))verify(money).confirmPaymentWithWebhook(argThat(body -> "नमस्ते 🙂".equals(body.get("note"))));
        else verifyNoInteractions(money);
    }
    @Test void runtimeParserRejectsUnsupportedCharsetBeforeSignatureOrMoney() throws Exception {
        byte[] raw="{\"event\":\"payment.authorized\",\"note\":\"é\"}".getBytes(StandardCharsets.UTF_8);
        app(true,SECRET).perform(post("/v2/v1/payment/confirm/webhook").contentType("application/json;charset=ISO-8859-1")
                        .content(raw).header("x-razorpay-signature",signatures.hmacSha256Bytes(SECRET,raw)))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.success").value(false));
        verifyNoInteractions(money);
    }
    @Test void parsedAndReserializedBodyCannotSubstituteForWireBytes() throws Exception {
        String raw="{ \"event\": \"payment.captured\" }",compact="{\"event\":\"payment.captured\"}";
        app(true,SECRET).perform(post("/v2/v1/payment/confirm/webhook").contentType(MediaType.APPLICATION_JSON).content(raw)
                        .header("x-razorpay-signature",signatures.hmacSha256Hex(SECRET,compact)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value(500));
        verifyNoInteractions(money);
    }
    @Test void disabledMoneyGateCannotBeBypassedByAValidSignature() throws Exception {
        String raw="{\"event\":\"payment.captured\"}";
        app(false,SECRET).perform(post("/v2/v1/payment/confirm/webhook").contentType(MediaType.APPLICATION_JSON).content(raw)
                        .header("x-razorpay-signature",signatures.hmacSha256Hex(SECRET,raw)))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));
        verifyNoInteractions(money);
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" ","wrong","0000"})
    void invalidAliasSignatureIsASoftFailureAndNeverMovesMoney(String signature) throws Exception {
        var request=post("/v2/webhook/razorpay/confirm").contentType(MediaType.APPLICATION_JSON).content("{}");
        if(signature!=null)request.header("x-razorpay-signature",signature);
        app(true,SECRET).perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Payment verification failed")); verifyNoInteractions(money);
    }
    @Test void absentSecretCannotAcceptAnEventOnEitherRoute() throws Exception {
        for(String route:new String[]{"/v2/webhook/razorpay/confirm","/v2/v1/payment/confirm/webhook"}) {
            app(true,"").perform(post(route).contentType(MediaType.APPLICATION_JSON).content("{}")
                    .header("x-razorpay-signature",signatures.hmacSha256Hex(SECRET,"{}")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));
        }
        verifyNoInteractions(money);
    }
    @ParameterizedTest @ValueSource(strings={"null","true","123","\"text\"","{broken","{\"a\":1} {\"a\":2}"})
    void malformedOrPrimitiveJsonIsRejectedBeforeEitherWebhook(String raw) throws Exception {
        for(String route:new String[]{"/v2/webhook/razorpay/confirm","/v2/v1/payment/confirm/webhook"}) {
            app(true,SECRET).perform(post(route).contentType(MediaType.APPLICATION_JSON).content(raw)
                    .header("x-razorpay-signature",signatures.hmacSha256Hex(SECRET,raw)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false));
        }
        verifyNoInteractions(money);
    }
    @Test void oversizedJsonIsRejectedBeforeMoneyEvenWhenSigned() throws Exception {
        String raw="{\"text\":\""+"x".repeat(NodeBodyParserFilter.LIMIT_BYTES)+"\"}";
        app(true,SECRET).perform(post("/v2/v1/payment/confirm/webhook").contentType(MediaType.APPLICATION_JSON).content(raw)
                .header("x-razorpay-signature",signatures.hmacSha256Hex(SECRET,raw)))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.success").value(false));
        verifyNoInteractions(money);
    }
    @Test void internalExceptionsAreNotEchoedInTheSoftErrorBody() throws Exception {
        when(money.confirmPaymentWithWebhook(any())).thenThrow(new IllegalStateException("fake-private-driver-detail-not-for-clients"));
        String raw="{\"event\":\"payment.captured\"}";
        app(true,SECRET).perform(post("/v2/v1/payment/confirm/webhook").contentType(MediaType.APPLICATION_JSON).content(raw)
                .header("x-razorpay-signature",signatures.hmacSha256Hex(SECRET,raw)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Payment webhook processing failed"));
    }
    @Test void signedHttpCaptureRunsThroughRealVerifierAndMoneyServiceOnlyOnce() throws Exception {
        var gw=new PaymentWebhookServiceTest.FakeWalletGateway();var user=new org.bson.types.ObjectId();
        gw.seedUser(user,0,"test@example.invalid","Haryana");gw.seedTransaction("order_TEST",user,84.75,100);
        var reader=mock(InternalPaymentOrderReader.class);when(reader.unique("order_TEST")).thenReturn(gw.txByOrder("order_TEST"));
        var api=mock(RazorpayPaymentStatusClient.class);
        java.util.Map<String,Object> entity=java.util.Map.of("id","pay_TEST","order_id","order_TEST","status","captured","captured",true,"currency","INR","amount",10000);
        when(api.statusDetails("pay_TEST")).thenReturn(new ProviderPaymentStatus(true,PaymentReconciliationService.ReconStatus.SUCCESS,entity));
        var service=new PaymentWebhookService(gw,reader,new PaymentProviderVerifier(null,null,api));
        String raw=mapper.writeValueAsString(java.util.Map.of("event","payment.captured","payload",java.util.Map.of("payment",java.util.Map.of("entity",entity))));
        MockMvc mvc=app(true,SECRET,service);
        for(int i=0;i<2;i++)mvc.perform(post("/v2/v1/payment/confirm/webhook").contentType(MediaType.APPLICATION_JSON).content(raw)
                .header("x-razorpay-signature",signatures.hmacSha256Hex(SECRET,raw)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(true));
        assertEquals(84.75,gw.walletOf(user));assertEquals(1,gw.ledgers.size());assertEquals(2,gw.audits.size());
        verify(api,times(1)).statusDetails("pay_TEST");verifyNoInteractions(money);
    }
}
