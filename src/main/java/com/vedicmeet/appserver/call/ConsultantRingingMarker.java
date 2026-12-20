package com.vedicmeet.appserver.call;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Node call.js:1111 / :1935 (599ff96). While a consultant's phone is being rung for a call, Redis holds
 * {@code consultant_ringing_call:<consultantId> = roomId} (EX 45) and drops {@code query_dist_ringing:<id>}
 * so quick-query distribution does not ring the same consultant at the same moment. Accept deletes it.
 * Best effort and fire-and-forget like Node: a Redis failure never blocks a call.
 */
@Component
public class ConsultantRingingMarker {
    public static final Duration TTL = Duration.ofSeconds(45);
    private static final Logger log = LoggerFactory.getLogger(ConsultantRingingMarker.class);
    private final StringRedisTemplate redis;

    public ConsultantRingingMarker(StringRedisTemplate redis) { this.redis = redis; }

    public static String ringingKey(String consultantId) { return "consultant_ringing_call:" + consultantId; }
    public static String queryRingingKey(String consultantId) { return "query_dist_ringing:" + consultantId; }

    public void mark(String consultantId, String roomId) {
        if (consultantId == null || consultantId.isBlank() || roomId == null) return;
        try {
            redis.opsForValue().set(ringingKey(consultantId), roomId, TTL);
            redis.delete(queryRingingKey(consultantId));
        } catch (RuntimeException unavailable) {
            log.warn("consultant ringing marker not set");
        }
    }

    public void clear(String consultantId) {
        if (consultantId == null || consultantId.isBlank()) return;
        try {
            redis.delete(ringingKey(consultantId));
        } catch (RuntimeException unavailable) {
            log.warn("consultant ringing marker not cleared");
        }
    }
}
