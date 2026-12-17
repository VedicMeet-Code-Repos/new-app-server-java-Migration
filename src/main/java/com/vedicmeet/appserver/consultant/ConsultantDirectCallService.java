package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.telephony.ExotelGateway;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/** Completed-consultation follow-up dial. This does not create a new billable consultation. */
@Service
public class ConsultantDirectCallService {
    private static final Logger log = LoggerFactory.getLogger(ConsultantDirectCallService.class);
    private final ConsultantDirectCallStore store;
    private final ExotelGateway gateway;
    private final StringRedisTemplate redis;
    private final Clock clock;
    @Autowired
    public ConsultantDirectCallService(ConsultantDirectCallStore store, ExotelGateway gateway, StringRedisTemplate redis) {
        this(store, gateway, redis, Clock.systemUTC());
    }
    ConsultantDirectCallService(ConsultantDirectCallStore store, ExotelGateway gateway, StringRedisTemplate redis, Clock clock) {
        this.store = store; this.gateway = gateway; this.redis = redis; this.clock = clock;
    }

    public Map<String, Object> call(Document actor, String waitlistId) {
        if (waitlistId == null || waitlistId.isBlank()) throw new IllegalArgumentException("waitlistId is required");
        String consultantId = String.valueOf(actor.get("_id"));
        Document details = doc(actor.get("details"));
        String from = ExotelGateway.normalizeIndianPhone(details.get("phone"), details.get("phonePrefix"));
        if (from == null) throw new IllegalArgumentException("Your registered phone number is missing or invalid");
        Document waitlist = store.waitlist(waitlistId, consultantId);
        if (waitlist == null) throw new IllegalArgumentException("Consultation record not found");
        if (!"completed".equals(waitlist.get("status"))) throw new IllegalArgumentException("Direct call is only allowed for completed consultations");
        Document user = store.user(waitlist.get("user_id"));
        if (user == null || Boolean.TRUE.equals(user.get("isDeleted"))) throw new IllegalArgumentException("User account is deleted or unavailable");
        Document userDetails = doc(user.get("details"));
        Object phone = userDetails.get("phone");
        if (phone == null || String.valueOf(phone).isBlank()) phone = doc(waitlist.get("request_form")).get("phoneNumber");
        String to = ExotelGateway.normalizeIndianPhone(phone, userDetails.get("phonePrefix"));
        if (to == null) throw new IllegalArgumentException("User phone number is missing or invalid");
        Document settings = store.settings();
        Document limits = doc(settings == null ? null : settings.get("consultantDailyCallProps"));
        double minutes = numberOr(limits.get("audioCallLimitInMins"), 2);
        double dailyMax = numberOr(limits.get("maximumCallsPerDay"), 5);
        double perUserMax = numberOr(limits.get("callPerUser"), 1);
        String day = clock.instant().atZone(ZoneOffset.UTC).toLocalDate().toString();
        Document attempt = store.reserve(new ObjectId(consultantId), new ObjectId(String.valueOf(user.get("_id"))),
                new ObjectId(waitlistId), day, dailyMax, perUserMax, Date.from(clock.instant()));
        ObjectId callId = attempt.getObjectId("_id");
        ExotelGateway.Submitted result;
        try {
            result = gateway.connect(new ExotelGateway.Connect(from, to, Math.max(30, Math.min(minutes * 60, 14400)), "direct_call:" + callId));
        } catch (RuntimeException failure) {
            boolean unknown = !(failure instanceof ExotelGateway.SubmissionFailure known) || known.outcomeUnknown();
            store.submissionFailure(callId, unknown);
            throw failure;
        }
        String sid = result == null ? null : result.sid();
        if (sid != null && !sid.isBlank()) {
            // A persistence error after carrier acceptance must never lead to another dial here.
            store.attachSid(callId, sid);
            try { redis.opsForValue().set("exotel_direct:" + sid, callId.toHexString(), Duration.ofHours(1)); }
            catch (RuntimeException cacheFailure) { log.warn("Direct call submitted; SID cache unavailable ({})", cacheFailure.getClass().getSimpleName()); }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("callId", callId.toHexString());
        if (sid != null) data.put("sid", sid);
        return data;
    }
    private static Document doc(Object value) { return value instanceof Document document ? document : new Document(); }
    private static double numberOr(Object value, double fallback) {
        try { double number = value == null ? 0 : Double.parseDouble(String.valueOf(value)); return Double.isFinite(number) && number != 0 ? number : fallback; }
        catch (NumberFormatException invalid) { return fallback; }
    }
}
