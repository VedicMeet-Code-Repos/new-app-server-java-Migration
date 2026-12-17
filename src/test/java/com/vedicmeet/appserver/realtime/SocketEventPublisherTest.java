package com.vedicmeet.appserver.realtime;

import com.corundumstudio.socketio.BroadcastOperations;
import com.corundumstudio.socketio.SocketIONamespace;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class SocketEventPublisherTest {
    @Test void durableTerminalSocketCannotAcknowledgeMissingTransport(){
        var publisher=new SocketEventPublisher(mock(StringRedisTemplate.class),new ObjectMapper(),false,"I");
        assertThrows(IllegalStateException.class,()->publisher.emitTerminalToRoom("U","call_missed",Map.of()));
        assertThrows(IllegalArgumentException.class,()->publisher.emitTerminalToRoom(" ","call_missed",Map.of()));
    }
    @Test void durableTerminalSocketPropagatesRedisSubmissionFailureWithoutSensitiveCause(){
        var redis=mock(StringRedisTemplate.class);doThrow(new IllegalStateException("test-sensitive-provider-detail")).when(redis).convertAndSend(anyString(),any());
        var publisher=new SocketEventPublisher(redis,new ObjectMapper(),true,"I");
        var error=assertThrows(IllegalStateException.class,()->publisher.emitTerminalToRoom("U","call_missed",Map.of()));
        assertEquals("TERMINAL_SOCKET_SUBMISSION_FAILED",error.getMessage());assertNull(error.getCause());
    }
    @Test void durableTerminalSocketUsesSameWireEnvelopeWithoutRequiringLocalNamespaceInAWorker(){
        var redis=mock(StringRedisTemplate.class);var publisher=new SocketEventPublisher(redis,new ObjectMapper(),true,"I");
        assertDoesNotThrow(()->publisher.emitTerminalToRoom("U","call_missed",Map.of("roomId","R")));
        verify(redis).convertAndSend(eq("socket:io:emit"),contains("\"event\":\"call_missed\""));
    }
    @Test void durableTerminalSocketSupportsAnAttachedSingleProcessTransport(){
        var namespace=mock(SocketIONamespace.class);var room=mock(BroadcastOperations.class);var redis=mock(StringRedisTemplate.class);
        when(namespace.getRoomOperations("U")).thenReturn(room);var publisher=new SocketEventPublisher(redis,new ObjectMapper(),false,"I");publisher.attach(namespace);
        publisher.emitTerminalToRoom("U","call_missed",Map.of());verify(room).sendEvent(eq("call_missed"),any());verifyNoInteractions(redis);
    }

    @Test void acceptanceSubmissionRejectsDisabledTransport(){
        var publisher=new SocketEventPublisher(mock(StringRedisTemplate.class),new ObjectMapper(),false,"I");
        assertEquals("CALL_SOCKET_TRANSPORT_NOT_READY",assertThrows(IllegalStateException.class,
                ()->publisher.emitRequiredToRoom("U","join_call_room",Map.of())).getMessage());
        assertThrows(IllegalArgumentException.class,()->publisher.emitRequiredToRoom(" ","join_call_room",Map.of()));
    }
    @Test void acceptanceWorkerCannotTreatZeroSubscribersAsSubmitted(){
        var redis=mock(StringRedisTemplate.class);when(redis.convertAndSend(anyString(),any())).thenReturn(0L);
        var publisher=new SocketEventPublisher(redis,new ObjectMapper(),true,"I");
        assertThrows(IllegalStateException.class,()->publisher.emitRequiredToRoom("U","join_call_room",Map.of()));
    }
    @Test void acceptanceWorkerCannotTreatUnknownSubscriberCountAsSubmitted(){
        var redis=mock(StringRedisTemplate.class);when(redis.convertAndSend(anyString(),any())).thenReturn(null);
        var publisher=new SocketEventPublisher(redis,new ObjectMapper(),true,"I");
        assertThrows(IllegalStateException.class,()->publisher.emitRequiredToRoom("U","join_call_room",Map.of()));
    }
    @Test void acceptancePublisherFailureIsPropagatedWithoutSensitiveCause(){
        var redis=mock(StringRedisTemplate.class);doThrow(new IllegalStateException("test-sensitive-details")).when(redis).convertAndSend(anyString(),any());
        var publisher=new SocketEventPublisher(redis,new ObjectMapper(),true,"I");
        var error=assertThrows(IllegalStateException.class,()->publisher.emitRequiredToRoom("U","join_call_room",Map.of()));
        assertEquals("CALL_SOCKET_SUBMISSION_FAILED",error.getMessage());assertNull(error.getCause());
    }
    @Test void acceptanceSubmissionPreservesTheExistingNodeEnvelope()throws Exception{
        var redis=mock(StringRedisTemplate.class);when(redis.convertAndSend(anyString(),any())).thenReturn(1L);
        var mapper=new ObjectMapper();var publisher=new SocketEventPublisher(redis,mapper,true,"I");
        publisher.emitRequiredToRoom("U","join_call_room",Map.of("roomId","thread","waitlistId","R"));
        var json=org.mockito.ArgumentCaptor.forClass(Object.class);verify(redis).convertAndSend(eq("socket:io:emit"),json.capture());
        assertEquals(mapper.readTree("{\"namespace\":\"app\",\"room\":\"U\",\"event\":\"join_call_room\",\"data\":{\"roomId\":\"thread\",\"waitlistId\":\"R\"},\"origin\":\"java:I\"}"),
                mapper.readTree((String)json.getValue()));
    }
    @Test void acceptanceSubmissionSupportsAnAttachedSingleProcessWithoutRedis(){
        var redis=mock(StringRedisTemplate.class);var namespace=mock(SocketIONamespace.class);var room=mock(BroadcastOperations.class);
        when(namespace.getRoomOperations("U")).thenReturn(room);
        var publisher=new SocketEventPublisher(redis,new ObjectMapper(),false,"I");publisher.attach(namespace);
        publisher.emitRequiredToRoom("U","join_call_room",Map.of());verify(room).sendEvent(eq("join_call_room"),any());verifyNoInteractions(redis);
    }
    @Test void acceptanceLocalSubmissionFailureRemainsRetryable(){
        var namespace=mock(SocketIONamespace.class);var room=mock(BroadcastOperations.class);when(namespace.getRoomOperations("U")).thenReturn(room);
        doThrow(new IllegalStateException("test-sensitive-local-detail")).when(room).sendEvent(eq("join_call_room"),any());
        var publisher=new SocketEventPublisher(mock(StringRedisTemplate.class),new ObjectMapper(),false,"I");publisher.attach(namespace);
        var error=assertThrows(IllegalStateException.class,()->publisher.emitRequiredToRoom("U","join_call_room",Map.of()));
        assertEquals("CALL_SOCKET_SUBMISSION_FAILED",error.getMessage());assertNull(error.getCause());
    }
    @Test
    void emitToRoom_deliversLocallyAndPublishesNodeCompatibleEnvelope() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SocketIONamespace namespace = mock(SocketIONamespace.class);
        BroadcastOperations room = mock(BroadcastOperations.class);
        when(namespace.getRoomOperations("user-1")).thenReturn(room);
        SocketEventPublisher publisher = new SocketEventPublisher(
                redis, new ObjectMapper(), true, "instance-a");
        publisher.attach(namespace);

        publisher.emitToRoom("user-1", "join_call_room", Map.of("roomId", "thread-1"));

        verify(room).sendEvent(eq("join_call_room"), any());
        verify(redis).convertAndSend(eq("socket:io:emit"), contains("\"namespace\":\"app\""));
    }

    @Test
    void acceptFanout_skipsOwnMessageButDeliversNodeOrPeerMessage() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SocketIONamespace namespace = mock(SocketIONamespace.class);
        BroadcastOperations room = mock(BroadcastOperations.class);
        when(namespace.getRoomOperations("user-1")).thenReturn(room);
        SocketEventPublisher publisher = new SocketEventPublisher(
                redis, new ObjectMapper(), true, "instance-a");
        publisher.attach(namespace);

        publisher.acceptFanout("{\"namespace\":\"app\",\"room\":\"user-1\","
                + "\"event\":\"call_missed\",\"data\":{},\"origin\":\"java:instance-a\"}");
        verifyNoInteractions(room);

        publisher.acceptFanout("{\"namespace\":\"app\",\"room\":\"user-1\","
                + "\"event\":\"call_missed\",\"data\":{}}");
        verify(room).sendEvent(eq("call_missed"), any());
    }

    @Test
    void liveEventEnvelopeUsesAndTargetsLiveEventNamespace() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SocketIONamespace app = mock(SocketIONamespace.class);
        SocketIONamespace live = mock(SocketIONamespace.class);
        BroadcastOperations liveRoom = mock(BroadcastOperations.class);
        when(live.getRoomOperations("event-1")).thenReturn(liveRoom);
        SocketEventPublisher publisher = new SocketEventPublisher(
                redis, new ObjectMapper(), true, "instance-a");
        publisher.attach(app);
        publisher.attach("live_event", live);

        publisher.emitToRoom("live_event", "event-1", "receive_message", Map.of("message", "hi"));

        verify(liveRoom).sendEvent(eq("receive_message"), any());
        verify(redis).convertAndSend(eq("socket:io:emit"), contains("\"namespace\":\"live_event\""));
        verifyNoInteractions(app);
    }

    @Test
    void namespaceBroadcastUsesWholeAppNamespaceAndCrossInstanceEnvelope() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SocketIONamespace namespace = mock(SocketIONamespace.class);
        BroadcastOperations broadcast = mock(BroadcastOperations.class);
        when(namespace.getBroadcastOperations()).thenReturn(broadcast);
        var mapper = new ObjectMapper();
        SocketEventPublisher publisher = new SocketEventPublisher(redis, mapper, true, "instance-a");
        publisher.attach(namespace);

        publisher.emitToNamespace("/app", "pending_quick_queries_refresh", Map.of("waitlistId", "W"));

        verify(broadcast).sendEvent(eq("pending_quick_queries_refresh"), any());
        var envelope = org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(redis).convertAndSend(eq(SocketEventPublisher.CHANNEL), envelope.capture());
        var json = mapper.readTree((String) envelope.getValue());
        assertEquals("app", json.get("namespace").asText());
        assertTrue(json.get("broadcast").asBoolean());
        assertFalse(json.has("room"));
        verify(namespace).getBroadcastOperations();
        verifyNoMoreInteractions(namespace, broadcast);
    }

    @Test
    void peerNamespaceBroadcastIsDeliveredToAllLocalClients() {
        SocketIONamespace namespace = mock(SocketIONamespace.class);
        BroadcastOperations broadcast = mock(BroadcastOperations.class);
        when(namespace.getBroadcastOperations()).thenReturn(broadcast);
        SocketEventPublisher publisher = new SocketEventPublisher(
                mock(StringRedisTemplate.class), new ObjectMapper(), true, "instance-a");
        publisher.attach(namespace);

        publisher.acceptFanout("{\"namespace\":\"app\",\"event\":\"pending_quick_queries_refresh\","
                + "\"data\":{\"waitlistId\":\"W\"},\"broadcast\":true}");

        verify(broadcast).sendEvent(eq("pending_quick_queries_refresh"), any());
    }
}
