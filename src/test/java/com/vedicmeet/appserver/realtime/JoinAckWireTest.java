package com.vedicmeet.appserver.realtime;

import com.corundumstudio.socketio.Configuration;
import com.corundumstudio.socketio.SocketIOServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.call.CallJoinDeliveryStore;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Actual loopback Engine.IO v4 / Socket.IO namespace event+ACK, no app, DB or external host. */
class JoinAckWireTest {
    @ParameterizedTest @ValueSource(strings={"ok","error"})
    void nativeTransportAcceptsClientAckWithoutChangingTheJoinPayload(String status)throws Exception{
        int port;try(var reservation=new java.net.ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){port=reservation.getLocalPort();}
        var config=new Configuration();config.setHostname("127.0.0.1");config.setPort(port);
        var server=new SocketIOServer(config);var namespace=server.addNamespace("/app");
        namespace.addConnectListener(client->{client.set("userId",JoinCallAckServiceTest.U);client.joinRoom(JoinCallAckServiceTest.U);});
        var store=mock(CallJoinDeliveryStore.class);when(store.current(any())).thenReturn(true);
        var tasks=new JoinAckExecutors();var mapper=new ObjectMapper();
        var ack=new JoinCallAckService(mock(org.springframework.data.redis.core.StringRedisTemplate.class),mapper,store,tasks,false);ack.attach(namespace);
        CountDownLatch connected=new CountDownLatch(1);AtomicReference<String> event=new AtomicReference<>();
        WebSocket socket=null;
        try{
            server.start();
            socket=HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create("ws://127.0.0.1:"+port+"/socket.io/?EIO=4&transport=websocket"),new WebSocket.Listener(){
                final StringBuilder buffer=new StringBuilder();
                public void onOpen(WebSocket client){client.request(1);}
                public CompletionStage<?> onText(WebSocket client,CharSequence text,boolean last){
                    buffer.append(text);if(last){String packet=buffer.toString();buffer.setLength(0);
                        if(packet.startsWith("0"))client.sendText("40/app,",true);
                        else if(packet.startsWith("40/app,"))connected.countDown();
                        else if(packet.equals("2"))client.sendText("3",true);
                        else if(packet.startsWith("42/app,")){
                            int start=packet.indexOf('[');String id=packet.substring("42/app,".length(),start);event.set(packet.substring(start));
                            client.sendText("43/app,"+id+"[{\"status\":\""+status+"\"}]",true);
                        }
                    }client.request(1);return CompletableFuture.completedFuture(null);
                }
            }).get(5,TimeUnit.SECONDS);
            assertTrue(connected.await(5,TimeUnit.SECONDS),"Socket.IO namespace connection required");
            var result=ack.begin(JoinCallAckServiceTest.delivery()).toCompletableFuture().get(5,TimeUnit.SECONDS);
            assertEquals("ok".equals(status)?"ACKED":"NON_OK",result.status());assertEquals(1,result.attempts());
            var received=mapper.readTree(event.get());assertEquals("join_call_room",received.get(0).asText());
            assertEquals(mapper.valueToTree(JoinCallAckServiceTest.delivery().data()),received.get(1));assertEquals(2,received.size());
        }finally{
            if(socket!=null)socket.abort();ack.close();tasks.close();server.stop();
        }
    }
}
