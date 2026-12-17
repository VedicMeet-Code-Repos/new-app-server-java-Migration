package com.vedicmeet.appserver.call;

import org.bson.Document;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Source-shaped incoming-call data only; no transport, raw token persistence or ringing. */
public final class CallOpeningPayloads {
    private static final String IMAGE = "https://cdn.pixabay.com/photo/2015/10/05/22/37/blank-profile-picture-973460_1280.png";
    private CallOpeningPayloads() {}

    public static Document user(String room, String callBy, String mode, boolean pstn, Document consultant, long sentAt) {
        return common(room, mode, pstn, consultant, "accountName", "Consultant", sentAt)
                .append("autoAccept", "user".equals(callBy) ? "true" : "false");
    }
    public static Document consultant(String room, String callBy, String mode, boolean pstn, Document user, long sentAt) {
        Document payload = common(room, mode, pstn, user, "name", "User", sentAt);
        // JS undefined is absent, but explicit BSON null is not undefined.
        if (user.containsKey("userId")) payload.put("userId", user.get("userId"));
        return payload.append("autoAccept", "cons".equals(callBy) ? "true" : "false");
    }
    private static Document common(String room, String mode, boolean pstn, Document actor, String nameKey, String fallback, long sentAt) {
        return new Document("sentAt", sentAt).append("type", "incoming_call").append("callId", room)
                .append("callerName", fallback(actor.get(nameKey), fallback)).append("callerImage", fallback(actor.get("profileImage"), IMAGE))
                .append("sessionId", room).append("callMode", pstn ? "chat" : mode);
    }
    private static Object fallback(Object value, String fallback) {
        return value == null || Boolean.FALSE.equals(value) || "".equals(value)
                || value instanceof Number n && n.doubleValue() == 0 ? fallback : value;
    }

    public static Document audience(Document actor, String role) {
        Document device = actor.get("device") instanceof Document d ? d : new Document();
        List<String> hashes = new ArrayList<>();
        if (device.get("fcmToken") instanceof List<?> tokens) for (Object token : tokens)
            if (token instanceof String s && !s.isBlank()) {
                String digest = fingerprint(role, "fcm", s);
                if (!hashes.contains(digest)) hashes.add(digest);
            }
        Document result = new Document("fcm", hashes);
        if (device.get("voipToken") instanceof String voip && !voip.isBlank())
            result.put("voip", fingerprint(role, "voip", voip));
        return result;
    }
    public static String fingerprint(String role, String transport, String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((role + "\n" + transport + "\n" + token).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    /** A queued template is not a delivered ring. Stamp FIRST committed admission once,
     * then reuse it on recovery; never mutate the immutable private plan.
     */
    public static Document atAdmission(Document template,CallOpeningAdmissionEvidence proof) {
        if(template==null || !proof.roomId().equals(template.get("callId")) || !proof.roomId().equals(template.get("sessionId"))
                || !"incoming_call".equals(template.get("type")))throw CallOpeningEvidence.review("CALL_OPEN_TEMPLATE_BINDING_INVALID");
        return new Document(template).append("sentAt",proof.startedAt().getTime());
    }
}
