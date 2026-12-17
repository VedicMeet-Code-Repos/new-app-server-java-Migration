package com.vedicmeet.appserver.offer;

import com.vedicmeet.appserver.cron.RedisLock;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Faithful-port tests for OfferLockService (Node offer-lock.service.js). Verifies the "offer:lock:"
 * key prefix, the SET NX EX -> token / null contract, the default 10s TTL, and token-compare release.
 */
class OfferLockServiceTest {

    @Test
    void acquireLockReturnsSetTokenAndPrefixesKeyWhenAcquired() {
        RedisLock redis = mock(RedisLock.class);
        when(redis.setNxEx(anyString(), anyString(), eq(30L))).thenReturn(true);
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);

        String result = new OfferLockService(redis).acquireLock("user:123", 30);

        verify(redis).setNxEx(key.capture(), token.capture(), eq(30L));
        assertEquals("offer:lock:user:123", key.getValue());
        assertNotNull(result);
        assertEquals(token.getValue(), result); // returns the exact token it set
    }

    @Test
    void acquireLockReturnsNullWhenNotAcquired() {
        RedisLock redis = mock(RedisLock.class);
        when(redis.setNxEx(anyString(), anyString(), anyLong())).thenReturn(false);

        assertNull(new OfferLockService(redis).acquireLock("k"));
    }

    @Test
    void acquireLockDefaultsToTenSecondTtl() {
        RedisLock redis = mock(RedisLock.class);
        when(redis.setNxEx(anyString(), anyString(), anyLong())).thenReturn(true);

        new OfferLockService(redis).acquireLock("k");

        verify(redis).setNxEx(eq("offer:lock:k"), anyString(), eq(10L));
    }

    @Test
    void releaseLockDelegatesToDelIfMatchesWithPrefixedKey() {
        RedisLock redis = mock(RedisLock.class);
        when(redis.delIfMatches("offer:lock:k", "tok")).thenReturn(true);

        assertTrue(new OfferLockService(redis).releaseLock("k", "tok"));
        verify(redis).delIfMatches("offer:lock:k", "tok");
    }
}
