package com.vedicmeet.appserver.realtime;

import org.bson.Document;

import java.util.Map;

/**
 * Port seam for {@link CallSocketDispatcher}. Wraps every Redis / Mongo / Socket.IO / CallManager effect
 * used by the app-namespace call handlers (sockets/namespaces/app.js) so the dispatcher's routing logic
 * is unit-testable and stays unwired until the Socket.IO transport is enabled + human-reviewed.
 */
public interface CallSocketBackend {

    /** {@code CallManager.acceptCall({roomId, userId, consultantId, type})}. */
    void acceptCall(String roomId, String userId, String consultantId, String type);

    /** {@code CallManager.cancelCall({roomId, userId?/consultantId?})}. */
    void cancelCall(String roomId, String userId, String consultantId);

    /** cancel_call session branch guard: waitlist {used_for:'session', status:'progress', consultant_id}. */
    Document findProgressSessionForConsultant(String roomId, String consultantId);

    /** end_call guard: progress waitlist scoped to the acting user/consultant. */
    Document findProgressWaitlistForActor(String roomId, String userType, String actorId);

    /** Scheduled consultant terminal, bound to the original authenticated guard snapshot.
     * No raw Redis force-accept or ordinary (unversioned) completion is permitted here.
     */
    Object finishScheduledSession(Document waitlist, String authenticatedConsultant, boolean cancelOrigin);

    /** {@code CallManager.handleCallTimeout({...})}; returns the settlement result payload (may be null). */
    Object handleCallTimeout(Document originalWaitlist,String callStatus,String callEndedBy);

    /**
     * {@code CallManager.handleCallTimeout({..., endReason, noResponseSeconds})}: Node 5c7e44d consultant
     * no-response (35 s) end. Backends that predate the feature fall back to the ordinary settlement only
     * when no end reason was requested; they must never silently drop a requested no-response refund.
     */
    default Object handleCallTimeout(Document originalWaitlist,String callStatus,String callEndedBy,
                                     String endReason,double noResponseSeconds) {
        if (endReason == null) return handleCallTimeout(originalWaitlist, callStatus, callEndedBy);
        throw new UnsupportedOperationException("consultant no-response settlement is not supported by this backend");
    }

    /** {@code models.master.findOne({}, {consultantOnGoingSessionControlChatProps: 1})}. */
    default Document masterChatControl() { return null; }

    /** {@code models.waitlist.countDocuments({user_id, used_for:'private_call', status:'completed'})}. */
    default long completedPrivateCount(String userId) { return 0; }

    /** {@code CallManager.initiateSessionCallToConsultant({...})} — the consultant-retry path. */
    void initiateSessionCallToConsultant(Document waitlist,String authenticatedConsultant);

    /** {@code redis.hgetall(roomId)} / {@code CallManager.getCallStatus(roomId)}. */
    Map<String, String> getCallData(String roomId);

    /** True when the waitlist row is already completed. */
    boolean isWaitlistCompleted(String roomId);

    /** {@code redis.del(roomId)} after a completed waitlist is observed. */
    void deleteCallData(String roomId);

    /** Completed waitlist projection used by {@code room_remaining_time}. */
    Document findCompletedWaitlistTime(String roomId);

    /** Waitlist timeLap projection used to calculate elapsed call time. */
    Document findWaitlistTime(String roomId);

    boolean isTimerActive(String timerKey);

    long getRemainingTime(String timerKey);

    /** {@code CallManager.extendCallDuration(roomId, additionalSeconds)}. */
    boolean extendCallDuration(String roomId, long additionalSeconds);

    void joinRoom(String roomId);

    void leaveRoom(String roomId);

    /** {@code socket.emit('call_error', {...})} / {@code 'extend_call_failed'}. */
    void emit(String event, Object payload);
}
