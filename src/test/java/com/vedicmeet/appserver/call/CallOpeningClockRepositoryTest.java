package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.Date;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Script/driver contract only; actual TTL/race execution requires the datastore profile. */
class CallOpeningClockRepositoryTest {
    CallOpeningRingStore.Clock clock(){return new CallOpeningRingStore.Clock(new Document("dueAt",new Date(100000)),new Document("revision",1L),false);}
    @ParameterizedTest @EnumSource(CallOpeningClockRepository.Result.class) @SuppressWarnings("unchecked")
    void redisOutcomesAreNotCollapsedToSuccess(CallOpeningClockRepository.Result result){
        var redis=mock(StringRedisTemplate.class);
        when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString())).thenReturn(result.name());
        assertEquals(result,new CallOpeningClockRepository(redis).arm(AtomicCallOpeningRepositoryTest.proof(),clock()));
    }
    @Test @SuppressWarnings("unchecked") void scriptFencesEveryIdentityAndArmsRemainingAbsoluteTimeNotSixtyNewSeconds(){
        var redis=mock(StringRedisTemplate.class);var proof=AtomicCallOpeningRepositoryTest.proof();
        when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString())).thenReturn("ARMED");
        new CallOpeningClockRepository(redis).arm(proof,clock());
        ArgumentCaptor<DefaultRedisScript> lua=ArgumentCaptor.forClass(DefaultRedisScript.class);
        verify(redis).execute(lua.capture(),eq(List.of("timer:"+proof.roomId(),"java:timer-revision:timer:"+proof.roomId(),proof.roomId(),CallAcceptanceEvidence.retirementKey(proof.roomId(),proof.attemptId()))),
                eq(proof.attemptId()),eq(proof.userId()),eq(proof.consultantId()),eq(proof.operationId()),eq(proof.admissionId()),eq(proof.planDigest()),eq("1"),eq("100000"),anyString());
        String script=lua.getValue().getScriptAsString();assertTrue(script.contains("tonumber(ARGV[8])-tonumber(ARGV[9])"));
        assertTrue(script.contains("'PX',remaining"));assertFalse(script.contains("'DEL'"));
        assertTrue(script.indexOf("'NEEDS_REVISION'")<script.indexOf("redis.call('SET'"));
    }
    @Test void inheritedCarrierClockNeverExecutesRedisArm(){
        var redis=mock(StringRedisTemplate.class);var clock=clock();
        assertEquals(CallOpeningClockRepository.Result.SUPERSEDED,new CallOpeningClockRepository(redis).arm(AtomicCallOpeningRepositoryTest.proof(),new CallOpeningRingStore.Clock(clock.intent(),clock.timer(),true)));
        verifyNoInteractions(redis);
    }
    @Test void missingRedisReplyAndUnsafeLuaRevisionFailClosed(){
        var redis=mock(StringRedisTemplate.class);var repository=new CallOpeningClockRepository(redis);
        assertThrows(IllegalStateException.class,()->repository.arm(AtomicCallOpeningRepositoryTest.proof(),clock()));
        var huge=clock();huge.timer().put("revision",Long.MAX_VALUE);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->repository.arm(AtomicCallOpeningRepositoryTest.proof(),huge));
    }
}
