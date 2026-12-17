package com.vedicmeet.appserver.cron;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class RedisLockRenewalTest {
    @Test @SuppressWarnings("unchecked") void renewalIsOneTokenAndTtlCheckedLuaWithoutSetOrDelete(){
        var redis=mock(StringRedisTemplate.class);when(redis.execute(any(RedisScript.class),eq(List.of("cron:test")),eq("TOKEN"),eq("30"))).thenReturn(1L);
        assertTrue(new RedisLockImpl(redis).renewIfMatches("cron:test","TOKEN",30));var script=org.mockito.ArgumentCaptor.forClass(RedisScript.class);
        verify(redis).execute(script.capture(),eq(List.of("cron:test")),eq("TOKEN"),eq("30"));String lua=script.getValue().getScriptAsString();assertTrue(lua.contains("ARGV[1]"));assertTrue(lua.contains("'pttl'"));assertTrue(lua.contains("> 0"));assertTrue(lua.contains("'expire'"));assertFalse(lua.contains("'set'"));assertFalse(lua.contains("'del'"));verifyNoMoreInteractions(redis);
    }
    @Test @SuppressWarnings("unchecked") void onlyAnExactOneAcknowledgesRenewal(){var redis=mock(StringRedisTemplate.class);var lock=new RedisLockImpl(redis);for(Long value:new Long[]{null,0L,2L}){when(redis.execute(any(RedisScript.class),anyList(),any(),any())).thenReturn(value);assertFalse(lock.renewIfMatches("k","t",30));}}
    @Test void invalidTtlHasNoRedisIo(){var redis=mock(StringRedisTemplate.class);assertFalse(new RedisLockImpl(redis).renewIfMatches("k","t",0));verifyNoInteractions(redis);}
}
