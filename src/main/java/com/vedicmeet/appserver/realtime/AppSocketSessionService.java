package com.vedicmeet.appserver.realtime;

import com.vedicmeet.appserver.call.CallCompletionService;
import com.vedicmeet.appserver.call.ConsultantChatControl;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Actor-scoped port of the non-call handlers in Node {@code sockets/namespaces/app.js}.
 * Payload names remain client-compatible; known authorization and concurrency holes are closed.
 */
@Service
public class AppSocketSessionService {

    public record Dispatch(List<String> targets, Map<String, Object> payload) {}

    private final AppSocketSessionStore store;
    private final CallCompletionService settlement;

    public AppSocketSessionService(AppSocketSessionStore store) {
        this(store, null);
    }

    @Autowired
    public AppSocketSessionService(AppSocketSessionStore store, CallCompletionService settlement) {
        this.store = store;
        this.settlement = settlement;
    }

    public Dispatch sessionSwitchPermission(String role, String actorId, String waitlistId,
                                            String channel, String type) {
        if (!List.of("request", "accepted", "rejected").contains(type)) {
            throw new IllegalArgumentException("Invalid switch permission type");
        }
        AppSocketSessionStore.Participants p = requireParticipants(waitlistId, role, actorId);
        List<String> targets = "request".equals(type)
                ? List.of(counterparty(p, role)) : List.of(p.consultantId(), p.userId());
        return new Dispatch(targets, map("type", type, "channel", channel));
    }

    public boolean sessionSwitchLog(String role, String actorId, String waitlistId, String channel) {
        requireText(channel, "channel");
        return store.appendSessionSwitchLog(requireText(waitlistId, "waitlistId"), role, actorId, channel);
    }

    public Document consultantDetails(String role, String actorId, String waitlistId) {
        AppSocketSessionStore.Participants p = requireParticipants(waitlistId, role, actorId);
        Document details = store.consultantDetails(p.consultantId());
        if (details == null) throw new IllegalStateException("Failed to get consultant details");
        return details;
    }

    public Map<String, Object> sessionDetails(String role, String actorId, String waitlistId) {
        AppSocketSessionStore.Participants p = requireParticipants(waitlistId, role, actorId);
        Document user = store.sessionUser(p.userId());
        Document consultant = store.sessionConsultant(p.consultantId());
        if (user == null || consultant == null) throw new IllegalStateException("Failed to get session details");
        // Node 5c7e44d: private sessions report the user's completed private count and the evaluated
        // consultant no-response (35 s) control so the consultant app can arm its inactivity timer.
        Document waitlist = p.waitlist();
        long completed = "private_call".equals(waitlist.get("used_for")) ? store.completedPrivateCount(p.userId()) : 0;
        var control = ConsultantChatControl.evaluate(store.masterChatControl(), waitlist, completed, null,
                false, System.currentTimeMillis());
        Document sessionDetails = new Document(waitlist)
                .append("userTotalLifeTimeMinutesOfConsultation", 0)
                .append("completedPrivateConsultationsCount", completed);
        return map("userDetails", user, "consultantDetails", consultant,
                "sessionDetails", sessionDetails,
                "consultantOnGoingSessionControlChatProps", control.toMap());
    }

    /**
     * Node app.js:596 consultant_inactivity_warning. Only the session's consultant on a progressing eligible
     * private_call; returns the user-room notice (or null when nothing must be relayed).
     */
    public Dispatch inactivityWarning(String role, String actorId, String waitlistId, double remainingSeconds) {
        Document waitlist = progressingPrivateOfConsultant(role, actorId, waitlistId);
        if (waitlist == null) return null;
        String userId = text(waitlist.get("user_id"));
        long completed = store.completedPrivateCount(userId);
        var control = ConsultantChatControl.evaluate(store.masterChatControl(), waitlist, completed, null,
                false, System.currentTimeMillis());
        if (!control.isEligible()) return null;

        double noResponseSeconds = control.config().maximumTime() + control.config().graceSeconds();
        double requested = remainingSeconds != 0 && !Double.isNaN(remainingSeconds) ? remainingSeconds : 5;
        double projected = Math.max(noResponseSeconds, control.sessionElapsedSeconds() + Math.max(0, requested));
        Document consultant = store.sessionConsultant(text(waitlist.get("consultant_id")));
        double credit = settlement == null ? 0 : settlement.previewNoResponseCredit(waitlist, consultant,
                text(waitlist.get("consultant_id")), projected, noResponseSeconds);
        Object name = consultant == null ? null : consultant.get("accountName");
        return new Dispatch(List.of(userId), map("waitlistId", text(waitlist.get("_id")), "type", "warning",
                "remainingSeconds", Math.max(1, requested), "refundCoins", credit,
                "sameOfferApplies", waitlist.get("coupon") != null,
                "consultantName", name == null || String.valueOf(name).isEmpty() ? "Consultant" : name));
    }

    /** Node app.js:651 consultant_inactivity_cancelled: tell the user the consultant is active again. */
    public Dispatch inactivityCancelled(String role, String actorId, String waitlistId) {
        Document waitlist = progressingPrivateOfConsultant(role, actorId, waitlistId);
        if (waitlist == null || waitlist.get("user_id") == null) return null;
        return new Dispatch(List.of(text(waitlist.get("user_id"))),
                map("waitlistId", text(waitlist.get("_id")), "type", "cancelled"));
    }

    private Document progressingPrivateOfConsultant(String role, String actorId, String waitlistId) {
        if (!Role.CONSULTANT.equals(role) || waitlistId == null || waitlistId.isBlank()) return null;
        AppSocketSessionStore.Participants p = store.participants(waitlistId, role, actorId);
        if (p == null) return null;
        Document waitlist = p.waitlist();
        return "progress".equals(waitlist.get("status")) && "private_call".equals(waitlist.get("used_for"))
                ? waitlist : null;
    }

    private static String text(Object value) { return value == null ? null : String.valueOf(value); }

    public List<Document> blockedChatRanges(String role, String actorId, String waitlistId) {
        AppSocketSessionStore.Participants p = requireParticipants(waitlistId, role, actorId);
        return store.blockedChatRanges(p.userId(), p.consultantId());
    }

    public Dispatch ongoingActivity(String role, String actorId, String waitlistId,
                                    String requestedTarget, String type, String message) {
        AppSocketSessionStore.Participants p = waitlistId == null || waitlistId.isBlank()
                ? store.activeParticipants(role, actorId, requireText(requestedTarget, "to"))
                : requireParticipants(waitlistId, role, actorId);
        if (p == null) throw new SecurityException("No active session with socket target");
        String target = counterparty(p, role);
        if (requestedTarget != null && !requestedTarget.isBlank() && !target.equals(requestedTarget)) {
            throw new SecurityException("Socket target is not the active counterparty");
        }
        return new Dispatch(List.of(target), map("type", type, "message", message));
    }

    public Dispatch lastCallMode(String role, String actorId, String waitlistId,
                                 String roomId, String currentChannel) {
        AppSocketSessionStore.Participants p = requireParticipants(waitlistId, role, actorId);
        return new Dispatch(List.of(counterparty(p, role)),
                map("roomId", roomId, "currentChannel", currentChannel));
    }

    public Map<String, Object> waitlistStatus(String role, String actorId) {
        if (Role.USER.equals(role)) {
            return map("entry", store.userWaitlists(actorId),
                    "progressingEntry", store.progressingUserWaitlist(actorId),
                    "fixedSessionEntry", store.fixedSessionWaitlists(actorId));
        }
        if (Role.CONSULTANT.equals(role)) {
            return map("entry", null, "progressingEntry", store.progressingConsultantWaitlist(actorId));
        }
        throw new SecurityException("Unsupported socket role");
    }

    public Object cancelSession(String role, String actorId, String waitlistId,
                                String reason, String usedFor) {
        requireRole(role, Role.USER);
        Document canceled = "fixed_session".equals(usedFor)
                ? store.cancelFixedSession(requireText(waitlistId, "waitlistId"), actorId, reason)
                : store.cancelWaitlist(requireText(waitlistId, "waitlistId"), actorId, reason);
        if (canceled == null) throw new IllegalStateException("Failed to cancel session");
        return "fixed_session".equals(usedFor) ? List.of() : store.userWaitlists(actorId);
    }

    public List<Document> rejoinWaitlist(String role, String actorId, String consultantId,
                                         String waitlistId) {
        requireRole(role, Role.USER);
        Document rejoined = store.rejoinWaitlist(requireText(waitlistId, "roomId"),
                requireText(consultantId, "consultantId"), actorId);
        if (rejoined == null) throw new IllegalStateException("Failed to join waitlist");
        return store.userWaitlists(actorId);
    }

    public Map<String, Object> canSendMessage(String role, String actorId, String waitlistId,
                                              String message) {
        AppSocketSessionStore.MessageClaim claim = store.claimWaitlistMessage(
                requireText(waitlistId, "waitlistId"), role, actorId, message);
        if (claim == null || claim.source() == null) {
            return permission(false, claim == null || claim.rejection() == null
                    ? "Message limit reached" : claim.rejection());
        }
        // Node 554e0d9 also reports how many messages the sender has left in this tier/window.
        Map<String, Object> allowed = permission(true, "Message sent successfully");
        allowed.put("remaining", claim.remaining());
        return allowed;
    }

    public Map<String, Object> canSendMessage(String role, String actorId, String waitlistId, String message,
                                              boolean remedy, String orderId, String threadId) {
        Map<String, Object> remedyPermission = store.remedyMessagePermission(
                waitlistId, role, actorId, remedy, orderId, threadId);
        return remedyPermission != null ? remedyPermission : canSendMessage(role, actorId, waitlistId, message);
    }

    /** Node room_remaining_time for a completed session: tier, window and remaining messages. */
    public Map<String, Object> completedRoomStatus(String role, String actorId, String roomId) {
        Map<String, Object> status = null;
        try {
            if (roomId != null && !roomId.isBlank()) status = store.postSessionChatStatus(roomId, role, actorId);
        } catch (RuntimeException ignored) {
            // Node answers {time:-2, canSend:false} on any failure.
        }
        return status != null ? status : map("time", -2L, "canSend", false);
    }

    public Map<String, Object> canSendLeaveMessage(String role, String actorId,
                                                   String consultantId, String userId) {
        AppSocketSessionStore.MessageClaim claim = store.claimLeaveMessage(
                requireText(consultantId, "consultantId"), requireText(userId, "userId"), role, actorId);
        return claim == null ? permission(false, "Message limit reached")
                : permission(true, "Message sent successfully");
    }

    public void presence(String role, String actorId, String status, double seconds) {
        try { store.updatePresence(role, actorId, status, seconds); }
        catch (RuntimeException ignored) {
            // Presence is telemetry. A temporary Mongo outage must never reject/disconnect a socket.
        }
    }

    private AppSocketSessionStore.Participants requireParticipants(String waitlistId,
                                                                    String role, String actorId) {
        AppSocketSessionStore.Participants p = store.participants(
                requireText(waitlistId, "waitlistId"), role, actorId);
        if (p == null) throw new SecurityException("Waitlist not found for authenticated actor");
        return p;
    }

    private String counterparty(AppSocketSessionStore.Participants p, String role) {
        if (Role.USER.equals(role)) return p.consultantId();
        if (Role.CONSULTANT.equals(role)) return p.userId();
        throw new SecurityException("Unsupported socket role");
    }

    private void requireRole(String actual, String required) {
        if (!required.equals(actual)) throw new SecurityException("Unsupported socket role");
    }

    private String requireText(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value;
    }

    private Map<String, Object> permission(boolean allowed, String message) {
        return map("canSend", allowed, "message", message);
    }

    private Map<String, Object> map(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i + 1 < values.length; i += 2) {
            result.put(String.valueOf(values[i]), values[i + 1]);
        }
        return result;
    }
}
