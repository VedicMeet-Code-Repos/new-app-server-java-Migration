package com.vedicmeet.appserver.payment;
import com.vedicmeet.appserver.call.CallAcceptanceEvidence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Command shape only. The datastore profile separately executes the actual Lua. */
class RechargeClockRepositoryTest {
    @ParameterizedTest @EnumSource(RechargeClockRepository.Result.class)
    void recognizedLuaResultIsNotGuessed(RechargeClockRepository.Result result){StringRedisTemplate redis=mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class),anyList(),any(Object[].class))).thenReturn(result.name());
        assertEquals(result,new RechargeClockRepository(redis).apply(RechargeClockPlanTest.plan()));}
    @Test void exactAttemptPartyRevisionAndAbsoluteDeadlineReachOneAtomicScript(){StringRedisTemplate redis=mock(StringRedisTemplate.class);var p=RechargeClockPlanTest.plan();
        when(redis.execute(any(RedisScript.class),anyList(),any(Object[].class))).thenReturn("APPLIED");new RechargeClockRepository(redis).apply(p);
        verify(redis).execute(eq(RechargeClockRepository.APPLY),eq(List.of("R:duration","java:timer-revision:R:duration","R",CallAcceptanceEvidence.retirementKey("R","A"))),
                eq("A"),eq("U"),eq("C"),eq(""),eq("1"),eq("G"),eq("1"),eq("0"),eq("GROUP"),eq("100000"),eq("20000"),eq("120000"));verifyNoMoreInteractions(redis);}
    @Test void unknownResultFailsClosed(){StringRedisTemplate redis=mock(StringRedisTemplate.class);assertThrows(IllegalStateException.class,()->new RechargeClockRepository(redis).apply(RechargeClockPlanTest.plan()));}
}
