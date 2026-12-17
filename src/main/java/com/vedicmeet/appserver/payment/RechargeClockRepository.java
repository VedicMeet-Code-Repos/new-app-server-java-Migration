package com.vedicmeet.appserver.payment;

import com.vedicmeet.appserver.call.CallAcceptanceEvidence;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Absolute, monotonic clock sync. No plain TTL-read -> EXPIRE write or additive replay. */
@Repository
public class RechargeClockRepository {
    public enum Result { APPLIED,REUSED,EXPIRED,AHEAD,SUPERSEDED,CONFLICT }
    static final DefaultRedisScript<String> APPLY=new DefaultRedisScript<>("""
            if redis.call('EXISTS',KEYS[4])==1 then return 'SUPERSEDED' end
            -- Missing runtime could be a restart/eviction, not proof the call ended. Retain review.
            if redis.call('TYPE',KEYS[3]).ok~='hash' then return 'CONFLICT' end
            if redis.call('HGET',KEYS[3],'owner')~='java' or redis.call('HGET',KEYS[3],'status')~='accepted'
              or redis.call('HGET',KEYS[3],'attemptId')~=ARGV[1] or redis.call('HGET',KEYS[3],'userId')~=ARGV[2]
              or redis.call('HGET',KEYS[3],'consultantId')~=ARGV[3] or redis.call('HGET',KEYS[3],'terminalState') then return 'SUPERSEDED' end
            if (redis.call('HGET',KEYS[3],'rejoinId') or '')~=ARGV[4] then return 'SUPERSEDED' end
            if ARGV[4]~='' and redis.call('HGET',KEYS[3],'rejoinState')~='ACCEPTED' then return 'SUPERSEDED' end
            if redis.call('TYPE',KEYS[2]).ok~='hash' then return 'CONFLICT' end
            local prior=tonumber(redis.call('HGET',KEYS[2],'revision'));local revision=tonumber(ARGV[5])
            if not prior or prior<revision then return 'CONFLICT' end
            if prior>revision then return 'SUPERSEDED' end
            local action=redis.call('HGET',KEYS[2],'action')
            if action=='STOP' then return 'SUPERSEDED' end
            if action~='ARM' and action~='EXTEND' and action~='REJOIN' and action~='RECHARGE' then return 'CONFLICT' end
            local sequence=tonumber(ARGV[7]);local base=tonumber(ARGV[8]);local due=tonumber(ARGV[12])
            if not sequence or not base or not due or sequence<=base or tonumber(ARGV[10])+tonumber(ARGV[11])~=due then return 'CONFLICT' end
            local reused=false
            if action=='RECHARGE' then
              if redis.call('HGET',KEYS[2],'rechargeGeneration')~=ARGV[6] then return 'CONFLICT' end
              local seen=tonumber(redis.call('HGET',KEYS[2],'rechargeSequence'))
              if not seen then return 'CONFLICT' end
              if seen>sequence then return 'AHEAD' end
              if seen==sequence then
                if redis.call('HGET',KEYS[2],'rechargeGroup')~=ARGV[9] or tonumber(redis.call('HGET',KEYS[2],'rechargeDeadline'))~=due then return 'CONFLICT' end
                reused=true
              elseif redis.call('HGET',KEYS[2],'rechargeGroup')~=ARGV[9]
                and (seen~=base or tonumber(redis.call('HGET',KEYS[2],'rechargeDeadline'))~=tonumber(ARGV[10])) then return 'CONFLICT' end
            end
            local kind=redis.call('TYPE',KEYS[1]).ok
            if kind~='none' and kind~='string' then return 'CONFLICT' end
            local t=redis.call('TIME');local now=tonumber(t[1])*1000+math.floor(tonumber(t[2])/1000)
            local ttl=redis.call('PTTL',KEYS[1])
            if kind=='string' and (redis.call('GET',KEYS[1])~='pending' or ttl<0) then return 'CONFLICT' end
            -- Never shorten a clock changed by an unknown writer. Redis TIME/PTTL have millisecond precision.
            if ttl>0 and now+ttl>due+2 then return 'CONFLICT' end
            if due>now then
              redis.call('SET',KEYS[1],'pending','PXAT',ARGV[12])
            elseif ttl>0 then return 'CONFLICT' end
            redis.call('HSET',KEYS[2],'action','RECHARGE','rechargeGeneration',ARGV[6],
              'rechargeSequence',ARGV[7],'rechargeGroup',ARGV[9],'rechargeDeadline',ARGV[12])
            if due<=now then return 'EXPIRED' end
            if reused then return 'REUSED' end
            return 'APPLIED'
            """,String.class);
    private final StringRedisTemplate redis;
    public RechargeClockRepository(StringRedisTemplate redis){this.redis=redis;}
    public Result apply(RechargeClockPlan plan) {
        String key=plan.roomId()+":duration";
        String response=redis.execute(APPLY,List.of(key,"java:timer-revision:"+key,plan.roomId(),CallAcceptanceEvidence.retirementKey(plan.roomId(),plan.attemptId())),
                plan.attemptId(),plan.userId(),plan.consultantId(),plan.rejoinId()==null?"":plan.rejoinId(),String.valueOf(plan.revision()),plan.generation(),
                String.valueOf(plan.sequence()),String.valueOf(plan.baseSequence()),plan.groupId(),String.valueOf(plan.anchorMillis()),String.valueOf(plan.totalMillis()),String.valueOf(plan.dueMillis()));
        try{return Result.valueOf(response);}catch(RuntimeException unknown){throw RechargeClockPlan.review("REDIS_OUTCOME_UNKNOWN");}
    }
}
