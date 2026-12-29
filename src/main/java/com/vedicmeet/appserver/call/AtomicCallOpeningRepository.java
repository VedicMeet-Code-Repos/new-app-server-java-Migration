package com.vedicmeet.appserver.call;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Admission never resets phases/expiry. Separate cleanup requires an exact committed missed predecessor. */
@Repository
public class AtomicCallOpeningRepository {
    public enum Kind { CREATED,REUSED,ACCEPTED,BUSY,CONFLICT,RETIRED,EXPIRED,INVALID }
    public record Admission(Kind kind,Map<String,String> call) {}
    private static final DefaultRedisScript<List> ADMIT=new DefaultRedisScript<>("""
            local kind=redis.call('TYPE',KEYS[1]).ok
            if kind~='none' and kind~='hash' then return {'CONFLICT'} end
            local function reply(value)
              local r={value};if kind=='hash' then for _,v in ipairs(redis.call('HGETALL',KEYS[1])) do table.insert(r,v) end end;return r
            end
            if redis.call('EXISTS',KEYS[3])==1 then return reply('RETIRED') end
            local started=tonumber(ARGV[7]);local now=tonumber(ARGV[8]);local remaining=started+14400000-now
            if started>now+1000 then return reply('INVALID') end
            if remaining<=0 then return reply('EXPIRED') end
            local lockType=redis.call('TYPE',KEYS[2]).ok
            local proofType=redis.call('TYPE',KEYS[4]).ok
            if (lockType~='none' and lockType~='string') or (proofType~='none' and proofType~='string') then return reply('CONFLICT') end
            local lease=redis.call('GET',KEYS[2]);local proof=redis.call('GET',KEYS[4])
            if lease and lease~=KEYS[1] then return reply('BUSY') end
            if kind=='hash' then
              if redis.call('HGET',KEYS[1],'owner')~='java' or redis.call('HGET',KEYS[1],'attemptId')~=ARGV[4]
                or redis.call('HGET',KEYS[1],'userId')~=ARGV[2] or redis.call('HGET',KEYS[1],'consultantId')~=ARGV[3] then return reply('CONFLICT') end
              local phase=redis.call('HGET',KEYS[1],'status')
              if redis.call('HGET',KEYS[1],'terminalState') or redis.call('HGET',KEYS[1],'rejoinId') or redis.call('HGET',KEYS[1],'rejoinState') then return reply('RETIRED') end
              if phase=='accepted' then return reply('ACCEPTED') end
              if phase~='initiated' and phase~='partially_accepted' then return reply('RETIRED') end
              if redis.call('HGET',KEYS[1],'openingId')~=ARGV[1] or redis.call('HGET',KEYS[1],'openingAdmissionId')~=ARGV[5]
                or redis.call('HGET',KEYS[1],'openingDigest')~=ARGV[6] or redis.call('HGET',KEYS[1],'timestamp')~=ARGV[7]
                or redis.call('PTTL',KEYS[1])<=0 then return reply('CONFLICT') end
              local caller=redis.call('HGET',KEYS[1],'callBy')
              if caller and caller~=ARGV[10] then return reply('CONFLICT') end
            elseif lease and proof~=ARGV[9] then return reply('CONFLICT') end
            if proof and proof~=ARGV[9] then return reply('CONFLICT') end
            if lease and redis.call('PTTL',KEYS[2])<=0 then return reply('CONFLICT') end
            local created=kind=='none'
            if created then
              redis.call('HSET',KEYS[1],'userId',ARGV[2],'consultantId',ARGV[3],'roomId',KEYS[1],'status','initiated',
                'owner','java','attemptId',ARGV[4],'timestamp',ARGV[7],'openingId',ARGV[1],'openingAdmissionId',ARGV[5],'openingDigest',ARGV[6],'callBy',ARGV[10])
              redis.call('PEXPIRE',KEYS[1],remaining);kind='hash'
            else
              redis.call('HSETNX',KEYS[1],'callBy',ARGV[10])
            end
            if not lease then redis.call('SET',KEYS[2],KEYS[1],'PX',remaining) end
            redis.call('SET',KEYS[4],ARGV[9],'PX',remaining)
            if created then return reply('CREATED') else return reply('REUSED') end
            """,List.class);
    private final StringRedisTemplate redis;
    private static final DefaultRedisScript<Long> CLEAR_PREDECESSOR=new DefaultRedisScript<>("""
            local kind=redis.call('TYPE',KEYS[1]).ok
            if kind=='none' then return 1 end
            if kind~='hash' then return 0 end
            if redis.call('HGET',KEYS[1],'owner')=='java' and redis.call('HGET',KEYS[1],'attemptId')==ARGV[1]
              and redis.call('HGET',KEYS[1],'openingId')==ARGV[2] then return 1 end
            local lt=redis.call('TYPE',KEYS[2]).ok;if lt~='none' and lt~='string' then return 0 end
            if redis.call('EXISTS',KEYS[3])==0 or redis.call('HGET',KEYS[1],'owner')~='java'
              or redis.call('HGET',KEYS[1],'attemptId')~=ARGV[3] or redis.call('HGET',KEYS[1],'terminalIntentId')~=ARGV[4]
              or redis.call('HGET',KEYS[1],'userId')~=ARGV[5] or redis.call('HGET',KEYS[1],'consultantId')~=ARGV[6]
              or redis.call('HGET',KEYS[1],'status')~='missed' or redis.call('HGET',KEYS[1],'terminalState')~='COMMITTED' then return 0 end
            redis.call('DEL',KEYS[1]);if redis.call('GET',KEYS[2])==KEYS[1] then redis.call('DEL',KEYS[2]) end;return 1
            """,Long.class);
    public AtomicCallOpeningRepository(StringRedisTemplate redis){this.redis=redis;}
    public boolean clearPredecessor(CallOpeningAdmissionEvidence proof,org.bson.Document predecessor){
        String attempt=predecessor.getString("attemptId"),terminal=predecessor.getString("terminalId");
        if(attempt==null||!attempt.matches("[A-Za-z0-9:_-]{1,128}")||attempt.equals(proof.attemptId())
                ||terminal==null||!terminal.matches("[A-Za-z0-9:_-]{1,200}"))throw CallOpeningEvidence.review("CALL_OPEN_PREDECESSOR_INVALID");
        return Long.valueOf(1).equals(redis.execute(CLEAR_PREDECESSOR,List.of(proof.roomId(),"lock:consultant-call:"+proof.consultantId(),
                CallAcceptanceEvidence.retirementKey(proof.roomId(),attempt)),proof.attemptId(),proof.operationId(),attempt,terminal,proof.userId(),proof.consultantId()));
    }
    public Admission admit(CallOpeningAdmissionEvidence proof){return admit(proof,System.currentTimeMillis());}
    Admission admit(CallOpeningAdmissionEvidence proof,long now) {
        List<?> result=redis.execute(ADMIT,List.of(proof.roomId(),"lock:consultant-call:"+proof.consultantId(),
                CallAcceptanceEvidence.retirementKey(proof.roomId(),proof.attemptId()),runtimeProofKey(proof)),
                proof.operationId(),proof.userId(),proof.consultantId(),proof.attemptId(),proof.admissionId(),proof.planDigest(),
                String.valueOf(proof.startedAt().getTime()),String.valueOf(now),proof.token(),proof.callBy());
        if(result==null||result.isEmpty())throw new IllegalStateException("CALL_OPEN_REDIS_ADMISSION_UNKNOWN");
        Kind kind;try{kind=Kind.valueOf(String.valueOf(result.get(0)));}catch(IllegalArgumentException e){throw new IllegalStateException("CALL_OPEN_REDIS_REPLY_INVALID");}
        Map<String,String> values=new LinkedHashMap<>();for(int i=1;i+1<result.size();i+=2)values.put(String.valueOf(result.get(i)),String.valueOf(result.get(i+1)));
        return new Admission(kind,values);
    }
    public static String runtimeProofKey(CallOpeningAdmissionEvidence proof){return "java:call-opening:"+proof.roomId()+":"+proof.attemptId();}
}
