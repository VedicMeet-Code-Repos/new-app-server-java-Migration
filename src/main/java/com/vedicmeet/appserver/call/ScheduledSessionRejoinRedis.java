package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import java.util.Date;
import java.util.List;

/** One-time rejoin clock mutation. Replays return original deadlines, never another +60s. */
@Repository
public class ScheduledSessionRejoinRedis {
    public record Runtime(String state,Date durationDueAt,Date missedDueAt,String acceptedBy){
        public Runtime{durationDueAt=copy(durationDueAt);missedDueAt=copy(missedDueAt);}
        @Override public Date durationDueAt(){return copy(durationDueAt);}
        @Override public Date missedDueAt(){return copy(missedDueAt);}
        private static Date copy(Date at){return at==null?null:new Date(at.getTime());}
    }
    private static final String GUARD="""
            if redis.call('HGET',KEYS[1],'owner')~='java' or redis.call('HGET',KEYS[1],'attemptId')~=ARGV[2]
              or redis.call('HGET',KEYS[1],'userId')~=ARGV[3] or redis.call('HGET',KEYS[1],'consultantId')~=ARGV[4] then return {'INVALID'} end
            if redis.call('HGET',KEYS[1],'terminalState')=='RESERVED' then return {'BUSY'} end
            """;
    private static final String REPLY="""
            local function reply()
              local state=redis.call('HGET',KEYS[1],'rejoinState');local status=redis.call('HGET',KEYS[1],'status')
              if (state=='ARMING' or state=='READY') and status~='partially_accepted' or state=='ACCEPTED' and status~='accepted' then return {'INVALID'} end
              return {redis.call('HGET',KEYS[1],'rejoinState') or 'INVALID',redis.call('HGET',KEYS[1],'rejoinDurationDue') or '0',redis.call('HGET',KEYS[1],'rejoinMissedDue') or '0',redis.call('HGET',KEYS[1],'rejoinAcceptedBy') or ''}
            end
            """;
    private static final DefaultRedisScript<List> BEGIN=new DefaultRedisScript<>(GUARD+REPLY+"""
            local operation=redis.call('HGET',KEYS[1],'rejoinId')
            if operation then if operation==ARGV[1] then return reply() else return {'INVALID'} end end
            if redis.call('HGET',KEYS[1],'status')~='accepted' then return {'INVALID'} end
            local durationRevision=tonumber(redis.call('HGET',KEYS[4],'revision') or '0')
            local missedRevision=tonumber(redis.call('HGET',KEYS[5],'revision') or '0')
            if durationRevision>=tonumber(ARGV[5]) or missedRevision>=tonumber(ARGV[6]) then return {'SUPERSEDED'} end
            local ttl=redis.call('TTL',KEYS[2]);if ttl==-1 then return {'INVALID'} end
            if ttl<=0 then return {'EXPIRED'} end
            local t=redis.call('TIME');local now=tonumber(t[1])*1000+math.floor(tonumber(t[2])/1000)
            ttl=ttl+60;redis.call('EXPIRE',KEYS[2],ttl);redis.call('SETEX',KEYS[3],60,'pending')
            redis.call('HSET',KEYS[4],'revision',ARGV[5],'action','REJOIN','operation',ARGV[1])
            redis.call('HSET',KEYS[5],'revision',ARGV[6],'action','ARM','operation',ARGV[1])
            redis.call('HSET',KEYS[1],'status','partially_accepted','firstAcceptedBy',ARGV[3],'firstAcceptTime',now,
              'rejoinId',ARGV[1],'rejoinState','ARMING','rejoinDurationDue',now+ttl*1000,'rejoinMissedDue',now+60000,'rejoinMissedRevision',ARGV[6])
            return reply()
            """,List.class);
    private static final DefaultRedisScript<List> PUBLISH=new DefaultRedisScript<>(GUARD+REPLY+"""
            if redis.call('HGET',KEYS[1],'rejoinId')~=ARGV[1] then return {'INVALID'} end
            if redis.call('HGET',KEYS[1],'rejoinState')=='ARMING' and redis.call('HGET',KEYS[1],'status')~='partially_accepted' then return {'INVALID'} end
            if redis.call('HGET',KEYS[1],'rejoinState')=='ARMING' then redis.call('HSET',KEYS[1],'rejoinState','READY') end
            return reply()
            """,List.class);
    private final StringRedisTemplate redis;
    public ScheduledSessionRejoinRedis(StringRedisTemplate redis){this.redis=redis;}
    public Runtime begin(Document row){Document b=ScheduledSessionRejoinStore.binding(row),op=ScheduledSessionRejoinStore.op(row);String room=b.getString("roomId");
        long duration=revision(op.get("duration",Document.class)),missed=revision(op.get("missed",Document.class));
        return result(redis.execute(BEGIN,List.of(room,room+":duration","timer:"+room,"java:timer-revision:"+room+":duration","java:timer-revision:timer:"+room),
                op.getString("id"),b.getString("attemptId"),b.getString("userId"),b.getString("consultantId"),String.valueOf(duration),String.valueOf(missed)));}
    public Runtime publish(Document row){Document b=ScheduledSessionRejoinStore.binding(row);return result(redis.execute(PUBLISH,List.of(b.getString("roomId")),
            ScheduledSessionRejoinStore.op(row).getString("id"),b.getString("attemptId"),b.getString("userId"),b.getString("consultantId")));}
    private static long revision(Document timer){if(timer==null || !(timer.get("revision") instanceof Number n)||n.longValue()<1||n.longValue()>9_007_199_254_740_991L)throw new IllegalStateException("REJOIN_TIMER_REVISION_INVALID");return n.longValue();}
    private static Runtime result(List<?> values){if(values==null||values.isEmpty())throw new IllegalStateException("REJOIN_REDIS_OUTCOME_UNKNOWN");String state=String.valueOf(values.get(0));
        if("EXPIRED".equals(state))return new Runtime(state,null,null,null);
        if(!List.of("ARMING","READY","ACCEPTED").contains(state)||values.size()!=4)throw new IllegalStateException("REJOIN_RUNTIME_"+state);
        try{long duration=Long.parseLong(String.valueOf(values.get(1))),missed=Long.parseLong(String.valueOf(values.get(2)));if(duration<1||missed<1)throw new NumberFormatException();return new Runtime(state,new Date(duration),new Date(missed),String.valueOf(values.get(3)));}
        catch(NumberFormatException bad){throw new IllegalStateException("REJOIN_CLOCK_PROOF_INVALID");}}
}
