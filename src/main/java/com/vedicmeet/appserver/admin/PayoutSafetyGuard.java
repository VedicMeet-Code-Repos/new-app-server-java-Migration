package com.vedicmeet.appserver.admin;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** A switch alone is not financial sign-off; refuse enabled startup without explicit ownership/review. */
@Component
public class PayoutSafetyGuard {
    private final boolean enabled,writes,media,reviewed;private final String owner;
    public PayoutSafetyGuard(@Value("${vedicmeet.payout.execution-enabled:false}")boolean enabled,
            @Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,@Value("${vedicmeet.aws.upload-enabled:false}")boolean media,
            @Value("${vedicmeet.payout.review-approved:false}")boolean reviewed,@Value("${vedicmeet.payout.owner:node}")String owner){this.enabled=enabled;this.writes=writes;this.media=media;this.reviewed=reviewed;this.owner=owner;}
    @PostConstruct public void validate(){if(enabled&&(!writes||!media||!reviewed||!"java".equals(owner)))throw new IllegalStateException("Payout execution requires migration writes, media upload, explicit Java ownership and recorded financial review approval");}
}
