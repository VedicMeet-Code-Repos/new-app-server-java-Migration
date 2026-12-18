package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.time.Clock;
import java.util.Date;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Java implementation of Node {@code CallManager.handleCallTimeout}. The single-winner database
 * transition is delegated to the store's original-snapshot bound claim; retries and simultaneous
 * end events therefore return DUPLICATE without charging twice.
 */
@Service
public class CallCompletionService {

    private static final Logger log = LoggerFactory.getLogger(CallCompletionService.class);

    public enum Outcome { COMPLETED, DUPLICATE, REDIS_NOT_ACCEPTED, NOT_FOUND,
        NOT_JAVA_OWNED, PARTICIPANT_MISMATCH, PROVIDER_MISMATCH, TIMER_SUPERSEDED, CLOCK_ACTIVE, TERMINAL_RESERVED,
        REFUND_REVIEW_REQUIRED, ATTEMPT_SUPERSEDED }

    public record Result(Outcome outcome, CallCompletionStore.Amounts amounts,
                         double actualUserDeduction) {}

    /** Node handleCallTimeout({endReason, noResponseSeconds}); a server-validated socket decision, never a raw body. */
    public record NoResponseRequest(String endReason, double noResponseSeconds) {}

    private final CallCompletionStore store;
    private final CallTimeoutSettlementService calculator;
    private final Clock clock;

    @Autowired
    public CallCompletionService(CallCompletionStore store, CallTimeoutSettlementService calculator) {
        this(store, calculator, Clock.systemUTC());
    }

    CallCompletionService(CallCompletionStore store, CallTimeoutSettlementService calculator, Clock clock) {
        this.store = store;
        this.calculator = calculator;
        this.clock = clock;
    }

    public Result complete(String roomId, String userId, String consultantId,
                           String callStatus, String callEndedBy) {
        return complete(roomId, userId, consultantId, callStatus, callEndedBy, null);
    }

    /** HTTP/socket guard snapshots are server-resolved, never deserialized caller bodies. */
    public Result completeFromSnapshot(Document snapshot,String status,String endedBy){
        return completeFromSnapshot(snapshot,status,endedBy,null);
    }

    /** Same as above plus Node's consultant_no_response_35s end (only honoured for a private_call). */
    public Result completeFromSnapshot(Document snapshot,String status,String endedBy,NoResponseRequest noResponse){
        if(snapshot==null)return new Result(Outcome.NOT_FOUND,null,0);
        if(!"java".equals(doc(snapshot.get("session_info")).get("callOwner")))return new Result(Outcome.NOT_JAVA_OWNED,null,0);
        var original=CallCompletionEvidence.from(snapshot,new Date(clock.millis()));
        return complete(original.roomId(),original.userId(),original.consultantId(),status,endedBy,null,null,original,noResponse);
    }

    /** For authenticated provider handling ONLY. Actor IDs are always resolved from the waitlist. */
    public Result completeFromExotel(String roomId, CallCompletionStore.ExotelCompletion evidence) {
        java.util.Objects.requireNonNull(evidence, "Exotel completion evidence is required");
        return complete(roomId, null, null, "ended", "system", evidence);
    }

    public Result completeFromTimer(JavaCallTimerService.ClaimedTimer timer) {
        if(timer==null || timer.type()!=JavaCallTimerService.Type.CALL_TIMEOUT || timer.claimToken()==null) {
            throw new IllegalArgumentException("Invalid timer settlement evidence");
        }
        return complete(timer.roomId(),timer.userId(),timer.consultantId(),"completed","system",null,timer);
    }

    /** Source scheduled missed/cancel/end: settle the ORIGINAL progress session as consultant.
     * This deliberately has no Redis read/write or post-commit transport calls: its caller owns
     * the reservation and transaction, including consultant penalties and required delivery.
     */
    @Transactional(transactionManager="mongoTransactionManager",propagation=Propagation.MANDATORY)
    public Result settleScheduledTerminal(String intentId,MongoCallTerminalStore.Request request,Document waitlist,Date endedAt){
        if(request==null || waitlist==null || endedAt==null || request.kind()!=CallTerminalPolicy.Kind.MISS && !request.kind().scheduledEnd()
                || !"session".equals(request.callType()) || request.beforeAcceptOnly()
                || !MongoCallTerminalStore.intentId(request).equals(intentId)
                || !"session".equals(waitlist.get("used_for")) || !"progress".equals(waitlist.get("status"))
                || !request.roomId().equals(storedId(waitlist.get("_id"))) || !request.userId().equals(waitlist.get("user_id"))
                || !request.consultantId().equals(waitlist.get("consultant_id"))
                || !"java".equals(doc(waitlist.get("session_info")).get("callOwner"))
                || !request.attemptId().equals(doc(waitlist.get("session_info")).get("callAttemptId")))
            throw new IllegalArgumentException("SCHEDULED_TERMINAL_BINDING_INVALID");
        CallTerminalPolicy.scheduledRefund(waitlist); // validate prepayment evidence, NOT a full-refund instruction
        Document user=store.findUser(request.userId()),consultant=store.findConsultant(request.consultantId());
        if(user==null || consultant==null || !request.userId().equals(storedId(user.get("_id")))
                || !request.consultantId().equals(storedId(consultant.get("_id"))))
            throw new IllegalStateException("SCHEDULED_TERMINAL_ACTOR_NOT_FOUND");
        Date started=doc(waitlist.get("timeLap")).getDate("startTime");
        double duration=started==null?0:Math.max(0,Math.floor((endedAt.getTime()-started.getTime())/1000.0));
        PreparedSettlement prepared=prepareSettlement(waitlist,consultant,request.consultantId(),duration,request.kind().endedBy(),true);
        AmountGuard.requireFinite(prepared.amounts());
        var applied=store.claimTerminalAndApply(request.roomId(),request.userId(),request.consultantId(),prepared.amounts(),
                waitlist,user,consultant,prepared.policy(),new CallCompletionStore.TerminalCompletion(intentId,request.attemptId(),endedAt,request.kind()));
        if(applied==null)throw new IllegalStateException("SCHEDULED_TERMINAL_SETTLEMENT_UNPROVEN");
        return new Result(applied.claimed()?Outcome.COMPLETED:Outcome.DUPLICATE,prepared.amounts(),applied.actualUserDeduction());
    }

    private Result complete(String roomId, String userId, String consultantId,
                            String callStatus, String callEndedBy,
                            CallCompletionStore.ExotelCompletion evidence) {
        return complete(roomId,userId,consultantId,callStatus,callEndedBy,evidence,null);
    }

    private Result complete(String roomId,String userId,String consultantId,String callStatus,String callEndedBy,
            CallCompletionStore.ExotelCompletion evidence,JavaCallTimerService.ClaimedTimer timer) {
        return complete(roomId,userId,consultantId,callStatus,callEndedBy,evidence,timer,null);
    }
    private Result complete(String roomId,String userId,String consultantId,String callStatus,String callEndedBy,
            CallCompletionStore.ExotelCompletion evidence,JavaCallTimerService.ClaimedTimer timer,CallCompletionEvidence original) {
        return complete(roomId,userId,consultantId,callStatus,callEndedBy,evidence,timer,original,null);
    }
    private Result complete(String roomId,String userId,String consultantId,String callStatus,String callEndedBy,
            CallCompletionStore.ExotelCompletion evidence,JavaCallTimerService.ClaimedTimer timer,CallCompletionEvidence original,
            NoResponseRequest noResponse) {
        CallCompletionEvidence pinned=original;
        for(int attempt=0;attempt<3;attempt++) {
            try{return completeAttempt(roomId,userId,consultantId,callStatus,callEndedBy,evidence,timer,pinned,noResponse);}
            catch(QuotedConflict conflict){
                if(attempt==2 || org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())throw conflict.failure;
                // Retry outside the store's rolled-back transaction. Never follow a replacement
                // call/rejoin, and never move the end time forward because a recharge raced us.
                if(pinned!=null&&(!pinned.id().equals(conflict.quote.id())
                        ||!java.util.Objects.equals(pinned.startedAt(),conflict.quote.startedAt())
                        ||!java.util.Objects.equals(pinned.rejoinId(),conflict.quote.rejoinId())))throw conflict.failure;
                if(pinned==null)pinned=conflict.quote;
            }
        }
        throw new IllegalStateException("CALL_SETTLEMENT_RETRY_EXHAUSTED");
    }
    private Result completeAttempt(String roomId,String userId,String consultantId,String callStatus,String callEndedBy,
            CallCompletionStore.ExotelCompletion evidence,JavaCallTimerService.ClaimedTimer timer,CallCompletionEvidence original,
            NoResponseRequest noResponse) {
        boolean forced = evidence != null && evidence.forced();
        Map<String, String> call;
        try { call = store.getCallHash(roomId); }
        catch (RuntimeException unavailable) {
            if (!forced) throw unavailable;
            // A positive authenticated carrier duration can recover a lost Redis clock. Mongo's
            // durable owner + SID remain mandatory and are checked again in the money transaction.
            log.warn("Exotel settlement: Redis unavailable ({})", unavailable.getClass().getSimpleName());
            call = Map.of();
        }
        if (call == null) call = Map.of();
        if(!forced && "java".equals(call.get("owner")) && "RESERVED".equals(call.get("terminalState")))
            return new Result(Outcome.TERMINAL_RESERVED,null,0);
        if (!forced && !"accepted".equals(call.get("status"))) {
            return new Result(Outcome.REDIS_NOT_ACCEPTED, null, 0);
        }
        // A Node-created hash is not permission for Java to move money. During a strangler
        // rollout the call must retain one owner for its entire lifetime.
        if ((!forced || !call.isEmpty()) && !"java".equals(call.get("owner"))) {
            return new Result(Outcome.NOT_JAVA_OWNED, null, 0);
        }

        Document waitlist = store.findWaitlist(roomId);
        if (waitlist == null) return new Result(Outcome.NOT_FOUND, null, 0);
        if(timer!=null && (!java.util.Objects.equals(storedId(doc(waitlist.get("session_info")).get("callAttemptId")),timer.attemptId())
                || !java.util.Objects.equals(storedId(call.get("attemptId")),timer.attemptId()))) {
            return new Result(Outcome.TIMER_SUPERSEDED,null,0);
        }
        Object durableOwner = doc(waitlist.get("session_info")).get("callOwner");
        if (!"java".equals(durableOwner)) {
            return new Result(Outcome.NOT_JAVA_OWNED, null, 0);
        }
        String storedAttempt=storedId(doc(waitlist.get("session_info")).get("callAttemptId"));
        if(storedAttempt==null || !forced && !storedAttempt.equals(call.get("attemptId")) || original!=null&&!original.matches(waitlist))
            return new Result(Outcome.ATTEMPT_SUPERSEDED,null,0);
        if(!forced && !java.util.Objects.equals(doc(doc(waitlist.get("session_info")).get("scheduledRejoin")).get("id"),call.get("rejoinId")))
            return new Result(Outcome.ATTEMPT_SUPERSEDED,null,0);
        if (evidence != null) {
            Document session = doc(waitlist.get("session_info"));
            if (!"java".equals(session.get("callOwner"))) {
                return new Result(Outcome.NOT_JAVA_OWNED, null, 0);
            }
            if (!"exotel".equals(session.get("callModeCourier"))
                    || !evidence.sid().equals(session.get("exotelCallSid"))
                    || evidence.attemptId() != null && (!evidence.attemptId().equals(session.get("callAttemptId"))
                    || !evidence.attemptId().equals(session.get("exotelSubmissionAttempt"))
                    || !matches(evidence.attemptId(), call.get("attemptId")))
                    || !matches(evidence.sid(), call.get("exotelCallSid"))
                    || !matches(roomId, call.get("roomId"))) {
                return new Result(Outcome.PROVIDER_MISMATCH, null, 0);
            }
        }
        if ("completed".equals(waitlist.getString("status"))
                || !forced && !"progress".equals(waitlist.getString("status"))) {
            return new Result(Outcome.DUPLICATE, null, 0);
        }

        String resolvedUserId = storedId(waitlist.get("user_id"));
        String resolvedConsultantId = storedId(waitlist.get("consultant_id"));
        if (resolvedUserId == null || resolvedConsultantId == null
                || !matches(resolvedUserId, userId) || !matches(resolvedUserId, call.get("userId"))
                || !matches(resolvedConsultantId, consultantId)
                || !matches(resolvedConsultantId, call.get("consultantId"))) {
            return new Result(Outcome.PARTICIPANT_MISMATCH, null, 0);
        }
        Document user = store.findUser(resolvedUserId);
        Document consultant = store.findConsultant(resolvedConsultantId);
        if (user == null || consultant == null) return new Result(Outcome.NOT_FOUND, null, 0);

        var quote=CallCompletionEvidence.from(waitlist,original==null?new Date(clock.millis()):original.endedAt());
        double durationSeconds = forced ? evidence.conversationSeconds() : quote.durationSeconds();
        PreparedSettlement prepared=prepareSettlement(waitlist,consultant,resolvedConsultantId,durationSeconds,callEndedBy,false,noResponse);
        CallCompletionStore.CompletionPolicy policy=prepared.policy();
        CallCompletionStore.Amounts amounts=prepared.amounts();
        AmountGuard.requireFinite(amounts);

        CallCompletionStore.ApplyResult applied;
        try {applied = timer!=null ? store.claimTimerAndApply(roomId,resolvedUserId,resolvedConsultantId,
                callStatus,callEndedBy,amounts,waitlist,user,consultant,policy,timer) : evidence == null ? store.claimBoundAndApply(roomId, resolvedUserId,
                resolvedConsultantId, callStatus == null ? "completed" : callStatus,
                callEndedBy == null ? "unknown" : callEndedBy, amounts, waitlist, user, consultant,
                policy,quote) : store.claimExotelAndApply(roomId, resolvedUserId, resolvedConsultantId,
                callStatus, callEndedBy, amounts, waitlist, user, consultant, policy, evidence);
        } catch(CallCompletionStore.StaleQuote changed) {throw new QuotedConflict(quote,changed);}
        if(applied==null)throw new IllegalStateException("CALL_COMPLETION_COMMIT_NOT_PROVEN");
        if (!applied.claimed()) return new Result("REFUND_REVIEW_REQUIRED".equals(applied.rejection())?Outcome.REFUND_REVIEW_REQUIRED
                :"TERMINAL_RESERVED".equals(applied.rejection())?Outcome.TERMINAL_RESERVED
                :"CLOCK_ACTIVE".equals(applied.rejection())?Outcome.CLOCK_ACTIVE
                :timer!=null?Outcome.TIMER_SUPERSEDED:Outcome.DUPLICATE, amounts, 0);

        // Runtime/notification/next-caller delivery was REQUIRED in the same Mongo transaction.
        // A crash here cannot lose it, and a delayed request never performs room-only cleanup.
        return new Result(Outcome.COMPLETED, amounts, applied.actualUserDeduction());
    }

    private static final class QuotedConflict extends RuntimeException {
        private final CallCompletionEvidence quote;
        private final CallCompletionStore.StaleQuote failure;
        private QuotedConflict(CallCompletionEvidence quote,CallCompletionStore.StaleQuote failure){
            super("CALL_SETTLEMENT_QUOTE_RETRY",failure);this.quote=quote;this.failure=failure;
        }
    }

    private record PreparedSettlement(CallCompletionStore.Amounts amounts,CallCompletionStore.CompletionPolicy policy){
        @Override public String toString(){return "PreparedSettlement[redacted]";}
    }
    private PreparedSettlement prepareSettlement(Document waitlist,Document consultant,String consultantId,double duration,String endedBy,boolean strict){
        return prepareSettlement(waitlist,consultant,consultantId,duration,endedBy,strict,null);
    }
    private PreparedSettlement prepareSettlement(Document waitlist,Document consultant,String consultantId,double duration,String endedBy,boolean strict,
            NoResponseRequest noResponse){
        var input=settlementInput(waitlist,consultant,consultantId,duration);input.callEndedBy=endedBy;
        if(strict){
            for(double value:new double[]{input.sessionPrice,input.basePrice,input.platformShare,input.sessionMinutes,input.consultantDefaultPrice,
                    input.offerPrice,input.offerDuration==null?0:input.offerDuration,input.consultantShareOverride==null?0:input.consultantShareOverride})
                if(!Double.isFinite(value))throw new IllegalStateException("NONFINITE_CALL_SETTLEMENT");
        }
        var calculated=calculator.compute(input);var policy=store.evaluateCompletionPolicy(consultantId,endedBy,waitlist);
        if(policy==null)throw new IllegalStateException("CALL_COMPLETION_POLICY_MISSING");
        CallCompletionStore.NoResponse noResponseEvidence=null;
        if(noResponse!=null&&ConsultantChatControl.END_REASON.equals(noResponse.endReason())
                &&"private_call".equals(waitlist.getString("used_for"))){
            // Node computeNoResponseSettlement: the user is charged for the effective (served) time only.
            var config=ConsultantChatControl.resolve(store.findMaster());
            long resolvedSeconds=ConsultantChatControl.resolveNoResponseSeconds(noResponse.noResponseSeconds(),config);
            var split=noResponseSplit(waitlist,consultant,consultantId,duration,endedBy,resolvedSeconds,calculated);
            noResponseEvidence=new CallCompletionStore.NoResponse(ConsultantChatControl.END_REASON,resolvedSeconds,split.credit(),split.effectiveDuration());
            calculated=split.effective();
        }
        return new PreparedSettlement(new CallCompletionStore.Amounts(calculated.baseAmount,calculated.platformAmount,
                policy.blockConsultantPayout()?0:calculated.consultantWallet,calculated.userWallet,calculated.extraDuration,
                calculated.extraDurationAmount,calculated.typeOfSession,duration,noResponseEvidence),policy);
    }
    private record NoResponseSplit(CallTimeoutSettlementService.CallTimeoutSettlement full,
                                  CallTimeoutSettlementService.CallTimeoutSettlement effective,
                                  double credit,double effectiveDuration,double unservedSeconds){}

    /** Node computeNoResponseSettlement: full vs effective (duration minus the unserved no-response window). */
    private NoResponseSplit noResponseSplit(Document waitlist,Document consultant,String consultantId,double duration,String endedBy,
            double noResponseSeconds,CallTimeoutSettlementService.CallTimeoutSettlement full){
        double[] split=ConsultantChatControl.splitDuration(duration,noResponseSeconds);
        double unserved=split[0],effectiveDuration=split[1];
        CallTimeoutSettlementService.CallTimeoutSettlement effective;
        if(effectiveDuration<=0){
            effective=new CallTimeoutSettlementService.CallTimeoutSettlement();
            effective.typeOfSession=full.typeOfSession;effective.platformFeeRate=full.platformFeeRate;
        }else{
            var effectiveInput=settlementInput(waitlist,consultant,consultantId,effectiveDuration);effectiveInput.callEndedBy=endedBy;
            effective=calculator.compute(effectiveInput);
        }
        double credit=ConsultantChatControl.creditAmount(full.baseAmount,effective.baseAmount,unserved,waitlist,consultant);
        return new NoResponseSplit(full,effective,credit,effectiveDuration,unserved);
    }

    /**
     * Read-only refund preview for the consultant_inactivity_warning socket event (Node app.js:596): the coins that
     * would be credited back if the consultant stays silent until {@code noResponseSeconds}. Moves no money.
     */
    public double previewNoResponseCredit(Document waitlist,Document consultant,String consultantId,
            double projectedDurationSeconds,double noResponseSeconds){
        var input=settlementInput(waitlist,consultant,consultantId,Math.max(0,projectedDurationSeconds));input.callEndedBy="consultant";
        var full=calculator.compute(input);
        return noResponseSplit(waitlist,consultant,consultantId,projectedDurationSeconds,"consultant",noResponseSeconds,full).credit();
    }

    private static final class AmountGuard {
        static void requireFinite(CallCompletionStore.Amounts a){
            for(double value:new double[]{a.baseAmount(),a.platformAmount(),a.consultantAmount(),a.userAmount(),a.extraDuration(),a.extraDurationAmount(),a.callDurationSeconds()})
                if(!Double.isFinite(value))throw new IllegalStateException("NONFINITE_CALL_SETTLEMENT");
        }
    }

    private CallTimeoutSettlementService.Input settlementInput(Document waitlist, Document consultant,
                                                                 String consultantId, double durationSeconds) {
        Document session = doc(waitlist.get("session_info"));
        Document price = doc(consultant.get("price"));
        Document coupon = doc(waitlist.get("coupon"));

        CallTimeoutSettlementService.Input in = new CallTimeoutSettlementService.Input();
        in.callDurationInSeconds = durationSeconds;
        in.sessionPrice = number(session.get("price"));
        in.basePrice = number(session.get("basePrice"));
        in.isBoosted = Boolean.TRUE.equals(session.get("isBoosted"));
        in.offerOnConsultant = Boolean.TRUE.equals(waitlist.get("offerOnConsultant"));
        in.platformShare = number(price.get("platformShare"));
        in.isSession = "session".equals(waitlist.getString("used_for"));
        in.sessionMinutes = number(doc(session.get("sessionMeta")).get("sessionTimeInMinutes"));
        in.consultantDefaultPrice = number(price.get("default"));

        Object variantId = coupon.get("variantId");
        in.hasVariant = variantId != null;
        in.couponType = coupon.getString("type");
        if (variantId != null) {
            Document offer = store.findOfferVariant(variantId);
            if (offer != null) {
                in.offerDuration = number(offer.get("duration"));
                in.offerPrice = number(offer.get("price"));
            }
        }

        Object couponId = coupon.get("couponId");
        if (variantId == null && couponId != null && number(coupon.get("discountWindowSeconds")) != 0) {
            in.hasVariant = true;
            String pricingType = coupon.getString("pricingType");
            in.couponType = pricingType != null && !pricingType.isBlank() ? pricingType
                    : in.couponType != null && !in.couponType.isBlank() ? in.couponType : "PER_MINUTE";
            in.offerDuration = number(coupon.get("discountWindowSeconds"));
            in.offerPrice = number(coupon.get("PERCENT".equals(in.couponType)
                    ? "discountPercent" : "price"));
        }
        if (couponId != null) {
            Document v2 = store.findV2Coupon(couponId);
            if (v2 != null && "CONSULTANT".equals(v2.getString("type"))
                    && "CONSULTATION".equals(v2.getString("appliesOn"))
                    && consultantId.equals(String.valueOf(v2.get("consultantId")))
                    // Node 52abc61: consultantShare != null, so an explicit 0 (100% platform fee) is honoured.
                    && v2.get("consultantShare") != null) {
                in.consultantShareOverride = number(v2.get("consultantShare"));
            }
        }
        return in;
    }

    private double elapsedSeconds(Document waitlist) {
        Document timeLap = doc(waitlist.get("timeLap"));
        java.util.Date start = timeLap.getDate("startTime");
        return start == null ? 0 : Math.max(0, Math.floor((clock.millis() - start.getTime()) / 1000.0));
    }

    private Document doc(Object value) {
        return value instanceof Document d ? d : new Document();
    }

    private double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        try { return value == null ? 0 : Double.parseDouble(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private String storedId(Object value) {
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value);
    }

    private boolean matches(String stored, String supplied) {
        return supplied == null || supplied.isBlank() || stored.equals(supplied);
    }
}
