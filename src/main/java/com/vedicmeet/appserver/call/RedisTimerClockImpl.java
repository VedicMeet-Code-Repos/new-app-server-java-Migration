package com.vedicmeet.appserver.call;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.List;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Production {@link RedisTimerClock} over {@link StringRedisTemplate} (same client the read-side
 * {@code discovery/TimerReadService} uses). SHADOW-ONLY (only reached via {@link TimerWriteService}).
 */
@Repository
public class RedisTimerClockImpl implements RedisTimerClock {

    private static final DefaultRedisScript<Long> WRITE = new DefaultRedisScript<>("""
            local version=tonumber(redis.call('HGET',KEYS[2],'revision') or '0')
            local requested=tonumber(ARGV[1]); if requested < version then return 0 end
            local action=redis.call('HGET',KEYS[2],'action')
            if ARGV[2]=='ARM' then
              if requested==version then if action=='ARM' then return redis.call('EXISTS',KEYS[1]) end; return 0 end
              redis.call('SETEX',KEYS[1],ARGV[3],'pending')
              redis.call('HSET',KEYS[2],'revision',ARGV[1],'action','ARM'); return 1
            elseif ARGV[2]=='STOP' then
              redis.call('DEL',KEYS[1]); redis.call('HSET',KEYS[2],'revision',ARGV[1],'action','STOP'); return 1
            elseif ARGV[2]=='EXTEND' then
              if requested==version then
                if action=='EXTEND' then return math.max(0,redis.call('TTL',KEYS[1])) end; return 0
              end
              local ttl=redis.call('TTL',KEYS[1])
              if ttl<=0 then redis.call('HSET',KEYS[2],'revision',ARGV[1],'action','STOP'); return 0 end
              ttl=ttl+tonumber(ARGV[3]); redis.call('EXPIRE',KEYS[1],ttl)
              redis.call('HSET',KEYS[2],'revision',ARGV[1],'action','EXTEND'); return ttl
            end; return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    public RedisTimerClockImpl(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void setPending(String key, long seconds) {
        redis.opsForValue().set(key, "pending", Duration.ofSeconds(seconds));
    }

    @Override
    public long getTtl(String key) {
        Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
        return ttl == null ? -2 : ttl;
    }

    @Override
    public boolean exists(String key) {
        return Boolean.TRUE.equals(redis.hasKey(key));
    }

    @Override
    public void expire(String key, long seconds) {
        redis.expire(key, Duration.ofSeconds(seconds));
    }

    @Override
    public void delete(String key) {
        redis.delete(key);
    }

    @Override public boolean setPendingFenced(String key, long seconds, long revision) {
        if (seconds<=0) throw new IllegalArgumentException("Timer seconds must be positive");
        return execute(key,revision,"ARM",seconds)>0;
    }
    @Override public boolean deleteFenced(String key,long revision) {return execute(key,revision,"STOP",0)>0;}
    @Override public long extendFenced(String key,long seconds,long revision) {
        if(seconds<=0)return 0;return execute(key,revision,"EXTEND",seconds);
    }
    private long execute(String key,long revision,String action,long seconds) {
        if(key==null || key.isBlank() || revision<1 || revision>9_007_199_254_740_991L)throw new IllegalArgumentException("Invalid timer revision");
        // This fence is deliberately persistent: expiring it would let a paused old writer win.
        // Retention cleanup requires proof that the room and all its old workers are drained.
        Long result=redis.execute(WRITE,List.of(key,"java:timer-revision:"+key),String.valueOf(revision),action,String.valueOf(seconds));
        return result==null?0:result;
    }
}
