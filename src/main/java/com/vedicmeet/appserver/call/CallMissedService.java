package com.vedicmeet.appserver.call;

import org.springframework.stereotype.Service;

/** Versioned timer/provider ingress to the same atomic terminal protocol as cancellation.
 * There is deliberately no unversioned handle(room,...) fallback and no direct Redis/Mongo,
 * notification, penalty or financial implementation here.
 */
@Service
public class CallMissedService {
    public enum Outcome { MISSED_BOTH, USER_MISSED, CONSULTANT_MISSED, SESSION_SETTLED, INVALID_STATE, NOT_EXECUTABLE }
    private final CallTerminalEntryService terminals;
    public CallMissedService(CallTerminalEntryService terminals){this.terminals=terminals;}
    public Outcome handleTimer(JavaCallTimerService.ClaimedTimer timer){return result(terminals.missedTimer(timer));}
    public Outcome handleProvider(String room,String user,String consultant,String attempt,String sid){
        return result(terminals.missedProvider(room,user,consultant,attempt,sid));
    }
    private Outcome result(CallTerminalEntryService.Result result){
        if(result==null)throw new IllegalStateException("TERMINAL_OUTCOME_NOT_PROVEN");
        return switch(result.state()){
            case NOT_EXECUTABLE -> Outcome.NOT_EXECUTABLE;
            case IGNORED -> Outcome.INVALID_STATE;
            case COMMITTED -> {
                if(result.outcome()==null)throw new IllegalStateException("INVALID_MISSED_OUTCOME");
                yield switch(result.outcome()){
                    case "MISSED_BOTH" -> Outcome.MISSED_BOTH;
                    case "USER_MISSED" -> Outcome.USER_MISSED;
                    case "CONSULTANT_MISSED" -> Outcome.CONSULTANT_MISSED;
                    case "SESSION_SETTLED" -> Outcome.SESSION_SETTLED;
                    default -> throw new IllegalStateException("INVALID_MISSED_OUTCOME");
                };
            }
        };
    }
}
