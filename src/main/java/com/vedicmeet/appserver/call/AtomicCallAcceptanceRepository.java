package com.vedicmeet.appserver.call;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Redis implementation of the two-party accept state machine.
 *
 * <p>The entire decision and write run in one Lua script. This is the Redis equivalent of a
 * conditional {@code UPDATE ... WHERE status = ?} in Spring/JPA and removes the production race where
 * two concurrent accepts both read {@code initiated} and both write {@code partially_accepted}.</p>
 *
 * <p>Only call hashes explicitly created with {@code owner=java} are mutable here. That prevents a
 * split-brain migration in which Node creates a call but Java consumes its socket event.</p>
 */
@Repository
public class AtomicCallAcceptanceRepository {

    private static final DefaultRedisScript<List> CLAIM_SCRIPT = new DefaultRedisScript<>("""
            local function reply(kind)
              local result={kind}; local fields=redis.call('HGETALL',KEYS[1])
              for _,v in ipairs(fields) do table.insert(result,v) end
              return result
            end
            local status = redis.call('HGET', KEYS[1], 'status')
            if not status then return reply('GHOST') end
            if redis.call('HGET',KEYS[1],'terminalState')=='RESERVED' then return reply('INVALID_STATE') end
            local owner = redis.call('HGET', KEYS[1], 'owner')
            if owner ~= 'java' then return reply('INVALID_STATE') end
            local user = redis.call('HGET', KEYS[1], 'userId')
            local consultant = redis.call('HGET', KEYS[1], 'consultantId')
            if ARGV[1] ~= user and ARGV[1] ~= consultant then return reply('INVALID_STATE') end
            local rejoin=redis.call('HGET',KEYS[1],'rejoinState')
            if rejoin=='ARMING' then return reply('INVALID_STATE') end
            if rejoin=='READY' then
              if status~='partially_accepted' then return reply('INVALID_STATE') end
              if ARGV[2]~='1' and ARGV[1]~=consultant then return reply('SAME_ACCEPTOR') end
              redis.call('HSET',KEYS[1],'status','accepted','rejoinState','ACCEPTED','rejoinAcceptedBy',ARGV[1])
              local original=tonumber(redis.call('HGET',KEYS[1],'rejoinMissedRevision') or '0')
              local current=tonumber(redis.call('HGET',KEYS[3],'revision') or '0')
              if original>0 and current<=original then
                redis.call('DEL',KEYS[2]);redis.call('HSET',KEYS[3],'revision',original+1,'action','STOP')
              end
              return reply('RECONNECTED')
            end

            if status == 'initiated' then
              redis.call('HSET', KEYS[1],
                'status', 'partially_accepted',
                'firstAcceptedBy', ARGV[1],
                'firstAcceptTime', ARGV[3])
              return reply('FIRST')
            end

            if status == 'partially_accepted' then
              if ARGV[2] == '1' then
                redis.call('HSET', KEYS[1], 'status', 'accepted', 'startTime', ARGV[3])
                return reply('RECONNECTED')
              end
              local first = redis.call('HGET', KEYS[1], 'firstAcceptedBy')
              if first == ARGV[1] then return reply('SAME_ACCEPTOR') end
              redis.call('HSET', KEYS[1],
                'status', 'accepted',
                'startTime', ARGV[3],
                'secondAcceptedBy', ARGV[1])
              return reply('SECOND')
            end

            if status == 'accepted' then return reply('ALREADY_ACCEPTED') end
            return reply('INVALID_STATE')
            """, List.class);

    private static final DefaultRedisScript<Long> ROLLBACK_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'owner')~='java' then return 0 end
            if redis.call('HGET',KEYS[1],'terminalState')=='RESERVED' then return 0 end
            if redis.call('HGET',KEYS[1],'rejoinId') then return 0 end
            local status = redis.call('HGET', KEYS[1], 'status')
            local second = redis.call('HGET', KEYS[1], 'secondAcceptedBy')
            if (redis.call('HGET',KEYS[1],'attemptId') or '') ~= ARGV[2]
              or (redis.call('HGET',KEYS[1],'startTime') or '') ~= ARGV[3] then return 0 end
            if status == 'accepted' and second == ARGV[1] then
              redis.call('HSET', KEYS[1], 'status', 'partially_accepted')
              redis.call('HDEL', KEYS[1], 'startTime', 'secondAcceptedBy')
              return 1
            end
            return 0
            """, Long.class);

    private static final DefaultRedisScript<Long> RESTORE_PROGRESS = new DefaultRedisScript<>("""
            local owner=redis.call('HGET',KEYS[1],'owner')
            local status=redis.call('HGET',KEYS[1],'status')
            if redis.call('EXISTS',KEYS[3])==1 then return 0 end
            if redis.call('HGET',KEYS[1],'terminalState')=='RESERVED' then return 0 end
            if redis.call('HGET',KEYS[1],'rejoinId') then return 0 end
            if redis.call('EXISTS',KEYS[1])==1 and owner~='java' then return 0 end
            if owner and (redis.call('HGET',KEYS[1],'attemptId') or '') ~= ARGV[1] then return 0 end
            if status and status~='accepted' and status~='partially_accepted' and status~='initiated' then return 0 end
            local user=redis.call('HGET',KEYS[1],'userId'); local cons=redis.call('HGET',KEYS[1],'consultantId')
            if user and user~=ARGV[2] or cons and cons~=ARGV[3] then return 0 end
            local lease=redis.call('GET',KEYS[2]); if lease and lease~=KEYS[1] then return 0 end
            if not lease then redis.call('SET',KEYS[2],KEYS[1],'EX',14400) end
            local first=ARGV[2]; if ARGV[4]==ARGV[2] then first=ARGV[3] end
            redis.call('HSET',KEYS[1],'owner','java','roomId',KEYS[1],'attemptId',ARGV[1],
              'userId',ARGV[2],'consultantId',ARGV[3],'status','accepted','firstAcceptedBy',first,
              'secondAcceptedBy',ARGV[4],'startTime',ARGV[5])
            redis.call('EXPIRE',KEYS[1],14400); return 1
            """, Long.class);

    private final StringRedisTemplate redis;

    public AtomicCallAcceptanceRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public CallAcceptStore.AcceptanceClaim claim(String roomId, String acceptorId,
                                                  boolean reconnect, long acceptedAtMillis) {
        List<?> result = redis.execute(CLAIM_SCRIPT, List.of(roomId,"timer:"+roomId,"java:timer-revision:timer:"+roomId), acceptorId,
                reconnect ? "1" : "0", String.valueOf(acceptedAtMillis));
        CallAcceptStore.ClaimType type;
        try {
            type = result == null || result.isEmpty() ? CallAcceptStore.ClaimType.INVALID_STATE
                    : CallAcceptStore.ClaimType.valueOf(String.valueOf(result.get(0)));
        } catch (IllegalArgumentException unexpectedResult) {
            type = CallAcceptStore.ClaimType.INVALID_STATE;
        }

        Map<String, String> callData = new LinkedHashMap<>();
        // Return the decision AND its evidence from the same Lua execution. A later HGETALL could
        // otherwise read a replacement attempt and turn an old decision into a new call's claim.
        if(result!=null)for(int i=1;i+1<result.size();i+=2)callData.put(String.valueOf(result.get(i)),String.valueOf(result.get(i+1)));
        return new CallAcceptStore.AcceptanceClaim(type, callData);
    }

    public void rollbackSecondAcceptance(String roomId, String secondAcceptorId) {
        // Legacy callers have no attempt/start claim token; they must not undo a newer acceptance.
        throw new IllegalStateException("Acceptance rollback requires its original claim evidence");
    }

    public void rollbackSecondAcceptance(String roomId,String secondAcceptorId,Map<String,String> expected) {
        redis.execute(ROLLBACK_SCRIPT,List.of(roomId),secondAcceptorId,expected.getOrDefault("attemptId",""),expected.getOrDefault("startTime",""));
    }

    public boolean restoreProgress(String room,String user,String consultant,String second,String attempt,java.util.Date start) {
        if(user==null || consultant==null || start==null || (!user.equals(second) && !consultant.equals(second)))return false;
        return Long.valueOf(1).equals(redis.execute(RESTORE_PROGRESS,List.of(room,"lock:consultant-call:"+consultant,CallAcceptanceEvidence.retirementKey(room,attempt)),
                attempt==null?"":attempt,user,consultant,second,String.valueOf(start.getTime())));
    }
}
