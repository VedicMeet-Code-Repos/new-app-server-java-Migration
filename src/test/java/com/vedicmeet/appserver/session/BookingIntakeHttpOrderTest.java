package com.vedicmeet.appserver.session;
import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import com.vedicmeet.appserver.call.*;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.junit.jupiter.api.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class BookingIntakeHttpOrderTest {
    @TestFactory List<DynamicTest> actualNodeAwaitVersusRealJavaHttpAndLifecycleOrdering()throws Exception{
        JsonNode source;try(var in=getClass().getResourceAsStream("/booking-order-node-735a12d.json")){assertNotNull(in);source=new ObjectMapper().readTree(in);}assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",source.get("sourceCommit").asText());
        List<DynamicTest> tests=new ArrayList<>();for(JsonNode c:source.get("cases"))tests.add(DynamicTest.dynamicTest(c.get("name").asText(),()->{
            var f=new BookingChatDeliveryTest();f.setup();f.current.put("createdAt",new Date());var port=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var appends=new AtomicInteger();
            port.createContext("/api/chats/feed-first-message-form",exchange->{exchange.getRequestBody().readAllBytes();appends.incrementAndGet();int status=c.get("status").asInt();if(status==0){exchange.close();return;}byte[] body=c.get("body").asText().getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(status,status==204?-1:body.length);if(status!=204)exchange.getResponseBody().write(body);exchange.close();});port.start();
            try{var chat=new ChatServerClient("http://127.0.0.1:"+port.getAddress().getPort()+"/api",new ObjectMapper());var delivery=new BookingChatFormDeliveryService(f.mongo,f.outbox,chat,true,true,true,"java");
                var guards=mock(CallGuardStore.class);doAnswer(i->{BookingIntakeOrder.evaluate(f.row,f.current,null,null,BookingChatDeliveryTest.W,BookingChatDeliveryTest.U,BookingChatDeliveryTest.C,new Date());return null;}).when(guards).requireBookingIntake(anyString(),anyString(),anyString());
                when(guards.loadUser(anyString())).thenReturn(new Document());when(guards.loadConsultant(anyString())).thenReturn(new Document("sessionsStatus",new Document("isChatLive",true)));when(guards.loadWaitlistStatus(anyString())).thenReturn("waiting");when(guards.hasMinimumBalance(any(),any(),anyString(),anyString())).thenReturn(true);var lifecycle=new CallLifecycleService(guards);
                assertThrows(BookingIntakeOrder.Waiting.class,()->lifecycle.initiateCall(BookingChatDeliveryTest.U,BookingChatDeliveryTest.C,BookingChatDeliveryTest.W,"chat"));verify(guards,never()).openCallAs(anyString(),anyString(),anyString(),anyString(),anyString());assertEquals(0,appends.get());
                try{delivery.deliver(f.job);}catch(BookingChatFormDeliveryService.ReviewRequired retained){}
                if(c.get("continuationAllowed").asBoolean()){assertEquals(CallLifecycleService.InitiateOutcome.INITIATED,lifecycle.initiateCall(BookingChatDeliveryTest.U,BookingChatDeliveryTest.C,BookingChatDeliveryTest.W,"chat"));verify(guards).openCallAs("user",BookingChatDeliveryTest.W,BookingChatDeliveryTest.U,BookingChatDeliveryTest.C,"chat");assertTrue(f.marker().getBoolean("httpReturned"));}
                else{assertThrows(BookingIntakeOrder.ReviewRequired.class,()->lifecycle.initiateCall(BookingChatDeliveryTest.U,BookingChatDeliveryTest.C,BookingChatDeliveryTest.W,"chat"));verify(guards,never()).openCallAs(anyString(),anyString(),anyString(),anyString(),anyString());}
                try{delivery.deliver(f.job);}catch(BookingChatFormDeliveryService.ReviewRequired retained){}assertEquals(1,appends.get());
                assertEquals(1,c.get("beforeRelease").size());assertEquals("request",c.get("beforeRelease").get(0).asText());
            }finally{port.stop(0);}
        }));return tests;
    }
}
