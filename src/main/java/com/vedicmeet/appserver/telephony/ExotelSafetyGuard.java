package com.vedicmeet.appserver.telephony;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Fail startup rather than dial with no callback owner/quota completion path. */
@Component
public class ExotelSafetyGuard {
    private final boolean direct, writes, sessions, provider, callbacks;
    private final String token, owner;
    public ExotelSafetyGuard(@Value("${vedicmeet.consultant-session.direct-call-enabled:false}") boolean direct,
            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writes,
            @Value("${vedicmeet.consultant-session.execution-enabled:false}") boolean sessions,
            @Value("${vedicmeet.exotel.enabled:false}") boolean provider,
            @Value("${vedicmeet.exotel.direct-webhook-enabled:false}") boolean callbacks,
            @Value("${vedicmeet.exotel.webhook-token:}") String token,
            @Value("${vedicmeet.ownership.direct-call:}") String owner) {
        this.direct = direct; this.writes = writes; this.sessions = sessions; this.provider = provider;
        this.callbacks = callbacks; this.token = token; this.owner = owner;
    }
    @PostConstruct void verify() {
        if (direct && (!writes || !sessions || !provider || !callbacks || token == null || token.length() < 32 || !"java".equals(owner))) {
            throw new IllegalStateException("Direct calls require migration/session writes, Exotel, authenticated direct callbacks and VEDICMEET_OWNERSHIP_DIRECT_CALL=java; route existing Node calls/callbacks to Node");
        }
    }
}
