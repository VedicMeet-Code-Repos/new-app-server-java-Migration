package com.vedicmeet.appserver.telephony;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** No partial enablement of PSTN dialing without its authenticated durable callback owner. */
@Component
public class ExotelConsultationSafetyGuard {
    private final boolean dial, callbacks, writes, calls, sockets, timers, outbox, provider, fcm, review;
    private final String token, owner;
    public ExotelConsultationSafetyGuard(
            @Value("${vedicmeet.exotel.consultation-enabled:false}") boolean dial,
            @Value("${vedicmeet.exotel.consultation-webhook-enabled:false}") boolean callbacks,
            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writes,
            @Value("${vedicmeet.call.execution-enabled:false}") boolean calls,
            @Value("${vedicmeet.socket.enabled:false}") boolean sockets,
            @Value("${vedicmeet.call.timer-worker-enabled:false}") boolean timers,
            @Value("${vedicmeet.call.outbox-worker-enabled:false}") boolean outbox,
            @Value("${vedicmeet.exotel.enabled:false}") boolean provider,
            @Value("${vedicmeet.notification.fcm.enabled:false}") boolean fcm,
            @Value("${vedicmeet.exotel.consultation-review-approved:false}") boolean review,
            @Value("${vedicmeet.exotel.webhook-token:}") String token,
            @Value("${vedicmeet.ownership.call:}") String owner) {
        this.dial=dial; this.callbacks=callbacks; this.writes=writes; this.calls=calls; this.sockets=sockets;
        this.timers=timers; this.outbox=outbox; this.provider=provider; this.fcm=fcm; this.review=review;
        this.token=token; this.owner=owner;
    }
    @PostConstruct void verify() {
        if ((dial || callbacks) && (!dial || !callbacks || !writes || !calls || !sockets || !timers || !outbox
                || !provider || !fcm || !review || token==null || token.length()<32 || !"java".equals(owner))) {
            throw new IllegalStateException("Exotel consultations require reviewed Java call ownership, writes/calls/socket/timer/outbox/FCM/provider execution and authenticated consultation callbacks; keep Node in-flight calls on Node");
        }
    }
}
