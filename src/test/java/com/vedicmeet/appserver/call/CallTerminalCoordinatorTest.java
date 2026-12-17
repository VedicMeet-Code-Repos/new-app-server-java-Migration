package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallTerminalCoordinatorTest {
    MongoCallTerminalStore store=mock(MongoCallTerminalStore.class);AtomicCallTerminalRepository redis=mock(AtomicCallTerminalRepository.class);
    MongoCallTerminalStore.Request request=new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,"R","U","C","A","U",null,"call",false,null,null);
    Document intent=MongoCallTerminalStoreTest.toIntent(request);String id=intent.getString("_id");
    CallTerminalCoordinator coordinator=new CallTerminalCoordinator(store,redis);
    void ready(){when(store.prepare(request)).thenReturn(intent);when(store.find(id)).thenReturn(intent);
        when(redis.reserve(id,"R","A","U","C",CallTerminalPolicy.Kind.CANCEL,false,false,null))
                .thenReturn(new AtomicCallTerminalRepository.Reservation("RESERVED",Map.of("status","accepted")));}
    @Test void durablePreparePrecedesRedisReservationAndMoneyCommit(){
        ready();Document committed=new Document("state","COMMITTED");when(store.commit(eq(id),anyMap())).thenReturn(committed);
        assertSame(committed,coordinator.submit(request));var ordered=inOrder(store,redis);
        ordered.verify(store).prepare(request);ordered.verify(store).find(id);ordered.verify(redis).reserve(id,"R","A","U","C",CallTerminalPolicy.Kind.CANCEL,false,false,null);
        ordered.verify(store).commit(eq(id),anyMap());
    }
    @Test void unknownMongoCommitMustNotReleaseReservationOrStartAnotherIntent(){
        ready();when(store.commit(eq(id),anyMap())).thenThrow(new IllegalStateException("unknown commit"));
        assertThrows(IllegalStateException.class,()->coordinator.submit(request));verify(redis,never()).release(any(),any(),any(),any());verify(store,never()).reject(any(),any());
    }
    @Test void aPreparedIntentThatDisappearsIsNotAKnownNoOp(){when(store.prepare(request)).thenReturn(intent);
        assertEquals("TERMINAL_INTENT_DISAPPEARED",assertThrows(IllegalStateException.class,()->coordinator.submit(request)).getMessage());verifyNoInteractions(redis);}
    @Test void repeatedCommittedIntentDoesNotTouchRedisOrMoveMoney(){
        intent.put("state","COMMITTED");when(store.find(id)).thenReturn(intent);assertSame(intent,coordinator.process(id));
        verifyNoInteractions(redis);verify(store,never()).commit(any(),anyMap());
    }
    @Test void timerClockOrAnotherIntentWinningIsRetryableNotARejection(){
        ready();when(redis.reserve(any(),any(),any(),any(),any(),any(),anyBoolean(),anyBoolean(),any()))
                .thenReturn(new AtomicCallTerminalRepository.Reservation("CLOCK_ACTIVE",Map.of()));
        assertThrows(IllegalStateException.class,()->coordinator.process(id));verify(store,never()).reject(any(),any());verify(store,never()).commit(any(),any());
    }
    @Test void knownLostClaimReconcilesCompletedMongoStateInsteadOfResurrectingAccepted(){
        ready();when(store.commit(eq(id),anyMap())).thenThrow(new MongoCallTerminalStore.Superseded());
        when(store.waitlist("R")).thenReturn(CallTerminalPolicyTest.row("completed"));
        coordinator.process(id);verify(store).reject(id,"MONGO_BINDING_OR_GENERATION_CHANGED");verify(redis).release(id,"R","A","completed");
    }
    @Test void unknownCommitReadFailureKeepsReservationForRecovery(){
        ready();when(store.commit(eq(id),anyMap())).thenThrow(new MongoCallTerminalStore.Superseded());
        when(store.waitlist("R")).thenThrow(new IllegalStateException("db unavailable"));
        assertThrows(IllegalStateException.class,()->coordinator.process(id));verify(redis,never()).release(any(),any(),any(),any());verify(store,never()).reject(any(),any());
    }
    @Test void foreignReplacementMongoAttemptCannotAuthorizeRedisRestoration(){
        ready();when(store.commit(eq(id),anyMap())).thenThrow(new MongoCallTerminalStore.Superseded());Document row=CallTerminalPolicyTest.row("progress");
        row.get("session_info",Document.class).put("callAttemptId","B");when(store.waitlist("R")).thenReturn(row);
        coordinator.process(id);verify(redis,never()).release(any(),any(),any(),any());
    }
    @Test void reservedWorkCannotBeRejectedAfterAnotherTransactionCommittedIt(){
        ready();when(store.find(id)).thenReturn(intent).thenReturn(new Document("state","COMMITTED"));
        when(store.commit(eq(id),anyMap())).thenThrow(new MongoCallTerminalStore.Superseded());
        assertEquals("COMMITTED",coordinator.process(id).get("state"));verify(redis,never()).release(any(),any(),any(),any());verify(store,never()).reject(any(),any());
    }
    @Test void concurrentCommitBetweenMongoReadAndRedisReplyUsesFreshReceiptWithoutRepeatingMoney(){
        ready();Document committed=new Document("state","COMMITTED");when(store.find(id)).thenReturn(intent).thenReturn(committed);
        when(redis.reserve(any(),any(),any(),any(),any(),any(),anyBoolean(),anyBoolean(),any()))
                .thenReturn(new AtomicCallTerminalRepository.Reservation("COMMITTED",Map.of()));
        assertSame(committed,coordinator.process(id));verify(store,never()).commit(any(),anyMap());verify(store,never()).reject(any(),any());
    }
    @Test void redisCommitWithoutDurableMongoReceiptCannotAuthorizeMoneyOrInventSuccess(){
        ready();when(redis.reserve(any(),any(),any(),any(),any(),any(),anyBoolean(),anyBoolean(),any()))
                .thenReturn(new AtomicCallTerminalRepository.Reservation("COMMITTED",Map.of()));
        assertThrows(IllegalStateException.class,()->coordinator.process(id));verify(store,never()).commit(any(),anyMap());
    }
}
