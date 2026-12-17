package com.vedicmeet.appserver.offer;

import com.vedicmeet.appserver.cron.RedisLock;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Faithful port of rest-apis/modules/offer/services/offer-lock.service.js.
 *
 * Distributed-lock primitives on top of the shared Redis client. acquireLock uses SET … NX EX and
 * returns a per-acquisition token; releaseLock is the token-compare-and-delete Lua script (reused here
 * via {@link RedisLock#delIfMatches} — the same RELEASE_LOCK_SCRIPT semantics as Node).
 */
@Service
public class OfferLockService {

    private static final String LOCK_PREFIX = "offer:lock";
    private static final long DEFAULT_TTL = 10; // seconds

    private final RedisLock redis;

    public OfferLockService(RedisLock redis) {
        this.redis = redis;
    }

    /** Acquire a distributed lock; returns the token on success or null if not acquired. */
    public String acquireLock(String key, long ttl) {
        String lockKey = LOCK_PREFIX + ":" + key;
        String token = UUID.randomUUID().toString(); // crypto.randomUUID()
        return redis.setNxEx(lockKey, token, ttl) ? token : null;
    }

    public String acquireLock(String key) {
        return acquireLock(key, DEFAULT_TTL);
    }

    /** Release a distributed lock (safe: only if we still hold the token). */
    public boolean releaseLock(String key, String token) {
        String lockKey = LOCK_PREFIX + ":" + key;
        return redis.delIfMatches(lockKey, token);
    }
}
