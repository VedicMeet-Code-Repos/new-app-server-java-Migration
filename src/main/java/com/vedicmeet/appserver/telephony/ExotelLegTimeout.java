package com.vedicmeet.appserver.telephony;

/**
 * Node call.js getExotelLegTimeoutSeconds (599ff96 / d714ed5): the missed-call timer for an Exotel
 * leg is the configured Exotel ring timeout (EXOTEL_CREDS.TIMEOUT_SECONDS, default 30) plus a
 * 15 second grace, i.e. 45 s by default. It was a hard 30 s. VoIP stays at 60 s.
 */
public final class ExotelLegTimeout {
    public static final int DEFAULT_RING_SECONDS = 30;
    public static final int GRACE_SECONDS = 15;

    private ExotelLegTimeout() {}

    public static int seconds(int configuredRingSeconds) {
        int ring = configuredRingSeconds > 0 ? configuredRingSeconds : DEFAULT_RING_SECONDS;
        return ring + GRACE_SECONDS;
    }
}
