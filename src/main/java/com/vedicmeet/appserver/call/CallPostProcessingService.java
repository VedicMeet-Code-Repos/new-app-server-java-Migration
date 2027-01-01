package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.CleverTapClient;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.session.UserConsultantStatsService;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.ArrayList;

/** Ports the best-effort post-call block in Node call.js handleCallTimeout. */
@Service
public class CallPostProcessingService {
    private static final Logger log = LoggerFactory.getLogger(CallPostProcessingService.class);
    private static final class IncompleteDelivery extends IllegalStateException {
        IncompleteDelivery(String code,Throwable cause){super("POST_CALL_"+code,cause);}
    }

    private final CallPostCallStore store;
    private final CallIntegrationOutboxService outbox;
    private final CallPostCallMoneyService money;
    private final PushNotificationService push;
    private final CleverTapClient cleverTap;
    private final ChatServerClient chat;
    private final UserConsultantStatsService stats;
    private final boolean statsEnabled;

    public CallPostProcessingService(CallPostCallStore store, CallIntegrationOutboxService outbox,
                                     CallPostCallMoneyService money, PushNotificationService push,
                                     CleverTapClient cleverTap, ChatServerClient chat) {
        this(store, outbox, money, push, cleverTap, chat, null, false);
    }

    @Autowired
    public CallPostProcessingService(CallPostCallStore store, CallIntegrationOutboxService outbox,
                                     CallPostCallMoneyService money, PushNotificationService push,
                                     CleverTapClient cleverTap, ChatServerClient chat,
                                     UserConsultantStatsService stats,
                                     @Value("${vedicmeet.session.user-consultant-stats-enabled:true}") boolean statsEnabled) {
        this.stats = stats;
        this.statsEnabled = statsEnabled;
        this.store = store;
        this.outbox = outbox;
        this.money = money;
        this.push = push;
        this.cleverTap = cleverTap;
        this.chat = chat;
    }

    public void process(CallIntegrationOutboxService.ClaimedJob job) {
        var state=store.validate(job);Document payload=state.payload(),waitlist=state.waitlist();
        Document user=store.actor(Collections.USERS,payload.get("userId"));
        Document consultant=store.actor(Collections.CONSULTANTS,payload.get("consultantId"));
        double reward = money.apply(job);
        List<IncompleteDelivery> failures=new ArrayList<>();
        walletNotifications(job,payload,user,consultant,reward);
        couponNotifications(job,user);
        attempt(failures,()->step(job, "clevertap", () -> cleverTapEvent(payload, user, waitlist)));
        attempt(failures,()->step(job, "chat-summary", () -> chatSummary(payload, waitlist)));
        // Node call.js:2892 (50ef736): relationship stats + user spend segments. Idempotent on waitlist.isStatsRecorded.
        // A Mongo failure is retried by the job (unlike the provider calls above, it is not isolated).
        if (statsEnabled && stats != null) step(job, "user-consultant-stats", () -> recordStats(payload));
        if(!failures.isEmpty())throw new IncompleteDelivery("DELIVERY_INCOMPLETE",failures.get(0));
        store.finish(job);
    }

    private void walletNotifications(CallIntegrationOutboxService.ClaimedJob job, Document payload, Document user,
                                     Document consultant, double reward) {
        Document amounts = doc(payload.get("amounts"));
        double consultantAmount = number(amounts.get("consultant"));
        if (consultantAmount > 0) {
            walletNotification(job, "consultant-credit", consultant, "cons",
                    consultantAmount, true);
        }
        double userAmount = number(amounts.get("user"));
        if ("session".equals(payload.getString("usedFor")) && userAmount != 0) {
            walletNotification(job, "session-user", user, "user", userAmount,
                    userAmount > 0);
        }
        double deducted = number(payload.get("actualUserDeduction"));
        if (!"session".equals(payload.getString("usedFor")) && deducted > 0
                && !"CHAT_AUDIO_LIMITLESS".equals(payload.getString("sessionType"))) {
            walletNotification(job, "user-debit", user, "user", deducted, false);
        }
        if (reward > 0) {
            walletNotification(job, "special-reward", user, "user", reward, true);
        }
    }

    private void walletNotification(CallIntegrationOutboxService.ClaimedJob job,String step, Document actor, String userType,
                                    double coins, boolean added) {
        deliverNotice(job,step,actor,userType,PostCallNotificationTemplates.wallet(coins,added),true);
    }

    private void couponNotifications(CallIntegrationOutboxService.ClaimedJob job, Document user) {
        Document saved=PostCallEvidence.doc(job.raw().get("work"));Object selected=saved.get("completedCount");
        long count;
        if(selected instanceof Number n)count=n.longValue();
        else {store.validate(job);count=store.completedCount(user.get("_id"));outbox.updateWork(job,"completedCount",count);}
        if (count != 1 && count != 2) return;
        deliverNotice(job,"consultation-coupon",user,"user",PostCallNotificationTemplates.coupon(count,false),true);
        deliverNotice(job,"consultation-cashback",user,"user",PostCallNotificationTemplates.coupon(count,true),false);
    }

    private void cleverTapEvent(Document payload, Document user, Document waitlist) {
        if (!cleverTap.isReady()) throw new IncompleteDelivery("CLEVERTAP_NOT_CONFIGURED",null);
        Document details = doc(user.get("details"));
        String identity = text(details.get("phone"));
        if (identity.isBlank()) throw new IncompleteDelivery("CLEVERTAP_IDENTITY_MISSING",null);
        boolean firstPurchase = "first_purchase".equals(payload.get("couponType"));
        try{cleverTap.uploadEvent(identity, firstPurchase ? "FREE_CONSULTATIONS" : "PAID_CONSULTATIONS",
                Map.of("action", "consultation_completed", "timestamp", new Date().toInstant().toString(),
                        "source", "server", "amount", firstPurchase ? 0 : number(doc(payload.get("amounts")).get("base"))));}
        catch(RuntimeException error){throw new IncompleteDelivery("CLEVERTAP_FAILED",error);}
    }

    private void recordStats(Document payload) {
        Document timing = doc(payload.get("sessionTiming"));
        // Node: deduction is 0 for session bookings (their money moves through the amounts block).
        double amount = "session".equals(payload.getString("usedFor")) ? 0 : number(payload.get("actualUserDeduction"));
        Object ended = timing.get("endTime");
        stats.recordConsultation(text(payload.get("waitlistId")), text(payload.get("userId")),
                text(payload.get("consultantId")), Math.round(number(payload.get("callDurationSeconds")) / 60.0 * 100.0) / 100.0,
                amount, ended instanceof Date at ? at : new Date());
    }

    private void chatSummary(Document payload, Document waitlist) {
        Document timing = doc(payload.get("sessionTiming"));
        Map<String, Object> sessionTiming = new LinkedHashMap<>();
        sessionTiming.put("startTime", timing.get("startTime"));
        sessionTiming.put("endTime", timing.get("endTime"));
        // Map.of rejects null values. Old waitlists can legitimately have no threadId, and the
        // Node post-call block treats chat summary as best effort rather than failing settlement.
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("sessionId", text(payload.get("waitlistId")));
        summary.put("threadId", payload.get("threadId"));
        summary.put("consultantId", text(payload.get("consultantId")));
        summary.put("userId", text(payload.get("userId")));
        summary.put("sessionTiming", sessionTiming);
        Map<String,Object> result;
        try{result=chat.createSummary(summary);}catch(RuntimeException error){throw new IncompleteDelivery("CHAT_FAILED",error);}
        if(result==null||Boolean.FALSE.equals(result.get("success")))throw new IncompleteDelivery("CHAT_SUMMARY_UNCONFIRMED",null);
    }

    private void step(CallIntegrationOutboxService.ClaimedJob job, String name, Runnable action) {
        if (outbox.stepCompleted(job, name)) return;
        store.validate(job);
        action.run();
        outbox.markStep(job, name);
    }

    private void deliverNotice(CallIntegrationOutboxService.ClaimedJob job,String name,Document actor,String role,PostCallNotificationTemplates.Notice notice,boolean persist){
        if(persist)step(job,name+"-history",()->store.saveNotification(job,job.id()+":"+name,actor.get("_id"),role,notice.title(),notice.body(),notice.data()));
        for(String token:tokens(actor))step(job,name+"-push-"+fingerprint(token),()->{
            if(!push.sendNotificationAndCons(role,token,notice.body(),notice.data(),notice.title(),notice.type())) {
                log.warn("Post-call push delivery failed role={} notice={}",role,name);
            }
        });
    }
    /** Only provider failures are isolated. Receipt, lease and database failures stop work. */
    private void attempt(List<IncompleteDelivery> failures,Runnable action){try{action.run();}catch(IncompleteDelivery failure){failures.add(failure);}}
    private String fingerprint(String token){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}

    private Document doc(Object value) { return value instanceof Document d ? d : new Document(); }
    private double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        try { return value == null ? 0 : Double.parseDouble(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return 0; }
    }
    private String text(Object value) { return value == null ? "" : String.valueOf(value); }
    private List<String> tokens(Document actor) {
        Object value = doc(actor.get("device")).get("fcmToken");
        return value instanceof List<?> list ? list.stream().filter(v -> v != null)
                .map(String::valueOf).filter(v -> !v.isBlank()).toList() : List.of();
    }
}
