package com.vedicmeet.appserver.realtime;

import com.corundumstudio.socketio.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.call.*;
import org.bson.Document;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Deterministic virtual-time and in-memory Redis-bus tests, not a real transport certificate. */
public class JoinCallAckServiceTest {
    public static final String R="6a0000000000000000000001",U="6a0000000000000000000002",C="6a0000000000000000000003";
    public static CallJoinDeliveryStore.Delivery delivery(){return new CallJoinDeliveryStore.Delivery("JOIN_ACK:test","test-lease",new CallJoinAuthority.Ticket(R,U,C,U,"A",1000),
            new Document("waitlistId",R).append("roomId","chat-thread").append("channel","chat").append("accessbilities",List.of("chat")));}
    public static class Clock implements JoinAckTasks {
        long at=10000,sequence;PriorityQueue<Item> queue=new PriorityQueue<>(Comparator.comparingLong((Item item)->item.at).thenComparingLong(item->item.sequence));
        public boolean rejectWork;public long now(){return at;}
        public Cancellation later(Runnable task,long delay){Item item=new Item(at+Math.max(0,delay),++sequence,task);queue.add(item);return ()->item.cancelled=true;}
        public void work(Runnable task){if(rejectWork)throw new java.util.concurrent.RejectedExecutionException();task.run();}
        public void advance(long millis){long until=at+millis;while(!queue.isEmpty()&&queue.peek().at<=until){Item next=queue.remove();at=next.at;if(!next.cancelled)next.task.run();}at=until;}
        static class Item {long at,sequence;Runnable task;boolean cancelled;Item(long at,long sequence,Runnable task){this.at=at;this.sequence=sequence;this.task=task;}}
    }
    Clock clock;CallJoinDeliveryStore store;org.springframework.data.redis.core.StringRedisTemplate redis;JoinCallAckService ack;
    SocketIONamespace namespace;BroadcastOperations room;List<SocketIOClient> clients;List<AckCallback<Object>> callbacks;
    @BeforeEach void setup(){
        clock=new Clock();store=mock(CallJoinDeliveryStore.class);when(store.current(any())).thenReturn(true);
        redis=mock(org.springframework.data.redis.core.StringRedisTemplate.class);ack=new JoinCallAckService(redis,new ObjectMapper(),store,clock,false);
        namespace=mock(SocketIONamespace.class);room=mock(BroadcastOperations.class);clients=new ArrayList<>();callbacks=new ArrayList<>();
        when(namespace.getRoomOperations(U)).thenReturn(room);when(room.getClients()).thenAnswer(i->new ArrayList<>(clients));ack.attach(namespace);
    }
    @AfterEach void close(){ack.close();}
    @SuppressWarnings("unchecked") SocketIOClient client(String actor){
        var client=mock(SocketIOClient.class);when(client.isChannelOpen()).thenReturn(true);when(client.getSessionId()).thenReturn(UUID.randomUUID());when(client.get("userId")).thenReturn(actor);
        doAnswer(i->{callbacks.add((AckCallback<Object>)i.getArgument(1));return null;}).when(client).sendEvent(eq("join_call_room"),any(AckCallback.class),any(Object.class));
        clients.add(client);return client;
    }
    @Test void successRequiresARealClientReplyAndKeepsTheMobilePayloadUnchanged(){
        var client=client(U);var future=ack.begin(delivery()).toCompletableFuture();assertFalse(future.isDone());
        callbacks.get(0).onSuccess(Map.of("status","ok","deduped",true));
        assertEquals("ACKED",future.join().status());assertEquals(1,future.join().attempts());
        verify(client).sendEvent(eq("join_call_room"),any(AckCallback.class),eq(delivery().data()));verifyNoInteractions(redis);
    }
    @Test void allClientsMustRespondButOnlyOneNeedsOk(){
        client(U);client(U);var future=ack.begin(delivery()).toCompletableFuture();
        callbacks.get(0).onSuccess(Map.of("status","ok"));assertFalse(future.isDone());
        callbacks.get(1).onSuccess(Map.of("status","error"));assertEquals("ACKED",future.join().status());assertEquals(2,future.join().replies());
    }
    @Test void explicitNonOkOrEmptyAckStopsWithoutSpammingRetries(){
        client(U);var future=ack.begin(delivery()).toCompletableFuture();callbacks.get(0).onSuccess(null);
        assertEquals("NON_OK",future.join().status());clock.advance(10000);assertEquals(1,callbacks.size());
    }
    @Test void sourceTimeoutAndLinearBackoffAreExactly2500Then250Then500(){
        client(U);var future=ack.begin(delivery()).toCompletableFuture();
        clock.advance(2499);assertEquals(1,callbacks.size());assertFalse(future.isDone());
        clock.advance(1);assertFalse(future.isDone());clock.advance(249);assertEquals(1,callbacks.size());
        clock.advance(1);assertEquals(2,callbacks.size());clock.advance(2500);clock.advance(499);assertEquals(2,callbacks.size());
        clock.advance(1);assertEquals(3,callbacks.size());clock.advance(2500);
        assertEquals("TIMEOUT",future.join().status());assertEquals(3,future.join().attempts());assertEquals(18250,clock.now());
    }
    @Test void oneOkAndAnotherTimeoutStillRetriesTheWholeRoom(){
        client(U);client(U);var future=ack.begin(delivery()).toCompletableFuture();callbacks.get(0).onSuccess(Map.of("status","ok"));
        clock.advance(2750);assertEquals(4,callbacks.size());callbacks.get(2).onSuccess(Map.of("status","ok"));callbacks.get(3).onSuccess(Map.of("status","ok"));
        assertEquals(2,future.join().attempts());assertEquals("ACKED",future.join().status());
    }
    @Test void lateAndDuplicateAckCannotCompleteANewerRound(){
        client(U);var future=ack.begin(delivery()).toCompletableFuture();AckCallback<Object> old=callbacks.get(0);clock.advance(2750);
        old.onSuccess(Map.of("status","ok"));assertFalse(future.isDone());callbacks.get(1).onSuccess(Map.of("status","error"));
        assertEquals("NON_OK",future.join().status());callbacks.get(1).onSuccess(Map.of("status","ok"));assertEquals("NON_OK",future.join().status());
    }
    @Test void noConnectedClientsAreNotAnAcknowledgement(){
        var future=ack.begin(delivery()).toCompletableFuture();clock.advance(750);assertEquals("NO_CLIENT_ACK",future.join().status());assertEquals(3,future.join().attempts());
    }
    @Test void replacementOrLostLeaseBetweenRoundsStopsFurtherDelivery(){
        client(U);var future=ack.begin(delivery()).toCompletableFuture();when(store.current(any())).thenReturn(false);clock.advance(2750);
        assertEquals("SUPERSEDED",future.join().status());assertEquals(1,callbacks.size());
    }
    @Test void roomMembershipWithoutAuthenticatedTargetCannotReceiveTheJoin(){
        var foreign=client(C);var future=ack.begin(delivery()).toCompletableFuture();clock.advance(750);
        assertEquals("NO_CLIENT_ACK",future.join().status());verify(foreign,never()).sendEvent(anyString(),any(AckCallback.class),any(Object.class));
    }
    @Test void shutdownCompletesAndCancelsAllPendingLoops(){
        client(U);var future=ack.begin(delivery()).toCompletableFuture();ack.close();clock.advance(10000);
        assertEquals("SHUTDOWN",future.join().status());assertEquals(1,callbacks.size());
    }
    @Test void fleetAggregatesRepliesEvenWhenRepliesArriveBeforePublishReturns(){
        ack.close();Map<String,List<Consumer<String>>> bus=new HashMap<>();
        var r=mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        when(r.convertAndSend(anyString(),any())).thenAnswer(i->{var listeners=bus.getOrDefault(i.getArgument(0),List.of());for(var listener:new ArrayList<>(listeners))listener.accept((String)i.getArgument(1));return (long)listeners.size();});
        var origin=new JoinCallAckService(r,new ObjectMapper(),store,clock,true);var remote=new JoinCallAckService(r,new ObjectMapper(),store,clock,true);
        origin.attach(namespace);remote.attach(namespace);
        bus.put(JoinCallAckService.REQUEST,List.of(origin::request,remote::request));bus.put(JoinCallAckService.REPLY,List.of(origin::reply,remote::reply));
        var socket=client(U);doAnswer(i->{((AckCallback<Object>)i.getArgument(1)).onSuccess(Map.of("status","ok"));return null;})
                .when(socket).sendEvent(anyString(),any(AckCallback.class),any(Object.class));
        try{var result=origin.begin(delivery()).toCompletableFuture().join();assertEquals("ACKED",result.status());assertEquals(2,result.clients());assertEquals(2,result.replies());}
        finally{origin.close();remote.close();}
    }
    @Test void redisSubscriberCountByItselfCannotProduceSuccess(){
        ack.close();when(redis.convertAndSend(anyString(),any())).thenReturn(3L);
        ack=new JoinCallAckService(redis,new ObjectMapper(),store,clock,true);var future=ack.begin(delivery()).toCompletableFuture();clock.advance(8250);
        assertEquals("TIMEOUT",future.join().status());assertEquals(0,future.join().ok());
    }
    @Test void absentRedisListenersAndTransportFailuresAreNotFabricatedAsSubmitted(){
        ack.close();ack=new JoinCallAckService(redis,new ObjectMapper(),store,clock,true);when(redis.convertAndSend(anyString(),any())).thenReturn(0L);
        var failure=assertThrows(IllegalStateException.class,()->ack.begin(delivery()));assertEquals("JOIN_ACK_SUBMISSION_FAILED",failure.getMessage());assertNull(failure.getCause());
    }
    @Test void malformedOrOversizedControlMessagesDoNotReadMongoOrSend(){
        clearInvocations(store);ack.request("not-json");ack.request("x".repeat(33000));ack.reply("{}");verifyNoInteractions(store);
    }
}
