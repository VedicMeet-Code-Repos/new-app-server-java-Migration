package com.vedicmeet.appserver.call;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import java.util.List;

/** Atomic, absolute-deadline missed-clock arm. Never replaces an unknown clock or a newer phase. */
@Repository
public class CallOpeningClockRepository {
    public enum Result { ARMED,REUSED,EXPIRED,SUPERSEDED,NEEDS_REVISION,CONFLICT }
    private static final DefaultRedisScript<String> ARM=new DefaultRedisScript<>("""
            if redis.call('TYPE',KEYS[3]).ok~='hash' or redis.call('EXISTS',KEYS[4])==1 then return 'SUPERSEDED' end
            if redis.call('HGET',KEYS[3],'owner')~='java' or redis.call('HGET',KEYS[3],'attemptId')~=ARGV[1]
              or redis.call('HGET',KEYS[3],'userId')~=ARGV[2] or redis.call('HGET',KEYS[3],'consultantId')~=ARGV[3]
              or redis.call('HGET',KEYS[3],'openingId')~=ARGV[4] or redis.call('HGET',KEYS[3],'openingAdmissionId')~=ARGV[5]
              or redis.call('HGET',KEYS[3],'openingDigest')~=ARGV[6] then return 'SUPERSEDED' end
            local phase=redis.call('HGET',KEYS[3],'status')
            if (phase~='initiated' and phase~='partially_accepted') or redis.call('HGET',KEYS[3],'terminalState')
              or redis.call('HGET',KEYS[3],'rejoinId') then return 'SUPERSEDED' end
            local kt=redis.call('TYPE',KEYS[1]).ok;local mt=redis.call('TYPE',KEYS[2]).ok
            if (kt~='none' and kt~='string') or (mt~='none' and mt~='hash') then return 'CONFLICT' end
            local prior=tonumber(redis.call('HGET',KEYS[2],'revision') or '0');local requested=tonumber(ARGV[7])
            if not prior or prior>requested then return 'SUPERSEDED' end
            local exists=redis.call('EXISTS',KEYS[1])==1
            if exists and (redis.call('GET',KEYS[1])~='pending' or redis.call('PTTL',KEYS[1])<0) then return 'CONFLICT' end
            local remaining=tonumber(ARGV[8])-tonumber(ARGV[9])
            if prior==requested then
              if redis.call('HGET',KEYS[2],'action')~='ARM' then return 'SUPERSEDED' end
              if exists then return 'REUSED' end
              if remaining<=0 then return 'EXPIRED' else return 'NEEDS_REVISION' end
            end
            if exists and prior==0 then return 'CONFLICT' end
            if remaining<=0 then return 'EXPIRED' end
            redis.call('SET',KEYS[1],'pending','PX',remaining)
            redis.call('HSET',KEYS[2],'revision',ARGV[7],'action','ARM')
            return 'ARMED'
            """,String.class);
    private final StringRedisTemplate redis;
    public CallOpeningClockRepository(StringRedisTemplate redis){this.redis=redis;}
    public Result arm(CallOpeningAdmissionEvidence proof,CallOpeningRingStore.Clock clock){
        if(clock.inherited())return Result.SUPERSEDED;
        long revision=CallOpeningRingStore.revision(clock.timer());if(revision>9_007_199_254_740_991L)throw CallOpeningEvidence.review("CALL_OPEN_CLOCK_REVISION_OVERFLOW");
        String key="timer:"+proof.roomId();
        String result=redis.execute(ARM,List.of(key,"java:timer-revision:"+key,proof.roomId(),CallAcceptanceEvidence.retirementKey(proof.roomId(),proof.attemptId())),
                proof.attemptId(),proof.userId(),proof.consultantId(),proof.operationId(),proof.admissionId(),proof.planDigest(),
                String.valueOf(revision),String.valueOf(clock.dueAt().getTime()),String.valueOf(System.currentTimeMillis()));
        try{return Result.valueOf(result);}catch(RuntimeException unknown){throw new IllegalStateException("CALL_OPEN_CLOCK_ARM_UNKNOWN");}
    }
}
