package com.vedicmeet.appserver.realtime;

import org.bson.Document;

import java.util.List;

/**
 * Persistence boundary for the non-call event handlers in Node {@code sockets/namespaces/app.js}.
 * The interface keeps the socket contract testable without a real MongoDB or Redis connection.
 */
public interface AppSocketSessionStore {

    record Participants(Document waitlist, String userId, String consultantId) {}
    /** {@code source == null} is a rejection; {@code rejection} is the Node reason shown to the client. */
    record MessageClaim(Document source, int remaining, String rejection) {
        public MessageClaim(Document source, int remaining) { this(source, remaining, null); }
    }

    Participants participants(String waitlistId, String role, String actorId);

    Participants activeParticipants(String role, String actorId, String targetId);

    Document consultantDetails(String consultantId);

    Document sessionUser(String userId);

    Document sessionConsultant(String consultantId);

    List<Document> blockedChatRanges(String userId, String consultantId);

    List<Document> userWaitlists(String userId);

    Document progressingUserWaitlist(String userId);

    Document progressingConsultantWaitlist(String consultantId);

    List<Document> fixedSessionWaitlists(String userId);

    boolean appendSessionSwitchLog(String waitlistId, String role, String actorId, String channel);

    Document cancelWaitlist(String waitlistId, String userId, String reason);

    Document cancelFixedSession(String waitlistId, String userId, String reason);

    Document rejoinWaitlist(String waitlistId, String consultantId, String userId);

    MessageClaim claimWaitlistMessage(String waitlistId, String role, String actorId, String message);

    /** Null means this is an ordinary session and its normal message rules must apply. */
    java.util.Map<String, Object> remedyMessagePermission(String waitlistId, String role, String actorId,
                                                           boolean remedy, String orderId, String threadId);

    /**
     * Node PostSessionChatService.getSessionChatStatus for a completed session the actor took part in;
     * null when the waitlist is not a completed session of this actor.
     */
    default java.util.Map<String, Object> postSessionChatStatus(String waitlistId, String role, String actorId) { return null; }

    MessageClaim claimLeaveMessage(String consultantId, String userId, String role, String actorId);

    /** masters.consultantOnGoingSessionControlChatProps projection (Node 5c7e44d); null when no master row. */
    default Document masterChatControl() { return null; }

    /** Completed private_call count for a user (consultant inactivity eligibility). */
    default long completedPrivateCount(String userId) { return 0; }

    void updatePresence(String role, String actorId, String status, double connectionSeconds);
}
