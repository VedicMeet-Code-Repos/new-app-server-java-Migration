package com.vedicmeet.appserver.call;

import org.bson.Document;

import java.util.Map;

/** External effects needed by the current production {@code handleCallTimeout} flow. */
public interface CallCompletionStore {

    /** The original attempt is still live but its financial quote changed. Never a duplicate. */
    final class StaleQuote extends IllegalStateException {
        public StaleQuote() { super("CALL_SETTLEMENT_QUOTE_CHANGED_RETRY"); }
    }

    /**
     * Node consultant_no_response_35s settlement evidence (call.js computeNoResponseSettlement). When present the
     * amounts in {@link Amounts} are already the EFFECTIVE (served-time-only) settlement, so the user is simply
     * charged less; {@code creditCoins} is the informational refund shown to the user, not a wallet credit.
     */
    record NoResponse(String endReason, double noResponseSeconds, double creditCoins,
                      double effectiveDurationSeconds) {}

    record Amounts(double baseAmount, double platformAmount, double consultantAmount,
                   double userAmount, double extraDuration, double extraDurationAmount,
                   String sessionType, double callDurationSeconds, NoResponse noResponse) {
        public Amounts(double baseAmount, double platformAmount, double consultantAmount,
                       double userAmount, double extraDuration, double extraDurationAmount,
                       String sessionType, double callDurationSeconds) {
            this(baseAmount, platformAmount, consultantAmount, userAmount, extraDuration,
                    extraDurationAmount, sessionType, callDurationSeconds, null);
        }
    }

    record ApplyResult(boolean claimed, double actualUserDeduction, Document completedWaitlist, String rejection) {
        public ApplyResult(boolean claimed,double actualUserDeduction,Document completedWaitlist) {
            this(claimed,actualUserDeduction,completedWaitlist,null);
        }
    }

    record CompletionPolicy(boolean blockConsultantPayout,
                            boolean showFirstConsultationAgain,
                            String replacementDeviceToken) {}

    /** Internal proof for a scheduled terminal, never a public request body. */
    record TerminalCompletion(String intentId,String attemptId,java.util.Date endedAt,CallTerminalPolicy.Kind kind) {
        public TerminalCompletion(String intentId,String attemptId,java.util.Date endedAt){this(intentId,attemptId,endedAt,CallTerminalPolicy.Kind.MISS);}
        public TerminalCompletion {
            if(intentId==null || !intentId.matches("CALL_TERMINAL:[a-f0-9]{64}") || attemptId==null
                    || !attemptId.matches("[A-Za-z0-9:_-]{1,128}") || endedAt==null || kind==null
                    || kind!=CallTerminalPolicy.Kind.MISS && !kind.scheduledEnd())
                throw new IllegalArgumentException("INVALID_TERMINAL_SETTLEMENT_EVIDENCE");
            endedAt=new java.util.Date(endedAt.getTime());
        }
        @Override public java.util.Date endedAt(){return new java.util.Date(endedAt.getTime());}
        @Override public String toString(){return "TerminalCompletion[redacted]";}
    }

    /** Carrier conversation time, never the ringing/total-leg duration. Not a public client DTO. */
    record ExotelCompletion(String sid, double conversationSeconds, String recordingUrl, String attemptId) {
        public ExotelCompletion(String sid, double conversationSeconds, String recordingUrl) {
            this(sid, conversationSeconds, recordingUrl, null);
        }
        public ExotelCompletion {
            if (sid == null || !sid.matches("[A-Za-z0-9_-]{1,128}")
                    || !Double.isFinite(conversationSeconds) || conversationSeconds < 0
                    || conversationSeconds > 14_400) {
                throw new IllegalArgumentException("Invalid Exotel completion evidence");
            }
            if (attemptId != null && !attemptId.matches("[A-Za-z0-9_-]{1,128}")) {
                throw new IllegalArgumentException("Invalid Exotel completion attempt");
            }
            if (recordingUrl != null && !recordingUrl.isBlank()) {
                try {
                    java.net.URI uri = java.net.URI.create(recordingUrl);
                    if (recordingUrl.length() > 4096 || recordingUrl.chars().anyMatch(c -> c < 32)
                            || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                            || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) {
                        throw new IllegalArgumentException();
                    }
                } catch (IllegalArgumentException invalid) {
                    // Do not echo a recording URL: provider URLs can contain bearer query tokens.
                    throw new IllegalArgumentException("Invalid Exotel recording metadata");
                }
            } else recordingUrl = null;
        }

        public boolean forced() { return conversationSeconds > 0; }
        @Override public String toString() { return "ExotelCompletion[redacted]"; }
    }

    Map<String, String> getCallHash(String roomId);

    Document findWaitlist(String roomId);

    Document findUser(String userId);

    Document findConsultant(String consultantId);

    Document findOfferVariant(Object variantId);

    Document findV2Coupon(Object couponId);

    /** masters document projection used by the consultant no-response (35 s) control; null when absent. */
    default Document findMaster() { return null; }

    /** Node first-purchase conversion and first-consultation replay rules. */
    default CompletionPolicy evaluateCompletionPolicy(String consultantId, String callEndedBy,
                                                       Document waitlist) {
        return new CompletionPolicy(false, false, null);
    }

    /** Atomic progress->completed claim plus wallet and ledger writes in one Mongo transaction. */
    ApplyResult claimAndApply(String roomId, String userId, String consultantId,
                              String callStatus, String callEndedBy, Amounts amounts,
                              Document waitlist, Document user, Document consultant,
                              CompletionPolicy policy);

    /** Production ordinary completion must repeat its original quoted snapshot in the money CAS. */
    default ApplyResult claimBoundAndApply(String roomId,String userId,String consultantId,String status,String endedBy,Amounts amounts,
            Document waitlist,Document user,Document consultant,CompletionPolicy policy,CallCompletionEvidence proof){
        throw new UnsupportedOperationException("Bound completion settlement is required");
    }

    default ApplyResult claimTimerAndApply(String roomId,String userId,String consultantId,
            String callStatus,String callEndedBy,Amounts amounts,Document waitlist,Document user,Document consultant,
            CompletionPolicy policy,JavaCallTimerService.ClaimedTimer timer) {
        throw new UnsupportedOperationException("Generation-fenced timer settlement is required");
    }

    /** Must join the terminal transaction; no Redis/provider/runtime effects belong here. */
    default ApplyResult claimTerminalAndApply(String roomId,String userId,String consultantId,
            Amounts amounts,Document waitlist,Document user,Document consultant,CompletionPolicy policy,TerminalCompletion proof){
        throw new UnsupportedOperationException("Atomic scheduled terminal settlement is required");
    }

    /**
     * Separate atomic path: Mongo must recheck durable Java ownership, Exotel courier and exact SID
     * in the SAME claim that commits money. Never fall back to the unbound regular claim.
     */
    default ApplyResult claimExotelAndApply(String roomId, String userId, String consultantId,
                                          String callStatus, String callEndedBy, Amounts amounts,
                                          Document waitlist, Document user, Document consultant,
                                          CompletionPolicy policy, ExotelCompletion evidence) {
        throw new UnsupportedOperationException("Exotel-bound settlement is not implemented by this store");
    }

    /** Redis clocks/hash + consultant ownership lock cleanup after the Mongo commit. */
    void clearRuntime(String roomId, String consultantId);

    void emitLeaveRooms(String userId, String consultantId, Document waitlist,
                        String callEndedBy, boolean showFirstConsultationAgain);

    void notifyCallEnded(String userId, String consultantId, Document user, Document consultant,
                         Document waitlist, Amounts amounts, double actualUserDeduction);

    void deleteCallInitiated(String roomId, String userId, String consultantId);

    void enqueuePostCallWork(String userId, String consultantId, Document waitlist,
                             Amounts amounts, double actualUserDeduction, String callEndedBy);

    void callNextWaitingUser(Document consultant, String completedRoomId, String callEndedBy);
}
