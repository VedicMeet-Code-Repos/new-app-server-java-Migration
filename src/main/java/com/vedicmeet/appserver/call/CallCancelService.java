package com.vedicmeet.appserver.call;

/** Shared cancellation facade. All authority/state/money work goes through the durable terminal
 * protocol; delivery and timer cleanup are recoverable outbox work after the Mongo commit.
 */
public class CallCancelService {
    public enum CancelOutcome { CANCELLED, NO_DATA }
    /** Retained type for the historical CallCancelStore port; not a runtime cancellation path. */
    public static final class NextCaller { public String userId,consultantId,roomId,callMode; }
    private final CallTerminalEntryService terminals;
    public CallCancelService(CallTerminalEntryService terminals){this.terminals=terminals;}
    public CancelOutcome cancelCall(String room,String user,String consultant){
        return result(terminals.cancelCurrent(room,user,consultant));
    }
    public CancelOutcome cancelPendingAttempt(String room,String user,String consultant,String attempt){
        return result(terminals.cancelPendingAttempt(room,user,consultant,attempt));
    }
    public CancelOutcome cancelProvider(String room,String user,String consultant,String attempt,String sid,String requestedUser,String requestedConsultant){
        return result(terminals.cancelProvider(room,user,consultant,attempt,sid,requestedUser,requestedConsultant));
    }
    private CancelOutcome result(CallTerminalEntryService.Result result){
        if(result==null)throw new IllegalStateException("TERMINAL_OUTCOME_NOT_PROVEN");
        return switch(result.state()){
            case COMMITTED -> {
                if(!"CANCELLED".equals(result.outcome()))throw new IllegalStateException("INVALID_CANCELLATION_OUTCOME");
                yield CancelOutcome.CANCELLED;
            }
            case IGNORED -> CancelOutcome.NO_DATA;
            case NOT_EXECUTABLE -> throw new IllegalStateException("INVALID_CANCELLATION_OUTCOME");
        };
    }
}
