package com.vedicmeet.appserver.session;

import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.config.JacksonConfig;
import com.vedicmeet.appserver.security.*;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Real MVC/Java HTTP against loopback with modeled Mongo. Not a running Node-vs-Java diff. */
class BookingHttpResponseWireTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static JsonNode fixture()throws Exception{try(var input=BookingHttpResponseWireTest.class.getResourceAsStream("/booking-http-response-node-735a12d.json")){assertNotNull(input);return JSON.readTree(input);}}
    @TestFactory Collection<DynamicTest> sourceResponseBoundaryMatchesActualJavaHttpAndMvc()throws Exception{
        List<DynamicTest> tests=new ArrayList<>();for(JsonNode c:fixture().get("cases"))for(String alias:List.of("/v2/user/session/book","/v2/v1/user/session/book"))tests.add(DynamicTest.dynamicTest(alias+" / "+c.get("name").asText(),()->{
            var r=new BookingHttpResponseTest.Rig();r.f.row.put("isConsultantJustReadyToConnect",true);
            var requests=new AtomicInteger();var arrived=new CountDownLatch(1);var release=new CountDownLatch(1);
            var server=com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/api/chats/feed-first-message-form",exchange->{
                exchange.getRequestBody().readAllBytes();requests.incrementAndGet();arrived.countDown();
                try{if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("Synthetic HTTP release timed out");}catch(InterruptedException interrupted){Thread.currentThread().interrupt();exchange.close();return;}
                int status=c.get("status").asInt();if(status==0){exchange.close();return;}byte[] data=c.get("body").asText().getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(status,status==204?-1:data.length);if(status!=204)exchange.getResponseBody().write(data);exchange.close();
            });server.start();var pool=Executors.newSingleThreadExecutor();
            try{
                var chat=new ChatServerClient("http://127.0.0.1:"+server.getAddress().getPort()+"/api",JSON);
                var forms=new BookingChatFormDeliveryService(r.f.mongo,r.outbox,chat,true,true,true,"java");
                var bookings=mock(SessionBookingService.class);when(bookings.chatServerReady()).thenReturn(true);when(bookings.book(any(),any())).thenReturn(new SessionBookingService.BookingResult(r.f.row,true));
                var controller=BookingHttpResponseTest.controller(r.response(forms,millis->r.nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis))),bookings);
                var builder=new Jackson2ObjectMapperBuilder();new JacksonConfig().mongoJsonCustomizer().customize(builder);ObjectMapper mapper=builder.build();
                var mvc=MockMvcBuilders.standaloneSetup(controller).setMessageConverters(new MappingJackson2HttpMessageConverter(mapper)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).build();
                var result=pool.submit(()->mvc.perform(post(alias).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,BookingHttpResponseTest.principal()).contentType(MediaType.APPLICATION_JSON).content("{\"sessionMeta\":{\"mode\":\"chat\"}}")).andReturn());
                assertTrue(arrived.await(5,TimeUnit.SECONDS));assertFalse(result.isDone(),"Booking response must not precede chat return");assertFalse(c.get("respondedBeforeRelease").asBoolean());
                assertEquals("DISPATCHING",r.f.marker().get("state"));release.countDown();var actual=result.get(10,TimeUnit.SECONDS).getResponse();JsonNode body=JSON.readTree(actual.getContentAsString());JsonNode expected=c.get("expected");
                assertEquals(200,actual.getStatus());assertEquals(expected.get("success"),body.get("success"));
                if(expected.get("success").asBoolean()){
                    assertEquals(expected.get("data").get("_id").asText(),body.get("data").get("_id").asText());assertEquals(expected.get("data").get("status"),body.get("data").get("status"));assertEquals(expected.get("data").get("isConsultantJustReadyToConnect"),body.get("data").get("isConsultantJustReadyToConnect"));assertFalse(body.has("code"));
                    r.response(forms,millis->fail("Already returned HTTP cannot require another wait")).complete(r.f.row,BookingHttpResponseTest.U);
                }else{
                    assertEquals(expected.get("message"),body.get("message"));assertEquals(expected.get("code"),body.get("code"));assertEquals("CHAT_SERVER_CALL_FAILED",body.get("error").asText());assertEquals(expected.size(),body.size());assertFalse(actual.getContentAsString().contains("SYNTHETIC_DOWNSTREAM_DETAIL"));
                    assertThrows(BookingHttpResponseService.Failure.class,()->r.response(forms,millis->r.nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis))).complete(r.f.row,BookingHttpResponseTest.U));
                }
                assertEquals(1,requests.get());assertEquals("waiting",r.f.row.get("status"));verify(bookings).book(any(),any());
            }finally{release.countDown();pool.shutdownNow();server.stop(0);}
        }));return tests;
    }
    @Test void fixturesDescribeSourceExpressionsAndNotAWholeServiceOrProviderRun()throws Exception{assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",fixture().get("sourceCommit").asText());assertEquals(10,fixture().get("cases").size());assertTrue(fixture().get("evidence").asText().contains("no running Node"));}
    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"/v2/user/session/book","/v2/v1/user/session/book"})
    void unavailableConsultantMatchesTheActualNodeBusiness400Envelope(String alias)throws Exception{
        JsonNode expected=fixture().get("offlineExpected");var bookings=mock(SessionBookingService.class);when(bookings.chatServerReady()).thenReturn(true);
        when(bookings.book(any(),any())).thenThrow(new SessionBookingService.ConsultantUnavailableException(expected.get("message").asText()));
        var completion=mock(BookingHttpResponseService.class);var mvc=MockMvcBuilders.standaloneSetup(BookingHttpResponseTest.controller(completion,bookings)).setCustomArgumentResolvers(new CurrentUserArgumentResolver()).build();
        var response=mvc.perform(post(alias).requestAttr(JwtAuthFilter.PRINCIPAL_ATTR,BookingHttpResponseTest.principal()).contentType(MediaType.APPLICATION_JSON).content("{\"sessionMeta\":{\"mode\":\"chat\"}}")).andReturn().getResponse();
        assertEquals(200,response.getStatus());assertEquals(expected,JSON.readTree(response.getContentAsString()));verifyNoInteractions(completion);
    }
}
