package com.vedicmeet.appserver.call;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

/** Node call.js:1111 / :1935. */
class ConsultantRingingMarkerTest {
    @SuppressWarnings("unchecked")
    @Test void markSetsRoomWithFortyFiveSecondTtlAndDropsQueryRinging() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        new ConsultantRingingMarker(redis).mark("C1", "R1");
        verify(ops).set("consultant_ringing_call:C1", "R1", Duration.ofSeconds(45));
        verify(redis).delete("query_dist_ringing:C1");
    }

    @Test void clearDeletesOnlyTheRingingKey() {
        var redis = mock(StringRedisTemplate.class);
        new ConsultantRingingMarker(redis).clear("C1");
        verify(redis).delete("consultant_ringing_call:C1");
        verifyNoMoreInteractions(redis);
    }

    @Test void redisFailuresAreSwallowedLikeNodeFireAndForget() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new IllegalStateException("redis down"));
        doThrow(new IllegalStateException("redis down")).when(redis).delete(anyString());
        var marker = new ConsultantRingingMarker(redis);
        assertDoesNotThrow(() -> marker.mark("C1", "R1"));
        assertDoesNotThrow(() -> marker.clear("C1"));
    }

    @Test void blankIdsAreIgnored() {
        var redis = mock(StringRedisTemplate.class);
        var marker = new ConsultantRingingMarker(redis);
        marker.mark(" ", "R");marker.mark(null, "R");marker.clear(null);
        verifyNoInteractions(redis);
    }
}
