package com.vedicmeet.appserver.call;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Coordinates with the accept Lua script, without introducing a new mobile-visible status. */
@Repository
public class AtomicCallTerminalRepository {
    public record Reservation(String result,Map<String,String> call) {}
    private static final DefaultRedisScript<List> RESERVE=new DefaultRedisScript<>("""
            local function reply(kind)
              local r={kind}; local fields=redis.call('HGETALL',KEYS[1]);for _,v in ipairs(fields) do table.insert(r,v) end;return r
            end
            if redis.call('HGET',KEYS[1],'owner')~='java' then return reply('INVALID') end
            if (redis.call('HGET',KEYS[1],'attemptId') or '')~=ARGV[2]
              or redis.call('HGET',KEYS[1],'userId')~=ARGV[3] or redis.call('HGET',KEYS[1],'consultantId')~=ARGV[4] then return reply('INVALID') end
            if ARGV[8]~='' and redis.call('HGET',KEYS[1],'exotelCallSid')~=ARGV[8] then return reply('INVALID') end
            if redis.call('HGET',KEYS[1],'rejoinState')=='ARMING' then return reply('BUSY') end
            local prior=redis.call('HGET',KEYS[1],'terminalIntentId')
            local state=redis.call('HGET',KEYS[1],'terminalState')
            if state=='RESERVED' then if prior==ARGV[1] then return reply('RESERVED') else return reply('BUSY') end end
            if prior==ARGV[1] and state=='COMMITTED' then return reply('COMMITTED') end
            local status=redis.call('HGET',KEYS[1],'status')
            if ARGV[5]=='MISS' or ARGV[6]=='1' then
              if status~='initiated' and status~='partially_accepted' then return reply('INVALID') end
            elseif ARGV[5]=='SESSION_CANCEL' or ARGV[5]=='SESSION_END' then
              if status~='accepted' and status~='partially_accepted' then return reply('INVALID') end
            elseif status~='initiated' and status~='partially_accepted' and status~='accepted' then return reply('INVALID') end
            if ARGV[7]=='1' and redis.call('EXISTS',KEYS[2])==1 then return reply('CLOCK_ACTIVE') end
            redis.call('HSET',KEYS[1],'terminalIntentId',ARGV[1],'terminalState','RESERVED','terminalPreviousStatus',status)
            return reply('RESERVED')
            """,List.class);
    private static final DefaultRedisScript<Long> FINALIZE=new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'owner')~='java' or (redis.call('HGET',KEYS[1],'attemptId') or '')~=ARGV[2]
              or redis.call('HGET',KEYS[1],'terminalIntentId')~=ARGV[1] then return 0 end
            local state=redis.call('HGET',KEYS[1],'terminalState')
            if state~='RESERVED' and state~='COMMITTED' then return 0 end
            local status=redis.call('HGET',KEYS[1],'status')
            if state=='COMMITTED' then if status==ARGV[3] then redis.call('SET',KEYS[3],'1');return 1 else return 0 end end
            if status~=redis.call('HGET',KEYS[1],'terminalPreviousStatus') then return 0 end
            redis.call('HSET',KEYS[1],'status',ARGV[3],'terminalState','COMMITTED')
            redis.call('SET',KEYS[3],'1')
            if redis.call('GET',KEYS[2])==KEYS[1] then redis.call('DEL',KEYS[2]) end;return 1
            """,Long.class);
    private static final DefaultRedisScript<Long> RELEASE=new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'owner')~='java' or (redis.call('HGET',KEYS[1],'attemptId') or '')~=ARGV[2]
              or redis.call('HGET',KEYS[1],'terminalIntentId')~=ARGV[1] or redis.call('HGET',KEYS[1],'terminalState')~='RESERVED' then return 0 end
            redis.call('HSET',KEYS[1],'status',ARGV[3]);redis.call('HDEL',KEYS[1],'terminalIntentId','terminalState','terminalPreviousStatus');return 1
            """,Long.class);
    private static final DefaultRedisScript<Long> DELETE_SETTLED_SESSION=new DefaultRedisScript<>("""
            if redis.call('EXISTS',KEYS[1])==0 then redis.call('SET',KEYS[2],'1');return 1 end
            if redis.call('HGET',KEYS[1],'owner')~='java' or redis.call('HGET',KEYS[1],'attemptId')~=ARGV[2]
              or redis.call('HGET',KEYS[1],'terminalIntentId')~=ARGV[1] or redis.call('HGET',KEYS[1],'terminalState')~='COMMITTED'
              or redis.call('HGET',KEYS[1],'status')~='completed' then return 0 end
            redis.call('SET',KEYS[2],'1');redis.call('DEL',KEYS[1]);return 1
            """,Long.class);
    private final StringRedisTemplate redis;
    public AtomicCallTerminalRepository(StringRedisTemplate redis){this.redis=redis;}
    public Reservation reserve(String intent,String room,String attempt,String user,String consultant,CallTerminalPolicy.Kind kind,
                               boolean beforeAcceptOnly,boolean timerOrigin){
        return reserve(intent,room,attempt,user,consultant,kind,beforeAcceptOnly,timerOrigin,null);
    }
    public Reservation reserve(String intent,String room,String attempt,String user,String consultant,CallTerminalPolicy.Kind kind,
                               boolean beforeAcceptOnly,boolean timerOrigin,String sid){
        List<?> values=redis.execute(RESERVE,List.of(room,"timer:"+room),intent,attempt==null?"":attempt,user,consultant,kind.name(),
                beforeAcceptOnly?"1":"0",timerOrigin?"1":"0",sid==null?"":sid);
        if(values==null || values.isEmpty())throw new IllegalStateException("TERMINAL_RESERVATION_UNKNOWN");
        Map<String,String> call=new LinkedHashMap<>();for(int i=1;i+1<values.size();i+=2)call.put(String.valueOf(values.get(i)),String.valueOf(values.get(i+1)));
        if("RESERVED".equals(String.valueOf(values.get(0))))call.put("status",call.get("terminalPreviousStatus"));
        return new Reservation(String.valueOf(values.get(0)),call);
    }
    public boolean finish(String intent,String room,String attempt,String consultant,String status){
        if(!List.of("missed","cancelled","completed").contains(String.valueOf(status)))throw new IllegalArgumentException("INVALID_TERMINAL_STATUS");
        return Long.valueOf(1).equals(redis.execute(FINALIZE,List.of(room,"lock:consultant-call:"+consultant,CallAcceptanceEvidence.retirementKey(room,attempt)),intent,attempt==null?"":attempt,status));
    }
    /** Completion deletes its hash in Node; retries must never delete a healed/replacement hash. */
    public boolean deleteSettledSession(String intent,String room,String attempt){
        return Long.valueOf(1).equals(redis.execute(DELETE_SETTLED_SESSION,List.of(room,CallAcceptanceEvidence.retirementKey(room,attempt)),intent,attempt));
    }
    /** Desired status must come from current Mongo reconciliation, not an old caller snapshot. */
    public void release(String intent,String room,String attempt,String status){
        if(!List.of("initiated","partially_accepted","accepted","missed","cancelled","completed").contains(String.valueOf(status)))
            throw new IllegalArgumentException("INVALID_RECONCILED_STATUS");
        redis.execute(RELEASE,List.of(room),intent,attempt==null?"":attempt,status);
    }
}
