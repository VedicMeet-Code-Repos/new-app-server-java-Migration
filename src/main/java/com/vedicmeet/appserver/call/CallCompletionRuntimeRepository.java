package com.vedicmeet.appserver.call;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import java.util.List;

/** No room-only DEL/HSET and no blind lease deletion after a committed completion. */
@Repository
public class CallCompletionRuntimeRepository {
    private static final DefaultRedisScript<Long> CLEAN=new DefaultRedisScript<>("""
            if redis.call('EXISTS',KEYS[1])==0 then redis.call('SET',KEYS[3],'1');return 1 end
            if redis.call('HGET',KEYS[1],'owner')~='java' or redis.call('HGET',KEYS[1],'attemptId')~=ARGV[1]
              or redis.call('HGET',KEYS[1],'userId')~=ARGV[2] or redis.call('HGET',KEYS[1],'consultantId')~=ARGV[3] then return 0 end
            if redis.call('HGET',KEYS[1],'terminalState')=='RESERVED' or redis.call('HGET',KEYS[1],'rejoinState')=='ARMING' then return 0 end
            if (redis.call('HGET',KEYS[1],'rejoinId') or '')~=ARGV[4] then return 0 end
            redis.call('SET',KEYS[3],'1');redis.call('DEL',KEYS[1]);if redis.call('GET',KEYS[2])==KEYS[1] then redis.call('DEL',KEYS[2]) end;return 1
            """,Long.class);
    private final StringRedisTemplate redis;
    public CallCompletionRuntimeRepository(StringRedisTemplate redis){this.redis=redis;}
    public void clean(CallCompletionEvidence proof){if(!Long.valueOf(1).equals(redis.execute(CLEAN,List.of(proof.roomId(),"lock:consultant-call:"+proof.consultantId(),CallAcceptanceEvidence.retirementKey(proof.roomId(),proof.attemptId())),proof.attemptId(),proof.userId(),proof.consultantId(),proof.rejoinId()==null?"":proof.rejoinId())))
        throw new IllegalStateException("COMPLETION_RUNTIME_AUTHORITY_CHANGED");}
}
