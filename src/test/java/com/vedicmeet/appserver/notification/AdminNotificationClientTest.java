package com.vedicmeet.appserver.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminNotificationClientTest {
    private static final String BASE="https://notification.test.invalid";
    private final ObjectMapper mapper=new ObjectMapper();

    @Test void allDefaultOffGateCombinationsFailBeforeHttp() {
        for(boolean writes:new boolean[]{false,true})for(boolean enabled:new boolean[]{false,true}) {
            if(writes && enabled)continue;
            var http=mock(NotificationHttpTransport.class);var client=new AdminNotificationClient(writes,enabled,BASE,http,mapper);
            assertEquals("ADMIN_NOTIFICATION_DISABLED",assertThrows(IllegalStateException.class,()->client.schedule(Map.of())).getMessage());
            assertThrows(IllegalStateException.class,()->client.instant(Map.of()));
            assertThrows(IllegalStateException.class,()->client.cancel(Map.of()));verifyNoInteractions(http);
        }
    }

    @ParameterizedTest @ValueSource(strings={"","not-a-url","http://service.example","file:///tmp/notification","https://user:pass@notification.test.invalid",
            "https://notification.test.invalid?override=1","https://notification.test.invalid#fragment"})
    void invalidOrUnsafeConfiguredTargetsFailClosed(String url) {
        var http=mock(NotificationHttpTransport.class);
        assertEquals("ADMIN_NOTIFICATION_NOT_CONFIGURED",assertThrows(IllegalStateException.class,
                ()->new AdminNotificationClient(true,true,url,http,mapper).instant(Map.of())).getMessage());
        verifyNoInteractions(http);
    }

    @Test void actualLoopbackTransportSendsPostAndDeleteJsonWithoutLosingBody() throws Exception {
        List<Map<String,Object>> requests=new ArrayList<>();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange->{
            var captured=new java.util.LinkedHashMap<String,Object>();
            captured.put("method",exchange.getRequestMethod());captured.put("path",exchange.getRequestURI().getPath());
            captured.put("contentType",exchange.getRequestHeaders().getFirst("Content-Type"));
            captured.put("body",mapper.readValue(exchange.getRequestBody(),Map.class));requests.add(captured);
            byte[] response="{\"success\":true,\"result\":{\"queued\":true}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();
        });server.start();
        try {
            var client=new AdminNotificationClient(true,true,"http://127.0.0.1:"+server.getAddress().getPort()+"/",
                    new JdkNotificationHttpTransport(),mapper);
            Map<String,Object> payload=Map.of("title","  News  ","message","  Body  ","userType","all");
            assertEquals(Map.of("success",true,"result",Map.of("queued",true)),client.instant(payload));
            client.schedule(payload);client.cancel(Map.of("notificationId","fake-id"));
            assertEquals(List.of("POST","POST","DELETE"),requests.stream().map(r->r.get("method")).toList());
            assertEquals(List.of("/notification/instant-send","/notification/schedule","/notification/scheduled/cancel"),
                    requests.stream().map(r->r.get("path")).toList());
            assertEquals(payload,requests.get(0).get("body"));assertEquals(payload,requests.get(1).get("body"));
            assertEquals(Map.of("notificationId","fake-id"),requests.get(2).get("body"));
            requests.forEach(r->assertEquals("application/json",r.get("contentType")));
        } finally {server.stop(0);}
    }

    @Test void nodeScheduleRejectsSidecarFalseButInstantAndCancelReturnItUnchanged() {
        var http=mock(NotificationHttpTransport.class);
        when(http.exchange(anyString(),anyString(),anyMap(),anyString(),anyString()))
                .thenReturn(new NotificationHttpTransport.Response(200,"{\"success\":false,\"message\":\"not found\"}"));
        var client=new AdminNotificationClient(true,true,BASE,http,mapper);
        assertEquals("Failed to add scheduled notification!",assertThrows(IllegalStateException.class,()->client.schedule(Map.of())).getMessage());
        assertEquals(Map.of("success",false,"message","not found"),client.instant(Map.of()));
        assertEquals(Map.of("success",false,"message","not found"),client.cancel(Map.of()));
    }

    @ParameterizedTest @ValueSource(ints={301,400,401,429,500,503})
    void nonSuccessHttpStatusIsNotSilentlyAcceptedOrRetried(int status) {
        var http=mock(NotificationHttpTransport.class);
        when(http.exchange(anyString(),anyString(),anyMap(),anyString(),anyString()))
                .thenReturn(new NotificationHttpTransport.Response(status,"{\"success\":true}"));
        var client=new AdminNotificationClient(true,true,BASE,http,mapper);
        assertEquals("Request failed with status code "+status,assertThrows(IllegalStateException.class,()->client.instant(Map.of())).getMessage());
        verify(http,times(1)).exchange(anyString(),anyString(),anyMap(),anyString(),anyString());
    }

    @ParameterizedTest @ValueSource(strings={"","not-json","null","[]","true"})
    void malformedResponseNeverBecomesSuccessfulDelivery(String body) {
        var http=mock(NotificationHttpTransport.class);
        when(http.exchange(anyString(),anyString(),anyMap(),anyString(),anyString())).thenReturn(new NotificationHttpTransport.Response(200,body));
        assertThrows(IllegalStateException.class,()->new AdminNotificationClient(true,true,BASE,http,mapper).instant(Map.of()));
    }

    @Test void timeoutDoesNotTriggerDuplicateCampaignRetry() {
        var http=mock(NotificationHttpTransport.class);
        when(http.exchange(anyString(),anyString(),anyMap(),anyString(),anyString())).thenThrow(new IllegalStateException("NOTIFICATION_PROVIDER_REQUEST_FAILED"));
        assertEquals("NOTIFICATION_PROVIDER_REQUEST_FAILED",assertThrows(IllegalStateException.class,
                ()->new AdminNotificationClient(true,true,BASE,http,mapper).schedule(Map.of())).getMessage());
        verify(http,times(1)).exchange(anyString(),anyString(),anyMap(),anyString(),anyString());
    }
}
