package com.vedicmeet.appserver.call;

import org.bson.Document;
import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import com.vedicmeet.appserver.telephony.ExotelGateway;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Test-only historical reference, NOT runtime wiring. Historical port of Node {@code CallManager.initiateCall}'s app-call opening sequence.
 * Ordinary Exotel origination uses a separately gated durable carrier adapter. Runtime wiring is
 * in {@link CallRuntimeConfiguration}; disabled PSTN must never silently fall back to an app call.
 *
 * <p>Sequence: consultant-scoped ownership claim → busy re-check →
 * {@code redis.del} then {@code hmset(status:'initiated')} + 4h expiry → load user/consultant devices →
 * atomically claim waitlist {@code 'initiated'} + durable Java owner → build the two
 * {@code incoming_call} payloads → {@code callInitated.create} → FCM to every user token +
 * user VOIP + FCM to every consultant token + consultant VOIP →
 * register the 60s missed-call timer ({@code timer:<roomId>}) → return the stored hash.</p>
 */
public class LegacyCallOpenReference {

    private static final String DEFAULT_IMAGE =
            "https://cdn.pixabay.com/photo/2015/10/05/22/37/blank-profile-picture-973460_1280.png";

    private final CallOpenStore store;
    private final ExotelConsultationDialService pstn;
    private final String audioCourier;

    public LegacyCallOpenReference(CallOpenStore store) {
        this(store, null, "");
    }

    public LegacyCallOpenReference(CallOpenStore store, ExotelConsultationDialService pstn, String audioCourier) {
        this.store = store; this.pstn = pstn; this.audioCourier = audioCourier;
    }

    public Map<String, String> openCall(String callBy, String userId, String consultantId,
                                        String roomId, String callMode) {
        return openCall(callBy, userId, consultantId, roomId, callMode, false);
    }

    public Map<String, String> openCall(String callBy, String userId, String consultantId,
                                        String roomId, String callMode, boolean needLatency) {
        boolean usePstn = "audio".equals(callMode) && "exotel".equals(audioCourier);
        if (usePstn) {
            if (pstn == null) throw new IllegalStateException("EXOTEL_CONSULTATION_NOT_WIRED");
            pstn.requireEnabled();
        }
        if (!store.claimConsultantCallForOpen(consultantId, roomId, 4 * 60 * 60L)) {
            throw new IllegalStateException("Consultant is busy");
        }

        boolean initiationClaimed = false;
        try {
            if (store.findBusyWaitlist(userId, consultantId, roomId) != null) {
                throw new IllegalStateException("Consultant is busy");
            }

            Document user = store.findUserForCall(userId);
            Document consultant = store.findConsultantForCall(consultantId);
            if (usePstn && (ExotelConsultationDialService.phone(user) == null || ExotelConsultationDialService.phone(consultant) == null)) {
                throw new IllegalArgumentException("EXOTEL_INVALID_PARTICIPANT_PHONE");
            }
            String attemptId = java.util.UUID.randomUUID().toString();
            store.deleteCallHash(roomId);

            Map<String, Object> hash = new LinkedHashMap<>();
            hash.put("userId", userId);
            hash.put("consultantId", consultantId);
            hash.put("roomId", roomId);
            hash.put("status", "initiated");
            hash.put("timestamp", String.valueOf(System.currentTimeMillis()));
            hash.put("owner", "java");
            hash.put("attemptId", attemptId);
            store.writeCallHash(roomId, hash, 4 * 60 * 60L);

            if (!store.claimOpenWaitlist(roomId, userId, consultantId, callBy, attemptId)) {
                store.deleteCallHash(roomId);
                throw new IllegalStateException("Waitlist is no longer available for initiation");
            }
            initiationClaimed = true;

            String consName = str(consultant, "accountName", "Consultant");
            String userName = str(user, "name", "User");
            long sentAt = System.currentTimeMillis();

            Map<String, Object> callUserData = new LinkedHashMap<>();
            callUserData.put("sentAt", sentAt);
            callUserData.put("type", "incoming_call");
            callUserData.put("callId", roomId);
            callUserData.put("callerName", consName);
            callUserData.put("callerImage", strRaw(consultant, "profileImage", DEFAULT_IMAGE));
            callUserData.put("sessionId", roomId);
            callUserData.put("callMode", usePstn ? "chat" : callMode);
            callUserData.put("autoAccept", "user".equals(callBy) ? "true" : "false");

            Map<String, Object> callConsultantData = new LinkedHashMap<>();
            callConsultantData.put("sentAt", sentAt);
            callConsultantData.put("type", "incoming_call");
            callConsultantData.put("callId", roomId);
            callConsultantData.put("callerName", userName);
            callConsultantData.put("callerImage", strRaw(user, "profileImage", DEFAULT_IMAGE));
            callConsultantData.put("sessionId", roomId);
            callConsultantData.put("callMode", usePstn ? "chat" : callMode);
            callConsultantData.put("userId", user == null ? null : user.get("userId"));
            callConsultantData.put("autoAccept", "cons".equals(callBy) ? "true" : "false");

            store.createCallInitated(userId, consultantId, callUserData, callConsultantData,attemptId);

            if (usePstn) {
                pstn.dial(roomId, userId, consultantId, attemptId, user, consultant);
                Map<String,String> runtime = store.readCallHash(roomId);
                if (!attemptId.equals(runtime.get("attemptId"))) throw new IllegalStateException("EXOTEL_RUNTIME_OWNER_CHANGED");
                // Do not overwrite a leg-two/accepted state if a callback beat the HTTP response.
                if ("initiated".equals(runtime.get("status"))) store.registerMissedTimer(roomId, 30);
                Map<String,Object> alert = new LinkedHashMap<>(callUserData);
                alert.remove("autoAccept"); alert.remove("sentAt");
                alert.put("type", "exotel_call_alert"); alert.put("callState", "initiated");
                alert.put("userPhoneNumber", user.get("details", Document.class).get("phone"));
                for (String token : fcmTokens(user)) if (token != null && !token.isBlank()) {
                    store.sendPstnAlert(token, "Good News!", consName + " is available for call", alert);
                }
                return store.readCallHash(roomId);
            }

            for (String token : fcmTokens(user)) {
                store.sendFcm(token, "Incoming Call", consName + " is calling you", "user", callUserData);
            }
            String userVoip = voipToken(user);
            if (userVoip != null) {
                store.sendVoip(userVoip, "user", "Incoming Call", consName + " is calling you", consName, callUserData);
            }

            Runnable consultantNotify = () -> {
                for (String token : fcmTokens(consultant)) {
                    store.sendFcm(token, "Incoming Call", userName + " is calling you", "cons", callConsultantData);
                }
                String consVoip = voipToken(consultant);
                if (consVoip != null && !fcmTokens(consultant).isEmpty()) {
                    store.sendVoip(consVoip, "cons", "Incoming Call", userName + " is calling you", userName, callConsultantData);
                }
            };
            if (needLatency) CompletableFuture.delayedExecutor(7, TimeUnit.SECONDS).execute(consultantNotify);
            else consultantNotify.run();

            store.registerMissedTimer(roomId, 60);

            return store.readCallHash(roomId);
        } catch (RuntimeException error) {
            // Once a carrier POST may have succeeded, releasing this lock and retrying can dial
            // twice. A definite provider rejection has already atomically canceled its waitlist.
            if (!usePstn || !initiationClaimed || error instanceof ExotelGateway.SubmissionFailure failure && !failure.outcomeUnknown()) {
                store.releaseConsultantCall(consultantId, roomId);
            }
            throw error;
        }
    }

    /** {@code doc.field || fallback} for a display name (falsy/empty → fallback). */
    private String str(Document d, String field, String fallback) {
        String v = d == null ? null : d.getString(field);
        return (v == null || v.isEmpty()) ? fallback : v;
    }

    private Object strRaw(Document d, String field, String fallback) {
        String v = d == null ? null : d.getString(field);
        return (v == null || v.isEmpty()) ? fallback : v;
    }

    @SuppressWarnings("unchecked")
    private List<String> fcmTokens(Document d) {
        if (d == null) return List.of();
        Object device = d.get("device");
        if (!(device instanceof Document)) return List.of();
        Object t = ((Document) device).get("fcmToken");
        return t instanceof List ? (List<String>) t : List.of();
    }

    private String voipToken(Document d) {
        if (d == null) return null;
        Object device = d.get("device");
        if (!(device instanceof Document)) return null;
        Object t = ((Document) device).get("voipToken");
        return t == null ? null : t.toString();
    }
}
