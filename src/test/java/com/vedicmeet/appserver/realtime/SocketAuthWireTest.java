package com.vedicmeet.appserver.realtime;

import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Connects over a real loopback socket the way the mobile apps do: Socket.IO v4 with handshake.auth.token. */
class SocketAuthWireTest {

    private static final String VERIFY_END_CALL = "42/app,1[\"verify_end_call\",{\"roomId\":\"r1\"}]";

    private final CallSocketDispatcher dispatcher = mock(CallSocketDispatcher.class);
    private final BlockingQueue<String> packets = new LinkedBlockingQueue<>();
    private final SocketEventPublisher events = new SocketEventPublisher(null, null, false);
    private SocketIoConfig config;
    private WebSocket socket;
    private int port;

    @BeforeEach
    void start() throws Exception {
        try (ServerSocket reservation = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = reservation.getLocalPort();
        }
        SocketHandshakeAuthenticator authenticator = mock(SocketHandshakeAuthenticator.class);
        when(authenticator.authenticate(any()))
                .thenThrow(new SocketHandshakeAuthenticator.SocketAuthException("Invalid handshake auth token"));
        doReturn(new AuthPrincipal(Map.of("phone", "1", "role", "user"))).when(authenticator).authenticate("good");
        AuthUserService users = mock(AuthUserService.class);
        when(users.loadForSocket(any())).thenReturn(new Document("_id", "u1"));
        when(users.tokenVersionValid(any(), any())).thenReturn(true);
        when(dispatcher.verifyEndCall(any())).thenReturn(true);
        config = new SocketIoConfig(authenticator, users, dispatcher, events,
                mock(PushNotificationService.class), mock(ChatServerClient.class), mock(LiveEventService.class),
                mock(AppSocketSessionService.class), false, false, false, false, false, false, false, false, port);
        config.start();
    }

    @AfterEach
    void stop() {
        if (socket != null) socket.abort();
        config.stop();
    }

    @Test
    void validAuthPayloadStaysConnectedAndCanUseEvents() throws Exception {
        connect("", "40/app,{\"token\":\"good\"}");
        assertTrue(next().startsWith("40/app,{\"sid\""));
        socket.sendText(VERIFY_END_CALL, true);
        assertEquals("43/app,1[true]", next());
        assertNull(packets.poll(2, TimeUnit.SECONDS), "must stay connected");
    }

    @Test
    void urlTokenStillWorks() throws Exception {
        connect("&token=good", "40/app,");
        assertTrue(next().startsWith("40/app,{\"sid\""));
        socket.sendText(VERIFY_END_CALL, true);
        assertEquals("43/app,1[true]", next());
    }

    @Test
    void invalidTokenIsDisconnected() throws Exception {
        connect("", "40/app,{\"token\":\"bad\"}");
        assertRefused();
    }

    @Test
    void missingTokenIsDisconnected() throws Exception {
        connect("", "40/app,");
        assertRefused();
    }

    @Test
    void mongoIdsAndDatesReachTheAppsAsText() throws Exception {
        ObjectId id = new ObjectId("6b2e42c60cdc973016f9ead0");
        Document row = new Document("waitlistId", id).append("createdAt", new Date(0)).append("coupon", null);
        String json = "{\"waitlistId\":\"6b2e42c60cdc973016f9ead0\",\"createdAt\":\"1970-01-01T00:00:00.000Z\",\"coupon\":null}";
        doReturn(Map.of("entry", List.of(row))).when(dispatcher).roomRemainingTime(any(), any());
        connect("", "40/app,{\"token\":\"good\"}");
        assertTrue(next().startsWith("40/app,{\"sid\""));
        socket.sendText("42/app,2[\"room_remaining_time\",{\"roomId\":\"r1\"}]", true);
        assertEquals("43/app,2[{\"entry\":[" + json + "]}]", next());
        events.emitToRoom("u1", "waitlist_status", row);
        assertEquals("42/app,[\"waitlist_status\"," + json + "]", next());
    }

    private void assertRefused() throws InterruptedException {
        String packet = next();
        while (packet.startsWith("40/app,")) packet = next();
        assertTrue(packet.startsWith("41/app"), "expected a disconnect but got " + packet);
        socket.sendText(VERIFY_END_CALL, true);
        assertEquals("43/app,1[]", next(), "the library's empty ack, not the handler's answer");
        verifyNoInteractions(dispatcher);
    }

    private String next() throws InterruptedException {
        String packet = packets.poll(5, TimeUnit.SECONDS);
        assertNotNull(packet, "no packet from server");
        return packet;
    }

    private void connect(String query, String connectPacket) throws Exception {
        URI uri = URI.create("ws://127.0.0.1:" + port + "/socket.io/?EIO=4&transport=websocket" + query);
        socket = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(uri, new WebSocket.Listener() {
            private final StringBuilder buffer = new StringBuilder();

            @Override
            public CompletionStage<?> onText(WebSocket client, CharSequence text, boolean last) {
                buffer.append(text);
                if (last) {
                    String packet = buffer.toString();
                    buffer.setLength(0);
                    if (packet.startsWith("0")) client.sendText(connectPacket, true);
                    else if (packet.equals("2")) client.sendText("3", true);
                    else packets.add(packet);
                }
                client.request(1);
                return null;
            }
        }).get(5, TimeUnit.SECONDS);
    }
}
