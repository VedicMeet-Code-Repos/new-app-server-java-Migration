package com.vedicmeet.appserver.realtime;

import com.corundumstudio.socketio.AckCallback;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIONamespace;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.call.CallJoinAuthority;
import com.vedicmeet.appserver.call.CallJoinDeliveryStore;
import jakarta.annotation.PreDestroy;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Java-fleet room ACK aggregation. Never confuses Redis subscribers with mobile acknowledgements. */
@Service
public class JoinCallAckService {
    public static final String REQUEST="socket:java:join-ack:request",REPLY="socket:java:join-ack:reply";
    public static final long TIMEOUT_MS=2500;
    public record Outcome(String status,int attempts,int clients,int replies,int ok) {
        public Document wire(){return new Document("status",status).append("attempts",attempts).append("clients",clients).append("replies",replies).append("ok",ok);}
    }
    private final StringRedisTemplate redis;private final ObjectMapper mapper;private final CallJoinDeliveryStore store;private final JoinAckTasks tasks;
    private final boolean fanout;private final String instance=UUID.randomUUID().toString();
    private final ConcurrentMap<String,Flight> flights=new ConcurrentHashMap<>();private final ConcurrentMap<String,Peer> peers=new ConcurrentHashMap<>();
    private final Semaphore capacity=new Semaphore(512),peerCapacity=new Semaphore(2048);
    private final Map<String,Boolean> completed=Collections.synchronizedMap(new LinkedHashMap<>());
    private volatile SocketIONamespace app;private volatile boolean closed;
    public JoinCallAckService(StringRedisTemplate redis,ObjectMapper mapper,CallJoinDeliveryStore store,JoinAckTasks tasks,
            @Value("${vedicmeet.socket.redis-fanout-enabled:false}") boolean fanout){this.redis=redis;this.mapper=mapper;this.store=store;this.tasks=tasks;this.fanout=fanout;}
    public void attach(SocketIONamespace namespace){app=namespace;}
    public void detach(){app=null;}

    public CompletionStage<Outcome> begin(CallJoinDeliveryStore.Delivery delivery){
        if(closed||!capacity.tryAcquire())throw new IllegalStateException("JOIN_ACK_CAPACITY_UNAVAILABLE");
        Flight flight=new Flight(delivery);flights.put(flight.id,flight);
        flight.done.whenComplete((result,failure)->{flights.remove(flight.id,flight);capacity.release();synchronized(flight){if(flight.round!=null&&flight.round.timeout!=null)flight.round.timeout.cancel();if(flight.retry!=null)flight.retry.cancel();}});
        try{beginRound(flight,true);}catch(RuntimeException failure){finish(flight,"SUBMISSION_FAILED",0,0,0);throw new IllegalStateException("JOIN_ACK_SUBMISSION_FAILED");}
        return flight.done;
    }
    private void beginRound(Flight f,boolean initial){
        if(f.done.isDone())return;
        if(!store.current(f.delivery)){finish(f,"SUPERSEDED",0,0,0);return;}
        Round round;
        synchronized(f){if(f.done.isDone())return;round=new Round(++f.attempts,tasks.now()+TIMEOUT_MS);f.round=round;}
        round.timeout=tasks.later(()->completeRound(f,round,true),TIMEOUT_MS);
        Document request=new Document("policy","join-ack-wire-v1").append("operation",f.id).append("round",round.id).append("origin",instance)
                .append("deadline",round.deadline).append("job",f.delivery.id()).append("token",f.delivery.token())
                .append("authority",f.delivery.ticket().wire()).append("data",f.delivery.data());
        try{
            if(fanout){
                Long listeners=redis.convertAndSend(REQUEST,json(request));
                if(listeners==null||listeners<=0||listeners>10000)throw new IllegalStateException("JOIN_ACK_NO_LISTENERS");
                synchronized(f){round.expected=listeners.intValue();}completeRound(f,round,false);
            }else{
                if(app==null)throw new IllegalStateException("JOIN_ACK_LOCAL_TRANSPORT_MISSING");
                synchronized(f){round.expected=1;}
                receive(request,reply->accept(f,round,reply));
            }
        }catch(RuntimeException failure){if(initial)throw failure;completeRound(f,round,true);}
    }
    public void request(String json){
        if(closed||json==null||json.length()>32768)return;
        try{Document request=Document.parse(json);tasks.work(()->{
            try{receive(request,reply->{try{tasks.work(()->{try{redis.convertAndSend(REPLY,json(reply));}catch(RuntimeException ignored){}});}catch(RuntimeException ignored){}});}catch(RuntimeException ignored){}
        });}catch(RuntimeException ignored){}
    }
    public void reply(String json){
        if(closed||json==null||json.length()>8192)return;
        try{
            Document reply=Document.parse(json);if(!instance.equals(reply.get("to")))return;
            Flight f=flights.get(reply.getString("operation"));if(f==null)return;
            Round r; synchronized(f){r=f.round;}
            if(r!=null&&r.id.equals(reply.get("round")))accept(f,r,reply);
        }catch(RuntimeException ignored){}
    }
    private void receive(Document request,Consumer<Document> send){
        if(closed||!"join-ack-wire-v1".equals(request.get("policy"))||!uuid(request.get("operation"))||!uuid(request.get("round"))||!uuid(request.get("origin")))return;
        if(!(request.get("deadline") instanceof Number n)||n.longValue()>tasks.now()+10000||n.longValue()<tasks.now()-30000)return;
        String job=request.getString("job"),token=request.getString("token");
        if(job==null||!job.matches("JOIN_ACK:[A-Za-z0-9:_-]{1,200}")||token==null||!token.matches("[A-Za-z0-9:_-]{1,128}"))return;
        var delivery=new CallJoinDeliveryStore.Delivery(job,token,CallJoinAuthority.Ticket.read(request.get("authority",Document.class)),request.get("data",Document.class));
        String key=request.get("origin")+":"+request.get("round");
        synchronized(completed){if(completed.containsKey(key))return;}
        if(!peerCapacity.tryAcquire()){send.accept(base(request).append("error",true));return;}
        Peer peer=new Peer(key,request,delivery,send);if(peers.putIfAbsent(key,peer)!=null){peerCapacity.release();return;}
        try{
            if(!store.current(delivery)){peer.stop(true);return;}
            if(n.longValue()<=tasks.now()){peer.stop(false);return;}
            SocketIONamespace target=app;
            Map<UUID,SocketIOClient> clients=new LinkedHashMap<>();
            if(target!=null)for(SocketIOClient client:target.getRoomOperations(delivery.ticket().target()).getClients())
                if(client!=null&&client.isChannelOpen()&&delivery.ticket().target().equals(client.get("userId"))&&client.getSessionId()!=null)clients.putIfAbsent(client.getSessionId(),client);
            if(clients.size()>128)throw new IllegalStateException("JOIN_ACK_ROOM_LIMIT");
            peer.clients=clients.size();
            peer.timeout=tasks.later(()->peer.stop(false),Math.max(0,n.longValue()-tasks.now()));
            if(clients.isEmpty()){peer.finish(false,false);return;}
            for(var entry:clients.entrySet()){
                if(peer.done.get())break;
                if(!store.current(delivery)){peer.stop(true);break;}
                UUID clientId=entry.getKey();
                try{
                    // Native 3s timeout cleans its callback entry; our own deadline is EXACTLY 2500ms.
                    entry.getValue().sendEvent("join_call_room",new AckCallback<Object>(Object.class,3){
                        public void onSuccess(Object value){peer.response(clientId,true,value instanceof Map<?,?> ack&&"ok".equals(ack.get("status")),false);}
                        public void onTimeout(){peer.response(clientId,false,false,true);}
                    },delivery.data());
                }catch(RuntimeException failure){peer.response(clientId,false,false,true);}
            }
        }catch(RuntimeException failure){peer.stop(false);}
    }
    private void accept(Flight f,Round r,Document reply){
        String from=reply.getString("from");if(!uuid(from))return;
        int clients=number(reply.get("clients")),responses=number(reply.get("replies")),ok=number(reply.get("ok"));
        if(clients<0||responses<0||ok<0||ok>responses||responses>clients)return;
        synchronized(f){if(f.done.isDone()||f.round!=r||r.closed||tasks.now()>r.deadline)return;r.replies.putIfAbsent(from,new Document(reply));}
        completeRound(f,r,false);
    }
    private void completeRound(Flight f,Round r,boolean timeout){
        String terminal=null;int clients=0,responses=0,ok=0;boolean error=timeout,superseded=false;
        synchronized(f){
            if(f.done.isDone()||f.round!=r||r.closed)return;
            if(!timeout&&(r.expected<0||r.replies.size()<r.expected))return;
            r.closed=true;if(r.timeout!=null)r.timeout.cancel();
            if(r.expected<0||r.replies.size()!=r.expected)error=true;
            for(Document reply:r.replies.values()){clients+=number(reply.get("clients"));responses+=number(reply.get("replies"));ok+=number(reply.get("ok"));
                error|=Boolean.TRUE.equals(reply.get("error"));superseded|=Boolean.TRUE.equals(reply.get("superseded"));}
            if(superseded)terminal="SUPERSEDED";
            else if(!error&&ok>0)terminal="ACKED";
            else if(r.attempt>=3||!error&&responses>0)terminal=error?"TIMEOUT":responses>0?"NON_OK":"NO_CLIENT_ACK";
            else{
                try{f.retry=tasks.later(()->{try{tasks.work(()->{try{beginRound(f,false);}catch(RuntimeException failure){finish(f,"AUTHORITY_OR_TRANSPORT_FAILED",0,0,0);}});}
                    catch(RuntimeException failure){finish(f,"WORK_CAPACITY_UNAVAILABLE",0,0,0);}},250L*r.attempt);}
                catch(RuntimeException unavailable){terminal="WORK_CAPACITY_UNAVAILABLE";}
            }
        }
        if(terminal!=null)finish(f,terminal,clients,responses,ok);
    }
    private void finish(Flight f,String status,int clients,int responses,int ok){f.done.complete(new Outcome(status,f.attempts,clients,responses,ok));}
    private Document base(Document request){return new Document("operation",request.get("operation")).append("round",request.get("round")).append("to",request.get("origin"))
            .append("from",instance).append("clients",0).append("replies",0).append("ok",0).append("error",false).append("superseded",false);}
    private String json(Document value){try{return mapper.writeValueAsString(value);}catch(Exception failure){throw new IllegalStateException("JOIN_ACK_WIRE_INVALID");}}
    private static boolean uuid(Object value){try{return value instanceof String text&&UUID.fromString(text).toString().equals(text);}catch(RuntimeException invalid){return false;}}
    private static int number(Object value){return value instanceof Number n&&n.doubleValue()==n.intValue()&&n.intValue()>=0&&n.intValue()<=10000?n.intValue():-1;}
    @PreDestroy public void close(){closed=true;for(Flight f:flights.values())finish(f,"SHUTDOWN",0,0,0);for(Peer peer:peers.values())peer.stop(false);completed.clear();}
    private final class Flight {
        final String id=UUID.randomUUID().toString();final CallJoinDeliveryStore.Delivery delivery;final CompletableFuture<Outcome> done=new CompletableFuture<>();int attempts;Round round;JoinAckTasks.Cancellation retry;
        Flight(CallJoinDeliveryStore.Delivery delivery){this.delivery=delivery;}
    }
    private static final class Round {
        final String id=UUID.randomUUID().toString();final int attempt;final long deadline;final Map<String,Document> replies=new LinkedHashMap<>();int expected=-1;boolean closed;JoinAckTasks.Cancellation timeout;
        Round(int attempt,long deadline){this.attempt=attempt;this.deadline=deadline;}
    }
    private final class Peer {
        final String key;final Document request;final CallJoinDeliveryStore.Delivery delivery;final Consumer<Document> send;final AtomicBoolean done=new AtomicBoolean();
        final Set<UUID> settled=new HashSet<>();int clients,responses,ok;boolean error;JoinAckTasks.Cancellation timeout;
        Peer(String key,Document request,CallJoinDeliveryStore.Delivery delivery,Consumer<Document> send){this.key=key;this.request=request;this.delivery=delivery;this.send=send;}
        synchronized void response(UUID client,boolean replied,boolean successful,boolean failure){
            if(done.get()||!settled.add(client))return;if(replied)responses++;if(successful)ok++;error|=failure;
            if(settled.size()==clients)finish(error,false);
        }
        synchronized void stop(boolean superseded){finish(true,superseded);}
        synchronized void finish(boolean failure,boolean superseded){
            if(!done.compareAndSet(false,true))return;if(timeout!=null)timeout.cancel();peers.remove(key,this);peerCapacity.release();
            synchronized(completed){completed.put(key,true);while(completed.size()>4096)completed.remove(completed.keySet().iterator().next());}
            try{send.accept(base(request).append("clients",clients).append("replies",responses).append("ok",ok).append("error",failure).append("superseded",superseded));}catch(RuntimeException ignored){}
        }
    }
}
