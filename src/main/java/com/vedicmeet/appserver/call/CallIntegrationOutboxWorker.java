package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.session.BookingIntegrationService;
import com.vedicmeet.appserver.session.BookingChatFormDeliveryService;
import com.vedicmeet.appserver.realtime.AppSocketIntegrationService;
import com.vedicmeet.appserver.consultant.ConsultantIntegrationService;
import com.vedicmeet.appserver.session.UserSessionIntegrationService;
import com.vedicmeet.appserver.cron.CronIntegrationService;
import com.vedicmeet.appserver.telephony.ExotelConsultationCallbackProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Executes Java-owned call integration jobs. Disabled until both write and worker gates are on. */
@Component
@EnableScheduling
@ConditionalOnExpression("'${vedicmeet.call.outbox-worker-enabled:false}' == 'true' and "
        + "'${vedicmeet.migration.writes-enabled:false}' == 'true'")
public class CallIntegrationOutboxWorker {

    private static final Logger log = LoggerFactory.getLogger(CallIntegrationOutboxWorker.class);
    private static final int MAX_BATCH = 20;
    private static final int MAX_ATTEMPTS = 8;

    private final CallIntegrationOutboxService outbox;
    private final CallPostProcessingService postCall;
    private final FreeConsultationContinuationService freeContinuation;
    private final BookingIntegrationService booking;
    private final AppSocketIntegrationService appSockets;
    private final ConsultantIntegrationService consultants;
    private final UserSessionIntegrationService userSessions;
    private final CronIntegrationService cronIntegrations;
    private final ExotelConsultationCallbackProcessor exotel;
    private final CallAcceptanceRecoveryService acceptanceRecovery;
    private final CallTerminalCoordinator terminals;
    private final CallTerminalEffectsService terminalEffects;
    private final ScheduledSessionRejoinService rejoins;
    private final CallCompletionEffectsService completions;
    private final CallOpeningDeliveryService openings;
    private final CallJoinDeliveryService joins;

    @Autowired
    public CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,
                                       CallPostProcessingService postCall,
                                       FreeConsultationContinuationService freeContinuation,
                                       BookingIntegrationService booking,
                                       AppSocketIntegrationService appSockets,
                                       ConsultantIntegrationService consultants,
                                       UserSessionIntegrationService userSessions,
                                       CronIntegrationService cronIntegrations,
                                       ExotelConsultationCallbackProcessor exotel,
                                       CallAcceptanceRecoveryService acceptanceRecovery,
                                       CallTerminalCoordinator terminals,CallTerminalEffectsService terminalEffects,ScheduledSessionRejoinService rejoins,CallCompletionEffectsService completions,CallOpeningDeliveryService openings,CallJoinDeliveryService joins) {
        this.outbox = outbox;
        this.postCall = postCall;
        this.freeContinuation = freeContinuation;
        this.booking = booking;
        this.appSockets = appSockets;
        this.consultants = consultants;
        this.userSessions = userSessions;
        this.cronIntegrations = cronIntegrations;
        this.exotel = exotel;
        this.acceptanceRecovery=acceptanceRecovery;
        this.terminals=terminals;this.terminalEffects=terminalEffects;
        this.rejoins=rejoins;
        this.completions=completions;
        this.openings=openings;
        this.joins=joins;
    }
    public CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,CallPostProcessingService postCall,
            FreeConsultationContinuationService freeContinuation,BookingIntegrationService booking,AppSocketIntegrationService appSockets,
            ConsultantIntegrationService consultants,UserSessionIntegrationService userSessions,CronIntegrationService cronIntegrations,
            ExotelConsultationCallbackProcessor exotel,CallAcceptanceRecoveryService acceptanceRecovery,CallTerminalCoordinator terminals,
            CallTerminalEffectsService terminalEffects,ScheduledSessionRejoinService rejoins,CallCompletionEffectsService completions,CallOpeningDeliveryService openings){
        this(outbox,postCall,freeContinuation,booking,appSockets,consultants,userSessions,cronIntegrations,exotel,acceptanceRecovery,terminals,terminalEffects,rejoins,completions,openings,null);
    }
    public CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,CallPostProcessingService postCall,
            FreeConsultationContinuationService freeContinuation,BookingIntegrationService booking,AppSocketIntegrationService appSockets,
            ConsultantIntegrationService consultants,UserSessionIntegrationService userSessions,CronIntegrationService cronIntegrations,
            ExotelConsultationCallbackProcessor exotel,CallAcceptanceRecoveryService acceptanceRecovery,CallTerminalCoordinator terminals,
            CallTerminalEffectsService terminalEffects,ScheduledSessionRejoinService rejoins,CallCompletionEffectsService completions){
        this(outbox,postCall,freeContinuation,booking,appSockets,consultants,userSessions,cronIntegrations,exotel,acceptanceRecovery,terminals,terminalEffects,rejoins,completions,null);
    }
    public CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,CallPostProcessingService postCall,
            FreeConsultationContinuationService freeContinuation,BookingIntegrationService booking,AppSocketIntegrationService appSockets,
            ConsultantIntegrationService consultants,UserSessionIntegrationService userSessions,CronIntegrationService cronIntegrations,
            ExotelConsultationCallbackProcessor exotel,CallAcceptanceRecoveryService acceptanceRecovery,CallTerminalCoordinator terminals,CallTerminalEffectsService terminalEffects,ScheduledSessionRejoinService rejoins){
        this(outbox,postCall,freeContinuation,booking,appSockets,consultants,userSessions,cronIntegrations,exotel,acceptanceRecovery,terminals,terminalEffects,rejoins,null);
    }

    public CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,CallPostProcessingService postCall,
            FreeConsultationContinuationService freeContinuation,BookingIntegrationService booking,AppSocketIntegrationService appSockets,
            ConsultantIntegrationService consultants,UserSessionIntegrationService userSessions,CronIntegrationService cronIntegrations,
            ExotelConsultationCallbackProcessor exotel,CallAcceptanceRecoveryService acceptanceRecovery,CallTerminalCoordinator terminals,CallTerminalEffectsService terminalEffects){
        this(outbox,postCall,freeContinuation,booking,appSockets,consultants,userSessions,cronIntegrations,exotel,acceptanceRecovery,terminals,terminalEffects,null);
    }

    public CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,CallPostProcessingService postCall,
            FreeConsultationContinuationService freeContinuation,BookingIntegrationService booking,AppSocketIntegrationService appSockets,
            ConsultantIntegrationService consultants,UserSessionIntegrationService userSessions,CronIntegrationService cronIntegrations,
            ExotelConsultationCallbackProcessor exotel,CallAcceptanceRecoveryService acceptanceRecovery){
        this(outbox,postCall,freeContinuation,booking,appSockets,consultants,userSessions,cronIntegrations,exotel,acceptanceRecovery,null,null);
    }

    public CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,CallPostProcessingService postCall,
            FreeConsultationContinuationService freeContinuation,BookingIntegrationService booking,
            AppSocketIntegrationService appSockets,ConsultantIntegrationService consultants,
            UserSessionIntegrationService userSessions,CronIntegrationService cronIntegrations,ExotelConsultationCallbackProcessor exotel) {
        this(outbox,postCall,freeContinuation,booking,appSockets,consultants,userSessions,cronIntegrations,exotel,null);
    }

    public CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox, CallPostProcessingService postCall,
            FreeConsultationContinuationService freeContinuation, BookingIntegrationService booking,
            AppSocketIntegrationService appSockets, ConsultantIntegrationService consultants,
            UserSessionIntegrationService userSessions, CronIntegrationService cronIntegrations) {
        this(outbox,postCall,freeContinuation,booking,appSockets,consultants,userSessions,cronIntegrations,null);
    }

    /** Compatibility constructor retained for isolated tests written before user-session jobs existed. */
    CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,
                                CallPostProcessingService postCall,
                                FreeConsultationContinuationService freeContinuation,
                                BookingIntegrationService booking,
                                AppSocketIntegrationService appSockets,
                                ConsultantIntegrationService consultants) {
        this(outbox, postCall, freeContinuation, booking, appSockets, consultants, null, null);
    }

    /** Compatibility constructor retained for tests that exercise user-session outbox jobs. */
    CallIntegrationOutboxWorker(CallIntegrationOutboxService outbox,
                                CallPostProcessingService postCall,
                                FreeConsultationContinuationService freeContinuation,
                                BookingIntegrationService booking,
                                AppSocketIntegrationService appSockets,
                                ConsultantIntegrationService consultants,
                                UserSessionIntegrationService userSessions) {
        this(outbox, postCall, freeContinuation, booking, appSockets, consultants,
                userSessions, null);
    }

    @Scheduled(fixedDelayString = "${vedicmeet.call.outbox-poll-ms:1000}")
    public void poll() {
        for (int i = 0; i < MAX_BATCH; i++) {
            CallIntegrationOutboxService.ClaimedJob job = outbox.claimNextDue();
            if (job == null) return;
            try {
                switch (job.type()) {
                    case "CALL_JOIN_DELIVERY" -> {
                        if(joins==null)throw new IllegalStateException("CALL_JOIN_DELIVERY_NOT_WIRED");
                        joins.start(job);continue; // async consumer checkpoints only after the bounded ACK outcome
                    }
                    case "CALL_OPEN_RECOVERY" -> {
                        if(openings==null)throw new IllegalStateException("CALL_OPEN_RECOVERY_NOT_WIRED");
                        java.util.Date due=openings.process(job);
                        if(due!=null){outbox.deferOpening(job,due);continue;}
                    }
                    case "CALL_POST_PROCESSING" -> postCall.process(job);
                    case "NEXT_FREE_CONSULTANT" -> freeContinuation.process(job);
                    case "CALL_INITIATE" -> {booking.initiate(job);outbox.markCompleted(job);continue;}
                    case "BOOKING_POST_PROCESSING" -> booking.postBooking(job);
                    case "BOOKING_CHAT_FORM" -> {
                        try{booking.feedChatForm(job);}
                        catch(BookingChatFormDeliveryService.Paused paused){outbox.deferBookingForm(job);continue;}
                        outbox.markCompleted(job);continue;
                    }
                    case "APP_PUSH_NOTIFICATION" -> appSockets.push(job);
                    case "APP_INTERAKT_EVENT" -> appSockets.interakt(job);
                    case "CONSULTANT_AVAILABILITY_CHANGED" -> consultants.availabilityChanged(job);
                    case "CONSULTANT_OFFER_ACTIVATED" -> consultants.offerActivated(job);
                    case "CONSULTANT_EVENT_CREATED" -> consultants.eventCreated(job);
                    case "CONSULTANT_EXPLORE_CREATED" -> consultants.exploreCreated(job);
                    case "CONSULTANT_QUERY_ACCEPTED" -> consultants.queryAccepted(job);
                    case "CONSULTANT_REFUND_NOTIFY" -> consultants.refundNotified(job);
                    case "CALL_TIMER_EXTEND" -> requiredUserSessions().extendTimer(job);
                    case "USER_QUERY_CREATED" -> requiredUserSessions().queryCreated(job);
                    case "USER_QUERY_DISTRIBUTION_SHIFT" -> requiredUserSessions().queryDistributionShift(job);
                    case "CRON_PABBLY_EVENT" -> requiredCronIntegrations().pabbly(job);
                    case "CRON_INTERAKT_EVENT" -> requiredCronIntegrations().interakt(job);
                    case "EXOTEL_CONSULTATION_CALLBACK" -> requiredExotel().process(job);
                    case "EXOTEL_DIAL_REJECTED" -> requiredExotel().dialRejected(job);
                    case "CALL_ACCEPT_RECOVERY" -> requiredAcceptanceRecovery().process(job);
                    case "CALL_SESSION_REJOIN" -> {
                        if(rejoins==null)throw new IllegalStateException("CALL_SESSION_REJOIN_NOT_WIRED");
                        if(!rejoins.process(job)){outbox.deferRejoin(job);continue;}
                    }
                    case "CALL_COMPLETION_EFFECTS" -> {
                        if(completions==null)throw new IllegalStateException("CALL_COMPLETION_EFFECTS_NOT_WIRED");
                        completions.process(job);
                    }
                    case "CALL_TERMINAL_PROCESS" -> {
                        if(terminals==null)throw new IllegalStateException("CALL_TERMINAL_PROCESSOR_NOT_WIRED");
                        String intentId=job.payload().getString("intentId");
                        if(intentId==null || intentId.isBlank())throw new IllegalStateException("CALL_TERMINAL_INTENT_REQUIRED");
                        outbox.requireClaim(job);var result=terminals.process(intentId);
                        if(result==null || !java.util.List.of("COMMITTED","REJECTED").contains(result.getString("state")))
                            throw new IllegalStateException("CALL_TERMINAL_PROCESSING_NOT_PROVEN");
                    }
                    case "CALL_TERMINAL_EFFECTS" -> requiredTerminalEffects().effects(job);
                    case "CALL_TERMINAL_NOTIFICATION" -> requiredTerminalEffects().notification(job);
                    case "CALL_TERMINAL_INTERAKT" -> requiredTerminalEffects().interakt(job);
                    case "CALL_TERMINAL_NEXT_USER" -> requiredTerminalEffects().nextUser(job);
                    case "CALL_TERMINAL_SESSION_NEXT" -> requiredTerminalEffects().nextSession(job);
                    default -> throw new IllegalStateException("UNKNOWN_CALL_OUTBOX_TYPE");
                }
                if(job.type().startsWith("CALL_TERMINAL_") || "CALL_SESSION_REJOIN".equals(job.type()) || "CALL_COMPLETION_EFFECTS".equals(job.type()) || "CALL_POST_PROCESSING".equals(job.type()) || "CALL_ACCEPT_RECOVERY".equals(job.type()) || "CALL_OPEN_RECOVERY".equals(job.type()) || "USER_QUERY_CREATED".equals(job.type()) || "USER_QUERY_DISTRIBUTION_SHIFT".equals(job.type()))outbox.markCompleted(job);
                else outbox.markCompleted(job.id());
            } catch (RuntimeException error) {
                if(error instanceof com.vedicmeet.appserver.session.BookingIntakeOrder.Waiting wait){outbox.deferBookingIntake(job,wait.due());continue;}
                if(error instanceof com.vedicmeet.appserver.session.BookingIntakeOrder.ReviewRequired){
                    log.error("booking intake order requires review id={} type={}",job.id(),job.type());
                    outbox.retryOrFail(job,new IllegalStateException("BOOKING_INTAKE_REVIEW_REQUIRED"),1);continue;
                }
                if("BOOKING_CHAT_FORM".equals(job.type())){
                    log.error("booking form job retained id={} attempt={} error={}",job.id(),job.attempts(),error.getClass().getSimpleName());
                    outbox.retryOrFail(job,new IllegalStateException(error instanceof BookingChatFormDeliveryService.ReviewRequired?
                            "BOOKING_CHAT_REVIEW_REQUIRED":"BOOKING_CHAT_RECOVERY_FAILED"),error instanceof BookingChatFormDeliveryService.ReviewRequired?1:MAX_ATTEMPTS);
                    continue;
                }
                if(job.type().startsWith("CALL_TERMINAL_") || "CALL_SESSION_REJOIN".equals(job.type()) || "CALL_COMPLETION_EFFECTS".equals(job.type()) || "CALL_POST_PROCESSING".equals(job.type()) || "CALL_ACCEPT_RECOVERY".equals(job.type()) || "CALL_OPEN_RECOVERY".equals(job.type()) || "CALL_JOIN_DELIVERY".equals(job.type()))log.error("terminal integration job failed type={} id={} attempt={} error={}",
                        job.type(),job.id(),job.attempts(),error.getClass().getSimpleName());
                else log.error("call integration job failed type={} id={} attempt={}",job.type(),job.id(),job.attempts(),error);
                int attempts=("CALL_POST_PROCESSING".equals(job.type())&&error instanceof PostCallEvidence.ReviewRequired)
                        || ("CALL_ACCEPT_RECOVERY".equals(job.type())&&error instanceof CallAcceptanceEvidence.ReviewRequired)
                        || ("CALL_OPEN_RECOVERY".equals(job.type())&&error instanceof CallOpeningPreparationStore.ReviewRequired)
                        || ("CALL_JOIN_DELIVERY".equals(job.type())&&error instanceof CallJoinDeliveryStore.ReviewRequired)?1:
                        ("CALL_SESSION_REJOIN".equals(job.type())||"CALL_COMPLETION_EFFECTS".equals(job.type())||"CALL_POST_PROCESSING".equals(job.type())||"CALL_ACCEPT_RECOVERY".equals(job.type())||"CALL_OPEN_RECOVERY".equals(job.type())||"CALL_JOIN_DELIVERY".equals(job.type()))?Integer.MAX_VALUE:MAX_ATTEMPTS;
                outbox.retryOrFail(job,error,attempts);
            }
        }
    }

    @Scheduled(fixedDelayString = "${vedicmeet.query.resume-poll-ms:60000}")
    public void resumePendingQuickQueries() {
        if (userSessions != null) userSessions.resumePendingQueries();
    }

    private UserSessionIntegrationService requiredUserSessions() {
        if (userSessions == null) throw new IllegalStateException("USER_SESSION_INTEGRATION_NOT_WIRED");
        return userSessions;
    }

    private CronIntegrationService requiredCronIntegrations() {
        if (cronIntegrations == null) throw new IllegalStateException("CRON_INTEGRATION_NOT_WIRED");
        return cronIntegrations;
    }

    private ExotelConsultationCallbackProcessor requiredExotel() {
        if (exotel == null) throw new IllegalStateException("EXOTEL_CALLBACK_PROCESSOR_NOT_WIRED");
        return exotel;
    }
    private CallAcceptanceRecoveryService requiredAcceptanceRecovery() {
        if(acceptanceRecovery==null)throw new IllegalStateException("CALL_ACCEPT_RECOVERY_NOT_WIRED");
        return acceptanceRecovery;
    }
    private CallTerminalEffectsService requiredTerminalEffects(){
        if(terminalEffects==null)throw new IllegalStateException("CALL_TERMINAL_EFFECTS_NOT_WIRED");return terminalEffects;
    }
}
