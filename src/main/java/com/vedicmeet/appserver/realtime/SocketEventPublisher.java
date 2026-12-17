package com.vedicmeet.appserver.realtime;

import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIONamespace;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small Socket.IO transport seam. The current-client binding lets dispatcher error events preserve
 * Node's {@code socket.emit(...)} behavior; room emissions use the attached /app namespace.
 */
@Component
public class SocketEventPublisher {

    static final String CHANNEL = "socket:io:emit";
    private static final Logger log = LoggerFactory.getLogger(SocketEventPublisher.class);

    private final ThreadLocal<SocketIOClient> currentClient = new ThreadLocal<>();
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final boolean fanoutEnabled;
    private final String instanceId;
    private final com.vedicmeet.appserver.call.CallJoinDeliveryService joins;
    private final Map<String, SocketIONamespace> namespaces = new ConcurrentHashMap<>();

    @Autowired
    public SocketEventPublisher(StringRedisTemplate redis, ObjectMapper mapper,
                                @Value("${vedicmeet.socket.redis-fanout-enabled:false}") boolean fanoutEnabled,
                                com.vedicmeet.appserver.call.CallJoinDeliveryService joins) {
        this(redis, mapper, fanoutEnabled, UUID.randomUUID().toString(),joins);
    }
    public SocketEventPublisher(StringRedisTemplate redis,ObjectMapper mapper,boolean fanoutEnabled){this(redis,mapper,fanoutEnabled,UUID.randomUUID().toString(),null);}

    SocketEventPublisher(StringRedisTemplate redis, ObjectMapper mapper,
                         boolean fanoutEnabled, String instanceId) {
        this(redis,mapper,fanoutEnabled,instanceId,null);
    }
    SocketEventPublisher(StringRedisTemplate redis,ObjectMapper mapper,boolean fanoutEnabled,String instanceId,
                         com.vedicmeet.appserver.call.CallJoinDeliveryService joins) {
        this.redis = redis;
        this.mapper = mapper;
        this.fanoutEnabled = fanoutEnabled;
        this.instanceId = instanceId;
        this.joins=joins;
    }

    void attach(SocketIONamespace namespace) {
        attach("app", namespace);
    }

    void attach(String namespace, SocketIONamespace target) {
        if (target != null) namespaces.put(normalize(namespace), target);
        if(target!=null&&"app".equals(normalize(namespace))&&joins!=null)joins.attach(target);
    }

    void detach() {
        namespaces.clear();
        if(joins!=null)joins.detach();
    }

    void detach(String namespace) {
        namespaces.remove(normalize(namespace));
        if("app".equals(normalize(namespace))&&joins!=null)joins.detach();
    }
    public void enqueueJoin(String target,Map<String,Object> payload){
        if(joins==null)throw new IllegalStateException("JOIN_ACK_NOT_WIRED");joins.enqueue(target,payload);
    }
    public boolean joinAckOwnershipApproved(){return joins!=null&&joins.ownershipApproved();}
    public void enqueueRecoveryJoin(com.vedicmeet.appserver.call.CallIntegrationOutboxService.ClaimedJob job,String target,Map<String,Object> payload){
        if(joins==null)throw new IllegalStateException("JOIN_ACK_NOT_WIRED");joins.enqueueRecovery(job,target,payload);
    }

    void bind(SocketIOClient client) {
        currentClient.set(client);
    }

    void unbind() {
        currentClient.remove();
    }

    public void emitToCurrent(String event, Object payload) {
        payload=com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(payload);
        SocketIOClient client = currentClient.get();
        if (client != null && client.isChannelOpen()) client.sendEvent(event, payload);
    }

    public void emitToRoom(String room, String event, Object payload) {
        emitToRoom("app", room, event, payload);
    }

    public void emitToNamespace(String namespace, String event, Object payload) {
        payload=com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(payload);
        String targetNamespace=normalize(namespace);
        SocketIONamespace local=namespaces.get(targetNamespace);
        if(local!=null)local.getBroadcastOperations().sendEvent(event,payload);
        if(!fanoutEnabled)return;
        try {
            Map<String,Object> envelope=new LinkedHashMap<>();
            envelope.put("namespace",targetNamespace);envelope.put("event",event);
            envelope.put("data",payload);envelope.put("broadcast",true);
            envelope.put("origin","java:"+instanceId);
            redis.convertAndSend(CHANNEL,mapper.writeValueAsString(envelope));
        } catch(Exception error) {
            log.warn("socket namespace fan-out publish failed namespace={} event={}",targetNamespace,event);
        }
    }

    /** Durable terminal work must not acknowledge a disabled/missing transport or swallowed error.
     * This proves submission to Socket.IO/Redis, not an offline mobile client's receipt.
     */
    public void emitTerminalToRoom(String room,String event,Object payload){
        emitTerminalToRoom("app",room,event,payload);
    }
    public void emitTerminalToRoom(String namespace,String room,String event,Object payload){
        payload=com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(payload);
        if(room==null || room.isBlank())throw new IllegalArgumentException("TERMINAL_SOCKET_ROOM_REQUIRED");
        String targetNamespace=normalize(namespace);
        SocketIONamespace local=namespaces.get(targetNamespace);
        if(local==null && !fanoutEnabled)throw new IllegalStateException("TERMINAL_SOCKET_TRANSPORT_NOT_READY");
        if(local!=null)local.getRoomOperations(room).sendEvent(event,payload);
        if(fanoutEnabled){
            try{
                Map<String,Object> envelope=new LinkedHashMap<>();envelope.put("namespace",targetNamespace);envelope.put("room",room);
                envelope.put("event",event);envelope.put("data",payload);envelope.put("origin","java:"+instanceId);
                redis.convertAndSend(CHANNEL,mapper.writeValueAsString(envelope));
            }catch(Exception failure){throw new IllegalStateException("TERMINAL_SOCKET_SUBMISSION_FAILED");}
        }
    }

    /** Checked acceptance submission, not proof of a mobile ACK. A worker with no local
     * namespace needs at least one Redis subscriber; ordinary best-effort emits cannot
     * authorize a durable JOIN_EMITTED checkpoint. Existing terminal behavior is unchanged.
     */
    public void emitRequiredToRoom(String room, String event, Object payload) {
        payload=com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(payload);
        if (room == null || room.isBlank()) throw new IllegalArgumentException("CALL_SOCKET_ROOM_REQUIRED");
        SocketIONamespace local = namespaces.get("app");
        if (local == null && !fanoutEnabled) throw new IllegalStateException("CALL_SOCKET_TRANSPORT_NOT_READY");
        try {
            if (local != null) local.getRoomOperations(room).sendEvent(event, payload);
            if (fanoutEnabled) {
                Map<String, Object> envelope = new LinkedHashMap<>();
                envelope.put("namespace", "app"); envelope.put("room", room);
                envelope.put("event", event); envelope.put("data", payload); envelope.put("origin", "java:" + instanceId);
                Long subscribers = redis.convertAndSend(CHANNEL, mapper.writeValueAsString(envelope));
                if (local == null && (subscribers == null || subscribers <= 0))
                    throw new IllegalStateException("CALL_SOCKET_NO_SUBSCRIBERS");
            }
        } catch (Exception failure) {
            // Never retain a provider/Redis exception that may contain connection details.
            throw new IllegalStateException("CALL_SOCKET_SUBMISSION_FAILED");
        }
    }

    /** Namespace-aware room delivery; the three-argument form remains the /app default. */
    public void emitToRoom(String namespace, String room, String event, Object payload) {
        payload=com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(payload);
        String targetNamespace = normalize(namespace);
        emitLocalToRoom(targetNamespace, room, event, payload);
        if (!fanoutEnabled || room == null || room.isBlank()) return;
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            // Node socket-emitter.js expects namespace without the leading slash.
            envelope.put("namespace", targetNamespace);
            envelope.put("room", room);
            envelope.put("event", event);
            envelope.put("data", payload);
            envelope.put("origin", "java:" + instanceId);
            redis.convertAndSend(CHANNEL, mapper.writeValueAsString(envelope));
        } catch (Exception error) {
            log.warn("socket fan-out publish failed room={} event={}", room, event);
        }
    }

    /** Called by the Redis subscriber for Node/background-worker and peer-Java emissions. */
    void acceptFanout(String json) {
        try {
            JsonNode envelope = mapper.readTree(json);
            if (("java:" + instanceId).equals(envelope.path("origin").asText())) return;
            String namespace = normalize(envelope.path("namespace").asText("app"));
            String event = envelope.path("event").asText("");
            Object data = envelope.has("data")
                    ? mapper.convertValue(envelope.get("data"), Object.class) : null;
            if (event.isBlank()) return;
            if (envelope.path("broadcast").asBoolean(false)) {
                SocketIONamespace target=namespaces.get(namespace);
                if(target!=null)target.getBroadcastOperations().sendEvent(event,
                        com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(data));
                return;
            }
            String room = envelope.path("room").asText("");
            if (!room.isBlank()) emitLocalToRoom(namespace, room, event, data);
        } catch (Exception error) {
            log.warn("socket fan-out message rejected");
        }
    }

    private void emitLocalToRoom(String namespace, String room, String event, Object payload) {
        payload=com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(payload);
        SocketIONamespace target = namespaces.get(normalize(namespace));
        if (target != null && room != null && !room.isBlank()) {
            target.getRoomOperations(room).sendEvent(event, payload);
        }
    }

    private String normalize(String namespace) {
        if (namespace == null || namespace.isBlank()) return "app";
        return namespace.startsWith("/") ? namespace.substring(1) : namespace;
    }
}
