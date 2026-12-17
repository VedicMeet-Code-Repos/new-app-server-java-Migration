package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.vedicmeet.appserver.ecommerce.ShippingNoticeFixture.*;

class EcommerceShippingNoticeHttpTest {
    final ShippingNoticeFixture.Rig rig=new ShippingNoticeFixture.Rig();
    MockMvc app(){return MockMvcBuilders.standaloneSetup(new EcommerceShippingNoticeController(rig.service,new ObjectMapper())).build();}
    @ParameterizedTest @ValueSource(strings={"shiprocket","delivery-events"})void bothRoutesKeepSourceSuccessEnvelopeWithoutRequiringAJwt(String path)throws Exception{app().perform(post("/v2/webhook/"+path).header("x-api-key",TOKEN).contentType("application/json").content(body().toJson())).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.result.orderNo").value("QA-STORE")).andExpect(jsonPath("$.code").doesNotExist());}
    @Test void legacyHeaderQueryAndBodyCredentialsRemainSupported()throws Exception{for(String source:List.of("header","query","body")){var req=post("/v2/webhook/shiprocket").contentType("application/json");var body=body();if("header".equals(source))req.header("x-shiprocket-token",TOKEN);if("query".equals(source))req.queryParam("token",TOKEN);if("body".equals(source))body.put("token",TOKEN);app().perform(req.content(body.toJson())).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));}}
    @Test void wrongTokenRetainsExactSource401Envelope()throws Exception{app().perform(post("/v2/webhook/shiprocket").header("x-api-key","wrong").contentType("application/json").content(body().toJson())).andExpect(status().isUnauthorized()).andExpect(content().json("{\"success\":false,\"message\":\"Unauthorized webhook\"}",true));verifyNoInteractions(rig.base.gateway);}
    @Test void conflictingQueryAndHeaderCredentialsAreRejected()throws Exception{app().perform(post("/v2/webhook/shiprocket").header("x-api-key",TOKEN).queryParam("token","wrong").contentType("application/json").content(body().toJson())).andExpect(status().isUnauthorized());verifyNoInteractions(rig.base.gateway);}
    @Test void disabledWebhookReturns503NotAFakeAcknowledgement()throws Exception{var service=mock(EcommerceShippingNoticeService.class);doThrow(new EcommerceShippingNoticeService.Unavailable()).when(service).requireOwnership();MockMvcBuilders.standaloneSetup(new EcommerceShippingNoticeController(service,new ObjectMapper())).build().perform(post("/v2/webhook/shiprocket").contentType("application/json").content("{}")).andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After","30"));verify(service,never()).receive(any(),any());}
    @Test void undurableReceiptReturns503WithoutLeakingInfrastructureDetails()throws Exception{doThrow(new IllegalStateException("synthetic private detail")).when(rig.store).accept(any(),any(),anyString(),anyString(),any());app().perform(post("/v2/webhook/shiprocket").header("x-api-key",TOKEN).contentType("application/json").content(body().toJson())).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").value("Shipping webhook temporarily unavailable"));}
    @ParameterizedTest @ValueSource(strings={"{broken","[]","null","3"})void malformedJsonIsSafeAndCannotCreateReceipt(String raw)throws Exception{app().perform(post("/v2/webhook/shiprocket").header("x-api-key",TOKEN).contentType("application/json").content(raw)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));org.junit.jupiter.api.Assertions.assertNull(rig.receipt());verifyNoInteractions(rig.base.gateway);}
    @Test void missingRoutingIdsKeepsTheSourceBusinessEnvelope()throws Exception{app().perform(post("/v2/webhook/shiprocket").header("x-api-key",TOKEN).contentType("application/json").content("{}")).andExpect(status().isOk()).andExpect(content().json("{\"success\":false,\"message\":\"SHIPROCKET_WEBHOOK_ORDER_NOT_FOUND\"}",true));}
    @Test void oversizedBodyCannotCreateReceiptOrReachProvider()throws Exception{app().perform(post("/v2/webhook/shiprocket").header("x-api-key",TOKEN).contentType("application/json").content("{\"message\":\""+"x".repeat(65536)+"\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("SHIPPING_WEBHOOK_BODY_INVALID"));verifyNoInteractions(rig.base.gateway);}
}
