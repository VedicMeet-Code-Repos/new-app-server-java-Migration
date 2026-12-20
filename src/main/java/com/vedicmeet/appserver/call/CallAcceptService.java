package com.vedicmeet.appserver.call;

import org.bson.Document;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ⚠ SHADOW-ONLY / REAL-TIME. Safe two-phase port of {@code CallManager.acceptCall}
 * (current Node call.js L1475), with the production read/modify/write race removed:
 *
 *   - empty redis call hash → ghost no-op.
 *   - status 'initiated' (first accept) → redis 'partially_accepted' + emit 'call_partially_accepted'
 *     to both + waitlist "partially accepted by" log.
 *   - status 'partially_accepted':
 *       · type 'session_connect_again' → redis 'accepted' + startTime (reconnect).
 *       · a DIFFERENT acceptor → cancel missed timer, redis 'accepted', waitlist → 'progress'
 *         (timeLap.startTime + "started" log), **start the billing clock**
 *         ({@code scheduleTimer(roomId:duration, requested_time)}), then emit 'join_call_room' to the
 *         other party. Returns the join payload.
 *       · the SAME acceptor again → no-op.
 *   - status 'accepted' → rebuild the join payload for a re-join.
 *
 * Current pinned Node uses one shared accessibility resolver in both branches, including FIXED
 * chat-only coupon restrictions; old KT's phase-two/rejoin discrepancy is no longer current.
 *
 * <p>The first/second accept decision is one atomic Redis operation supplied by
 * {@link CallAcceptStore#claimAcceptance}; all external effects happen after the winner is known.
 * NOTE: plain class (NOT a Spring {@code @Service}) — like {@link CallEndService},
 * {@link CallTimeoutSettlementService} and the socket dispatcher, this transition is unwired and is
 * instantiated only by its callers/tests, so it never participates in (or breaks) the bean graph until
 * the call layer is deliberately wired + human-reviewed.</p>
 */
public class CallAcceptService {

    public enum AcceptOutcome {
        GHOST_NO_REDIS, PARTIALLY_ACCEPTED, RECONNECTED, PROGRESS_STARTED, STATE_CONFLICT,
        NOOP_SAME_ACCEPTOR, ALREADY_ACCEPTED
    }

    private final CallAcceptStore store;

    public CallAcceptService(CallAcceptStore store) {
        this.store = store;
    }

    public AcceptOutcome acceptCall(String roomId, String userId, String consultantId, String type) {
        if (consultantId != null) store.clearConsultantRinging(consultantId);
        String currentAcceptor = acceptor(userId, consultantId);
        CallAcceptStore.AcceptanceClaim claim = store.claimAcceptance(
                roomId, currentAcceptor, "session_connect_again".equals(type), System.currentTimeMillis());
        if (claim.type == CallAcceptStore.ClaimType.GHOST) {
            return AcceptOutcome.GHOST_NO_REDIS;
        }
        if (claim.type == CallAcceptStore.ClaimType.INVALID_STATE) {
            return AcceptOutcome.NOOP_SAME_ACCEPTOR;
        }

        store.markAccepted(roomId,userId,consultantId,claim.callData);

        Map<String, String> callData = claim.callData;
        String storedUserId = callData.get("userId");
        String storedConsultantId = callData.get("consultantId");

        if(claim.type==CallAcceptStore.ClaimType.SECOND || claim.type==CallAcceptStore.ClaimType.SAME_ACCEPTOR
                || claim.type==CallAcceptStore.ClaimType.ALREADY_ACCEPTED) {
            Document recovered=store.recoverCommittedProgress(roomId,callData);
            if(recovered!=null){
                emitAcceptedJoin(storedUserId,storedConsultantId,joinPayload(recovered,acceptedAccessbilities(recovered)));
                return AcceptOutcome.ALREADY_ACCEPTED;
            }
        }

        if (claim.type == CallAcceptStore.ClaimType.FIRST) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("roomId", roomId);
            payload.put("acceptedBy", currentAcceptor);
            store.emit(storedUserId, "call_partially_accepted", payload);
            store.emit(storedConsultantId, "call_partially_accepted", payload);

            store.pushWaitlistLog(roomId, userId != null ? "user" : "consultant", "partially accepted by");
            return AcceptOutcome.PARTIALLY_ACCEPTED;
        }

        if (claim.type == CallAcceptStore.ClaimType.RECONNECTED) {
            return AcceptOutcome.RECONNECTED;
        }

        // A process can stop after Redis chose the second participant but before Mongo progress.
        // On retry Redis correctly says ALREADY_ACCEPTED; resume the same guarded Mongo transition
        // using that original second actor and timestamp, not the retrying actor or current time.
        String secondAcceptor=currentAcceptor;
        boolean resumeUncommitted=false;
        if(claim.type==CallAcceptStore.ClaimType.ALREADY_ACCEPTED && callData.get("secondAcceptedBy")!=null) {
            Document current=store.findWaitlist(roomId);
            resumeUncommitted=current!=null && "initiated".equals(current.get("status"));
            secondAcceptor=callData.get("secondAcceptedBy");
        }
        if (claim.type == CallAcceptStore.ClaimType.SECOND || resumeUncommitted) {
            boolean progressCommitted=false;
            try {
                Document entry = store.progressWaitlist(roomId,callData,secondAcceptor);
                if (entry == null) {
                    store.rollbackSecondAcceptance(roomId, secondAcceptor,callData);
                    return AcceptOutcome.STATE_CONFLICT;
                }
                progressCommitted=true;
                store.cancelMissedTimer(roomId,callData.get("attemptId"));
                long duration = (long) num(entry.get("requested_time"));
                store.startDurationTimer(roomId, duration);

                List<String> accessbilities = phase2Accessbilities(entry);
                Map<String, Object> payload = joinPayload(entry, accessbilities);

                String needToSendJoinRoomTo = secondAcceptor.equals(storedUserId) ? "user" : "consultant";
                if ("consultant".equals(needToSendJoinRoomTo)) store.emitJoinCallRoom(storedUserId, payload);
                if ("user".equals(needToSendJoinRoomTo)) store.emitJoinCallRoom(storedConsultantId, payload);

                return AcceptOutcome.PROGRESS_STARTED;
            } catch (RuntimeException e) {
                // Never undo accepted Redis state after Mongo progress committed. The same Mongo
                // transaction wrote recovery work, so a clock/push outage is repairable without
                // inventing a new start time. Unknown commit outcomes must not be blindly undone.
                if(!progressCommitted){
                    try{
                        Document current=store.findWaitlist(roomId);
                        if(current==null || !"progress".equals(current.get("status"))) {
                            store.rollbackSecondAcceptance(roomId,secondAcceptor,callData);
                        }
                    }catch(RuntimeException unknownCommit){ /* leave accepted for a retry/reconciliation */ }
                }
                throw e;
            }
        }

        if (claim.type == CallAcceptStore.ClaimType.SAME_ACCEPTOR
                || claim.type == CallAcceptStore.ClaimType.INVALID_STATE) {
            return AcceptOutcome.NOOP_SAME_ACCEPTOR;
        }

        if (claim.type == CallAcceptStore.ClaimType.ALREADY_ACCEPTED) {
            Document entry = store.findWaitlist(roomId);
            // An old accepted Redis hash is not evidence that a completed/cancelled Mongo call
            // can rejoin. Legacy rows without the recovery checkpoint still require a live row.
            Document session=entry!=null && entry.get("session_info") instanceof Document d?d:new Document();
            if(entry==null || !"progress".equals(entry.get("status"))
                    || !java.util.Objects.equals(storedUserId,entry.get("user_id"))
                    || !java.util.Objects.equals(storedConsultantId,entry.get("consultant_id"))
                    || !java.util.Objects.equals(callData.get("attemptId"),session.get("callAttemptId"))
                    || session.get("callOwner")!=null && !"java".equals(session.get("callOwner")))return AcceptOutcome.STATE_CONFLICT;
            List<String> accessbilities = acceptedAccessbilities(entry);
            Map<String, Object> payload = joinPayload(entry, accessbilities);
            emitAcceptedJoin(storedUserId,storedConsultantId,payload);
            return AcceptOutcome.ALREADY_ACCEPTED;
        }

        return AcceptOutcome.NOOP_SAME_ACCEPTOR;
    }

    private String acceptor(String userId, String consultantId) {
        return userId != null ? userId : (consultantId != null ? consultantId : "unknown");
    }

    private void emitAcceptedJoin(String user,String consultant,Map<String,Object> payload) {
        RuntimeException failure=null;
        try{store.emitJoinCallRoom(user,payload);}catch(RuntimeException error){failure=error;}
        try{store.emitJoinCallRoom(consultant,payload);}catch(RuntimeException error){if(failure==null)failure=error;else failure.addSuppressed(error);}
        if(failure!=null)throw failure;
    }

    /** Source uses the same resolver for first connection and accepted-state rejoin. */
    static List<String> phase2Accessbilities(Document e) {
        return SessionAccessibilities.resolve(e);
    }

    /** Same current-source resolver; no historical coupon special-case divergence. */
    static List<String> acceptedAccessbilities(Document e) {
        return SessionAccessibilities.resolve(e);
    }

    static Map<String, Object> joinPayload(Document e, List<String> accessbilities) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("waitlistId", e == null ? null : String.valueOf(e.get("_id")));
        p.put("roomId", e == null ? null : e.get("threadId"));
        p.put("channel", sessionMode(e));
        p.put("accessbilities", accessbilities);
        return p;
    }

    private static String couponId(Document e) {
        if (e != null && e.get("coupon") instanceof Document) {
            Object id = ((Document) e.get("coupon")).get("_id");
            return id == null ? null : id.toString();
        }
        return null;
    }

    private static String sessionMode(Document e) {
        if (e != null && e.get("session_info") instanceof Document) {
            Object m = ((Document) e.get("session_info")).get("mode");
            return m == null ? null : m.toString();
        }
        return null;
    }

    private double num(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return v == null ? 0 : Double.parseDouble(String.valueOf(v)); } catch (Exception ex) { return 0; }
    }
}
