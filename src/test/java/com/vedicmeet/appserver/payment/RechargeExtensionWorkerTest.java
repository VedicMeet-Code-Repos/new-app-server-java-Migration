package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

class RechargeExtensionWorkerTest {
    RechargeExtensionStore store=mock(RechargeExtensionStore.class);
    RechargeClockRepository redis=mock(RechargeClockRepository.class);
    RechargeExtensionWorker worker=new RechargeExtensionWorker(store,redis);
    Document lease=new Document("_id","RECHARGE:L").append("claimToken","T");
    @ParameterizedTest @EnumSource(RechargeClockRepository.Result.class)
    void eachOutcomeHasExactlyOneBoundedCheckpoint(RechargeClockRepository.Result result){
        var plan=RechargeClockPlanTest.plan();when(store.prepare(lease)).thenReturn(plan);when(redis.apply(plan)).thenReturn(result);worker.process(lease);
        switch(result){
            case APPLIED,REUSED -> verify(store).applied(lease,plan,false);
            case EXPIRED -> verify(store).applied(lease,plan,true);
            case SUPERSEDED -> verify(store).superseded(lease);
            case AHEAD -> verify(store).retry(lease,false);
            case CONFLICT -> verify(store).retry(lease,true);
        }
        verify(store).prepare(lease);verifyNoMoreInteractions(store);
    }
    @Test void terminalOrAlreadyCheckpointedReceiptNeverTouchesRedis(){worker.process(lease);verifyNoInteractions(redis);verify(store).prepare(lease);verifyNoMoreInteractions(store);}
    @Test void transientMongoOrRedisErrorRetriesWithoutPersistingExceptionText(){when(store.prepare(lease)).thenThrow(new IllegalStateException("test-only-sensitive-text"));worker.process(lease);verify(store).retry(lease,false);verifyNoInteractions(redis);}
    @Test void authorityCorruptionRequiresReview(){when(store.prepare(lease)).thenThrow(RechargeClockPlan.review("LEDGER_CHANGED"));worker.process(lease);verify(store).retry(lease,true);verifyNoInteractions(redis);}
    @Test void lostLeaseIsRetryableNotAReviewOrSuccess(){when(store.prepare(lease)).thenThrow(new RechargeExtensionStore.RetryLater());worker.process(lease);verify(store).retry(lease,false);verifyNoInteractions(redis);}
    @Test void redisAppliedThenMongoFailureReplaysSamePlanNotAnAdditiveExtension(){var p=RechargeClockPlanTest.plan();when(store.prepare(lease)).thenReturn(p);when(redis.apply(p)).thenReturn(RechargeClockRepository.Result.APPLIED,RechargeClockRepository.Result.REUSED);
        doThrow(new RechargeExtensionStore.RetryLater()).doNothing().when(store).applied(lease,p,false);worker.process(lease);worker.process(lease);
        verify(redis,times(2)).apply(p);verify(store,times(2)).applied(lease,p,false);verify(store).retry(lease,false);}
    @Test void pollStopsWhenThereIsNoWork(){worker.poll();verify(store).claim();verifyNoInteractions(redis);}
    @Test void pollBoundsItsBatch(){when(store.claim()).thenReturn(lease);worker.poll();verify(store,times(20)).claim();verify(store,times(20)).prepare(lease);}
    @Test void enablingRequiresAllThreeExecutionAndOwnershipPermissions(){
        for(boolean writes:new boolean[]{false,true})for(boolean calls:new boolean[]{false,true})for(String owner:new String[]{"","node","java"}){
            var g=new RechargeSafetyGuard(true,writes,calls,owner);
            if(writes&&calls&&owner.equals("java"))assertDoesNotThrow(g::verify);else assertThrows(IllegalStateException.class,g::verify);
        }
        assertDoesNotThrow(()->new RechargeSafetyGuard(false,false,false,"").verify());
    }
}
