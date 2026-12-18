package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.springframework.stereotype.Service;

/**
 * ⚠⚠ SHADOW-ONLY / REAL-TIME STATE — HUMAN REVIEW + HARNESS REQUIRED BEFORE ENABLING ⚠⚠
 *
 * Faithful port of the validation gates of Node {@code CallManager.initiateCall}
 * (utils/classes/call.js L381). Reproduces the exact transition ORDER and cancel/miss log strings the
 * Jest suite pins (tests-integration/call/call-lifecycle.test.js "initiateCall — validation gates"):
 *
 *   1. user OR consultant not found  → waitlist 'canceled' ("cancelled - <who> not found"); callToNextUser.
 *   2. waitlist already canceled/completed → hard no-op (no resurrection).
 *   3. private_call & below minimum balance → 'canceled' ("cancelled due to insufficient balance"); callToNextUser.
 *   4. consultant toggled the mode OFF → 'canceled' ("cancelled - consultant no longer available for this mode"); callToNextUser.
 *   5. user in a call, or consultant already progress/initiated → this waitlist deferred to 'missed'
 *      ("call deferred - <who> is busy").
 *   otherwise -> openCall commits ready private opening work; CALL_OPEN_RECOVERY delivers it.
 *
 * The state machine is wired only when the independent write/socket/call/timer/outbox gates are all
 * enabled. Re-entry for an already active waitlist is a hard no-op so a durable outbox retry cannot
 * reopen the same call or schedule duplicate billing timers.
 */
@Service
public class CallLifecycleService {

    public enum InitiateOutcome {
        CANCELED_PARTY_NOT_FOUND,
        NOOP_ALREADY_CLOSED,
        NOOP_ALREADY_ACTIVE,
        CANCELED_INSUFFICIENT_BALANCE,
        CANCELED_MODE_UNAVAILABLE,
        DEFERRED_MISSED,
        CANCELED_USER_UNREACHABLE,
        INITIATED
    }

    private final CallGuardStore store;

    public CallLifecycleService(CallGuardStore store) {
        this.store = store;
    }

    public InitiateOutcome initiateCall(String userId, String consultantId, String roomId, String callMode) {
        return initiateCallAs("user", userId, consultantId, roomId, callMode);
    }

    public InitiateOutcome initiateCallAs(String callBy, String userId, String consultantId, String roomId, String callMode) {
        store.requireBookingIntake(roomId,userId,consultantId);
        Document user = store.loadUser(userId);
        Document consultant = store.loadConsultant(consultantId);

        // (1) party missing
        if (user == null || consultant == null) {
            String who = (user == null) ? "user" : "consultant";
            store.cancelWaitlist(roomId, "cancelled - " + who + " not found");
            if (consultant != null) store.callToNextUser(consultantId, "user not found or deleted");
            return InitiateOutcome.CANCELED_PARTY_NOT_FOUND;
        }

        // (2) waitlist already closed → hard no-op (Node throws WAITLIST_ALREADY_CLOSED, caught → undefined)
        String status = store.loadWaitlistStatus(roomId);
        if ("canceled".equals(status) || "completed".equals(status)) {
            return InitiateOutcome.NOOP_ALREADY_CLOSED;
        }
        if ("initiated".equals(status) || "partially_accepted".equals(status)
                || "progress".equals(status)) {
            return InitiateOutcome.NOOP_ALREADY_ACTIVE;
        }

        // (3) minimum balance (private_call only, matching Node)
        if (!store.hasMinimumBalance(user, consultant, callMode, roomId)) {
            store.cancelInsufficientBalanceWaitlist(roomId);
            store.callToNextUser(consultantId, "due to insufficient balance");
            return InitiateOutcome.CANCELED_INSUFFICIENT_BALANCE;
        }

        // (4) consultant toggled the mode off after the request. Node resolves the effective mode
        // (chat + exotel courier counts as audio) and lets a consultant-driven offline session through.
        Document waitlist = store.loadWaitlist(roomId);
        String effectiveMode = resolveEffectiveCallMode(callMode, waitlist);
        boolean offlineSessionPass = "cons".equals(callBy) && waitlist != null
                && waitlist.get("session_info") instanceof Document info
                && Boolean.TRUE.equals(info.get("isOfflineSession"));
        if (!offlineSessionPass && !isModeLive(consultant, effectiveMode)) {
            store.cancelUnavailableWaitlist(roomId);
            store.callToNextUser(consultantId, "consultant no longer available");
            return InitiateOutcome.CANCELED_MODE_UNAVAILABLE;
        }

        // (5) either party is busy → defer this waitlist to 'missed'
        String busy = store.busyParty(userId, consultantId);
        if (busy != null) {
            store.setMissed(roomId, "call deferred - " + busy + " is busy");
            return InitiateOutcome.DEFERRED_MISSED;
        }

        String unreachableReason = store.validateUserReachability(
                user, consultant, userId, consultantId, roomId);
        if (unreachableReason != null) {
            return InitiateOutcome.CANCELED_USER_UNREACHABLE;
        }

        // passed all gates → open the consultant-scoped call owner
        store.openCallAs(callBy, roomId, userId, consultantId, effectiveMode);
        return InitiateOutcome.INITIATED;
    }

    /** Node CallManager.resolveEffectiveCallMode: call→audio; non-remedy chat rows on the exotel courier are audio. */
    static String resolveEffectiveCallMode(String callMode, Document waitlist) {
        String normalized = "call".equals(callMode) ? "audio"
                : (callMode == null || callMode.isEmpty() ? "chat" : callMode);
        Document info = waitlist != null && waitlist.get("session_info") instanceof Document d ? d : null;
        String courier = info == null || info.get("callModeCourier") == null
                ? "" : String.valueOf(info.get("callModeCourier")).trim().toLowerCase();
        boolean remedy = waitlist != null && "remedy_session".equals(waitlist.get("used_for"));
        if (!remedy && "exotel".equals(courier) && "chat".equals(normalized)) return "audio";
        return normalized;
    }

    /** Node CallManager.isConsultantLiveForMode: session and remedy rows always count as live. */
    static boolean isModeLive(Document consultant, String callMode) {
        if ("session".equals(callMode) || "remedy_session".equals(callMode)) return true;
        Document ss = consultant.get("sessionsStatus") instanceof Document
                ? (Document) consultant.get("sessionsStatus") : new Document();
        switch (callMode == null ? "" : callMode) {
            case "chat": return Boolean.TRUE.equals(ss.getBoolean("isChatLive"));
            case "audio": return Boolean.TRUE.equals(ss.getBoolean("isVoiceLive"));
            case "video": return Boolean.TRUE.equals(ss.getBoolean("isVideoLive"));
            default: return false;
        }
    }
}
