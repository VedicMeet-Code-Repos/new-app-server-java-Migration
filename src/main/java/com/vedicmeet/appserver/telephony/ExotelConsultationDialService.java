package com.vedicmeet.appserver.telephony;

import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Ordinary billed PSTN consultations; not consultant direct follow-up calls. */
@Service
public class ExotelConsultationDialService {
    private static final Logger log = LoggerFactory.getLogger(ExotelConsultationDialService.class);
    private static final DefaultRedisScript<Long> BIND = new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'owner') ~= 'java' or redis.call('HGET',KEYS[1],'attemptId') ~= ARGV[1] then return 0 end
            if redis.call('HGET',KEYS[1],'terminalState') or redis.call('HGET',KEYS[1],'rejoinId') then return 0 end
            local sid=redis.call('HGET',KEYS[1],'exotelCallSid');if sid and sid~=ARGV[2] then return 0 end
            redis.call('HSET',KEYS[1],'exotelCallSid',ARGV[2]); return 1
            """, Long.class);
    private final ExotelConsultationStore store;
    private final ExotelGateway gateway;
    private final StringRedisTemplate redis;
    private final SocketEventPublisher events;
    private final boolean enabled;
    public ExotelConsultationDialService(ExotelConsultationStore store, ExotelGateway gateway,
            StringRedisTemplate redis, SocketEventPublisher events,
            @Value("${vedicmeet.exotel.consultation-enabled:false}") boolean enabled) {
        this.store=store; this.gateway=gateway; this.redis=redis; this.events=events; this.enabled=enabled;
    }
    public void requireEnabled() {
        if (!enabled) throw new IllegalStateException("EXOTEL_CONSULTATION_DISABLED");
    }
    private static final DefaultRedisScript<Long> REPAIR = new DefaultRedisScript<>("""
            if redis.call('TYPE',KEYS[1]).ok~='hash' or redis.call('EXISTS',KEYS[2])==1 then return 0 end
            if redis.call('HGET',KEYS[1],'owner')~='java' or redis.call('HGET',KEYS[1],'attemptId')~=ARGV[1]
              or redis.call('HGET',KEYS[1],'userId')~=ARGV[2] or redis.call('HGET',KEYS[1],'consultantId')~=ARGV[3]
              or redis.call('HGET',KEYS[1],'terminalState') or redis.call('HGET',KEYS[1],'rejoinId') then return 0 end
            local sid=redis.call('HGET',KEYS[1],'exotelCallSid');if sid and sid~=ARGV[4] then return 0 end
            local phase=redis.call('HGET',KEYS[1],'status')
            if phase~='initiated' and phase~='partially_accepted' and phase~='accepted' then return 0 end
            redis.call('HSET',KEYS[1],'exotelCallSid',ARGV[4]);return 1
            """,Long.class);
    /** Called only with a SID returned by the durable dial reservation, never client input. */
    public boolean ensureBinding(String room,String user,String consultant,String attempt,String sid) {
        requireEnabled();if(!validSid(sid))throw new IllegalArgumentException("EXOTEL_SID_INVALID");
        Long bound=redis.execute(REPAIR,List.of(room,com.vedicmeet.appserver.call.CallAcceptanceEvidence.retirementKey(room,attempt)),
                attempt,user,consultant,sid);
        if(!Long.valueOf(1).equals(bound))return false;
        redis.opsForValue().set("exotel:"+sid,room,Duration.ofHours(4));return true;
    }
    public String dial(String room, String userId, String consultantId, String attempt, Document user, Document consultant) {
        requireEnabled();
        String from = phone(consultant), to = phone(user);
        if (from == null || to == null) throw new ExotelGateway.SubmissionFailure("EXOTEL_INVALID_PARTICIPANT_PHONE", false);
        var reservation = store.reserve(room, userId, consultantId, attempt);
        if (!reservation.acquired()) {
            if (("SUBMITTED".equals(reservation.state()) || "TERMINAL".equals(reservation.state())) && validSid(reservation.sid())) return reservation.sid();
            throw new ExotelGateway.SubmissionFailure("EXOTEL_OUTCOME_UNKNOWN", true);
        }
        String sid = null;
        try {
            var result = gateway.connect(new ExotelGateway.Connect(from, to, reservation.requestedSeconds(), room));
            sid = result == null ? null : result.sid();
            if (!validSid(sid)) throw new ExotelGateway.SubmissionFailure("EXOTEL_OUTCOME_UNKNOWN", true);
            store.submitted(room, attempt, sid);
        } catch (RuntimeException failure) {
            boolean unknown = !(failure instanceof ExotelGateway.SubmissionFailure known) || known.outcomeUnknown() || sid != null;
            try { store.submissionFailed(room, attempt, unknown, sid); }
            catch (RuntimeException persistenceFailure) { log.error("Exotel submission requires review room={} ({})", room, persistenceFailure.getClass().getSimpleName()); }
            throw new ExotelGateway.SubmissionFailure(unknown ? "EXOTEL_OUTCOME_UNKNOWN" : "EXOTEL_ISSUE", unknown);
        }
        // SID is durable already. A Redis/socket failure must never trigger a second provider POST.
        try {
            redis.opsForValue().set("exotel:" + sid, room, Duration.ofHours(4));
            redis.execute(BIND, List.of(room), attempt, sid);
        } catch (RuntimeException cacheFailure) { log.warn("Exotel SID cache repair required room={}", room); }
        var payload = Map.<String,Object>of("roomId", room, "status", "pstn_initiated", "provider", "exotel", "exotelCallSid", sid);
        try { events.emitToRoom(userId, "call_status_update", payload); } catch (RuntimeException ignored) { }
        try { events.emitToRoom(consultantId, "call_status_update", payload); } catch (RuntimeException ignored) { }
        return sid;
    }
    public static String phone(Document actor) {
        Document details = ExotelConsultationStore.doc(actor == null ? null : actor.get("details"));
        return ExotelGateway.normalizeIndianPhone(details.get("phone"), details.get("phonePrefix"));
    }
    static boolean validSid(String sid) { return sid != null && sid.matches("[A-Za-z0-9_-]{1,128}"); }
}
