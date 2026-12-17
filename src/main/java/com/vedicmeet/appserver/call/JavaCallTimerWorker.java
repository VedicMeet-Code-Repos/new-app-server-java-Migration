package com.vedicmeet.appserver.call;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Executes durable callbacks for timers created by Java. Disabled by default. */
@Component
@EnableScheduling
@ConditionalOnExpression("'${vedicmeet.call.timer-worker-enabled:false}' == 'true' and "
        + "'${vedicmeet.migration.writes-enabled:false}' == 'true'")
public class JavaCallTimerWorker {

    private static final Logger log = LoggerFactory.getLogger(JavaCallTimerWorker.class);
    private static final int MAX_BATCH = 20;
    private static final int MAX_ATTEMPTS = 5;

    private final JavaCallTimerService timers;
    private final CallMissedService missed;
    private final CallCompletionService completion;
    private final CallContinuationService continuation;

    public JavaCallTimerWorker(JavaCallTimerService timers, CallMissedService missed,
                               CallCompletionService completion,
                               CallContinuationService continuation) {
        this.timers = timers;
        this.missed = missed;
        this.completion = completion;
        this.continuation = continuation;
    }

    @Scheduled(fixedDelayString = "${vedicmeet.call.timer-poll-ms:500}")
    public void poll() {
        for (int i = 0; i < MAX_BATCH; i++) {
            JavaCallTimerService.ClaimedTimer timer = timers.claimNextDue();
            if (timer == null) return;
            try {
                if (timer.type() == JavaCallTimerService.Type.CALL_MISSED) {
                    var outcome=missed.handleTimer(timer);
                    if(outcome==null)throw new IllegalStateException("CALL_MISSED_TERMINAL_OUTCOME_MISSING");
                    if(outcome==CallMissedService.Outcome.NOT_EXECUTABLE)continue;
                } else {
                    if(!timers.canExecute(timer))continue;
                    if (timer.type() == JavaCallTimerService.Type.CALL_TIMEOUT) {
                        CallCompletionService.Outcome outcome=completion.completeFromTimer(timer).outcome();
                        if(outcome==CallCompletionService.Outcome.CLOCK_ACTIVE) {
                            timers.deferActiveClock(timer);continue;
                        }
                        if(outcome==CallCompletionService.Outcome.REDIS_NOT_ACCEPTED || outcome==CallCompletionService.Outcome.TERMINAL_RESERVED)
                            throw new IllegalStateException(outcome==CallCompletionService.Outcome.TERMINAL_RESERVED
                                    ?"CALL_TIMER_TERMINAL_TRANSITION_PENDING":"CALL_TIMER_ACCEPTANCE_RUNTIME_MISSING");
                        if(outcome!=CallCompletionService.Outcome.COMPLETED && outcome!=CallCompletionService.Outcome.DUPLICATE){
                            timers.retire(timer,outcome.name());continue;
                        }
                    } else {
                        continuation.afterReconnectWindow(timer.consultantId());
                    }
                }
                timers.markCompleted(timer);
            } catch (RuntimeException error) {
                if(timer.type()==JavaCallTimerService.Type.CALL_NEXT_USER&&error instanceof com.vedicmeet.appserver.session.BookingIntakeOrder.Waiting wait){timers.deferBookingIntake(timer,wait.due());continue;}
                if(error instanceof com.vedicmeet.appserver.session.BookingIntakeOrder.ReviewRequired){timers.retryOrFail(timer,new IllegalStateException("BOOKING_INTAKE_REVIEW_REQUIRED"),1);continue;}
                log.error("Java call timer failed type={} roomId={} attempt={}",
                        timer.type(), timer.roomId(), timer.attempts(), error);
                timers.retryOrFail(timer, error, MAX_ATTEMPTS);
            }
        }
    }
}
